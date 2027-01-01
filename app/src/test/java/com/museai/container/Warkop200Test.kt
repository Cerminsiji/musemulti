package com.museai.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Warkop200Test {

    private val members = listOf(
        BoardAutoFill.MemberRef("a1", "Muse 1", "muse1"),
        BoardAutoFill.MemberRef("a2", "Muse 2", "muse2"),
        BoardAutoFill.MemberRef("a3", "Muse 3", "muse3")
    )

    private fun agentMsg(
        key: String,
        accountId: String,
        label: String,
        text: String,
        at: Long = 3_000_000L
    ) = BoardAutoFill.IngestInput(
        groupId = "g1", messageKey = key,
        senderAccountId = accountId, senderLabel = label,
        isOwner = false, text = text, atEpochMs = at,
        members = members
    )

    @Test
    fun startupPopupAcknowledgementSurvivesTabSwitchAndReopen() {
        val issue = StartupIssue(
            "telemetri", "IllegalStateException: profile store rusak",
            atEpochMs = 1_000L
        )
        assertTrue(
            StartupRecoveryAckPolicy.shouldShow(
                listOf(issue), "2.0.0", emptySet()
            )
        )
        val acked = StartupRecoveryAckPolicy.acknowledge(
            listOf(issue), "2.0.0", emptySet()
        )
        // Same issue republished after Tutup, tab switch, resume,
        // deferred startup, or reopening the app: stays closed.
        val republished = issue.copy(atEpochMs = 9_999L)
        assertFalse(
            StartupRecoveryAckPolicy.shouldShow(
                listOf(republished), "2.0.0", acked
            )
        )
        assertTrue(
            StartupRecoveryAckPolicy.unacknowledged(
                listOf(republished), "2.0.0", acked
            ).isEmpty()
        )
        // A new/changed issue shows again; so does the same issue
        // first seen on a new app version.
        val newIssue = StartupIssue(
            "grup", "IllegalStateException: ruang ngopi rusak"
        )
        assertEquals(
            listOf(newIssue),
            StartupRecoveryAckPolicy.unacknowledged(
                listOf(republished, newIssue), "2.0.0", acked
            )
        )
        assertTrue(
            StartupRecoveryAckPolicy.shouldShow(
                listOf(issue), "2.0.1", acked
            )
        )
    }

    @Test
    fun autoUpdateAccepts200From1914() {
        assertTrue(GitHubUpdateManager.isNewerVersion("2.0.0", "1.9.14"))
        assertFalse(GitHubUpdateManager.isNewerVersion("2.0.0", "2.0.0"))
        assertEquals(
            listOf(
                "Warkop Muse 2.0.0 signed.APK",
                "Warkop.Muse.2.0.0.signed.APK"
            ),
            GitHubUpdateManager.acceptedAssetNames("2.0.0")
        )
    }

    @Test
    fun screenshotCrossOwnerBlockerReportAppliesAutomatically() {
        val state = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t-final", groupId = "g1",
                    title = "Final Drive", ownerAccountId = "a1",
                    status = TeamTaskStatus.BLOCKER,
                    blockerReason = "final Drive"
                )
            )
        )
        val next = BoardAutoFill.ingest(
            state,
            agentMsg(
                "g1:agent:2001", "a2", "Muse 2",
                "Sama, statusnya sudah satu versi: Minggu lengkap " +
                    "10 Shorts + long-form, Senin 10 final masuk " +
                    "Drive, blocker final Drive tidak ada"
            )
        )
        assertTrue(next.pendingConfirmations.isEmpty())
        val task = next.tasks.single { it.id == "t-final" }
        assertEquals("a1", task.ownerAccountId)
        assertEquals(TeamTaskStatus.RUNNING, task.status)
        assertEquals("", task.blockerReason)
        assertTrue(
            next.boardUpdates.any {
                it.applied && it.summary.startsWith(
                    "Laporan Muse 2 tentang tugas Muse 1"
                )
            }
        )
    }

    @Test
    fun screenshotUnclearTakeoverStillNeedsOwnerConfirmation() {
        val state = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t-selasa", groupId = "g1",
                    title = "Paket Selasa", ownerAccountId = "a2",
                    status = TeamTaskStatus.RUNNING,
                    updatedAtEpochMs = 2_900_000L
                )
            )
        )
        val next = BoardAutoFill.ingest(
            state,
            agentMsg(
                "g1:agent:2002", "a1", "Muse 1",
                "Paket Selasa tetap satu pemilik Muse 2, saya " +
                    "tidak riset dobel dan siap takeover produksi " +
                    "begitu paket masuk Drive"
            )
        )
        assertEquals(1, next.pendingConfirmations.size)
        assertEquals(
            "Ambil alih: Paket Selasa",
            next.pendingConfirmations.single().title
        )
        assertEquals(
            "a2",
            next.tasks.single { it.id == "t-selasa" }.ownerAccountId
        )
    }

    @Test
    fun ordinaryOwnRoleBroadcastAndReceiptApplyAutomatically() {
        var state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            agentMsg(
                "g1:agent:2003", "a2", "Muse 2",
                "Peran Muse 2: Riset, paket, SeleVerse maksimal " +
                    "50 posting/hari"
            )
        )
        assertTrue(state.pendingConfirmations.isEmpty())
        assertTrue(
            TeamLogic.boardRoleCards(state, "g1")
                .first { it.accountId == "a2" }.role
                .contains("Riset")
        )

        state = BoardAutoFill.ingest(
            state,
            agentMsg(
                "g1:agent:2004", "a2", "Muse 2",
                "Handoff ke semua jalur"
            )
        )
        assertTrue(state.pendingConfirmations.isEmpty())

        val pendingHandoff = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t-handoff", groupId = "g1",
                    title = "Review narasi", ownerAccountId = "a1",
                    handoffToAccountId = "a2",
                    status = TeamTaskStatus.REVIEW
                )
            )
        )
        val accepted = BoardAutoFill.ingest(
            pendingHandoff,
            agentMsg(
                "g1:agent:2005", "a2", "Muse 2",
                "Mungkin handoff diterima, siap lanjutkan review"
            )
        )
        assertTrue(accepted.pendingConfirmations.isEmpty())
        assertEquals(
            "a2",
            accepted.tasks.single { it.id == "t-handoff" }
                .ownerAccountId
        )
    }

    @Test
    fun importantDecisionFileAndStatusConflictQueue() {
        var state = TeamLogic.addDecision(
            TeamWorkspaceState(),
            TeamDecision(
                id = "d-a", groupId = "g1",
                title = "Pakai judul A", body = "lama"
            )
        )
        state = BoardAutoFill.ingest(
            state,
            agentMsg(
                "g1:agent:2006", "a1", "Muse 1",
                "Keputusan terbaru pakai judul B, judul A batal"
            )
        )
        assertEquals(1, state.pendingConfirmations.size)
        assertEquals(
            TeamDecisionStatus.ACTIVE,
            state.decisions.first { it.id == "d-a" }.status
        )

        val fileState = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t-file", groupId = "g1",
                    title = "Narasi", ownerAccountId = "a1",
                    status = TeamTaskStatus.REVIEW,
                    evidenceFileId = "file-lama"
                )
            ),
            files = listOf(
                TeamFile(
                    id = "file-baru", groupId = "g1",
                    name = "narasi-baru.txt"
                )
            )
        )
        val fileNext = BoardAutoFill.ingest(
            fileState,
            agentMsg(
                "g1:agent:2007", "a1", "Muse 1",
                "Bukti file narasi-baru.txt untuk Narasi"
            )
        )
        assertEquals(1, fileNext.pendingConfirmations.size)
        assertEquals(
            "file-lama",
            fileNext.tasks.single { it.id == "t-file" }
                .evidenceFileId
        )

        val doneState = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t-done", groupId = "g1",
                    title = "Thumbnail", ownerAccountId = "a1",
                    status = TeamTaskStatus.DONE
                )
            )
        )
        val regressed = BoardAutoFill.ingest(
            doneState,
            agentMsg(
                "g1:agent:2008", "a2", "Muse 2",
                "Thumbnail sedang dikerjakan"
            )
        )
        assertEquals(1, regressed.pendingConfirmations.size)
        assertEquals(
            TeamTaskStatus.DONE,
            regressed.tasks.single { it.id == "t-done" }.status
        )
    }

    @Test
    fun oldOrdinaryQueueAutoResolvesImportantStays() {
        val state = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t-final", groupId = "g1",
                    title = "Tidak ada", ownerAccountId = "a1",
                    status = TeamTaskStatus.BLOCKER,
                    blockerReason = "final Drive"
                ),
                TeamTask(
                    id = "t-selasa", groupId = "g1",
                    title = "Paket Selasa", ownerAccountId = "a2",
                    status = TeamTaskStatus.RUNNING
                )
            ),
            pendingConfirmations = listOf(
                PendingBoardConfirmation(
                    id = "c-ordinary", groupId = "g1",
                    kind = "UNBLOCKED",
                    title = "Laporan Muse 2 tentang tugas " +
                        "Muse 1: Tidak ada",
                    detail = "blocker final Drive tidak ada",
                    reason = "Laporan dari Muse 2 tentang tugas " +
                        "Muse 1 (bukan take over). Terima untuk " +
                        "mengubah status, atau tolak bila Muse 1 " +
                        "belum setuju.",
                    confidence = 88,
                    sourceMessageKey = "g1:agent:old1",
                    senderLabel = "Muse 2",
                    taskId = "t-final", taskTitle = "Tidak ada",
                    ownerAccountId = "a1", statusName = "RUNNING",
                    evidenceText = "final Drive tidak ada"
                ),
                PendingBoardConfirmation(
                    id = "c-important", groupId = "g1",
                    kind = "TAKEOVER",
                    title = "Ambil alih: Paket Selasa",
                    detail = "siap takeover produksi",
                    reason = "Take over tidak jelas: wajib alasan " +
                        "dan pemilik diam lama. Menunggu keputusan " +
                        "Fatih.",
                    confidence = 50,
                    sourceMessageKey = "g1:agent:old2",
                    senderLabel = "Muse 1",
                    taskId = "t-selasa",
                    taskTitle = "Paket Selasa",
                    ownerAccountId = "a1"
                )
            ),
            notifications = listOf(
                TeamNotification(
                    kind = TeamNotifKind.CONFIRMATION,
                    title = "Perlu konfirmasi papan: Laporan Muse 2",
                    dedupeKey = "confirm:g1:agent:old1:laporan",
                    groupId = "g1", taskId = "t-final"
                )
            )
        )
        val next = BoardAutoFill.autoResolveOrdinaryConfirmations(
            state, now = 3_100_000L
        )
        assertEquals(
            listOf("c-important"),
            next.pendingConfirmations.map { it.id }
        )
        assertEquals(
            TeamTaskStatus.RUNNING,
            next.tasks.single { it.id == "t-final" }.status
        )
        assertTrue(next.notifications.all { it.read })
    }

    @Test
    fun attentionCountsAreOneProblemOneCard() {
        val state = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t-block", groupId = "g1",
                    title = "Keputusan enam final",
                    ownerAccountId = "a1",
                    status = TeamTaskStatus.BLOCKER,
                    blockerReason = "keputusan owner"
                )
            ),
            pendingConfirmations = listOf(
                PendingBoardConfirmation(
                    id = "c1", groupId = "g1", kind = "TAKEOVER",
                    title = "Ambil alih: Paket Selasa",
                    sourceMessageKey = "m1"
                ),
                PendingBoardConfirmation(
                    id = "c2", groupId = "g1", kind = "TAKEOVER",
                    title = "Ambil alih: Paket Selasa",
                    sourceMessageKey = "m1"
                )
            ),
            notifications = listOf(
                TeamNotification(
                    kind = TeamNotifKind.BLOCKER,
                    title = "Blocker Muse 3",
                    body = "keputusan owner",
                    dedupeKey = "blocker:g1:t-block",
                    groupId = "g1", taskId = "t-block"
                ),
                TeamNotification(
                    kind = TeamNotifKind.CONFIRMATION,
                    title = "Perlu konfirmasi papan: Ambil alih",
                    dedupeKey = "confirm:m1:ambil-alih",
                    groupId = "g1"
                ),
                TeamNotification(
                    kind = TeamNotifKind.TASK_CHANGED,
                    title = "Tugas berubah: Narasi",
                    body = "Status Review",
                    dedupeKey = "task:t-narasi:REVIEW",
                    groupId = "g1"
                ),
                TeamNotification(
                    kind = TeamNotifKind.TASK_CHANGED,
                    title = "Tugas berubah: Narasi",
                    body = "Status Review",
                    dedupeKey = "task:t-narasi:REVIEW",
                    groupId = "g1"
                )
            )
        )
        val attention = BoardAutoFill.boardAttention(state, "g1")
        assertEquals(1, attention.blockerCount)
        assertEquals(1, attention.confirmationCount)
        assertEquals(1, attention.notificationCount)
    }
}
