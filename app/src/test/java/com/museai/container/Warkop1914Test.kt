package com.museai.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Warkop1914Test {

    @Test
    fun safeStageIsolatesFailureAndRecordsIssue() {
        val issues = mutableListOf<StartupIssue>()
        val value = safeStartupStage("telemetri", issues, null, { "akun" }) {
            throw IllegalStateException("profile store rusak")
        }
        assertEquals("akun", value)
        assertEquals(1, issues.size)
        assertEquals("telemetri", issues.single().stage)
        assertTrue(
            SafeStartupPolicy.humanMessage("telemetri")
                .contains("daftar akun tetap dibuka")
        )
    }

    @Test
    fun crashLogRedactsCookiesPasswordsAndTokens() {
        val redacted = SafeStartupPolicy.redact(
            "Cookie: session=abc123 password=hunter2 " +
                "Authorization: Bearer xyz.token passphrase=rahasia"
        )
        assertFalse(redacted.contains("abc123"))
        assertFalse(redacted.contains("hunter2"))
        assertFalse(redacted.contains("xyz.token"))
        assertFalse(redacted.contains("rahasia"))
        assertTrue(redacted.contains("[tersembunyi]"))
    }

    @Test
    fun boardCodecSkipsCorruptEntriesPerSection() {
        val raw = """
            {
              "tasks": [
                {"id":"t1","groupId":"g1","title":"Valid","status":"RUNNING"},
                "rusak",
                42,
                {"id":"t2","groupId":"g1","title":"Valid 2","status":"DONE"}
              ],
              "decisions": [
                null,
                {"id":"d1","groupId":"g1","title":"Keputusan","status":"ACTIVE"}
              ],
              "notifications": [
                {"id":"n1","kind":"BLOCKER","title":"Blocker","body":"x"},
                ["bukan","objek"]
              ],
              "outbox": [
                {"messageId":"m1","groupId":"g1","text":"halo"},
                "rusak"
              ]
            }
        """.trimIndent()
        val result = TeamWorkspaceCodec.decodeLenient(raw)
        assertEquals(listOf("Valid", "Valid 2"), result.state.tasks.map { it.title })
        assertEquals(1, result.state.decisions.size)
        assertEquals(1, result.state.notifications.size)
        assertEquals(1, result.state.outbox.size)
        assertEquals(5, result.skippedEntries)
    }

    @Test
    fun boardCodecMigratesLegacySchemaLeniently() {
        val legacy = """
            {"tasks":[{"title":"Lama","status":"ANTRE"}],
             "roleCards":[{"accountId":"a1","name":"Muse 1","role":"Riset"}]}
        """.trimIndent()
        val decoded = TeamWorkspaceCodec.decode(legacy)
        assertEquals(1, decoded.tasks.size)
        assertEquals("Lama", decoded.tasks.single().title)
        assertEquals(1, decoded.roleCards.size)
        assertEquals(TeamWorkspaceState.CURRENT_SCHEMA, decoded.schemaVersion)
    }

    @Test
    fun queueWatchdogAndParserRegressionsStillHold() {
        val truth = QueueTruthPolicy.derive(
            turns = listOf(
                QueueTruthPolicy.Turn(
                    "a2", "Muse 2", QueueTruthPolicy.TurnState.FAILED
                ),
                QueueTruthPolicy.Turn(
                    "a1", "Muse 1", QueueTruthPolicy.TurnState.WAITING
                )
            ),
            capacity = 3
        )
        assertEquals(null, truth.acting)
        assertEquals(listOf("a1"), truth.ready.map { it.accountId })
        val blocked = TeamWorkspaceState(
            tasks = listOf(
                TeamTask(
                    id = "t-block", groupId = "g1", title = "Produksi",
                    ownerAccountId = "a3", status = TeamTaskStatus.BLOCKER,
                    blockerReason = "menunggu file"
                )
            )
        )
        val cleared = BoardAutoFill.ingest(
            blocked,
            BoardAutoFill.IngestInput(
                groupId = "g1", messageKey = "m-clear",
                senderAccountId = "a3", senderLabel = "Muse 3",
                isOwner = false, text = "Blocker Muse 3: tidak ada",
                members = listOf(BoardAutoFill.MemberRef("a3", "Muse 3", "@muse-3"))
            )
        )
        assertFalse(cleared.tasks.single().status == TeamTaskStatus.BLOCKER)
    }
}
