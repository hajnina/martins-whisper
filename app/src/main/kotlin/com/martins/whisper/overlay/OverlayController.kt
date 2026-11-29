package com.martins.whisper.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import com.martins.whisper.core.fluid.FluidRing
import com.martins.whisper.data.SettingsStore
import com.martins.whisper.dictation.DictationState
import com.martins.whisper.haptics.HapticEvent
import com.martins.whisper.haptics.Haptics
import com.martins.whisper.haptics.NoHaptics
import com.martins.whisper.ui.orb.AnimationPolicy
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Root of a bubble window. Takes every touch itself (raw coordinates feed the gesture machine) and hands
 * nothing to children, so the ComposeView below is purely visual.
 */
class OverlayTouchRoot(context: Context) : FrameLayout(context) {
    var touchHandler: ((MotionEvent) -> Boolean)? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean =
        touchHandler?.invoke(ev) ?: super.dispatchTouchEvent(ev)
}

/**
 * The floating bubble. Compose in two non-focusable windows (the bubble and, only while dragging, the X
 * target). The bubble window moves by [WindowSpring]; everything inside it is Compose.
 */
class OverlayController(
    context: Context,
    private val haptics: Haptics = NoHaptics,
    private val frames: FrameScheduler = ChoreographerFrames(),
    private val policy: OverlayVisibilityPolicy = OverlayVisibilityPolicy(OverlayPrefs(context)),
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {

    interface Listener {
        fun onPress()
        fun onRelease()
        /** A drag began while Loading/Recording: drop the session, never start one. */
        fun onCancel()
    }

    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val settings = SettingsStore(appContext)

    private val ring = FluidRing()
    private val ui = BubbleUi(ring)
    private val targetUi = TargetUi()
    private val sensors = MotionSensorFeeder(appContext, ring, ::displayRotation) { ui.wakeLoop() }
    private val velocity = RawVelocityTracker()
    private val spring = WindowSpring(frames) { x, y -> applyPosition(x, y) }

    private var listener: Listener? = null
    private var root: OverlayTouchRoot? = null
    private var params: WindowManager.LayoutParams? = null
    private var host: OverlayComposeHost? = null

    private var targetView: ComposeView? = null
    private var targetHost: OverlayComposeHost? = null
    private var zone: DismissZone? = null
    private var dragStartX = 0
    private var dragStartY = 0
    private var downX = 0f
    private var downY = 0f
    private var screenOn = true
    private var state: DictationState = DictationState.Idle

    private val machine = BubbleGestureMachine(slopPx(), GestureSink())
    private val holdRunnable = Runnable { machine.holdElapsed() }
    private val removeTargetRunnable = Runnable { removeTarget() }

    val isShowing: Boolean get() = root?.isAttachedToWindow == true || (root != null && params != null)
    val isHidden: Boolean get() = ui.hidden

    internal val windowFlags: Int get() = params?.flags ?: 0
    internal val targetWindowFlags: Int get() = (targetView?.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0
    internal fun bubbleForTest(): View? = root
    internal fun targetForTest(): View? = targetView
    internal fun positionForTest(): Pair<Int, Int>? = params?.let { it.x to it.y }
    internal fun sizeForTest(): Pair<Int, Int>? = params?.let { it.width to it.height }
    internal fun motionSensorsRegistered(): Boolean = sensors.registered
    internal fun sensorListenerForTest(): android.hardware.SensorEventListener = sensors
    internal fun fluidRing(): FluidRing = ring
    internal fun bubbleUi(): BubbleUi = ui

    fun show(listener: Listener): Boolean {
        if (isShowing) return true
        if (!Settings.canDrawOverlays(appContext)) return false
        this.listener = listener
        ring.reducedMotion = !AnimationPolicy.enabled()

        val touchRoot = OverlayTouchRoot(appContext)
        val compose = ComposeView(appContext).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { OverlayBubbleRoot(ui) }
        }
        touchRoot.addView(compose, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        touchRoot.touchHandler = ::onTouch
        val composeHost = OverlayComposeHost().also { it.attachTo(touchRoot) }
        installAccessibility(touchRoot)

        val startHidden = policy.hidden
        ui.hidden = startHidden
        val layout = if (startHidden) sliverParams() else bubbleParams()
        return try {
            windowManager.addView(touchRoot, layout)
            composeHost.resume()
            root = touchRoot
            params = layout
            host = composeHost
            spring.reset(layout.x, layout.y)
            describe()
            true
        } catch (_: Throwable) {
            composeHost.destroy()
            root = null
            params = null
            host = null
            false
        }
    }

    /** Called with every DictationState change (any thread-safe caller should post to main first). */
    fun update(next: DictationState) {
        val previous = state
        state = next
        ui.state = next
        if (next is DictationState.Recording) ui.level = next.level
        playStateHaptic(previous, next)
        refreshSensors()
        ring.reducedMotion = !AnimationPolicy.enabled()
        ui.wakeLoop()
        describe()
    }

    private fun playStateHaptic(previous: DictationState, next: DictationState) {
        if (previous::class == next::class) return
        if (ui.hidden) {
            // Hidden: no UI and no haptic, except the one error buzz for a dictation that was in flight.
            if (next is DictationState.Error) haptics.play(HapticEvent.ERROR)
            return
        }
        when {
            next is DictationState.Recording -> haptics.play(HapticEvent.RECORD_START)
            previous is DictationState.Recording && (next is DictationState.Processing || next is DictationState.Idle) ->
                haptics.play(HapticEvent.RECORD_STOP)
            next is DictationState.Success -> haptics.play(HapticEvent.SUCCESS)
            // Not a confirmed insertion: the user still has to paste, so no success buzz.
            next is DictationState.Copied -> haptics.play(HapticEvent.NOTHING_HEARD)
            next is DictationState.NothingHeard -> haptics.play(HapticEvent.NOTHING_HEARD)
            next is DictationState.Error -> haptics.play(HapticEvent.ERROR)
        }
    }

    private fun refreshSensors() {
        sensors.setDictating(screenOn && AnimationPolicy.enabled() && BubbleSpecs.isDictating(state))
    }

    // Screen lifecycle ------------------------------------------------------------------------------

    fun onScreenOff() {
        screenOn = false
        policy.onScreenOff()
        host?.pause()
        refreshSensors()
    }

    fun onScreenOn() {
        screenOn = true
        host?.resume()
        refreshSensors()
        ui.wakeLoop()
    }

    fun onUserPresent() {
        onScreenOn()
        if (policy.onUserPresent() && ui.hidden) restore()
    }

    /** Explicit service stop: the next start shows the bubble again. */
    fun clearDismissed() = policy.clear()

    /** App "show bubble": forget the dismissal and bring a hidden bubble back now. */
    fun showAgain() {
        policy.clear()
        if (isShowing && ui.hidden) restore()
    }

    // Touch -----------------------------------------------------------------------------------------

    private fun latched(): Boolean = state is DictationState.Loading || state is DictationState.Recording

    private fun onTouch(ev: MotionEvent): Boolean {
        if (ui.dismissing) return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                velocity.reset()
                velocity.add(ev.eventTime, ev.rawX, ev.rawY)
                machine.down(ev.rawX, ev.rawY, latched())
                handler.postDelayed(holdRunnable, HOLD_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                velocity.add(ev.eventTime, ev.rawX, ev.rawY)
                machine.move(ev.rawX, ev.rawY)
            }
            MotionEvent.ACTION_UP -> {
                velocity.add(ev.eventTime, ev.rawX, ev.rawY)
                handler.removeCallbacks(holdRunnable)
                val (vx, vy) = velocity.velocity()
                ui.pressed = false
                machine.up(vx, vy)
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(holdRunnable)
                ui.pressed = false
                machine.cancel()
            }
        }
        return true
    }

    private inner class GestureSink : BubbleGestureMachine.Sink {
        override fun touchDown(rawX: Float, rawY: Float, latched: Boolean) {
            downX = rawX
            downY = rawY
            ui.pressed = true
            if (ui.hidden) return
            if (!latched) haptics.play(HapticEvent.PRESS)
            params?.let { p ->
                val cx = p.x + p.width / 2f
                val cy = p.y + p.height / 2f
                ring.pebble(atan2(rawY - cy, rawX - cx), 0.5f)
            }
            ui.wakeLoop()
        }

        override fun press() {
            if (ui.hidden) restore() else listener?.onPress()
        }

        override fun release() {
            if (!ui.hidden) listener?.onRelease()
        }

        override fun abandonPress() {
            listener?.onCancel()
        }

        override fun dragStart() {
            ui.pressed = false
            if (ui.hidden) restoreUnderFinger()
            beginDrag()
        }

        override fun drag(dx: Float, dy: Float, rawX: Float, rawY: Float) = dragBy(dx, dy)

        override fun dragEnd(vxPxPerS: Float, vyPxPerS: Float) = endDrag(vxPxPerS, vyPxPerS, cancelled = false)

        override fun dragCancel() = endDrag(0f, 0f, cancelled = true)
    }

    // Drag ------------------------------------------------------------------------------------------

    private fun beginDrag() {
        val p = params ?: return
        haptics.play(HapticEvent.DRAG_START)
        // A drag never starts the mic; it drops a recording or loading session but never transcription.
        if (state is DictationState.Loading || state is DictationState.Recording) listener?.onCancel()
        spring.stop()
        dragStartX = p.x
        dragStartY = p.y
        ui.dragging = true
        ui.wakeLoop()
        handler.removeCallbacks(removeTargetRunnable)
        val (sw, sh) = screenSize()
        val tx = sw / 2f
        val ty = sh - navInset() - dp(TARGET_BOTTOM_DP) - dp(TARGET_BOX_DP) / 2f
        zone = DismissZone(::dpf, sh.toFloat(), tx, ty)
        addTarget()
    }

    private fun dragBy(dx: Float, dy: Float) {
        val p = params ?: return
        val z = zone ?: return
        val (sw, sh) = screenSize()
        val pos = OverlayGeometry.draggedPosition(dragStartX, dragStartY, dx, dy, p.width, p.height, sw, sh, dp(MARGIN_DP))
        val cx = pos.first + p.width / 2f
        val cy = pos.second + p.height / 2f
        val (_, vy) = velocity.velocity()
        for (change in z.update(cx, cy, hypot(dx, dy), vy)) {
            when (change) {
                DismissZone.Change.Revealed -> targetUi.visible = true
                DismissZone.Change.Hidden -> targetUi.visible = false
                DismissZone.Change.Captured -> {
                    ui.nearDismiss = true
                    targetUi.near = true
                    haptics.play(HapticEvent.MAGNET_ENTER)
                    springOrJump((z.targetX - p.width / 2f).toInt(), (z.targetY - p.height / 2f).toInt(), OverlayMotionSpecs.Capture)
                }
                DismissZone.Change.Released -> {
                    ui.nearDismiss = false
                    targetUi.near = false
                    haptics.play(HapticEvent.MAGNET_LEAVE)
                    springOrJump(pos.first, pos.second, OverlayMotionSpecs.Peel)
                }
            }
        }
        if (z.captured) return
        if (spring.running) spring.retarget(pos.first, pos.second) else spring.jumpTo(pos.first, pos.second)
    }

    private fun endDrag(vx: Float, vy: Float, cancelled: Boolean) {
        val p = params ?: return
        val z = zone
        ui.dragging = false
        targetUi.visible = false
        handler.postDelayed(removeTargetRunnable, TARGET_LINGER_MS)
        if (!cancelled && z?.dismissesOnRelease() == true) {
            dismiss()
            return
        }
        ui.nearDismiss = false
        targetUi.near = false
        val (sw, sh) = screenSize()
        val projX = p.x + (vx * FLING_PROJECT_S).toInt()
        val projY = p.y + (vy * FLING_PROJECT_S).toInt()
        val snapped = OverlayGeometry.snapToEdge(projX, projY, p.width, p.height, sw, sh, dp(MARGIN_DP))
        if (snapped.first != p.x || snapped.second != p.y) haptics.play(HapticEvent.EDGE_SNAP)
        settings.saveBubblePosition(snapped.first, snapped.second)
        springOrJump(snapped.first, snapped.second, OverlayMotionSpecs.Fling, vx, vy)
    }

    private fun springOrJump(x: Int, y: Int, spec: OverlayMotionSpecs.Spec, vx: Float = 0f, vy: Float = 0f) {
        if (AnimationPolicy.enabled()) spring.springTo(x, y, spec, vx, vy) else spring.jumpTo(x, y)
    }

    // Dismiss / restore -----------------------------------------------------------------------------

    private fun dismiss() {
        haptics.play(HapticEvent.DISMISSED)
        policy.dismiss()
        ui.dismissing = true
        ui.wakeLoop()
        refreshSensors()
        handler.postDelayed({ enterHidden() }, DISMISS_ANIM_MS)
    }

    private fun enterHidden() {
        val p = params ?: return
        val r = root ?: return
        ui.dismissing = false
        ui.nearDismiss = false
        ui.dragging = false
        ui.hidden = true
        spring.stop()
        val (sw, sh) = screenSize()
        val w = dp(SLIVER_W_DP)
        val h = dp(BUBBLE_DP)
        val (savedX, savedY) = savedPosition(sw, sh)
        val left = savedX + dp(BUBBLE_DP) / 2 < sw / 2
        ui.sliverOnLeft = left
        p.width = w
        p.height = h
        p.x = if (left) 0 else sw - w
        p.y = savedY
        runCatching { windowManager.updateViewLayout(r, p) }
        spring.reset(p.x, p.y)
        describe()
    }

    private fun restore() {
        val p = params ?: return
        val r = root ?: return
        policy.clear()
        haptics.play(HapticEvent.RESTORED)
        ui.hidden = false
        val (sw, sh) = screenSize()
        val size = dp(BUBBLE_DP)
        val (savedX, savedY) = savedPosition(sw, sh)
        p.width = size
        p.height = size
        p.x = if (ui.sliverOnLeft) 0 else sw - size
        p.y = savedY
        runCatching { windowManager.updateViewLayout(r, p) }
        spring.reset(p.x, p.y)
        springOrJump(savedX, savedY, OverlayMotionSpecs.Restore)
        ui.appear++
        ui.wakeLoop()
        describe()
    }

    /** Dragging out of the sliver: the bubble appears centred under the finger and the drag carries on. */
    private fun restoreUnderFinger() {
        val p = params ?: return
        val r = root ?: return
        policy.clear()
        haptics.play(HapticEvent.RESTORED)
        ui.hidden = false
        val (sw, sh) = screenSize()
        val size = dp(BUBBLE_DP)
        p.width = size
        p.height = size
        val clamped = OverlayGeometry.clamp((downX - size / 2f).toInt(), (downY - size / 2f).toInt(), size, size, sw, sh, dp(MARGIN_DP))
        p.x = clamped.first
        p.y = clamped.second
        runCatching { windowManager.updateViewLayout(r, p) }
        spring.reset(p.x, p.y)
        ui.appear++
        ui.wakeLoop()
        describe()
    }

    private fun savedPosition(sw: Int, sh: Int): Pair<Int, Int> {
        val size = dp(BUBBLE_DP)
        val margin = dp(MARGIN_DP)
        return if (settings.hasSavedBubblePosition()) {
            OverlayGeometry.clamp(settings.bubbleX, settings.bubbleY, size, size, sw, sh, margin)
        } else {
            OverlayGeometry.defaultSide(size, size, sw, sh, margin)
        }
    }

    // Windows ---------------------------------------------------------------------------------------

    private fun bubbleParams(): WindowManager.LayoutParams {
        val (sw, sh) = screenSize()
        val size = dp(BUBBLE_DP)
        val (x, y) = savedPosition(sw, sh)
        return overlayParams(size, size).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            title = "Martins Whisper bubble"
        }
    }

    private fun sliverParams(): WindowManager.LayoutParams {
        val (sw, sh) = screenSize()
        val (savedX, savedY) = savedPosition(sw, sh)
        val left = savedX + dp(BUBBLE_DP) / 2 < sw / 2
        ui.sliverOnLeft = left
        val w = dp(SLIVER_W_DP)
        return overlayParams(w, dp(BUBBLE_DP)).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (left) 0 else sw - w
            y = savedY
            title = "Martins Whisper bubble (hidden)"
        }
    }

    @Suppress("DEPRECATION")
    private fun overlayParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    )

    @Suppress("DEPRECATION")
    private fun addTarget() {
        if (targetView != null) return
        val host = OverlayComposeHost()
        val view = ComposeView(appContext).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { DismissTargetContent(targetUi) }
        }
        host.attachTo(view)
        val box = dp(TARGET_BOX_DP)
        val layout = WindowManager.LayoutParams(
            box,
            box,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = navInset() + dp(TARGET_BOTTOM_DP)
            title = "Martins Whisper dismiss target"
        }
        try {
            windowManager.addView(view, layout)
            host.resume()
            targetView = view
            targetHost = host
        } catch (_: Throwable) {
            host.destroy()
        }
    }

    private fun removeTarget() {
        val view = targetView ?: return
        runCatching { windowManager.removeView(view) }
        targetHost?.destroy()
        targetView = null
        targetHost = null
        targetUi.visible = false
        targetUi.near = false
    }

    private fun applyPosition(x: Int, y: Int) {
        val p = params ?: return
        val r = root ?: return
        if (p.x == x && p.y == y) return
        p.x = x
        p.y = y
        runCatching { windowManager.updateViewLayout(r, p) }
    }

    /** Rotation / fold: bring the bubble back inside the new screen. */
    fun relayout() {
        val p = params ?: return
        if (ui.hidden) return
        val (sw, sh) = screenSize()
        val c = OverlayGeometry.clamp(p.x, p.y, p.width, p.height, sw, sh, dp(MARGIN_DP))
        spring.jumpTo(c.first, c.second)
    }

    fun persistPosition() {
        val p = params ?: return
        settings.saveBubblePosition(p.x, p.y)
    }

    fun hide() {
        handler.removeCallbacks(holdRunnable)
        handler.removeCallbacksAndMessages(null)
        spring.stop()
        sensors.setDictating(false)
        removeTarget()
        val r = root
        if (r != null) runCatching { windowManager.removeView(r) }
        host?.destroy()
        root = null
        params = null
        host = null
        ui.dragging = false
        ui.dismissing = false
        ui.pressed = false
    }

    // Accessibility ---------------------------------------------------------------------------------

    private fun describe() {
        val r = root ?: return
        r.contentDescription = if (ui.hidden) BubbleSpecs.DESCRIPTION_HIDDEN else BubbleSpecs.of(state).contentDescription
    }

    private fun installAccessibility(view: View) {
        // TalkBack users cannot drag: expose dismiss and restore as custom actions.
        ViewCompat.addAccessibilityAction(view, "Dismiss bubble") { _, _ ->
            if (!ui.hidden && !ui.dismissing) { dismiss(); true } else false
        }
        ViewCompat.addAccessibilityAction(view, "Restore bubble") { _, _ ->
            if (ui.hidden) { restore(); true } else false
        }
    }

    // Helpers ---------------------------------------------------------------------------------------

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int = windowManager.defaultDisplay.rotation

    private fun navInset(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return 0
        return runCatching {
            windowManager.currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
        }.getOrDefault(0)
    }

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val display = windowManager.defaultDisplay
            val point = android.graphics.Point()
            @Suppress("DEPRECATION")
            display.getRealSize(point)
            point.x to point.y
        }
    }

    private fun slopPx(): Float =
        android.view.ViewConfiguration.get(appContext).scaledTouchSlop.toFloat()

    private fun dpf(value: Float): Float = value * appContext.resources.displayMetrics.density
    private fun dp(value: Float): Int = dpf(value).toInt()

    internal companion object {
        const val BUBBLE_DP = 72f
        const val SLIVER_W_DP = 48f
        const val MARGIN_DP = 12f
        const val TARGET_BOX_DP = 120f
        const val TARGET_BOTTOM_DP = 24f
        const val HOLD_MS = 275L
        const val FLING_PROJECT_S = 0.15f
        const val DISMISS_ANIM_MS = 220L
        const val TARGET_LINGER_MS = 300L
    }
}
