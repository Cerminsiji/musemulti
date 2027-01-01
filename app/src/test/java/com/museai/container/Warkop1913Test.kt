package com.museai.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Warkop1913Test {

    private val now = 1_800_000_000_000L

    @Test
    fun screenshotTruthFailedNeverActingAndCountIsActingOnly() {
        // Screenshot: Muse 2 failed, Muse 1 + Muse 3 ready, eco
        // warm cap 2. Old UI claimed acting Muse 2 and "3 jalan".
        val truth = QueueTruthPolicy.derive(
            turns = listOf(
                QueueTruthPolicy.Turn(
                    "a2", "Muse 2", QueueTruthPolicy.TurnState.FAILED,
                    startedAtEpochMs = now - 240_000L
                ),
                QueueTruthPolicy.Turn(
                    "a1", "Muse 1", QueueTruthPolicy.TurnState.WAITING,
                    startedAtEpochMs = now - 240_000L
                ),
                QueueTruthPolicy.Turn(
                    "a3", "Muse 3", QueueTruthPolicy.TurnState.WAITING,
                    startedAtEpochMs = now - 60_000L
                )
            ),
            capacity = 2
        )
        assertNull(truth.acting)
        assertEquals(listOf("a1", "a3"), truth.ready.map { it.accountId })
        assertEquals(listOf("a2"), truth.failed.map { it.accountId })
        assertEquals("Status • 2 antre • 1 gagal", truth.statusButtonText())
        val banner = QueueTruthPolicy.bannerText(
            truth, now, ecoLabel = "mode hemat maks 2 siap"
        )
        assertFalse(banner.contains("Beraksi: Muse 2"))
        assertTrue(banner.contains("Gagal: Muse 2"))
        assertTrue(banner.contains("mode hemat maks 2 siap"))
        assertEquals(
            "Gagal • ketuk untuk pulihkan",
            QueueTruthPolicy.chipStatus("a2", truth, now, "Siap")
        )
    }

    @Test
    fun actingElapsedAndQueueOrderInBanner() {
        val truth = QueueTruthPolicy.derive(
            turns = listOf(
                QueueTruthPolicy.Turn(
                    "a2", "Muse 2", QueueTruthPolicy.TurnState.ACTING,
                    startedAtEpochMs = now - 84_000L
                ),
                QueueTruthPolicy.Turn(
                    "a1", "Muse 1", QueueTruthPolicy.TurnState.WAITING
                ),
                QueueTruthPolicy.Turn(
                    "a3", "Muse 3", QueueTruthPolicy.TurnState.WAITING
                )
            ),
            capacity = 3
        )
        assertEquals("Status • 1 jalan • 2 antre", truth.statusButtonText())
        val banner = QueueTruthPolicy.bannerText(truth, now)
        assertTrue(banner.contains("Beraksi: Muse 2 (1:24)"))
        assertTrue(banner.contains("Antre: 1. Muse 1, 2. Muse 3"))
        // Clock moved backwards never yields negative elapsed.
        assertEquals("0d", QueueTruthPolicy.elapsedText(now + 60_000L, now))
    }

    @Test
    fun watchdogRecoverOnceThenReleaseAndHardCap() {
        val start = now
        assertEquals(
            DispatchWatchdogPolicy.Decision.OK,
            DispatchWatchdogPolicy.decide(
                start, now + 10_000L, 0L, false, now + 20_000L
            ).decision
        )
        assertEquals(
            DispatchWatchdogPolicy.Decision.RECOVER_ONCE,
            DispatchWatchdogPolicy.decide(
                start, start, 0L, false,
                start + DispatchWatchdogPolicy.STALE_PROGRESS_MS
            ).decision
        )
        val recoveredAt =
            start + DispatchWatchdogPolicy.STALE_PROGRESS_MS
        assertEquals(
            DispatchWatchdogPolicy.Decision.WARN_LONG,
            DispatchWatchdogPolicy.decide(
                start, start, recoveredAt, false, recoveredAt + 5_000L
            ).decision
        )
        assertEquals(
            DispatchWatchdogPolicy.Decision.RELEASE_STUCK,
            DispatchWatchdogPolicy.decide(
                start, start, recoveredAt, false,
                recoveredAt + DispatchWatchdogPolicy.RECOVERY_GRACE_MS
            ).decision
        )
        // Progress forever still hits the hard cap; paused never does.
        assertEquals(
            DispatchWatchdogPolicy.Decision.RELEASE_STUCK,
            DispatchWatchdogPolicy.decide(
                start, start + DispatchWatchdogPolicy.HARD_CAP_MS,
                0L, false, start + DispatchWatchdogPolicy.HARD_CAP_MS
            ).decision
        )
        assertEquals(
            DispatchWatchdogPolicy.Decision.OK,
            DispatchWatchdogPolicy.decide(
                start, start, 0L, true,
                start + DispatchWatchdogPolicy.HARD_CAP_MS
            ).decision
        )
    }

    @Test
    fun ecoCapacityReachesQueue() {
        val eco = EcoModePolicy.evaluate(
            batteryPercent = 80,
            ramWarningCritical = false,
            ramWarning = true,
            requestedMaxWarm = 3
        )
        assertTrue(eco.active)
        assertEquals(2, eco.maxWarmWebViews)
        assertEquals(2, EcoModePolicy.readyCapacity(eco))
        assertEquals("mode hemat maks 2 siap", EcoModePolicy.shortLabel(eco))
        val critical = EcoModePolicy.evaluate(80, true, true, 3)
        assertEquals(1, EcoModePolicy.readyCapacity(critical))
    }

    @Test
    fun failureClassifierHumanAndPermanent() {
        val offline = FailureClassifier.classify(
            "Unable to resolve host, jaringan putus", "Muse 2"
        )
        assertEquals(FailureClassifier.Kind.OFFLINE, offline.kind)
        assertFalse(offline.permanent)
        val session = FailureClassifier.classify(
            "Muse 2 belum login di muse.ai", "Muse 2"
        )
        assertTrue(session.permanent)
        assertTrue(session.recoveryAction.contains("tab Akun"))
        val renderer = FailureClassifier.classify(
            "Renderer mati", "Muse 2"
        )
        assertEquals(FailureClassifier.Kind.RENDERER_DEAD, renderer.kind)
        assertTrue(
            FailureClassifier.appFailureText("backup", "disk penuh")
                .contains("Data lama tidak berubah")
        )
        assertTrue(
            FailureClassifier.appFailureText("update", null)
                .contains("tetap bisa dipakai")
        )
    }

    @Test
    fun boardCountsBlockerCurrentNotChangedToday() {
        val yesterday = now - 24 * 60 * 60 * 1000L
        val state = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t1", groupId = "g1", title = "Produksi begadang",
                    ownerAccountId = "a1",
                    status = TeamTaskStatus.BLOCKER,
                    blockerReason = "menunggu receipt",
                    createdAtEpochMs = yesterday,
                    updatedAtEpochMs = yesterday
                ),
                TeamTask(
                    id = "t2", groupId = "g1", title = "Antre upload",
                    status = TeamTaskStatus.QUEUE,
                    createdAtEpochMs = yesterday,
                    updatedAtEpochMs = yesterday
                )
            )
        )
        val counts = BoardCountsPolicy.counts(state, "g1", now)
        assertEquals(1, counts.activeBlockers)
        assertEquals(1, counts.queuedTasks)
        assertTrue(counts.summaryText().contains("1 blocker aktif"))
        // Daily summary reads the same source.
        assertEquals(
            1, Warkop196Logic.dailySummary(state, "g1", now).blockers
        )
    }

    @Test
    fun updatePapanDonePlusBlockerNextStageSeparate() {
        val members = listOf(
            BoardAutoFill.MemberRef("a1", "Muse 1", "muse-1"),
            BoardAutoFill.MemberRef("a2", "Muse 2", "muse-2"),
            BoardAutoFill.MemberRef("a3", "Muse 3", "muse-3")
        )
        // Exact screenshot line.
        var state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            BoardAutoFill.IngestInput(
                groupId = "g1", messageKey = "g1:agent:1",
                senderAccountId = "a1", senderLabel = "Muse 1",
                text = "Aktif sekarang hanya 7 final pelengkap Minggu " +
                    "dari paket Muse 2, receipt nama+byte menyusul " +
                    "ke Muse 3.\nUPDATE PAPAN: tugas=produksi " +
                    "begadang; status=selesai; hasil=final Drive " +
                    "terbit/terjadwal; blocker=7 final Minggu berjalan",
                atEpochMs = now, members = members
            )
        )
        var tasks = TeamLogic.boardTasks(state, "g1")
        val done = tasks.first { it.title.contains("produksi begadang") }
        assertEquals(TeamTaskStatus.DONE, done.status)
        assertEquals("", done.blockerReason)
        val next = tasks.first {
            it.title.contains("7 final Minggu berjalan")
        }
        assertEquals(TeamTaskStatus.RUNNING, next.status)

        // Genuine next-stage blocker stays its own BLOCKER task.
        state = BoardAutoFill.ingest(
            state,
            BoardAutoFill.IngestInput(
                groupId = "g1", messageKey = "g1:agent:2",
                senderAccountId = "a1", senderLabel = "Muse 1",
                text = "UPDATE PAPAN: tugas=upload pagi; " +
                    "status=selesai; hasil=terjadwal; " +
                    "blocker=menunggu thumbnail final",
                atEpochMs = now + 60_000L, members = members
            )
        )
        tasks = TeamLogic.boardTasks(state, "g1")
        assertEquals(
            TeamTaskStatus.DONE,
            tasks.first { it.title.contains("upload pagi") }.status
        )
        assertEquals(
            TeamTaskStatus.BLOCKER,
            tasks.first {
                it.title.contains("menunggu thumbnail final", true)
            }.status
        )
        assertEquals(
            1, BoardCountsPolicy.counts(state, "g1", now).activeBlockers
        )
    }

    @Test
    fun handoffPendingUntilAcceptedWithPacketAndChain() {
        val members = listOf(
            BoardAutoFill.MemberRef("a1", "Muse 1", "muse-1"),
            BoardAutoFill.MemberRef("a2", "Muse 2", "muse-2")
        )
        var state = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t1", groupId = "g1", title = "Produksi begadang",
                    ownerAccountId = "a1",
                    status = TeamTaskStatus.BLOCKER,
                    blockerReason = "menunggu receipt",
                    workaroundText = "pakai final cadangan",
                    createdAtEpochMs = now, updatedAtEpochMs = now
                )
            )
        )
        state = BoardAutoFill.ingest(
            state,
            BoardAutoFill.IngestInput(
                groupId = "g1", messageKey = "g1:agent:h1",
                senderAccountId = "a1", senderLabel = "Muse 1",
                text = "Blocker dibahas di Ruang Ngopi. " +
                    "UPDATE PAPAN: tugas=produksi begadang; " +
                    "status=blocker; blocker=menunggu receipt; " +
                    "workaround=pakai final cadangan; " +
                    "diteruskan=Muse 2; handoff=@muse-2; " +
                    "alasan=review final; syarat=receipt nama+byte",
                atEpochMs = now, members = members
            )
        )
        var task = TeamLogic.boardTasks(state, "g1")
            .first { it.id == "t1" }
        assertEquals("a1", task.ownerAccountId)
        assertEquals("a2", task.handoffToAccountId)
        assertTrue(HandoffPolicy.isPending(task))
        assertTrue(
            task.history.any {
                it.detail.contains("menunggu receipt penerimaan")
            }
        )
        assertTrue(
            HandoffPolicy.ownerChainText(
                task, mapOf("a1" to "Muse 1", "a2" to "Muse 2")
            ).contains("menunggu diterima Muse 2")
        )
        // Wrong account cannot accept.
        val wrong = TeamLogic.acceptHandoff(
            state, "t1", "a1", "Muse 1", now
        )
        assertEquals(
            "a1",
            TeamLogic.boardTasks(wrong, "g1").first().ownerAccountId
        )
        state = BoardAutoFill.ingest(
            state,
            BoardAutoFill.IngestInput(
                groupId = "g1", messageKey = "g1:agent:h2",
                senderAccountId = "a2", senderLabel = "Muse 2",
                text = "Handoff diterima, siap lanjutkan",
                atEpochMs = now + 60_000L, members = members
            )
        )
        task = TeamLogic.boardTasks(state, "g1").first { it.id == "t1" }
        assertEquals("a2", task.ownerAccountId)
        assertEquals("", task.handoffToAccountId)
        assertTrue(
            task.history.any { it.action == "Receipt handoff diterima" }
        )
    }

    @Test
    fun unclearTakeoverQueuesConfirmationClearTakeoverApplies() {
        val members = listOf(
            BoardAutoFill.MemberRef("a1", "Muse 1", "muse-1"),
            BoardAutoFill.MemberRef("a2", "Muse 2", "muse-2")
        )
        val silentSince = now - 3 * 60 * 60 * 1000L
        fun baseState() = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t1", groupId = "g1", title = "Narasi pagi",
                    ownerAccountId = "a1",
                    status = TeamTaskStatus.RUNNING,
                    createdAtEpochMs = silentSince,
                    updatedAtEpochMs = silentSince
                )
            )
        )
        // No reason: never silent takeover, queues for Fatih.
        var state = BoardAutoFill.ingest(
            baseState(),
            BoardAutoFill.IngestInput(
                groupId = "g1", messageKey = "g1:agent:t1",
                senderAccountId = "a2", senderLabel = "Muse 2",
                text = "Saya ambil alih tugas narasi pagi",
                atEpochMs = now, members = members
            )
        )
        assertEquals(
            "a1", TeamLogic.boardTasks(state, "g1").first().ownerAccountId
        )
        assertTrue(state.pendingConfirmations.isNotEmpty())
        // Reason + owner silent long enough: applies with receipt.
        state = BoardAutoFill.ingest(
            baseState(),
            BoardAutoFill.IngestInput(
                groupId = "g1", messageKey = "g1:agent:t2",
                senderAccountId = "a2", senderLabel = "Muse 2",
                text = "Saya ambil alih tugas narasi pagi karena " +
                    "Muse 1 diam sejak semalam dan tenggat dekat",
                atEpochMs = now, members = members
            )
        )
        val task = TeamLogic.boardTasks(state, "g1").first()
        assertEquals("a2", task.ownerAccountId)
        assertTrue(
            state.audit.any { it.action == "Receipt ambil alih tugas" }
        )
    }
}

