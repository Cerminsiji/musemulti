package com.museai.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamWorkspaceTest {

    private fun version(
        sha: String = "abc",
        storage: TeamFileStorage = TeamFileStorage.LOCAL
    ) = TeamFileVersion(
        version = 1, sha256 = sha, sizeBytes = 10, storage = storage,
        localPath = "/data/files/$sha", uploadedBy = "Muse 1"
    )

    @Test fun lockConflictExpiryAndForceRelease() {
        var state = TeamWorkspaceState()
        val first = TeamLogic.acquireLock(state, "task:1", "a1", "Muse 1", now = 1000)
        assertTrue(first is LockResult.Acquired)
        state = (first as LockResult.Acquired).state
        val conflict = TeamLogic.acquireLock(state, "task:1", "a2", "Muse 2", now = 2000)
        assertTrue(conflict is LockResult.Conflict)
        assertFalse(TeamLogic.canEdit(state, "task:1", "a2", now = 2000))
        // After expiry another Muse may take the lock.
        val later = 1000 + TEAM_LOCK_TTL_MS + 1
        assertTrue(
            TeamLogic.acquireLock(state, "task:1", "a2", "Muse 2", now = later)
                is LockResult.Acquired
        )
        // Force release is audited.
        val forced = TeamLogic.forceReleaseLock(state, "task:1", TEAM_OWNER_LABEL, now = 3000)
        assertNull(TeamLogic.activeLock(forced, "task:1", now = 3000))
        assertTrue(forced.audit.any { it.action.contains("paksa") })
    }

    @Test fun fileVersionsSingleActive() {
        var state = TeamWorkspaceState()
        state = TeamLogic.addFileVersion(
            state, null, "g1", "narasi.txt", "text/plain", version("h1"), "Muse 1"
        )
        val fileId = state.files.single().id
        state = TeamLogic.addFileVersion(
            state, fileId, "g1", "narasi.txt", "text/plain", version("h2"), "Muse 2"
        )
        val file = state.files.single()
        assertEquals(2, file.activeVersion)
        assertEquals(1, file.activeVersionCount)
        assertTrue(file.versions.first { it.version == 1 }.superseded)
        assertFalse(file.versions.first { it.version == 2 }.superseded)
    }

    @Test fun receiptDedupesFirstOpen() {
        var state = TeamWorkspaceState()
        state = TeamLogic.addFileVersion(
            state, null, "g1", "a.pdf", "application/pdf", version(), "Muse 1"
        )
        val file = state.files.single()
        val receipt = FileReceipt(
            fileId = file.id, fileName = file.name, version = 1,
            sha256 = "abc", sizeBytes = 10, senderLabel = "Muse 1",
            recipientAccountId = "a2", recipientLabel = "Muse 2",
            openable = true
        )
        state = TeamLogic.recordReceipt(state, receipt)
        state = TeamLogic.recordReceipt(state, receipt.copy(id = "other"))
        assertEquals(1, state.receipts.size)
        assertTrue(state.notifications.any { it.kind == TeamNotifKind.FILE_RECEIVED })
    }

    @Test fun decisionSupersedesOlder() {
        var state = TeamWorkspaceState()
        val old = TeamDecision(title = "Pakai pola lama", body = "lama")
        state = TeamLogic.addDecision(state, old)
        val new = TeamDecision(
            title = "Pakai pola baru", body = "baru", supersedesId = old.id
        )
        state = TeamLogic.addDecision(state, new)
        assertEquals(listOf(new.id), TeamLogic.activeDecisions(state).map { it.id })
        assertEquals(
            TeamDecisionStatus.SUPERSEDED,
            state.decisions.first { it.id == old.id }.status
        )
    }

    @Test fun permissionsDefaultPrivateAndExplicitWins() {
        var state = TeamWorkspaceState()
        assertFalse(TeamLogic.canView(state, TeamDataCategory.ANALYTICS, "a1"))
        state = TeamLogic.setPermission(
            state,
            SharePermission(TeamDataCategory.ANALYTICS, TEAM_ALL_MEMBERS, true)
        )
        assertTrue(TeamLogic.canView(state, TeamDataCategory.ANALYTICS, "a1"))
        state = TeamLogic.setPermission(
            state,
            SharePermission(TeamDataCategory.ANALYTICS, "a1", false)
        )
        assertFalse(TeamLogic.canView(state, TeamDataCategory.ANALYTICS, "a1"))
        assertTrue(TeamLogic.canView(state, TeamDataCategory.ANALYTICS, TEAM_OWNER_ID))
    }

    @Test fun routineApprovalScopeAndExpiry() {
        var state = TeamWorkspaceState()
        state = TeamLogic.grantApproval(
            state,
            RoutineApproval(
                title = "Riset harian", taskKind = "riset-kompetitor",
                accountId = "a1", connectorId = "youtube",
                maxUsesPerDay = 1, expiresAtEpochMs = 10_000
            )
        )
        assertNotNull(
            TeamLogic.approvalCovers(state, "riset-kompetitor", "g1", "a1", 5_000, "youtube")
        )
        // Outside scope: other account / other connector / expired.
        assertNull(
            TeamLogic.approvalCovers(state, "riset-kompetitor", "g1", "a2", 5_000, "youtube")
        )
        assertNull(
            TeamLogic.approvalCovers(state, "riset-kompetitor", "g1", "a1", 5_000, "gmail")
        )
        assertNull(
            TeamLogic.approvalCovers(state, "riset-kompetitor", "g1", "a1", 20_000, "youtube")
        )
        val approvalId = state.approvals.single().id
        state = TeamLogic.recordApprovalUse(state, approvalId, "Muse 1", now = 5_000)
        assertNull(
            TeamLogic.approvalCovers(state, "riset-kompetitor", "g1", "a1", 6_000, "youtube")
        )
    }

    @Test fun notificationFilterAndDedupe() {
        var state = TeamWorkspaceState()
        state = TeamLogic.notify(
            state, TeamNotifKind.BLOCKER, "Blocker X", dedupeKey = "b1", now = 1000
        )
        state = TeamLogic.notify(
            state, TeamNotifKind.BLOCKER, "Blocker X lagi", dedupeKey = "b1", now = 2000
        )
        assertEquals(1, state.notifications.size)
        // Task change + blocker kinds only; no chat kind exists by design.
        assertEquals(
            setOf(
                TeamNotifKind.TASK_CHANGED, TeamNotifKind.FILE_RECEIVED,
                TeamNotifKind.BLOCKER, TeamNotifKind.DECISION,
                TeamNotifKind.CONNECTOR_CHANGED, TeamNotifKind.CONFIRMATION
            ),
            TeamNotifKind.entries.toSet()
        )
    }

    @Test fun taskHistoryAppendOnly() {
        var state = TeamWorkspaceState()
        val task = TeamTask(title = "Narasi", ownerAccountId = "a1")
        state = TeamLogic.upsertTask(state, task, "Muse 1", now = 1000)
        state = TeamLogic.changeTaskStatus(
            state, task.id, TeamTaskStatus.RUNNING, "Muse 1", now = 2000
        )
        state = TeamLogic.changeTaskStatus(
            state, task.id, TeamTaskStatus.BLOCKER, "Muse 1", now = 3000
        )
        val saved = state.tasks.single()
        assertEquals(3, saved.history.size)
        assertTrue(state.notifications.any { it.kind == TeamNotifKind.BLOCKER })
    }

    @Test fun workflowTemplatesGateAndHandoff() {
        var state = TeamWorkspaceState()
        state = TeamLogic.createWorkflow(
            state, "produksi", "g1", "Video Roblox",
            listOf("a1", "a1", "a2", "a3"), dueAtEpochMs = 100_000,
            actor = TEAM_OWNER_LABEL, now = 1000
        )
        assertEquals(4, state.tasks.size)
        val stages = state.tasks.sortedBy { it.stageIndex }
        assertEquals(TeamTaskStatus.RUNNING, stages[0].status)
        assertEquals(TeamTaskStatus.QUEUE, stages[1].status)
        // Stage 2 requires file + receipt.
        val (afterFirst, error1) = TeamLogic.advanceStage(
            state, stages[0].id, "a1", "Muse 1", now = 2000
        )
        assertNull(error1)
        state = afterFirst
        val stage2 = state.tasks.first { it.stageIndex == 1 }
        assertEquals(TeamTaskStatus.RUNNING, stage2.status)
        val (_, gateError) = TeamLogic.advanceStage(
            state, stage2.id, "a1", "Muse 1", now = 3000
        )
        assertNotNull(gateError)
        // Attach evidence file + openable receipt, then advance works.
        state = TeamLogic.addFileVersion(
            state, null, "g1", "hasil.mp4", "video/mp4", version(), "Muse 1"
        )
        val file = state.files.single()
        state = TeamLogic.upsertTask(
            state, stage2.copy(evidenceFileId = file.id), "Muse 1", now = 3500
        )
        state = TeamLogic.recordReceipt(
            state,
            FileReceipt(
                fileId = file.id, fileName = file.name, version = 1,
                sha256 = "abc", sizeBytes = 10, senderLabel = "Muse 1",
                recipientAccountId = "a2", recipientLabel = "Muse 2",
                openable = true
            )
        )
        val (afterSecond, error2) = TeamLogic.advanceStage(
            state, stage2.id, "a1", "Muse 1", now = 4000
        )
        assertNull(error2)
        state = afterSecond
        assertEquals(
            TeamTaskStatus.RUNNING,
            state.tasks.first { it.stageIndex == 2 }.status
        )
        // 1.9.13: handoff pending until recipient accepts.
        val stage3 = state.tasks.first { it.stageIndex == 2 }
        val oldOwner = stage3.ownerAccountId
        state = TeamLogic.handoffTask(state, stage3.id, "a3", "Muse 3", "Muse 2")
        assertEquals(oldOwner, state.tasks.first { it.id == stage3.id }.ownerAccountId)
        assertEquals("a3", state.tasks.first { it.id == stage3.id }.handoffToAccountId)
        assertTrue(state.audit.any { it.action == "Handoff menunggu penerimaan" })
        state = TeamLogic.acceptHandoff(state, stage3.id, "a3", "Muse 3")
        assertEquals("a3", state.tasks.first { it.id == stage3.id }.ownerAccountId)
        assertTrue(state.audit.any { it.action == "Receipt handoff diterima" })
    }

    @Test fun eachClaudeEditsOnlyOwnStage() {
        var state = TeamWorkspaceState()
        state = TeamLogic.setPermission(
            state, SharePermission(TeamDataCategory.TASKS, TEAM_ALL_MEMBERS, true)
        )
        val task = TeamTask(title = "Narasi", ownerAccountId = "a1")
        state = TeamLogic.upsertTask(state, task, TEAM_OWNER_LABEL)
        val (_, refused) = TeamLogic.editTaskAsAccount(
            state, task.copy(title = "Diubah Muse 2"), "a2", "Muse 2"
        )
        assertNotNull(refused)
        val (edited, error) = TeamLogic.editTaskAsAccount(
            state, task.copy(status = TeamTaskStatus.REVIEW), "a1", "Muse 1"
        )
        assertNull(error)
        assertEquals(TeamTaskStatus.REVIEW, edited.tasks.single().status)
    }

    @Test fun connectorRegistryManifestAndPermissions() {
        var state = TeamWorkspaceState()
        val registry = ConnectorLogic.registry(state)
        assertTrue(registry.any { it.id == "satu-meja-lokal" })
        assertFalse(registry.any { it.id == "satu-meja-drive" })
        assertFalse(registry.any { it.id == "google-drive-api" })
        assertFalse(registry.any {
            it.provider.equals("Google Drive", ignoreCase = true) ||
                it.name.contains("Google Drive", ignoreCase = true)
        })
        assertTrue(registry.any { it.id == "gmail" })
        assertEquals(
            ConnectorStatus.NEEDS_CONNECT,
            registry.first { it.id == "gmail" }.status
        )
        // Default private per connector.
        assertFalse(ConnectorLogic.canUseConnector(state, "gmail", "a1"))
        state = ConnectorLogic.setConnectorPermission(
            state,
            ConnectorSharePermission("gmail", TEAM_ALL_MEMBERS, true)
        )
        assertTrue(ConnectorLogic.canUseConnector(state, "gmail", "a1"))

        // Manifest validation: https only, no credentials.
        val ok = ConnectorLogic.parseManifest(
            """{"connectors":[{"id":"contoh","name":"Contoh","provider":"X","officialUrl":"https://example.com"}]}"""
        )
        assertTrue(ok.isSuccess)
        val badUrl = ConnectorLogic.parseManifest(
            """{"connectors":[{"id":"contoh","name":"Contoh","officialUrl":"http://example.com"}]}"""
        )
        assertTrue(badUrl.isFailure)
        val badSecret = ConnectorLogic.parseManifest(
            """{"connectors":[{"id":"contoh","name":"Contoh","officialUrl":"https://example.com","token":"x"}]}"""
        )
        assertTrue(badSecret.isFailure)

        // Receipt updates last summary.
        state = ConnectorLogic.recordConnectorReceipt(
            state,
            ConnectorReceipt(
                connectorId = "github-release", connectorName = "GitHub Release",
                accountId = "a1", accountLabel = "Muse 1",
                inputSummary = "Cek release", outputSummary = "Terbaru",
                success = true
            )
        )
        assertEquals(1, state.connectorReceipts.size)
        assertTrue(
            ConnectorLogic.registry(state)
                .first { it.id == "github-release" }
                .lastReceiptSummary.contains("Terbaru")
        )
    }

    @Test fun roleCardJournalAndBoardUpdateParsing() {
        var state = TeamWorkspaceState()
        state = TeamLogic.addJournalUpdate(
            state, "a1", "Muse 1",
            role = "Editor dan Pembuat Narasi",
            statusText = "Review",
            update = "Narasi selesai, file v2 di Satu Meja"
        )
        val card = state.roleCards.single()
        assertEquals("Editor dan Pembuat Narasi", card.role)
        assertTrue(card.journal.isNotEmpty())

        val parsed = TeamLogic.parseBoardUpdate(
            "Siap.\nUPDATE PAPAN: peran=Editor & Narasi; status=Review; " +
                "hasil=Narasi v2; blocker=-; handoff=Muse 2"
        )
        assertNotNull(parsed)
        assertEquals("Editor & Narasi", parsed!!.role)
        assertEquals("Muse 2", parsed.handoff)
        assertNull(TeamLogic.parseBoardUpdate("halo biasa"))
    }

    @Test fun boardSummaryRespectsPermissionsAndConflictsFlagged() {
        var state = TeamWorkspaceState()
        val old = TeamDecision(
            groupId = "g1", title = "Pola drop lama", body = "lama"
        )
        state = TeamLogic.addDecision(state, old)
        state = TeamLogic.addDecision(
            state,
            TeamDecision(
                groupId = "g1",
                title = "Pola ancaman frame satu", body = "baru",
                supersedesId = old.id
            )
        )
        // Without permission the summary hides decisions/tasks.
        val hidden = TeamLogic.boardSummary(state, "g1", "a1")
        assertFalse(hidden.contains("Pola ancaman"))
        state = TeamLogic.setPermission(
            state, SharePermission(TeamDataCategory.DECISIONS, TEAM_ALL_MEMBERS, true)
        )
        val shown = TeamLogic.boardSummary(state, "g1", "a1")
        assertTrue(shown.contains("Pola ancaman frame satu"))
        assertTrue(shown.contains("sumber kebenaran"))
        // Chat contradicting the board is flagged; board wins.
        val conflicts = TeamLogic.chatBoardConflicts(
            state, "Kita pakai pola drop lama saja ya", "g1"
        )
        assertTrue(conflicts.isNotEmpty())
    }

    @Test fun codecRoundTrip() {
        var state = TeamWorkspaceState(migratedLegacyGroupId = "g1")
        state = TeamLogic.createWorkflow(
            state, "riset", "g1", "Riset kompetitor",
            listOf("a1", "a1", "a2", "a2"), 0L, TEAM_OWNER_LABEL, now = 1000
        )
        state = TeamLogic.addJournalUpdate(
            state, "a1", "Muse 1", "Editor dan Pembuat Narasi", "Berjalan", "Mulai"
        )
        val decoded = TeamWorkspaceCodec.decode(TeamWorkspaceCodec.encode(state))
        assertEquals(state.tasks.size, decoded.tasks.size)
        assertEquals("g1", decoded.migratedLegacyGroupId)
        assertEquals(1, decoded.roleCards.size)
        assertEquals(
            state.tasks.first().workflowName,
            decoded.tasks.first().workflowName
        )
    }

    @Test fun dangerousExtensionsRejected() {
        assertTrue(TeamLogic.isDangerousFileName("update.apk"))
        assertTrue(TeamLogic.isDangerousFileName("script.html"))
        assertFalse(TeamLogic.isDangerousFileName("narasi.pdf"))
        assertFalse(TeamLogic.isDangerousFileName("video.mp4"))
    }
}
