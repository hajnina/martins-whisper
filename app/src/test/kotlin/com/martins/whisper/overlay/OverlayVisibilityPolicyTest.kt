package com.martins.whisper.overlay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayVisibilityPolicyTest {

    private class MemStore : DismissStore {
        override var dismissed = false
        override var armed = false
    }

    private val store = MemStore()
    private fun policy() = OverlayVisibilityPolicy(store)

    @Test fun `visible by default`() {
        assertFalse(policy().hidden)
        assertFalse(policy().onUserPresent())
    }

    @Test fun `dismiss hides until a screen off then unlock cycle`() {
        val p = policy()
        p.dismiss()
        assertTrue(p.hidden)
        assertFalse("unlock without a lock does not restore", p.onUserPresent())
        p.onScreenOff()
        assertTrue(p.hidden)
        assertTrue("unlock after screen off restores", p.onUserPresent())
        assertFalse(p.hidden)
    }

    @Test fun `screen on alone never restores`() {
        val p = policy()
        p.dismiss()
        p.onScreenOff()
        assertTrue(p.hidden)
    }

    @Test fun `service restart while hidden stays hidden and the lock cycle still restores`() {
        policy().dismiss()
        val restarted = policy()
        assertTrue(restarted.hidden)
        restarted.onScreenOff()
        val restartedAgain = policy()
        assertTrue(restartedAgain.hidden)
        assertTrue(restartedAgain.onUserPresent())
        assertFalse(policy().hidden)
    }

    @Test fun `screen off while visible arms nothing`() {
        val p = policy()
        p.onScreenOff()
        p.dismiss()
        assertFalse("dismiss after a lock needs a new lock", p.onUserPresent())
    }

    @Test fun `clear restores immediately`() {
        val p = policy()
        p.dismiss()
        p.clear()
        assertFalse(p.hidden)
    }
}