class Warkop1913ScreenshotParserTest {
    private fun members() = listOf(
        BoardAutoFill.MemberRef("a1", "Muse 1", "muse-1"),
        BoardAutoFill.MemberRef("a2", "Muse 2", "muse-2"),
        BoardAutoFill.MemberRef("a3", "Muse 3", "muse-3")
    )
    private fun baseState() = TeamWorkspaceState(
        tasks = listOf(
            TeamTask(
                id = "t1", groupId = "g1", title = "Produksi video",
                ownerAccountId = "a1",
                status = TeamTaskStatus.BLOCKER,
                blockerReason = "paket Sabtu"
            ),
            TeamTask(
                id = "t3", groupId = "g1", title = "Upload PoY",
                ownerAccountId = "a3",
                status = TeamTaskStatus.BLOCKER,
                blockerReason = "login"
            )
        )
    )
    private fun ingest(
        state: TeamWorkspaceState, sender: String, label: String,
        text: String
    ) = BoardAutoFill.ingest(
        state,
        BoardAutoFill.IngestInput(
            groupId = "g1", messageKey = "g1:$sender:${text.hashCode()}",
            senderAccountId = sender,
            senderLabel = label, isOwner = false, text = text,
            members = members(), atEpochMs = 1_000_000L
        )
    )

