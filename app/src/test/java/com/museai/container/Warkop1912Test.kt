package com.museai.container

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Warkop1912Test {
    private val now = 1_800_000_000_000L

    @Test
    fun accountListWakesNobodyGroupOpenWakesRotatingMaxThree() {
        assertTrue(
            GroupWakeGatePolicy.accountListWakeIds(
                listOf("a1", "a2", "a3", "a4")
            ).isEmpty()
        )
        assertFalse(
            GroupWakeGatePolicy.mayInitiateGroupWake("ACCOUNTS", 0, 0)
        )
        assertFalse(
            GroupWakeGatePolicy.mayInitiateGroupWake("SETTINGS", 0, 0)
        )
        assertTrue(
            GroupWakeGatePolicy.mayInitiateGroupWake("GROUP_ROOM", 0, 0)
        )
        // A genuinely running dispatch/call may keep its owner awake.
        assertTrue(
            GroupWakeGatePolicy.mayInitiateGroupWake("ACCOUNTS", 1, 0)
        )
        val plan = GroupWakeGatePolicy.planGroupWake(
            memberIds = listOf("a1", "a2", "a3", "a4", "a5"),
            warmIds = setOf("a1"),
            priorityIds = setOf("a4")
        )
        // a1 already ready + 2 more = max 3 ready; priority a4 first.
        assertEquals(listOf("a4", "a2"), plan.wakeNowIds)
        assertEquals(listOf("a3", "a5"), plan.waitingIds)
        // Outside-group accounts never enter the plan.
        val outside = GroupWakeGatePolicy.planGroupWake(
            memberIds = listOf("a1"),
            warmIds = emptySet(),
            priorityIds = setOf("luar")
        )
        assertEquals(listOf("a1"), outside.wakeNowIds)
    }

    @Test
    fun cookieHeaderParsingValidatesDomainAndNames() {
        val entries = AccountSessionBackup.parseCookieHeader(
            "muse_profile_1",
            "https://muse.ai",
            "session=abc123; theme=dark; bad name=x; kosong=; " +
                "session=duplikat"
        )
        assertEquals(2, entries.size)
        assertEquals("abc123", entries[0].value)
        assertTrue(
            AccountSessionBackup.parseCookieHeader(
                "muse_profile_1", "https://evil.example", "session=abc"
            ).isEmpty()
        )
        assertFalse(AccountSessionBackup.isAllowedDomain("evil.example"))
        assertTrue(AccountSessionBackup.isAllowedDomain(".muse.ai"))
        // Redacted form never leaks the value.
        assertFalse(entries[0].redacted().contains("abc123"))
    }

    @Test
    fun decodeRejectsForeignExpiredUnknownAndDuplicates() {
        val array = JSONArray().apply {
            put(JSONObject().apply {
                put("accountId", "a1")
                put("cookies", JSONArray().apply {
                    put(JSONObject().apply {
                        put("url", "https://muse.ai")
                        put("domain", "muse.ai")
                        put("name", "session")
                        put("value", "rahasia")
                    })
                    // Duplicate collapses.
                    put(JSONObject().apply {
                        put("url", "https://muse.ai")
                        put("domain", "muse.ai")
                        put("name", "session")
                        put("value", "rahasia2")
                    })
                    // Foreign domain rejected.
                    put(JSONObject().apply {
                        put("url", "https://evil.example")
                        put("domain", "evil.example")
                        put("name", "session")
                        put("value", "x")
                    })
                    // Expired rejected.
                    put(JSONObject().apply {
                        put("url", "https://www.muse.ai")
                        put("domain", "www.muse.ai")
                        put("name", "lama")
                        put("value", "x")
                        put("expiresAtEpochMs", now - 1000)
                    })
                    // URL/domain mismatch rejected.
                    put(JSONObject().apply {
                        put("url", "https://www.muse.ai")
                        put("domain", "muse.ai")
                        put("name", "campur")
                        put("value", "x")
                    })
                })
            })
            put(JSONObject().apply {
                put("accountId", "tidak-dikenal")
                put("cookies", JSONArray().apply {
                    put(JSONObject().apply {
                        put("url", "https://muse.ai")
                        put("domain", "muse.ai")
                        put("name", "session")
                        put("value", "x")
                    })
                })
            })
        }
        val decoded = AccountSessionBackup.decode(
            array, setOf("a1"), now
        )
        assertEquals(1, decoded.size)
        assertEquals("rahasia", decoded[0].value)
        val summary = AccountSessionBackup.summary(array, now)
        assertEquals(2, summary.accountCount)
        assertEquals(1, summary.expiredCount)
        assertFalse(summary.text().contains("rahasia"))
    }

    @Test
    fun sessionExportRequiresEncryptionAndStrongPassphrase() {
        assertNull(
            AccountSessionBackup.exportRefusalReason(false, false, 0)
        )
        assertNotNull(
            AccountSessionBackup.exportRefusalReason(true, false, 20)
        )
        assertNotNull(
            AccountSessionBackup.exportRefusalReason(true, true, 8)
        )
        assertNull(
            AccountSessionBackup.exportRefusalReason(true, true, 12)
        )
    }

    @Test
    fun encryptedEnvelopeHidesCookiesAndRejectsWrongPassphrase() {
        val entries = AccountSessionBackup.parseCookieHeader(
            "a1", "https://muse.ai", "session=nilai-rahasia-sesi"
        )
        val payload = JSONObject().apply {
            put("format", "warkop-muse-board-backup")
            put("sessionCookies", AccountSessionBackup.encode(entries))
        }
        val envelope = Warkop196Logic.encryptBackup(
            payload, "passphrase-kuat-12".toCharArray()
        )
        // No plaintext cookie value anywhere in the file.
        assertFalse(envelope.toString().contains("nilai-rahasia-sesi"))
        val opened = Warkop196Logic.decryptBackup(
            envelope, "passphrase-kuat-12".toCharArray()
        )
        val restored = AccountSessionBackup.decode(
            opened.optJSONArray("sessionCookies"), setOf("a1"), now
        )
        assertEquals(1, restored.size)
        assertEquals("nilai-rahasia-sesi", restored[0].value)
        // Wrong passphrase and corrupt files are refused.
        try {
            Warkop196Logic.decryptBackup(
                envelope, "passphrase-salah-12".toCharArray()
            )
            fail("passphrase salah harus ditolak")
        } catch (expected: Exception) {
            assertTrue(expected.message?.contains("gagal dibuka") == true)
        }
        try {
            Warkop196Logic.decryptBackup(
                JSONObject().apply {
                    put("format", "warkop-muse-board-backup-encrypted")
                    put("iterations", 120000)
                    put("salt", "!!!")
                    put("iv", "!!!")
                    put("ciphertext", "!!!")
                },
                "passphrase-kuat-12".toCharArray()
            )
            fail("file rusak harus ditolak")
        } catch (expected: Exception) {
            assertNotNull(expected)
        }
    }
}
