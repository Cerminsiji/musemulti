package com.museai.container

import com.museai.container.ui.MuseAccount
import com.museai.container.ui.RuangNgopiComposerLayout
import com.museai.container.ui.RuangNgopiUiMetrics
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
                "Warkop Muse 1.8.3 signed.APK",
                "Warkop.Muse.1.8.3.signed.APK"
            ),
            GitHubUpdateManager.acceptedAssetNames("1.8.3")
        )
    }

    @Test fun composerLayoutFits390DpWithKeyboard() {
        assertEquals(230, RuangNgopiComposerLayout.textFieldWidthDp(390))
        assertTrue(RuangNgopiComposerLayout.MIN_HEIGHT_DP >= 56)
        assertEquals(2, RuangNgopiComposerLayout.MIN_LINES)
        assertEquals(4, RuangNgopiComposerLayout.MAX_LINES)
        // Keyboard terbuka: insets bisa 0 di Android 11, fokus/tinggi menyusut memicu compact.
        assertTrue(RuangNgopiComposerLayout.isCompact(480, imeVisible = false, composerFocused = false))
        assertTrue(RuangNgopiComposerLayout.isCompact(800, imeVisible = false, composerFocused = true))
        assertTrue(RuangNgopiComposerLayout.isCompact(800, imeVisible = true, composerFocused = false))
        assertFalse(RuangNgopiComposerLayout.isCompact(800, imeVisible = false, composerFocused = false))
    }

    @Test fun ruangNgopiUiMetricsAreBalanced() {
        // Kartu grup dan tombol +Grup sama tinggi, pencarian ramping,
        // tetapi target sentuh utama tetap aman.
        assertEquals(
            RuangNgopiUiMetrics.GROUP_CARD_HEIGHT_DP,
            RuangNgopiUiMetrics.ADD_GROUP_HEIGHT_DP
        )
        assertTrue(RuangNgopiUiMetrics.GROUP_CARD_HEIGHT_DP in 48..54)
        assertTrue(RuangNgopiUiMetrics.SEARCH_HEIGHT_DP in 44..50)
        assertTrue(RuangNgopiUiMetrics.MEMBER_CHIP_HEIGHT_DP >= 38)
        assertTrue(RuangNgopiUiMetrics.COMPOSER_ACTION_DP >= 40)
        assertTrue(RuangNgopiUiMetrics.BOTTOM_NAV_RESERVE_DP < 78)
    }

    @Test fun dangerousDownloadNamesBlocked() {
        assertTrue(MuseSecurityPolicy.isDangerousFileName("update.apk"))
        assertTrue(MuseSecurityPolicy.isDangerousFileName("page.html"))
        assertFalse(MuseSecurityPolicy.isDangerousFileName("hasil.mp4"))
    }
}
