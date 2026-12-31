package com.museai.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.9.8: renderer-death recovery must terminate, never loop. */
class Warkop198Test {

    @Test fun firstDeathRecreatesImmediately() {
        val decision = RendererRecoveryPolicy.onRendererGone(0)
        assertEquals(
            RendererRecoveryPolicy.Decision.RECREATE, decision.decision
        )
        assertEquals(1, decision.attempt)
        assertEquals(0L, decision.delayMs)
    }

    @Test fun repeatedDeathsBackOffThenGiveUp() {
        val second = RendererRecoveryPolicy.onRendererGone(1)
        assertEquals(2, second.attempt)
        assertEquals(3_000L, second.delayMs)
        val third = RendererRecoveryPolicy.onRendererGone(2)
        assertEquals(3, third.attempt)
        assertEquals(8_000L, third.delayMs)
        // Budget exhausted: no fourth automatic recreation, ever.
        val fourth = RendererRecoveryPolicy.onRendererGone(3)
        assertEquals(
            RendererRecoveryPolicy.Decision.GIVE_UP, fourth.decision
        )
        assertEquals(
            RendererRecoveryPolicy.Decision.GIVE_UP,
            RendererRecoveryPolicy.onRendererGone(10).decision
        )
    }

    @Test fun loadTimeoutCountsAsFailedAttempt() {
        assertEquals(
            RendererRecoveryPolicy.Decision.RECREATE,
            RendererRecoveryPolicy.onLoadTimeout(1).decision
        )
        assertEquals(
            RendererRecoveryPolicy.Decision.GIVE_UP,
            RendererRecoveryPolicy.onLoadTimeout(
                RendererRecoveryPolicy.MAX_AUTO_ATTEMPTS
            ).decision
        )
        assertTrue(RendererRecoveryPolicy.LOAD_TIMEOUT_MS in 10_000L..60_000L)
    }

    @Test fun staleGenerationMustNotAct() {
        assertTrue(RendererRecoveryPolicy.isCurrentGeneration(7L, 7L))
        assertFalse(RendererRecoveryPolicy.isCurrentGeneration(6L, 7L))
        assertFalse(RendererRecoveryPolicy.isCurrentGeneration(8L, 7L))
    }

    @Test fun statusTextIsHumanAndFailedIsDetectable() {
        val recovering = RendererRecoveryPolicy.recoveringText(2)
        assertTrue(recovering.contains("percobaan 2 dari 3"))
        assertFalse(recovering.contains("renderer mati"))
        val failed = RendererRecoveryPolicy.failedText()
        assertTrue(RendererRecoveryPolicy.isFailedText(failed))
        assertFalse(RendererRecoveryPolicy.isFailedText(recovering))
        assertTrue(failed.contains("Muat ulang manual"))
        assertTrue(failed.contains("kembali ke Akun"))
    }
}

class WakeQueue198Test {

    @Test fun atMostThreeActiveRestQueueInOrder() {
        val members = setOf("a", "b", "c", "d", "e")
        val plan = WakeQueuePolicy.plan(
            runningAccountIds = listOf("a", "b"),
            queuedAccountIds = listOf("c", "d", "e"),
            activeGroupMemberIds = members
        )
        assertEquals(listOf("a", "b", "c"), plan.activeAccountIds)
        assertEquals(listOf("d", "e"), plan.waiting.map { it.accountId })
        assertEquals(listOf(1, 2), plan.waiting.map { it.position })
    }

    @Test fun slotPassesToNextWhenOneFinishes() {
        val members = setOf("a", "b", "c", "d")
        val full = WakeQueuePolicy.plan(
            listOf("a", "b", "c"), listOf("d"), members
        )
        assertEquals(1, full.waiting.size)
        // a finished/handoff: d is admitted automatically.
        val next = WakeQueuePolicy.plan(
            listOf("b", "c"), listOf("d"), members
        )
        assertEquals(listOf("b", "c", "d"), next.activeAccountIds)
        assertTrue(next.waiting.isEmpty())
    }

    @Test fun outsideGroupNeverQueuedAndDuplicatesCollapse() {
        val plan = WakeQueuePolicy.plan(
            runningAccountIds = listOf("a", "a"),
            queuedAccountIds = listOf("a", "x", "b", "b", "c", "d"),
            activeGroupMemberIds = setOf("a", "b", "c", "d")
        )
        assertEquals(listOf("a", "b", "c"), plan.activeAccountIds)
        assertEquals(listOf("d"), plan.waiting.map { it.accountId })
    }

