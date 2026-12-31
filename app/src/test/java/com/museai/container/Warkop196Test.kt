package com.museai.container

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Warkop196Test {
    private val now = 1_800_000_000_000L

    private fun entry(
        messageId: String = "msg-1", recipient: String = "a1"
    ) = OutboxEntry(
        messageId = messageId, groupId = "g1", rootMessageId = 7L,
        senderAccountId = TEAM_OWNER_ID, senderLabel = "Anda",
        recipientAccountId = recipient, recipientLabel = "Muse 1",
        text = "halo", createdAtEpochMs = now, updatedAtEpochMs = now
    )

    @Test
    fun outboxDedupReceiptAndRetryBackoff() {
        var state = Warkop196Logic.enqueueOutbox(
            TeamWorkspaceState(), listOf(entry(), entry()), now
        )
        assertEquals(1, state.outbox.size)
        // Outside-group recipient stays queued, never due.
        assertTrue(
            Warkop196Logic.dueOutbox(state, "g1", setOf("lain"), now).isEmpty()
        )
        assertEquals(
            1, Warkop196Logic.dueOutbox(state, "g1", setOf("a1"), now).size
        )
        state = Warkop196Logic.markOutboxFailed(
            state, "msg-1", "a1", "blank", permanent = false, now = now
        )
        assertEquals(OutboxStatus.QUEUED, state.outbox[0].status)
        assertTrue(state.outbox[0].nextRetryAtEpochMs > now)
        assertTrue(
            Warkop196Logic.dueOutbox(state, "g1", setOf("a1"), now).isEmpty()
        )
        state = Warkop196Logic.markOutboxDelivered(
            state, "msg-1", "a1", "Muse 1", now + 1000
        )
        state = Warkop196Logic.markOutboxDelivered(
            state, "msg-1", "a1", "Muse 1", now + 2000
        )
        assertEquals(OutboxStatus.DELIVERED, state.outbox[0].status)
        assertEquals(1, state.messageReceipts.size)
        // Codec round-trip keeps outbox + receipt.
        val decoded = TeamWorkspaceCodec.decode(TeamWorkspaceCodec.encode(state))
        assertEquals(1, decoded.outbox.size)
        assertEquals(1, decoded.messageReceipts.size)
    }

    @Test
    fun outboxPermanentAfterMaxAttempts() {
        var state = Warkop196Logic.enqueueOutbox(
            TeamWorkspaceState(), listOf(entry()), now
        )
        repeat(Warkop196Logic.OUTBOX_MAX_ATTEMPTS) { i ->
            state = Warkop196Logic.markOutboxFailed(
                state, "msg-1", "a1", "gagal", false, now + i * 1000L
            )
        }
        assertEquals(OutboxStatus.FAILED_PERMANENT, state.outbox[0].status)
    }

    @Test
    fun overlapWarningAndTakeoverRequiresReason() {
        val running = TeamTask(
            id = "t1", groupId = "g1",
            title = "Produksi video fakta bahaya tubuh",
            ownerAccountId = "a1", status = TeamTaskStatus.RUNNING,
            updatedAtEpochMs = now - Warkop196Logic.TAKEOVER_SILENT_MS - 1000
        )
        var state = TeamWorkspaceState(tasks = listOf(running))
        val overlap = Warkop196Logic.findOverlap(
            state, "g1", "Produksi video fakta bahaya tubuh manusia"
        )
        assertNotNull(overlap)
        assertEquals("t1", overlap!!.task.id)
        assertTrue(Warkop196Logic.canTakeover(state, running, now))
        try {
            Warkop196Logic.takeoverTask(
                state, "t1", "a2", "Muse 2", " ", "Anda", now
            )
            fail("reason wajib")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        state = Warkop196Logic.takeoverTask(
            state, "t1", "a2", "Muse 2", "Pemilik diam 3 jam", "Anda", now
        )
        assertEquals("a2", state.tasks[0].ownerAccountId)
        assertTrue(state.audit.any { it.action.contains("ambil alih") })
    }

    @Test
    fun boardAutoFillQueuesOverlapInsteadOfDuplicating() {
        val running = TeamTask(
            id = "t1", groupId = "g1",
            title = "Produksi video fakta bahaya tubuh",
            ownerAccountId = "a1", status = TeamTaskStatus.RUNNING,
            updatedAtEpochMs = now
        )
        val state = TeamWorkspaceState(tasks = listOf(running))
        val next = BoardAutoFill.ingest(
            state,
            BoardAutoFill.IngestInput(
                groupId = "g1", messageKey = "m-overlap",
                senderAccountId = "a2", senderLabel = "Muse 2",
                text = "Muse 2 mengerjakan produksi video fakta bahaya tubuh manusia",
                atEpochMs = now,
                members = listOf(
                    BoardAutoFill.MemberRef("a1", "Muse 1", "muse-1"),
                    BoardAutoFill.MemberRef("a2", "Muse 2", "muse-2")
                )
            )
        )
        // Either resolved onto the same task or queued with a warning;
        // never a second running duplicate.
        val runningTasks = next.tasks.filter {
            it.status != TeamTaskStatus.DONE
        }
        assertTrue(
            runningTasks.size == 1 ||
                next.pendingConfirmations.any {
                    it.reason.contains("Mirip tugas")
                }
        )
    }

    @Test
    fun wakeBudgetHoldsStormAndOwnerClears() {
        var state = TeamWorkspaceState()
        val members = setOf("a1", "a2")
        repeat(Warkop196Logic.WAKE_PAIR_LIMIT) { i ->
            val decision = Warkop196Logic.gateWake(
                state, "g1", "a1", "Muse 1", "a2", "Muse 2",
                "m$i", "halo", 1L, 1, members, now = now + i
            )
            assertTrue(decision is Warkop196Logic.WakeDecision.Allowed)
            state = (decision as Warkop196Logic.WakeDecision.Allowed).state
        }
        val heldDecision = Warkop196Logic.gateWake(
            state, "g1", "a1", "Muse 1", "a2", "Muse 2",
            "m-storm", "halo lagi", 1L, 2, members, now = now + 100
        )
        assertTrue(heldDecision is Warkop196Logic.WakeDecision.Held)
        state = (heldDecision as Warkop196Logic.WakeDecision.Held).state
        assertEquals(1, state.heldWakes.size)
        // Outside group target is held, never allowed.
        val outside = Warkop196Logic.gateWake(
            state, "g1", "a1", "Muse 1", "luar", "Luar",
            "m-out", "halo", 1L, 1, members, now = now + 101
        )
        assertTrue(outside is Warkop196Logic.WakeDecision.Held)
        state = (outside as Warkop196Logic.WakeDecision.Held).state
        // Owner action clears held + counts.
        val owner = Warkop196Logic.gateWake(
            state, "g1", TEAM_OWNER_ID, "Anda", "a2", "Muse 2",
            "m-owner", "lanjut", 2L, 0, members, now = now + 102
        )
        assertTrue(owner is Warkop196Logic.WakeDecision.Allowed)
        state = (owner as Warkop196Logic.WakeDecision.Allowed).state
        assertTrue(state.heldWakes.none { it.groupId == "g1" })
    }

    @Test
    fun backupEncryptedWithoutCookiesAndMergeNoDuplicates() {
        val task = TeamTask(
            id = "t1", groupId = "g1", title = "Tugas backup",
            ownerAccountId = "a1", updatedAtEpochMs = now
        )
        val file = TeamFile(
            id = "f1", groupId = "g1", name = "bukti.mp4",
            versions = listOf(
                TeamFileVersion(
                    version = 1, sha256 = "abc", sizeBytes = 10,
                    storage = TeamFileStorage.LOCAL,
                    localPath = "/data/rahasia/bukti.mp4",
                    driveUri = "content://drive/rahasia"
                )
            )
        )
        val state = TeamWorkspaceState(tasks = listOf(task), files = listOf(file))
        val payload = Warkop196Logic.backupPayload(
            state,
            JSONArray().put(JSONObject().put("id", "g1").put("name", "VVIP")),
            JSONArray().put(JSONObject().put("id", "a1").put("label", "Muse 1")),
            now
        )
        val payloadText = payload.toString()
        assertFalse(payloadText.contains("/data/rahasia"))
        assertFalse(payloadText.contains("content://drive"))
        assertFalse(payloadText.lowercase().contains("cookie"))
        val envelope = Warkop196Logic.encryptBackup(
            payload, "passphrase-kuat".toCharArray()
        )
        assertFalse(envelope.toString().contains("Tugas backup"))
        val decrypted = Warkop196Logic.decryptBackup(
            envelope, "passphrase-kuat".toCharArray()
        )
        val preview = Warkop196Logic.previewBackup(decrypted)
        assertEquals(1, preview.tasks)
        assertEquals(1, preview.groups)
        assertEquals(1, preview.accounts)
        try {
            Warkop196Logic.decryptBackup(envelope, "salah-total".toCharArray())
            fail("passphrase salah harus gagal")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        val imported = Warkop196Logic.importedState(decrypted)
        val mergedOnce = Warkop196Logic.mergeStates(state, imported)
        val mergedTwice = Warkop196Logic.mergeStates(mergedOnce, imported)
        assertEquals(1, mergedTwice.tasks.size)
        assertEquals(1, mergedTwice.files.size)
    }

    @Test
    fun digestRoutesNonUrgentAndDailySummary() {
        var state = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t-done", groupId = "g1", title = "Selesai hari ini",
                    status = TeamTaskStatus.DONE, updatedAtEpochMs = now
                ),
                TeamTask(
                    id = "t-block", groupId = "g1", title = "Macet",
                    status = TeamTaskStatus.BLOCKER, updatedAtEpochMs = now
                )
            ),
            decisions = listOf(
                TeamDecision(
                    id = "d1", groupId = "g1", title = "Pakai judul B",
                    createdAtEpochMs = now
                )
            )
        )
        state = Warkop196Logic.routeNotification(
            state, TeamNotifKind.TASK_CHANGED, "Tugas berubah",
            dedupeKey = "x", groupId = "g1", now = now
        )
        assertEquals(1, state.digestEntries.size)
        assertTrue(state.notifications.isEmpty())
        state = Warkop196Logic.routeNotification(
            state, TeamNotifKind.BLOCKER, "Blocker Muse 1",
            "paket Sabtu/long-form", "b1", "g1", now
        )
        assertEquals(1, state.notifications.size)
        val summary = Warkop196Logic.dailySummary(state, "g1", now)
        assertEquals(1, summary.done)
        assertEquals(1, summary.blockers)
        assertEquals(1, summary.decisions)
        assertTrue(Warkop196Logic.digestText(state, "g1", now).isNotBlank())
        state = Warkop196Logic.markDigestSent(state, now)
        assertTrue(Warkop196Logic.digestText(state, "g1", now).isBlank())
    }
}
