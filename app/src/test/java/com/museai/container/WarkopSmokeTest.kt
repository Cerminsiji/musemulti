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
                "Warkop Muse 1.8.5 signed.APK",
                "Warkop.Muse.1.8.5.signed.APK"
            ),
            GitHubUpdateManager.acceptedAssetNames("1.8.5")
        )
    }

    @Test fun composerLayoutFits390DpWithKeyboard() {
        assertEquals(276, RuangNgopiComposerLayout.textFieldWidthDp(390))
        assertTrue(RuangNgopiComposerLayout.MIN_HEIGHT_DP >= 56)
        assertEquals(2, RuangNgopiComposerLayout.MIN_LINES)
        assertEquals(4, RuangNgopiComposerLayout.MAX_LINES)
        // Keyboard terbuka: insets bisa 0 di Android 11, tinggi menyusut memicu compact.
        assertTrue(RuangNgopiComposerLayout.isCompact(480, imeVisible = false, composerFocused = false))
        assertTrue(RuangNgopiComposerLayout.isCompact(800, imeVisible = true, composerFocused = false))
        // Regresi 1.8.3: fokus saja (keyboard tertutup) tidak boleh compact,
        // kalau tidak header hilang dan composer tertutup bottom navigation.
        assertFalse(RuangNgopiComposerLayout.isCompact(800, imeVisible = false, composerFocused = true))
        assertFalse(RuangNgopiComposerLayout.isCompact(800, imeVisible = false, composerFocused = false))
    }

    @Test fun ruangNgopiUiMetricsAreBalanced() {
        // Kartu grup dan tombol +Grup sama tinggi, pencarian ramping,
        // tetapi target sentuh utama tetap aman.
        assertEquals(
            RuangNgopiUiMetrics.GROUP_CARD_HEIGHT_DP,
            RuangNgopiUiMetrics.ADD_GROUP_HEIGHT_DP
        )
        assertTrue(RuangNgopiUiMetrics.GROUP_CARD_HEIGHT_DP in 42..48)
        assertTrue(RuangNgopiUiMetrics.SEARCH_HEIGHT_DP in 38..44)
        assertTrue(RuangNgopiUiMetrics.MEMBER_CHIP_HEIGHT_DP in 30..36)
        assertTrue(RuangNgopiUiMetrics.COMPOSER_ACTION_DP >= 40)
        assertTrue(RuangNgopiUiMetrics.BOTTOM_NAV_RESERVE_DP < 78)
    }

    @Test fun dangerousDownloadNamesBlocked() {
        assertTrue(MuseSecurityPolicy.isDangerousFileName("update.apk"))
        assertTrue(MuseSecurityPolicy.isDangerousFileName("page.html"))
        assertFalse(MuseSecurityPolicy.isDangerousFileName("hasil.mp4"))
    }

    @Test fun composerPromptMatcherAcceptsMentionNormalization() {
        val prompt = "[Ruang Ngopi] Kamu adalah Muse 1 (@muse-1). Anggota lain: Muse 2 (@muse-2), Muse 3 (@muse-3).\n" +
            "Pesan untuk kamu:\n<<<PESAN_TERBARU\n@muse-1 @muse-2 @muse-3 @semua bisa ga kalian cari di youtube kompetitor channel kita.\nPESAN_TERBARU>>>\n" +
            "Balas di grup Ruang Ngopi sebagai Muse 1 dengan penjelasan hasil yang substantif."
        // Editor web mengubah mention jadi chip: @ hilang, urutan berubah,
        // delimiter hilang, whitespace berubah.
        val normalized = "Ruang Ngopi Kamu adalah Muse 1 muse-1 Anggota lain Muse 3 muse-3 Muse 2 muse-2 " +
            "Pesan untuk kamu PESAN_TERBARU muse-3 muse-2 muse-1 semua bisa ga kalian cari di youtube kompetitor channel kita PESAN_TERBARU " +
            "Balas di grup Ruang Ngopi sebagai Muse 1 dengan penjelasan hasil yang substantif"
        assertTrue(ComposerPromptMatcher.matches(normalized, prompt))
        assertTrue(ComposerPromptMatcher.matches(prompt, prompt))
    }

    @Test fun composerPromptMatcherRejectsForeignDraft() {
        val prompt = "[Ruang Ngopi] Kamu adalah Muse 1 (@muse-1). Pesan untuk kamu: <<<PESAN_TERBARU\n@muse-1 @semua cari kompetitor youtube channel kita sekarang juga\nPESAN_TERBARU>>> Balas di grup Ruang Ngopi sebagai Muse 1."
        assertFalse(ComposerPromptMatcher.matches("draft pribadi yang belum terkirim, jangan ditimpa", prompt))
        assertFalse(ComposerPromptMatcher.matches("@semua halo", prompt))
        assertFalse(ComposerPromptMatcher.matches("", prompt))
    }
}
