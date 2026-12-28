package com.museai.container

import com.museai.container.ui.MuseAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WarkopSmokeTest {
    private fun member(id: String, label: String, mention: String) =
        RoomMember(MuseAccount(id = id, label = label), mention, true)

    @Test fun mentionExactHandleOnly() {
        val roster = listOf(member("1", "Muse 1", "muse-1"), member("2", "Muse1", "muse1"))
        val result = resolveMentions("@muse-1 halo", roster, null, false)
        assertEquals(listOf("1"), result.members.map { it.account.id })
    }

    @Test fun agentReplySemuaAndQuotesDoNotWake() {
        val roster = listOf(member("1", "Satu", "satu"), member("2", "Dua", "dua"))
        val result = resolveMentions("@semua \"@dua\" contoh @satu", roster, "1", true)
        assertTrue(result.members.isEmpty())
    }

    @Test fun trustedHostIsExact() {
        assertTrue(MuseSecurityPolicy.isMuseHost("muse.ai"))
        assertTrue(MuseSecurityPolicy.isMuseHost("app.muse.ai"))
        assertFalse(MuseSecurityPolicy.isMuseHost("muse.ai.evil.example"))
        assertFalse(MuseSecurityPolicy.isMuseHost("fakemuse.ai"))
    }

    @Test fun updateAssetNamesAcceptGitHubNormalization() {
        assertEquals(
            listOf(
                "Warkop Muse 1.8.1 signed.APK",
                "Warkop.Muse.1.8.1.signed.APK"
            ),
            GitHubUpdateManager.acceptedAssetNames("1.8.1")
        )
    }

    @Test fun dangerousDownloadNamesBlocked() {
        assertTrue(MuseSecurityPolicy.isDangerousFileName("update.apk"))
        assertTrue(MuseSecurityPolicy.isDangerousFileName("page.html"))
        assertFalse(MuseSecurityPolicy.isDangerousFileName("hasil.mp4"))
    }
}
