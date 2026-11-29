package com.martins.whisper.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleGestureMachineTest {

    private val log = mutableListOf<String>()
    private val sink = object : BubbleGestureMachine.Sink {
        override fun press() { log += "press" }
        override fun release() { log += "release" }
        override fun abandonPress() { log += "abandon" }
        override fun dragStart() { log += "dragStart" }
        override fun drag(dx: Float, dy: Float, rawX: Float, rawY: Float) { log += "drag" }
        override fun dragEnd(vxPxPerS: Float, vyPxPerS: Float) { log += "dragEnd(${vxPxPerS.toInt()})" }
        override fun dragCancel() { log += "dragCancel" }
    }
    private val m = BubbleGestureMachine(slopPx = 10f, sink = sink)

    @Test fun `tap presses on up not on down`() {
        m.down(100f, 100f, latched = false)
        assertTrue("down must not start the mic", log.isEmpty())
        m.up(0f, 0f)
        assertEquals(listOf("press"), log)
    }

    @Test fun `tap while latched releases`() {
        m.down(0f, 0f, latched = true)
        m.up(0f, 0f)
        assertEquals(listOf("release"), log)
    }

    @Test fun `hold presses at the timer and release on up`() {
        m.down(0f, 0f, latched = false)
        m.holdElapsed()
        assertEquals(listOf("press"), log)
        m.up(0f, 0f)
        assertEquals(listOf("press", "release"), log)
    }

    @Test fun `a drag never starts the mic`() {
        m.down(0f, 0f, latched = false)
        m.move(30f, 0f)
        m.up(500f, 0f)
        assertEquals(listOf("dragStart", "drag", "dragEnd(500)"), log)
    }

    @Test fun `hold timer after a drag started does nothing`() {
        m.down(0f, 0f, latched = false)
        m.move(40f, 40f)
        m.holdElapsed()
        assertTrue("press" !in log)
    }

    @Test fun `movement inside slop is still a tap`() {
        m.down(0f, 0f, latched = false)
        m.move(5f, 5f)
        m.up(0f, 0f)
        assertEquals(listOf("press"), log)
    }

    @Test fun `cancel of a held press abandons it`() {
        m.down(0f, 0f, latched = false)
        m.holdElapsed()
        m.cancel()
        assertEquals(listOf("press", "abandon"), log)
    }

    @Test fun `cancel of a plain down does nothing and cancel while dragging cancels the drag`() {
        m.down(0f, 0f, latched = false)
        m.cancel()
        assertTrue(log.isEmpty())
        m.down(0f, 0f, latched = false)
        m.move(50f, 0f)
        m.cancel()
        assertEquals("dragCancel", log.last())
        assertTrue(!m.isTracking)
    }

    @Test fun `events without a down are ignored`() {
        m.move(50f, 0f)
        m.up(0f, 0f)
        m.holdElapsed()
        assertTrue(log.isEmpty())
    }

    @Test fun `velocity tracker reports px per second over the last window`() {
        val v = RawVelocityTracker()
        assertEquals(0f to 0f, v.velocity())
        v.add(0, 0f, 0f)
        v.add(50, 50f, 100f)
        v.add(100, 100f, 200f)
        val (vx, vy) = v.velocity()
        assertEquals(1000f, vx, 1f)
        assertEquals(2000f, vy, 1f)
        v.add(1000, 100f, 200f)
        assertEquals(0f, v.velocity().first, 0.01f)
        v.reset()
        assertEquals(0f to 0f, v.velocity())
    }
}