    @Test fun handoffKeSemuaJalurIsBroadcastNotUnknownPerson() {
        val r = ingest(baseState(), "a2", "Muse 2",
            "Handoff ke semua jalur: info produksi diteruskan")
        assertTrue(r.pendingConfirmations.isEmpty())
        assertTrue(r.tasks.none {
            it.handoffToAccountId.isNotBlank()
        })
    }

    @Test fun structuredBroadcastHandoff() {
        val r = ingest(baseState(), "a1", "Muse 1",
            "UPDATE PAPAN: tugas=produksi video; status=dikerjakan; " +
                "handoff=semua jalur")
        assertTrue(r.pendingConfirmations.isEmpty())
    }

    @Test fun blockerTidakAdaKosongTidakBerlakuAreResolution() {
        listOf(
            "Blocker Muse 3: tidak ada",
            "Blocker Muse 2: kosong",
            "Blocker lama Muse 1 sudah tidak berlaku"
        ).forEach { text ->
            val r = ingest(baseState(), "a2", "Muse 2", text)
            assertTrue(
                text,
                r.tasks.none {
                    it.title.contains("Kosong", true) ||
                        it.title.contains("tidak ada", true)
                }
            )
            assertTrue(
                text,
                r.notifications.none {
                    it.kind == TeamNotifKind.BLOCKER &&
                        it.title.contains("kosong", true)
                }
            )
        }
    }

