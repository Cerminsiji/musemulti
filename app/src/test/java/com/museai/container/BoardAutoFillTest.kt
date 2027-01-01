package com.museai.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardAutoFillTest {

    private val members = listOf(
        BoardAutoFill.MemberRef("a1", "Muse 1", "muse1"),
        BoardAutoFill.MemberRef("a2", "Muse 2", "muse2")
    )

    private fun ownerMsg(
        key: String,
        text: String,
        groupId: String = "g1",
        at: Long = 1_000_000L
    ) = BoardAutoFill.IngestInput(
        groupId = groupId, messageKey = key,
        senderAccountId = TEAM_OWNER_ID, senderLabel = "Fatih",
        isOwner = true, text = text, atEpochMs = at, members = members
    )

    private fun agentMsg(
        key: String,
        accountId: String,
        label: String,
        text: String,
        groupId: String = "g1",
        at: Long = 2_000_000L,
        attachmentFileIds: List<String> = emptyList(),
        attachmentNames: List<String> = emptyList()
    ) = BoardAutoFill.IngestInput(
        groupId = groupId, messageKey = key,
        senderAccountId = accountId, senderLabel = label,
        isOwner = false, text = text, atEpochMs = at, members = members,
        attachmentFileIds = attachmentFileIds,
        attachmentNames = attachmentNames
    )

    @Test fun roleFromNaturalIndonesian() {
        val state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            ownerMsg("g1:user:1", "Muse 1 editor dan pembuat narasi")
        )
        val card = TeamLogic.boardRoleCards(state, "g1")
            .first { it.accountId == "a1" }
        assertEquals("Editor dan pembuat narasi", card.role)
        assertTrue(state.boardUpdates.any { it.kind == "ROLE" && it.applied })
        assertTrue(state.boardUpdates.first().confidence >= 70)
    }

    @Test fun taskAssignmentStatusBlockerHandoffFlow() {
        var state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            ownerMsg("g1:user:2", "@muse1 tolong buat narasi tenggat besok jam 19.00")
        )
        var task = TeamLogic.boardTasks(state, "g1").single()
        assertEquals("a1", task.ownerAccountId)
        assertTrue(task.dueAtEpochMs > 1_000_000L)
        assertEquals(
            "a1",
            TeamLogic.activeLock(
                state, TeamLogic.taskSurface(task.id), now = 1_100_000L
            )?.holderAccountId
        )

        state = BoardAutoFill.ingest(
            state,
            agentMsg("g1:agent:3", "a1", "Muse 1", "Blocker menunggu thumbnail")
        )
        task = TeamLogic.boardTasks(state, "g1").single()
        assertEquals(TeamTaskStatus.BLOCKER, task.status)

        state = BoardAutoFill.ingest(
            state,
            agentMsg(
                "g1:agent:4", "a1", "Muse 1",
                "Narasi selesai, file narasi.txt sudah jadi. " +
                    "Handoff ke Muse 2 untuk review"
            )
        )
        task = TeamLogic.boardTasks(state, "g1").single()
        // 1.9.13: pending until Muse 2 accepts; Muse 1 stays owner.
        assertEquals("a1", task.ownerAccountId)
        assertEquals("a2", task.handoffToAccountId)
        assertTrue(HandoffPolicy.isPending(task))
        state = BoardAutoFill.ingest(
            state,
            agentMsg(
                "g1:agent:4b", "a2", "Muse 2",
                "Handoff diterima, siap lanjutkan review"
            )
        )
        task = TeamLogic.boardTasks(state, "g1").single()
        assertEquals("a2", task.ownerAccountId)
        assertEquals("", task.handoffToAccountId)
        assertEquals(
            "a2",
            TeamLogic.activeLock(
                state, TeamLogic.taskSurface(task.id), now = 2_100_000L
            )?.holderAccountId
        )
        assertTrue(task.evidenceText.contains("narasi", ignoreCase = true))
    }

    @Test fun decisionPivotSupersedesOld() {
        var state = TeamWorkspaceState()
        state = TeamLogic.addDecision(
            state,
            TeamDecision(groupId = "g1", title = "Pakai judul A", body = "lama")
        )
        state = BoardAutoFill.ingest(
            state,
            ownerMsg(
                "g1:user:5",
                "Keputusan terbaru pakai judul B, judul A batal"
            )
        )
        val active = TeamLogic.boardDecisions(state, "g1")
            .filter { it.status == TeamDecisionStatus.ACTIVE }
        assertEquals(1, active.size)
        assertTrue(active.single().title.contains("judul B"))
        assertEquals(
            TeamDecisionStatus.SUPERSEDED,
            state.decisions.first { it.title.contains("judul A") }.status
        )
    }

    @Test fun idempotentAndDedupSimilar() {
        var state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            ownerMsg("g1:user:6", "Muse 1 tolong buat narasi")
        )
        val tasksAfterFirst = state.tasks.size
        val updatesAfterFirst = state.boardUpdates.size
        // Same message reprocessed (app reopened): no duplicates at all.
        state = BoardAutoFill.ingest(
            state, ownerMsg("g1:user:6", "Muse 1 tolong buat narasi")
        )
        assertEquals(tasksAfterFirst, state.tasks.size)
        assertEquals(updatesAfterFirst, state.boardUpdates.size)
        // Similar new message updates the same task instead of duplicating.
        state = BoardAutoFill.ingest(
            state, ownerMsg("g1:user:7", "Muse 1 tolong buat narasi")
        )
        assertEquals(tasksAfterFirst, state.tasks.size)
    }

    @Test fun ambiguousAndHedgedGoToConfirmationQueue() {
        var state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            ownerMsg(
                "g1:user:8",
                "Mungkin Muse 1 atau Muse 2 buat narasi saja"
            )
        )
        assertTrue(state.pendingConfirmations.isNotEmpty())
        val pending = state.pendingConfirmations.first()
        assertTrue(pending.reason.isNotBlank())
        assertTrue(pending.confidence < BoardAutoFill.APPLY_CONFIDENCE)
        // Reject: board truth unchanged.
        state = BoardAutoFill.rejectConfirmation(state, pending.id, "Fatih")
        assertTrue(state.pendingConfirmations.isEmpty())
        assertTrue(state.tasks.isEmpty())
    }

    @Test fun confirmationAcceptApplies() {
        var state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            agentMsg(
                "g1:agent:9", "a2", "Muse 2",
                "Muse 1 editor dan pembuat narasi"
            )
        )
        // First role assignment by another Muse applies (no prior role).
        assertEquals(
            "Editor dan pembuat narasi",
            TeamLogic.boardRoleCards(state, "g1")
                .first { it.accountId == "a1" }.role
        )
        // Changing someone else's established role needs confirmation.
        state = BoardAutoFill.ingest(
            state,
            agentMsg(
                "g1:agent:10", "a2", "Muse 2",
                "Muse 1 adalah desainer thumbnail"
            )
        )
        assertEquals(1, state.pendingConfirmations.size)
        assertEquals(
            "Editor dan pembuat narasi",
            TeamLogic.boardRoleCards(state, "g1")
                .first { it.accountId == "a1" }.role
        )
        state = BoardAutoFill.acceptConfirmation(
            state, state.pendingConfirmations.single().id, "Fatih"
        )
        assertTrue(state.pendingConfirmations.isEmpty())
        assertEquals(
            "Desainer thumbnail",
            TeamLogic.boardRoleCards(state, "g1")
                .first { it.accountId == "a1" }.role
        )
    }

    @Test fun perGroupBoardsAreSeparate() {
        var state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            ownerMsg("g1:user:11", "Muse 1 tolong buat narasi", groupId = "g1")
        )
        state = BoardAutoFill.ingest(
            state,
            ownerMsg("g2:user:11", "Muse 2 tolong buat thumbnail", groupId = "g2")
        )
        assertEquals(1, TeamLogic.boardTasks(state, "g1").size)
        assertEquals(1, TeamLogic.boardTasks(state, "g2").size)
        assertEquals(
            "a1", TeamLogic.boardTasks(state, "g1").single().ownerAccountId
        )
        assertEquals(
            "a2", TeamLogic.boardTasks(state, "g2").single().ownerAccountId
        )
        // Summary of g1 never leaks g2 work.
        var withPerms = TeamLogic.setPermission(
            state, SharePermission(TeamDataCategory.TASKS, TEAM_ALL_MEMBERS, true)
        )
        val summary = TeamLogic.boardSummary(withPerms, "g1", "a1")
        assertTrue(summary.contains("narasi", ignoreCase = true))
        assertFalse(summary.contains("buat thumbnail", ignoreCase = true))
        assertTrue(summary.length <= 2600)
    }

    @Test fun updatePapanLineStillSupported() {
        val state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            agentMsg(
                "g1:agent:12", "a1", "Muse 1",
                "Siap.\nUPDATE PAPAN: peran=Editor & Narasi; status=Review; " +
                    "hasil=Narasi v2 selesai; blocker=-; handoff=Muse 2"
            )
        )
        assertEquals(
            "Editor & Narasi",
            TeamLogic.boardRoleCards(state, "g1")
                .first { it.accountId == "a1" }.role
        )
        assertTrue(state.boardUpdates.any { it.confidence == 95 })
    }

    @Test fun attachmentEvidenceLinksToTask() {
        var state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            ownerMsg("g1:user:13", "Muse 1 tolong buat narasi")
        )
        state = TeamLogic.addFileVersion(
            state, null, "g1", "narasi.txt", "text/plain",
            TeamFileVersion(
                version = 1, sha256 = "h1", sizeBytes = 10,
                storage = TeamFileStorage.LOCAL, localPath = "/data/h1",
                uploadedBy = "Muse 1"
            ),
            "Muse 1",
            sourceMessageKey = "g1:agent:14",
            sourceLabel = "Ruang Ngopi • Muse 1",
            sourceConfidence = 95, autoExtracted = true
        )
        val file = state.files.single()
        assertEquals(1, file.activeVersionCount)
        state = BoardAutoFill.ingest(
            state,
            agentMsg(
                "g1:agent:14", "a1", "Muse 1", "Narasi selesai",
                attachmentFileIds = listOf(file.id),
                attachmentNames = listOf("narasi.txt")
            )
        )
        val task = TeamLogic.boardTasks(state, "g1").single()
        assertEquals(file.id, task.evidenceFileId)
        // Re-registering same content creates no duplicate version.
        val again = TeamLogic.addFileVersion(
            state, null, "g1", "narasi.txt", "text/plain",
            TeamFileVersion(
                version = 1, sha256 = "h1", sizeBytes = 10,
                storage = TeamFileStorage.LOCAL, localPath = "/data/h1",
                uploadedBy = "Muse 1"
            ),
            "Muse 1"
        )
        assertEquals(1, again.files.single().versions.size)
    }

    @Test fun migrationLegacyDriveAndBlankGroup() {
        var state = TeamWorkspaceState(
            tasks = listOf(TeamTask(title = "Tugas lama")),
            decisions = listOf(TeamDecision(title = "Keputusan lama")),
            files = listOf(
                TeamFile(
                    name = "lama.pdf",
                    versions = listOf(
                        TeamFileVersion(
                            version = 1, sha256 = "old", sizeBytes = 5,
                            storage = TeamFileStorage.DRIVE,
                            driveUri = "content://drive/doc",
                            uploadedBy = "Muse 1"
                        ),
                        TeamFileVersion(
                            version = 2, sha256 = "new", sizeBytes = 6,
                            storage = TeamFileStorage.DRIVE,
                            localPath = "/data/new",
                            driveUri = "content://drive/doc2",
                            uploadedBy = "Muse 1", superseded = false
                        )
                    ),
                    activeVersion = 2
                )
            ),
            receipts = listOf(
                FileReceipt(
                    fileId = "f1", fileName = "lama.pdf", version = 2,
                    sha256 = "new", sizeBytes = 6, senderLabel = "Muse 1",
                    recipientAccountId = "a2", recipientLabel = "Muse 2",
                    openable = true
                )
            ),
            connectors = listOf(
                TeamConnector(
                    id = "satu-meja-drive", name = "Satu Meja",
                    provider = "Google Drive"
                )
            )
        )
        state = TeamLogic.migrateLegacyBoard(state, "g1", now = 5000)
        assertEquals("g1", state.tasks.single().groupId)
        assertEquals("g1", state.decisions.single().groupId)
        assertEquals("g1", state.files.single().groupId)
        assertEquals(1, state.receipts.size)
        assertTrue(state.connectors.isEmpty())
        assertFalse(
            ConnectorLogic.registry(state).any {
                it.provider.equals("Google Drive", ignoreCase = true)
            }
        )
        val versions = state.files.single().versions
        // Legacy Drive-only version marked inactive, local copy becomes LOCAL.
        assertTrue(versions[0].note.contains("tidak aktif"))
        assertEquals(TeamFileStorage.LOCAL, versions[1].storage)
        // Idempotent.
        val again = TeamLogic.migrateLegacyBoard(state, "g1", now = 6000)
        assertEquals(state.tasks, again.tasks)
        assertEquals(state.files, again.files)
    }

    @Test fun codecRoundTripAutoFillState() {
        var state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            ownerMsg("g1:user:15", "Muse 1 editor dan pembuat narasi")
        )
        state = BoardAutoFill.ingest(
            state,
            ownerMsg("g1:user:16", "Mungkin Muse 2 buat thumbnail saja")
        )
        val decoded = TeamWorkspaceCodec.decode(
            TeamWorkspaceCodec.encode(state)
        )
        assertEquals(state.processedMessageKeys, decoded.processedMessageKeys)
        assertEquals(
            state.pendingConfirmations.size,
            decoded.pendingConfirmations.size
        )
        assertEquals(state.boardUpdates.size, decoded.boardUpdates.size)
        assertEquals(
            TeamWorkspaceState.CURRENT_SCHEMA, decoded.schemaVersion
        )
        // Old 1.9.0 JSON with Drive folder keys decodes without Drive.
        val legacy = TeamWorkspaceCodec.decode(
            """{"schemaVersion":1,"driveFolderUri":"content://x",""" +
                """"driveFolderName":"Folder","tasks":[]}"""
        )
        assertTrue(legacy.tasks.isEmpty())
    }

    @Test fun wakeLeaseOwnersInsideGroupOnly() {
        var state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            ownerMsg("g1:user:17", "Muse 1 tolong buat narasi")
        )
        val leases = TeamLogic.wakeLeaseAccountIds(
            state, "g1", setOf("a1", "a2"), now = 1_100_000L
        )
        assertEquals(setOf("a1"), leases)
        // Owner removed from group: no lease outside the active group.
        assertTrue(
            TeamLogic.wakeLeaseAccountIds(
                state, "g1", setOf("a2"), now = 1_100_000L
            ).isEmpty()
        )
    }

    @Test fun blockerFullPhraseUpdatePapanAndNatural() {
        // UPDATE PAPAN: full phrase before ';', slash/hyphen kept.
        var state = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            agentMsg(
                "g1:agent:20", "a1", "Muse 1",
                "UPDATE PAPAN: peran=Editor; status=Blocker; " +
                    "blocker=paket Sabtu/long-form; handoff=-"
            )
        )
        var notif = state.notifications.first {
            it.kind == TeamNotifKind.BLOCKER
        }
        assertEquals("Blocker Muse 1", notif.title)
        assertEquals("paket Sabtu/long-form", notif.body)
        assertEquals("g1", notif.groupId)
        assertTrue(notif.taskId.isNotBlank())

        // Same blocker again (new message): no duplicate notification.
        val countAfterFirst = state.notifications.count {
            it.kind == TeamNotifKind.BLOCKER
        }
        state = BoardAutoFill.ingest(
            state,
            agentMsg(
                "g1:agent:21", "a1", "Muse 1",
                "UPDATE PAPAN: blocker=paket Sabtu/long-form"
            )
        )
        assertEquals(
            countAfterFirst,
            state.notifications.count { it.kind == TeamNotifKind.BLOCKER }
        )

        // Natural language with digits and hyphen.
        val natural = BoardAutoFill.ingest(
            TeamWorkspaceState(),
            agentMsg(
                "g1:agent:22", "a1", "Muse 1",
                "Blocker menunggu thumbnail 2-3 hari/long-form"
            )
        )
        notif = natural.notifications.first {
            it.kind == TeamNotifKind.BLOCKER
        }
        assertEquals("Blocker Muse 1", notif.title)
        assertEquals("menunggu thumbnail 2-3 hari/long-form", notif.body)
    }
}
