package com.hongtai.qimao

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockSessionTest {
    @Test fun onlyTheEnabledPreferenceSurvivesProcessDeath() {
        var saved = false
        val lock = AppLockSession(saved) { saved = it }
        lock.observeKeyguard(showing = true)
        assertFalse(lock.locked)
        val enable = lock.request(true)
        assertFalse(saved)
        lock.authenticated(enable)
        assertTrue(saved)
        assertFalse(lock.locked)

        val restarted = AppLockSession(saved) { saved = it }
        assertTrue(restarted.locked)
        restarted.authenticated(restarted.request(null))
        assertFalse(restarted.locked)
        restarted.authenticated(restarted.request(false))
        assertFalse(saved)
        restarted.observeKeyguard(showing = true)
        assertFalse(restarted.locked)
    }

    @Test fun ordinaryForegroundChecksKeepTheGrantButPhoneUnlockCannotGrantAccess() {
        val lock = AppLockSession(true) { error("Unexpected preference change") }
        lock.authenticated(lock.request(null))
        repeat(3) { lock.observeKeyguard(showing = false) }
        assertFalse(lock.locked)
        lock.observeKeyguard(showing = true)
        lock.observeKeyguard(showing = false, dismissed = true)
        lock.observeKeyguard(showing = false)
        assertTrue(lock.locked)
        lock.authenticated(lock.request(null))
        assertFalse(lock.locked)
        lock.observeKeyguard(showing = true)
        assertTrue(lock.locked)
    }

    @Test fun dismissalAloneCatchesAKeyguardThatEndedWhileTheAppWasSuspended() {
        val lock = AppLockSession(true) { error("Unexpected preference change") }
        lock.authenticated(lock.request(null))
        lock.observeKeyguard(showing = false, dismissed = true)
        assertTrue(lock.locked)
    }

    @Test fun aLatePromptCannotDisableOrUnlockAfterAnotherLockCycle() {
        val changes = mutableListOf<Boolean>()
        val lock = AppLockSession(true) { changes.add(it) }
        lock.authenticated(lock.request(null))
        val disable = lock.request(false)
        lock.observeKeyguard(showing = true)
        lock.authenticated(disable)
        assertTrue(lock.enabled && lock.locked)
        val unlock = lock.request(null)
        lock.observeKeyguard(showing = true)
        lock.authenticated(unlock)
        assertTrue(lock.locked)
        assertEquals(emptyList<Boolean>(), changes)
    }
}