    @Test fun selesaiTermasukBlockerSudahMasukDrive() {
        val r = ingest(baseState(), "a1", "Muse 1",
            "Selesai, termasuk blocker upload sudah masuk Drive")
        assertTrue(r.tasks.none {
            it.status == TeamTaskStatus.BLOCKER &&
                it.title.contains("Drive")
        })
    }

    @Test fun selfRoleUpdateAppliesWithoutConfirmation() {
        val r = ingest(baseState(), "a2", "Muse 2",
            "Peran Muse 2: Riset, paket, SeleVerse maksimal " +
                "50 posting/hari")
        assertTrue(r.pendingConfirmations.isEmpty())
        assertTrue(
            r.roleCards.any {
                it.accountId == "a2" &&
                    it.role.contains("Riset")
            }
        )
    }

    @Test fun crossOwnerReportIsInfoNotTakeover() {
        val r = ingest(baseState(), "a2", "Muse 2",
            "Blocker lama tugas Muse 1 sudah tidak berlaku")
        val pending = r.pendingConfirmations
        if (pending.isNotEmpty()) {
            assertTrue(
                pending.first().reason.contains("bukan take over")
            )
            assertTrue(pending.first().title.contains("Laporan"))
        }
        assertEquals(
            "a1",
            r.tasks.first { it.id == "t1" }.ownerAccountId
        )
    }

    @Test fun humanTitleNeverKosongOrDateFragment() {
        assertEquals(
            "Tugas grup", BoardAutoFill.humanTaskTitle("Kosong")
        )
        assertFalse(
            BoardAutoFill.humanTaskTitle(
                "Produksi 2027-01-03 da"
            ).contains("2027")
        )
    }
}