    @Test fun summaryShowsActiveAndNextInLine() {
        val text = WakeQueuePolicy.summaryText(
            listOf("Muse 1", "Muse 2", "Muse 3"),
            listOf("Muse 4", "Muse 5")
        )
        assertTrue(text.contains("Sedang beraksi: Muse 1"))
        assertTrue(text.contains("Siap antre: Muse 2, Muse 3"))
        assertTrue(text.contains("1. Muse 4"))
        assertTrue(text.contains("2. Muse 5"))
        assertEquals("", WakeQueuePolicy.summaryText(emptyList(), emptyList()))
    }
}


class SerialAction198Test {
    @Test fun heavyActionsAreSerialized() {
        assertEquals(3, WakeQueuePolicy.MAX_ACTIVE)
        assertEquals(1, WakeQueuePolicy.MAX_PARALLEL_ACTION)
    }
}

class Saran199Test {
    @Test fun ecoModeOnLowBatteryOrRam() {
        assertTrue(EcoModePolicy.evaluate(15, false, false, 3).active)
        assertEquals(2, EcoModePolicy.evaluate(15, false, false, 3).maxWarmWebViews)
        assertEquals(1, EcoModePolicy.evaluate(90, true, false, 3).maxWarmWebViews)
        assertFalse(EcoModePolicy.evaluate(90, false, false, 3).active)
    }
    @Test fun queuePriorityBlockerOwnerDeadlineFifo() {
        val sorted = QueuePriorityPolicy.sort(listOf(
            QueuePriorityPolicy.Item("fifo", sequence = 1),
            QueuePriorityPolicy.Item("deadline", dueAtEpochMs = 100, sequence = 2),
            QueuePriorityPolicy.Item("owner", isStageOwner = true, sequence = 3),
            QueuePriorityPolicy.Item("blocker", isBlocker = true, sequence = 4)
        ))
        assertEquals(
            listOf("blocker", "owner", "deadline", "fifo"),
            sorted.map { it.accountId }
        )
    }
    @Test fun healthAndWeeklyGuard() {
        assertEquals(
            WebViewHealthPolicy.Health.RENDERER_DEAD,
            WebViewHealthPolicy.evaluate(true, false, true, false, 100).first
        )
        assertEquals(100, WebViewHealthPolicy.score(WebViewHealthPolicy.Health.READY))
        assertEquals(WeeklyGuardPolicy.Guard.NO_HEAVY, WeeklyGuardPolicy.evaluate(5))
        assertEquals(WeeklyGuardPolicy.Guard.WARN, WeeklyGuardPolicy.evaluate(15))
        assertEquals(WeeklyGuardPolicy.Guard.OK, WeeklyGuardPolicy.evaluate(null))
    }
}

class HandoffParser199Test {
    private val members = listOf(
        BoardAutoFill.MemberRef("muse_d282fa474e2b", "Muse 1", "muse-1"),
        BoardAutoFill.MemberRef("a2", "Muse 2", "muse-2"),
        BoardAutoFill.MemberRef("a3", "Muse 3", "muse-3")
    )
    @Test fun multiRecipientHandlesResolve() {
        val targets = BoardAutoFill.resolveHandoffTargets(
            "@muse-1 @muse-3", members
        )
        assertEquals(listOf("Muse 1", "Muse 3"), targets.map { it.label })
    }
    @Test fun handleVariationsAndProductionContext() {
        assertEquals(
            listOf("Muse 1"),
            BoardAutoFill.resolveHandoffTargets("@muse1", members)
                .map { it.label }
        )
        assertEquals(
            listOf("Muse 1"),
            BoardAutoFill.resolveHandoffTargets("Muse 1", members)
                .map { it.label }
        )
        assertEquals(
            listOf("Muse 1"),
            BoardAutoFill.resolveHandoffTargets(
                "@muse-1 produksi", members
            ).map { it.label }
        )
    }
    @Test fun structuredMultiHandoffDoesNotQueueConfirmation() {
        val state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            BoardAutoFill.IngestInput(
                groupId = "g1", messageKey = "k1",
                senderAccountId = "a2", senderLabel = "Muse 2",
                text = "UPDATE PAPAN: tugas=Video; status=review; " +
                    "handoff=@muse-1 @muse-3",
                members = members
            )
        )
        assertTrue(
            state.pendingConfirmations.none {
                it.reason.contains("tidak dikenal")
            }
        )
    }
}
