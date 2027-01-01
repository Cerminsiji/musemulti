package com.museai.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeRecoveryTest {

    @Test fun strictSleepOutsideGroup() {
        val group = setOf("a1", "a2")
        // Outside group: must sleep, never wakes in background — even with
        // a stale lease/dispatch entry.
        assertTrue(
            WakePolicy.mustSleep(
                "a3", group, leaseAccountIds = setOf("a3"),
                dispatchAccountIds = setOf("a3")
            )
        )
        assertFalse(WakePolicy.mayWakeInBackground("a3", group))
        assertTrue(WakePolicy.mayWakeInBackground("a1", group))
        // Manually opened foreground account is the owner's explicit action.
        assertFalse(
            WakePolicy.mustSleep(
                "a3", group, emptySet(), foregroundAccountId = "a3"
            )
        )
        // Group member with lease/dispatch/call never sleeps mid-task.
        assertFalse(
            WakePolicy.mustSleep("a1", group, leaseAccountIds = setOf("a1"))
        )
        assertFalse(
            WakePolicy.mustSleep(
                "a1", group, emptySet(), dispatchAccountIds = setOf("a1")
            )
        )
        // Idle group member may sleep after the idle delay.
        assertTrue(
            WakePolicy.mustSleep(
                "a2", group, emptySet(), idleDelayPassed = true
            )
        )
        assertFalse(
            WakePolicy.mustSleep(
                "a2", group, emptySet(), idleDelayPassed = false
            )
        )
    }

    @Test fun groupSwitchSleepsOldWakesNew() {
        val plan = WakePolicy.groupSwitchPlan(
            previousMemberIds = setOf("a1", "a2"),
            newMemberIds = setOf("a2", "a3"),
            warmAccountIds = setOf("a1", "a2", "a9"),
            foregroundAccountId = null
        )
        assertEquals(listOf("a1", "a9"), plan.sleepAccountIds)
        assertEquals(listOf("a3"), plan.wakeAccountIds)
        // Foreground manual account is left alone on switch.
        val withForeground = WakePolicy.groupSwitchPlan(
            previousMemberIds = setOf("a1"),
            newMemberIds = setOf("a2"),
            warmAccountIds = setOf("a1", "a2"),
            foregroundAccountId = "a1"
        )
        assertTrue(withForeground.sleepAccountIds.isEmpty())
    }

    @Test fun evictionNeverLeaseOrForeground() {
        val candidates = listOf(
            WakePolicy.EvictionCandidate(
                "lease", hasLease = true, isGroupMember = true, isPaused = true
            ),
            WakePolicy.EvictionCandidate(
                "fg", isForeground = true, isPaused = true
            ),
            WakePolicy.EvictionCandidate(
                "outside", isGroupMember = false, isPaused = true
            ),
            WakePolicy.EvictionCandidate(
                "idle-group", isGroupMember = true, isPaused = true
            ),
            WakePolicy.EvictionCandidate(
                "pinned", isPinned = true, isGroupMember = true
            )
        )
        assertEquals("outside", WakePolicy.evictionVictim(candidates))
        assertEquals(
            "idle-group",
            WakePolicy.evictionVictim(
                candidates.filter { it.accountId != "outside" }
            )
        )
        // Only protected accounts warm: no victim, cap overflows instead.
        assertNull(
            WakePolicy.evictionVictim(
                candidates.filter {
                    it.accountId == "lease" || it.accountId == "fg"
                }
            )
        )
    }

    @Test fun wakeLeaseExpiryAndLabels() {
        val now = 1_000_000L
        assertTrue(
            WakePolicy.leaseActive(
                WakePolicy.leaseExpiresAt(
                    taskActive = true, handoffAtEpochMs = 0L, now = now
                ),
                now
            )
        )
        val grace = WakePolicy.leaseExpiresAt(
            taskActive = false, handoffAtEpochMs = now, now = now
        )
        assertEquals(now + WakePolicy.HANDOFF_GRACE_MS, grace)
        assertFalse(WakePolicy.leaseActive(grace, grace + 1))
        assertTrue(
            WakePolicy.wakeLabel(
                "a3", setOf("a1"), emptySet(), isWarm = false
            ).contains("Tidur wajib")
        )
        assertTrue(
            WakePolicy.wakeLabel(
                "a1", setOf("a1"), setOf("a1"), isWarm = true
            ).contains("Aktif mengerjakan tugas grup")
        )
        assertTrue(
            WakePolicy.wakeLabel(
                "a1", setOf("a1"), emptySet(), isWarm = true,
                isRecovering = true
            ).contains("Memulihkan")
        )
    }

    @Test fun blankDetection() {
        assertTrue(
            WebViewRecoveryPolicy.isBlank(
                WebViewRecoveryPolicy.DomHeartbeat(url = "about:blank")
            )
        )
        assertTrue(
            WebViewRecoveryPolicy.isBlank(
                WebViewRecoveryPolicy.DomHeartbeat(
                    url = "https://muse.ai", bodyTextLength = 0,
                    hasComposer = false, readyState = "complete",
                    idleMs = 300_000L
                )
            )
        )
        assertTrue(
            WebViewRecoveryPolicy.isBlank(
                WebViewRecoveryPolicy.DomHeartbeat(
                    url = "https://muse.ai", rendererGone = true
                )
            )
        )
        // Healthy page and still-loading page are not blank.
        assertFalse(
            WebViewRecoveryPolicy.isBlank(
                WebViewRecoveryPolicy.DomHeartbeat(
                    url = "https://muse.ai", bodyTextLength = 500,
                    hasComposer = true, readyState = "complete"
                )
            )
        )
        assertFalse(
            WebViewRecoveryPolicy.isBlank(
                WebViewRecoveryPolicy.DomHeartbeat(
                    url = "https://muse.ai", bodyTextLength = 0,
                    isLoading = true
                )
            )
        )
    }

    @Test fun recoveryBackoffAndLimits() {
        val blank = WebViewRecoveryPolicy.DomHeartbeat(url = "about:blank")
        val now = 1_000_000L
        assertEquals(
            WebViewRecoveryPolicy.Decision.RELOAD,
            WebViewRecoveryPolicy.decide(blank, 0, 0L, now).decision
        )
        // Too soon after last reload: wait, no reload storm.
        val wait = WebViewRecoveryPolicy.decide(blank, 1, now - 1_000L, now)
        assertEquals(WebViewRecoveryPolicy.Decision.WAIT, wait.decision)
        assertTrue(wait.waitMs > 0L)
        // Attempts exhausted: give up, manual reload still allowed.
        assertEquals(
            WebViewRecoveryPolicy.Decision.GIVE_UP,
            WebViewRecoveryPolicy.decide(
                blank, WebViewRecoveryPolicy.MAX_AUTO_RELOADS, 0L, now
            ).decision
        )
        assertEquals(
            WebViewRecoveryPolicy.Decision.RELOAD,
            WebViewRecoveryPolicy.decide(
                blank, 99, now, now, manual = true
            ).decision
        )
        assertTrue(
            WebViewRecoveryPolicy.backoffMs(0) <
                WebViewRecoveryPolicy.backoffMs(1)
        )
        assertTrue(WebViewRecoveryPolicy.backoffMs(10) <= 60_000L)
    }

    @Test fun heartbeatOnlyForegroundAndLeaseGroupMembers() {
        val group = setOf("a1", "a2")
        val lease = setOf("a1")
        assertTrue(
            WebViewRecoveryPolicy.shouldHeartbeat(
                "fg", true, "fg", group, lease
            )
        )
        assertTrue(
            WebViewRecoveryPolicy.shouldHeartbeat(
                "a1", true, "fg", group, lease
            )
        )
        // Idle group member, outside-group, and background app: no heartbeat.
        assertFalse(
            WebViewRecoveryPolicy.shouldHeartbeat(
                "a2", true, "fg", group, lease
            )
        )
        assertFalse(
            WebViewRecoveryPolicy.shouldHeartbeat(
                "a3", true, "fg", group, setOf("a3")
            )
        )
        assertFalse(
            WebViewRecoveryPolicy.shouldHeartbeat(
                "a1", false, "fg", group, lease
            )
        )
    }

    @Test fun draftPreservationSanitizes() {
        val draft = WebViewRecoveryPolicy.sanitizeDraft(
            "Halo Muse\u0000, tolong lanjutkan\nbaris kedua"
        )
        assertEquals("Halo Muse, tolong lanjutkan\nbaris kedua", draft)
        assertTrue(
            WebViewRecoveryPolicy.sanitizeDraft("x".repeat(20_000)).length <= 8000
        )
        assertEquals("", WebViewRecoveryPolicy.sanitizeDraft(null))
    }
}
