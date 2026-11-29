package com.martins.whisper.overlay

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import android.os.Handler
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.martins.whisper.dictation.DictationState
import com.martins.whisper.haptics.HapticEvent
import com.martins.whisper.haptics.RecordingHaptics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class OverlayControllerRobolectricTest {

    private class MemStore : DismissStore {
        override var dismissed = false
        override var armed = false
    }

    private class ManualFrames : FrameScheduler {
        var pending: ((Long) -> Unit)? = null
        var clock = 0L
        override fun request(callback: (Long) -> Unit) { pending = callback }
        fun run(frames: Int) {
            repeat(frames) {
                val cb = pending ?: return
                pending = null
                clock += 16_000_000
                cb(clock)
            }
        }
    }

    private lateinit var context: Context
    private lateinit var wm: WindowManager
    private lateinit var haptics: RecordingHaptics
    private lateinit var store: MemStore
    private lateinit var frames: ManualFrames
    private val calls = mutableListOf<String>()
    private var t = 1_000L

    private val listener = object : OverlayController.Listener {
        override fun onPress() { calls += "press" }
        override fun onRelease() { calls += "release" }
        override fun onCancel() { calls += "cancel" }
    }

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        ShadowSettings.setCanDrawOverlays(true)
        wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        haptics = RecordingHaptics()
        store = MemStore()
        frames = ManualFrames()
    }

    private fun controller() = OverlayController(
        context, haptics, frames, OverlayVisibilityPolicy(store), Handler(Looper.getMainLooper()),
    )

    private fun views() = (shadowOf(wm) as ShadowWindowManagerImpl).views

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))

    private fun touch(v: View, action: Int, x: Float, y: Float, advance: Long = 16) {
        t += advance
        val e = MotionEvent.obtain(t, t, action, x, y, 0)
        v.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun centre(c: OverlayController): Pair<Float, Float> {
        val (x, y) = c.positionForTest()!!
        val (w, h) = c.sizeForTest()!!
        return x + w / 2f to y + h / 2f
    }

    @Test fun `bubble window is non focusable and the dismiss target is also untouchable`() {
        val c = controller()
        assertTrue(c.show(listener))
        assertTrue(c.windowFlags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        val bubble = c.bubbleForTest()!!
        val (cx, cy) = centre(c)
        touch(bubble, MotionEvent.ACTION_DOWN, cx, cy)
        touch(bubble, MotionEvent.ACTION_MOVE, cx, cy + 60f)
        assertNotNull(c.targetForTest())
        val f = c.targetWindowFlags
        assertTrue(f and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(f and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
    }

    @Test fun `tap starts on up and plays press then record start`() {
        val c = controller()
        c.show(listener)
        val b = c.bubbleForTest()!!
        val (x, y) = centre(c)
        touch(b, MotionEvent.ACTION_DOWN, x, y)
        assertTrue("down alone must not start the mic", calls.isEmpty())
        touch(b, MotionEvent.ACTION_UP, x, y, 60)
        assertEquals(listOf("press"), calls)
        c.update(DictationState.Recording(0, 0f, false))
        assertEquals(listOf(HapticEvent.PRESS, HapticEvent.RECORD_START), haptics.events)
    }

    @Test fun `a long still press does nothing and a tap while recording stops`() {
        val c = controller()
        c.show(listener)
        val b = c.bubbleForTest()!!
        val (x, y) = centre(c)
        touch(b, MotionEvent.ACTION_DOWN, x, y)
        touch(b, MotionEvent.ACTION_UP, x, y, BubbleGestureMachine.TAP_MAX_MS + 200)
        assertTrue(calls.isEmpty())
        c.update(DictationState.Recording(0, 0f, false))
        touch(b, MotionEvent.ACTION_DOWN, x, y)
        touch(b, MotionEvent.ACTION_UP, x, y, 80)
        assertEquals(listOf("release"), calls)
    }

    @Test fun `a drag never starts the mic and a drag while recording keeps recording`() {
        val c = controller()
        c.show(listener)
        val b = c.bubbleForTest()!!
        val (x, y) = centre(c)
        touch(b, MotionEvent.ACTION_DOWN, x, y)
        touch(b, MotionEvent.ACTION_MOVE, x - 60, y)
        touch(b, MotionEvent.ACTION_UP, x - 60, y)
        assertTrue("idle drag: no press, no cancel", calls.isEmpty())

        c.update(DictationState.Recording(0, 0f, false))
        val (x2, y2) = centre(c)
        touch(b, MotionEvent.ACTION_DOWN, x2, y2)
        touch(b, MotionEvent.ACTION_MOVE, x2 - 60, y2 + 40)
        touch(b, MotionEvent.ACTION_UP, x2 - 60, y2 + 40)
        assertTrue("recording drag: no release, no cancel", calls.isEmpty())
    }

    @Test fun `dropping a recording bubble on the X cancels the take and hides`() {
        val c = controller()
        c.show(listener)
        c.update(DictationState.Recording(0, 0f, false))
        dragIntoTarget(c)
        assertTrue(calls.isEmpty())
        touch(c.bubbleForTest()!!, MotionEvent.ACTION_UP, 160f, 386f)
        assertEquals(listOf("cancel"), calls)
        assertTrue(store.dismissed)
    }

    @Test fun `a drag during processing does not cancel`() {
        val c = controller()
        c.show(listener)
        c.update(DictationState.Processing())
        val b = c.bubbleForTest()!!
        val (x, y) = centre(c)
        touch(b, MotionEvent.ACTION_DOWN, x, y)
        touch(b, MotionEvent.ACTION_MOVE, x - 60, y)
        touch(b, MotionEvent.ACTION_UP, x - 60, y)
        assertTrue(calls.isEmpty())
    }

    private fun dragIntoTarget(c: OverlayController) {
        val b = c.bubbleForTest()!!
        val (x, y) = centre(c)
        val sw = wm.currentWindowMetrics.bounds.width()
        val sh = wm.currentWindowMetrics.bounds.height()
        val tx = sw / 2f
        val ty = sh - 24f - 60f
        touch(b, MotionEvent.ACTION_DOWN, x, y)
        for (i in 1..10) {
            touch(b, MotionEvent.ACTION_MOVE, x + (tx - x) * i / 10f, y + (ty - y) * i / 10f)
        }
    }

    @Test fun `dragging onto the target dismisses with magnet and thud haptics then hides`() {
        val c = controller()
        c.show(listener)
        dragIntoTarget(c)
        assertTrue(haptics.events.contains(HapticEvent.MAGNET_ENTER))
        val b = c.bubbleForTest()!!
        touch(b, MotionEvent.ACTION_UP, 160f, 386f)
        assertTrue(store.dismissed)
        assertTrue(haptics.events.contains(HapticEvent.DISMISSED))
        idle(OverlayController.DISMISS_ANIM_MS + 50)
        assertTrue(c.isHidden)
        assertTrue("sliver touch area is at least 48dp wide", c.sizeForTest()!!.first >= 48)
        idle(OverlayController.TARGET_LINGER_MS + 50)
        assertEquals(null, c.targetForTest())
    }

    @Test fun `releasing a drag away from the target only snaps to an edge`() {
        val c = controller()
        c.show(listener)
        val b = c.bubbleForTest()!!
        val (x, y) = centre(c)
        touch(b, MotionEvent.ACTION_DOWN, x, y)
        touch(b, MotionEvent.ACTION_MOVE, x - 30, y - 30)
        touch(b, MotionEvent.ACTION_MOVE, x - 60, y - 60)
        touch(b, MotionEvent.ACTION_UP, x - 60, y - 60)
        assertFalse(store.dismissed)
        assertFalse(haptics.events.contains(HapticEvent.DISMISSED))
        assertTrue(haptics.events.contains(HapticEvent.DRAG_START))
    }

    private fun dismissFully(c: OverlayController) {
        dragIntoTarget(c)
        touch(c.bubbleForTest()!!, MotionEvent.ACTION_UP, 160f, 386f)
        idle(OverlayController.DISMISS_ANIM_MS + 50)
    }

    @Test fun `tapping the sliver restores the bubble`() {
        val c = controller()
        c.show(listener)
        dismissFully(c)
        haptics.events.clear()
        val b = c.bubbleForTest()!!
        touch(b, MotionEvent.ACTION_DOWN, 10f, 30f)
        touch(b, MotionEvent.ACTION_UP, 10f, 30f, 50)
        assertFalse(c.isHidden)
        assertFalse(store.dismissed)
        assertTrue(calls.isEmpty())
        assertTrue(haptics.events.contains(HapticEvent.RESTORED))
        assertEquals(72, c.sizeForTest()!!.first)
    }

    @Test fun `hidden stays hidden until the lock cycle then restores`() {
        val c = controller()
        c.show(listener)
        dismissFully(c)
        c.onScreenOff()
        c.onScreenOn()
        assertTrue("screen on alone must not restore", c.isHidden)
        c.onUserPresent()
        assertFalse(c.isHidden)
    }

    @Test fun `a restarted service stays hidden until the lock cycle`() {
        val first = controller()
        first.show(listener)
        dismissFully(first)
        first.hide()

        val second = controller()
        second.show(listener)
        assertTrue(second.isHidden)
        second.onUserPresent()
        assertTrue("unlock without a lock does not restore", second.isHidden)
        second.onScreenOff()
        second.onUserPresent()
        assertFalse(second.isHidden)
    }

    @Test fun `clearDismissed makes the next start visible`() {
        val first = controller()
        first.show(listener)
        dismissFully(first)
        first.hide()
        first.clearDismissed()
        val second = controller()
        second.show(listener)
        assertFalse(second.isHidden)
    }

    @Test fun `sensors register only while dictating and idle has zero listeners`() {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        shadowOf(sm).addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
        shadowOf(sm).addSensor(ShadowSensor.newInstance(Sensor.TYPE_GYROSCOPE))
        val c = controller()
        c.show(listener)
        val l = c.sensorListenerForTest()
        assertFalse(c.motionSensorsRegistered())
        assertFalse(shadowOf(sm).hasListener(l))

        c.update(DictationState.Loading())
        assertFalse(shadowOf(sm).hasListener(l))
        c.update(DictationState.Recording(0, 0f, false))
        assertTrue(c.motionSensorsRegistered())
        assertTrue(shadowOf(sm).hasListener(l))
        c.update(DictationState.Processing())
        assertTrue(shadowOf(sm).hasListener(l))
        c.update(DictationState.Success("ok"))
        assertFalse(shadowOf(sm).hasListener(l))
        c.update(DictationState.Recording(0, 0f, false))
        c.onScreenOff()
        assertFalse(shadowOf(sm).hasListener(l))
        c.onScreenOn()
        assertTrue(shadowOf(sm).hasListener(l))
        c.hide()
        assertFalse(shadowOf(sm).hasListener(l))
    }

    @Test fun `clipboard fallback plays the nothing heard haptic not success`() {
        val c = controller()
        c.show(listener)
        c.update(DictationState.Processing())
        c.update(DictationState.Copied())
        assertEquals(listOf(HapticEvent.NOTHING_HEARD), haptics.events)
        assertEquals("Copied \u2014 paste it", BubbleSpecs.of(DictationState.Copied()).contentDescription)
    }

    @Test fun `showAgain brings a dismissed bubble back immediately and clears the flags`() {
        store.dismissed = true
        store.armed = true
        val c = controller()
        c.show(listener)
        assertTrue(c.bubbleUi().hidden)
        c.showAgain()
        assertFalse(c.bubbleUi().hidden)
        assertFalse(store.dismissed)
        assertFalse(store.armed)
        assertEquals(listOf(HapticEvent.RESTORED), haptics.events)
    }

    @Test fun `result haptics follow the state sequence`() {
        val c = controller()
        c.show(listener)
        c.update(DictationState.Loading())
        c.update(DictationState.Recording(0, 0.2f, false))
        c.update(DictationState.Recording(100, 0.5f, true))
        c.update(DictationState.Processing())
        c.update(DictationState.Success("hi"))
        c.update(DictationState.Idle)
        c.update(DictationState.Recording(0, 0f, false))
        c.update(DictationState.Processing())
        c.update(DictationState.NothingHeard())
        c.update(DictationState.Idle)
        c.update(DictationState.Error("x"))
        assertEquals(
            listOf(
                HapticEvent.RECORD_START, HapticEvent.RECORD_STOP, HapticEvent.SUCCESS,
                HapticEvent.RECORD_START, HapticEvent.RECORD_STOP, HapticEvent.NOTHING_HEARD,
                HapticEvent.ERROR,
            ),
            haptics.events,
        )
    }

    @Test fun `the idle bubble requests no frames and a drag settles to none`() {
        val c = controller()
        c.show(listener)
        frames.run(1)
        assertEquals("nothing scheduled while parked", null, frames.pending)
        val b = c.bubbleForTest()!!
        val (x, y) = centre(c)
        touch(b, MotionEvent.ACTION_DOWN, x, y)
        touch(b, MotionEvent.ACTION_MOVE, x - 60, y)
        touch(b, MotionEvent.ACTION_UP, x - 60, y)
        frames.run(400)
        assertEquals("spring settled, scheduler idle", null, frames.pending)
    }

    @Test fun `bubble is described for accessibility per state`() {
        val c = controller()
        c.show(listener)
        assertEquals("Tap to dictate", c.bubbleForTest()!!.contentDescription)
        c.update(DictationState.Recording(0, 0f, false))
        assertEquals("Listening; tap to stop", c.bubbleForTest()!!.contentDescription)
    }
}
