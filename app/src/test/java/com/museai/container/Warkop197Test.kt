package com.museai.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Warkop197Test {
    private val now = 1_800_000_000_000L
    private val members = listOf(
        BoardAutoFill.MemberRef("a1", "Muse 1", "muse-1"),
        BoardAutoFill.MemberRef("a2", "Muse 2", "muse-2")
    )

    private fun ingest(
        state: TeamWorkspaceState, sender: String, label: String,
        text: String, key: String
    ) = BoardAutoFill.ingest(
        state,
        BoardAutoFill.IngestInput(
            groupId = "g1", messageKey = key, senderAccountId = sender,
            senderLabel = label, text = text, atEpochMs = now,
            members = members
        )
    )

    @Test
    fun blockerFlowWorkaroundForwardedUnblocked() {
        var state = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t1", groupId = "g1", title = "Produksi narasi",
                    ownerAccountId = "a1", status = TeamTaskStatus.RUNNING,
                    updatedAtEpochMs = now
                )
            )
        )
        state = ingest(state, "a1", "Muse 1", "Blocker menunggu thumbnail", "k1")
        var task = state.tasks.first { it.id == "t1" }
        assertEquals(TeamTaskStatus.BLOCKER, task.status)
        assertTrue(task.blockerReason.contains("thumbnail"))
        assertTrue(task.escalationDueEpochMs > now)
        state = ingest(
            state, "a1", "Muse 1",
            "Workaround sementara pakai thumbnail lama, narasi tetap dikerjakan",
            "k2"
        )
        task = state.tasks.first { it.id == "t1" }
        assertTrue(task.workaroundText.contains("thumbnail lama"))
        state = ingest(
            state, "a1", "Muse 1",
            "Info diteruskan ke Muse 2 dan Fatih soal thumbnail", "k3"
        )
        task = state.tasks.first { it.id == "t1" }
        assertTrue(task.forwardedInfoText.contains("Muse 2"))
        // Escalation after deadline.
        val escalated = Warkop196Logic.escalateOverdueBlockers(
            state, task.escalationDueEpochMs + 1
        )
        assertTrue(escalated.tasks.first { it.id == "t1" }.escalated)
        assertTrue(escalated.notifications.any {
            it.kind == TeamNotifKind.BLOCKER &&
                it.title.contains("Eskalasi")
        })
        state = ingest(state, "a1", "Muse 1", "Blocker selesai, thumbnail datang", "k4")
        task = state.tasks.first { it.id == "t1" }
        assertEquals(TeamTaskStatus.RUNNING, task.status)
        assertEquals("", task.blockerReason)
    }

    @Test
    fun structuredUpdateAllStatusesAndOwnSectionGuard() {
        var state = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t1", groupId = "g1", title = "Edit video",
                    ownerAccountId = "a1", status = TeamTaskStatus.QUEUE,
                    updatedAtEpochMs = now
                )
            )
        )
        state = ingest(
            state, "a1", "Muse 1",
            "UPDATE PAPAN: tugas=Edit video; status=pending; hasil=menunggu aset",
            "s1"
        )
        assertEquals(
            TeamTaskStatus.PENDING,
            state.tasks.first { it.id == "t1" }.status
        )
        state = ingest(
            state, "a1", "Muse 1",
            "UPDATE PAPAN: tugas=Edit video; status=review; file=edit-v1.mp4",
            "s2"
        )
        assertEquals(
            TeamTaskStatus.REVIEW,
            state.tasks.first { it.id == "t1" }.status
        )
        // Other Muse cannot silently edit a1's section.
        val before = state.tasks.first { it.id == "t1" }.status
        state = ingest(
            state, "a2", "Muse 2",
            "UPDATE PAPAN: tugas=Edit video; status=selesai; hasil=beres",
            "s3"
        )
        assertEquals(before, state.tasks.first { it.id == "t1" }.status)
        assertTrue(state.pendingConfirmations.isNotEmpty())
        // Outside-group account cannot update the board at all.
        val outside = BoardAutoFill.ingest(
            state,
            BoardAutoFill.IngestInput(
                groupId = "g1", messageKey = "s4",
                senderAccountId = "luar", senderLabel = "Luar",
                text = "UPDATE PAPAN: tugas=Edit video; status=selesai",
                atEpochMs = now, members = members
            )
        )
        assertEquals(before, outside.tasks.first { it.id == "t1" }.status)
    }

    @Test
    fun skillManifestValidation() {
        val ok = """{"skills":[{"id":"x","name":"Skill X","provider":"P",
            "repoUrl":"https://github.com/contoh/skill","license":"MIT",
            "category":"Riset","usefulness":"uji"}]}"""
        val state = SkillCatalog.importManifest(TeamWorkspaceState(), ok)
        assertEquals(1, state.importedSkills.size)
        assertEquals(
            SkillStatus.UNVERIFIED, state.importedSkills[0].status
        )
        try {
            SkillCatalog.importManifest(
                TeamWorkspaceState(),
                """{"skills":[{"id":"y","name":"Y",
                "repoUrl":"http://example.com","api_key":"rahasia"}]}"""
            )
            fail("kredensial/http harus ditolak")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        assertTrue(
            SkillCatalog.exportManifest(state).contains("Skill X")
        )
    }
}

class MuseNetworkTest {
    @Test
    fun optInPairCardsPacketAndReceiptDecision() {
        val members = listOf("a1" to "Muse 1", "a2" to "Muse 2")
        var state = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t1", groupId = "g1", title = "Produksi narasi",
                    ownerAccountId = "a1", status = TeamTaskStatus.BLOCKER,
                    blockerReason = "menunggu thumbnail",
                    blockerOpenerLabel = "Muse 2",
                    workaroundText = "pakai thumbnail lama"
                )
            )
        )
        // No opt-in: no cards.
        state = MuseNetworkLogic.ensurePairCards(state, "g1", members)
        assertTrue(state.networkLinks.isEmpty())
        state = MuseNetworkLogic.setOptIn(state, "g1", true)
        state = MuseNetworkLogic.ensurePairCards(state, "g1", members)
        assertEquals(1, state.networkLinks.size)
        assertEquals(
            NetworkLinkStatus.NOT_CONNECTED, state.networkLinks[0].status
        )
        val packet = MuseNetworkLogic.blockerPacket(
            state, state.tasks[0], mapOf("a1" to "Muse 1")
        )
        assertTrue(packet.contains("menunggu thumbnail"))
        assertTrue(packet.contains("Pertanyaan untuk diputuskan"))
        state = MuseNetworkLogic.recordDiscussionReceipt(
            state, state.networkLinks[0].id, state.tasks[0],
            "Pakai thumbnail lama, Muse 2 kirim final besok",
            decisionTitle = "Pakai thumbnail lama sementara"
        )
        assertTrue(state.decisions.any {
            it.title == "Pakai thumbnail lama sementara" &&
                it.status == TeamDecisionStatus.ACTIVE
        })
        assertTrue(state.networkLinks[0].lastReceiptText.isNotBlank())
    }
}
