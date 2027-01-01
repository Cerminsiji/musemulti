package com.museai.container.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class AccountStatus(val label: String) {
    ACTIVE("Aktif grup"),
    NEW("Baru")
}

enum class AccountFilter(val label: String) {
    ALL("Semua"),
    ACTIVE("Aktif grup"),
    NEW("Tidur"),
    PINNED("Pin")
}

enum class AccountSort(val label: String) {
    PINNED_FIRST("Pin"),
    RECENT("Terbaru"),
    NAME("A-Z"),
    MOST_USED("Sering")
}

enum class ThemeMode(val label: String) {
    SYSTEM("Sistem"),
    LIGHT("Terang"),
    DARK("Gelap")
}

enum class HomeTab(val label: String) {
    ACCOUNTS("Akun"),
    MONITOR("Monitor"),
    GROUP_ROOM("Grup"),
    TEAM("Tim"),
    SETTINGS("Pengaturan")
}

enum class AccentPreset(
    val id: String,
    val label: String,
    val color: Color
) {
    ORANGE("emerald", "Oranye", Color(0xFFEC6619)),
    TEAL("mint", "Hijau", Color(0xFF1F9D55)),
    CYAN("cyan", "Biru", Color(0xFF2F7CF6)),
    LAVENDER("lavender", "Ungu", Color(0xFF7C5CFC)),
    PINK("coral", "Rose", Color(0xFFD9538F)),
    YELLOW("amber", "Ochre", Color(0xFFB87314));

    companion object {
        fun fromId(id: String): AccentPreset =
            entries.firstOrNull { it.id == id } ?: ORANGE
    }
}

enum class AvatarIconPreset(
    val id: String,
    val label: String
) {
    INITIALS("initials", "Inisial"),
    PERSON("person", "Profil"),
    HEADPHONES("headphones", "Audio"),
    WORK("work", "Kerja"),
    CODE("code", "Kode"),
    FACE("face", "Santai"),
    BOLT("bolt", "Cepat");

    companion object {
        fun fromId(id: String?): AvatarIconPreset =
            entries.firstOrNull { it.id == id } ?: INITIALS
    }
}

@Immutable
data class MuseUsageQuota(
    val planName: String = "",
    val weeklyUsedPercent: Int? = null,
    val weeklyResetText: String = "",
    val additionalUsedPercent: Int? = null,
    val additionalLeftText: String = "",
    val additionalPermanent: Boolean = false,
    val syncedAtEpochMs: Long = 0L,
    val syncedAtText: String = ""
)

@Immutable
data class MuseAccount(
    val id: String,
    val label: String,
    val status: AccountStatus = AccountStatus.NEW,
    val accentId: String = AccentPreset.ORANGE.id,
    val avatarPath: String? = null,
    val avatarIconId: String = AvatarIconPreset.INITIALS.id,
    val lastOpenedText: String = "Belum dibuka",
    val targetUrl: String = MUSE_BASE_URL,
    val openCount: Int = 0,
    val totalSessionSeconds: Long = 0L,
    val lastOpenedEpochMs: Long = 0L,
    val usageQuota: MuseUsageQuota? = null,
    val detectedName: String? = null,
    val vmState: String? = null,
    val vmName: String? = null,
    val sessionExpired: Boolean = false,
    val unreadCount: Int = 0,
    val pendingApprovalsCount: Int = 0,
    val scheduledTasks: List<String> = emptyList(),
    val isPinned: Boolean = false,
    val sortOrder: Int = 0
) {
    val accentColor: Color
        get() = AccentPreset.fromId(accentId).color

    /** Stable per-account identity color (1.9.5): same account, same
     *  bubble/name color everywhere, even when accent presets repeat. */
    val identityColor: Color
        get() = AccountIdentityColors.forAccount(id, label)

    val identityTint: Color
        get() = identityColor.copy(alpha = 0.10f)

    val initials: String
        get() = label
            .trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifEmpty { "M" }

    companion object {
        const val MUSE_BASE_URL = "https://muse.ai"
    }
}

@Immutable
data class DailyActivityPoint(
    val dayLabel: String,
    val count: Int
)

@Immutable
data class HomeTelemetry(
    val appHeapUsedMb: Int = 0,
    val appHeapMaxMb: Int = 1,
    val deviceRamUsedGb: Float = 0f,
    val deviceRamTotalGb: Float = 0f,
    val deviceRamPercent: Int = 0,
    val profileStorageBytes: Long = 0L,
    val deviceFreeGb: Float = 0f,
    val webViewVersion: String = "-",
    val multiProfileSupported: Boolean = true,
    val warmWebViewCount: Int = 0,
    val cookieProfileCount: Int = 0,
    val museOnline: Boolean? = null,
    val museLatencyMs: Long? = null,
    val museHttpStatus: Int? = null,
    val isProbing: Boolean = false,
    val lastUpdatedText: String = "-"
)

// ---- Warkop Muse 1.8.0 UI models (self-contained; no backend dependency) ----

/** Health of one account as shown on the Monitor dashboard. */
enum class AccountHealthState(val label: String) {
    READY("Siap"),
    WAKING("Menyiapkan"),
    SLEEPING("Tidur"),
    NOT_LOGGED_IN("Belum login"),
    RENDERER_DEAD("Renderer mati"),
    RECOVERING("Memulihkan"),
    FAILED("Gagal bangun")
}

@Immutable
data class AccountHealth(
    val accountId: String,
    val state: AccountHealthState,
    val isWarm: Boolean = false,
    val hasLoginCookie: Boolean = false,
    val detail: String = ""
)

/** Per-account group task status. Real dispatch/call state wins over the
 *  local UI override hook ([GroupTaskUiState.localOverride]). */
enum class GroupTaskStatus(val label: String) {
    IDLE("Siaga"),
    SELECTED("Terpilih"),
    WORKING("Mengerjakan"),
    WAKING("Membangunkan"),
    TYPING("Mengetik"),
    SENT("Terkirim"),
    REPLYING("Membalas"),
    IN_CALL("Di call"),
    WAITING("Menunggu"),
    DONE("Selesai"),
    FAILED("Gagal")
}

@Immutable
data class GroupTaskUiState(
    val accountId: String,
    val status: GroupTaskStatus = GroupTaskStatus.IDLE,
    /** Local-only manual marker set from the UI; never sent anywhere. */
    val localOverride: GroupTaskStatus? = null,
    val detail: String = ""
)

/** Group instruction templates inserted into the Ruang Ngopi composer. */
enum class GroupInstructionPreset(
    val label: String,
    val hint: String,
    val template: String
) {
    RISET(
        label = "Riset",
        hint = "Cari & bandingkan",
        template = "Tugas riset: [topik]. Cari sumber yang relevan, bandingkan temuan terpenting, " +
            "tandai mana yang terverifikasi dan mana yang masih dugaan, lalu tutup dengan rekomendasi singkat."
    ),
    PRODUKSI(
        label = "Produksi",
        hint = "Buat hasil siap pakai",
        template = "Tugas produksi: buat [hasil yang diminta] untuk [tujuan/audiens]. " +
            "Ikuti batasan ini: [batasan]. Kirim hasil akhir yang siap dipakai, bukan hanya rencana."
    ),
    REVIEW(
        label = "Review",
        hint = "Periksa & nilai",
        template = "Tugas review: periksa [materi/hasil] ini. Nilai kelebihan dan kekurangannya, " +
            "tandai kesalahan atau risiko yang harus diperbaiki, lalu beri saran perbaikan yang konkret."
    ),
    UPLOAD(
        label = "Upload",
        hint = "Siapkan unggahan",
        template = "Tugas upload: siapkan [materi] untuk diunggah ke [platform]. " +
            "Lengkapi judul, caption/deskripsi, dan checklist sebelum publish; jangan publish sebelum saya konfirmasi."
    )
}

/** Smart-RAM preset mapping onto the existing warm-WebView/sleep settings. */
enum class SmartRamMode(
    val label: String,
    val hint: String,
    val maxWarmWebViews: Int,
    val sleepDelaySeconds: Int
) {
    HEMAT("Hemat", "1 hangat • tidur 15d", 1, 15),
    SEIMBANG("Seimbang", "2 hangat • tidur 45d", 2, 45),
    PERFORMA("Performa", "4 hangat • tidur 5m", 4, 300);

    companion object {
        fun matching(maxWarmWebViews: Int, sleepDelaySeconds: Int): SmartRamMode? =
            entries.firstOrNull {
                it.maxWarmWebViews == maxWarmWebViews &&
                    it.sleepDelaySeconds == sleepDelaySeconds
            }
    }
}

enum class RamWarningLevel(val label: String) {
    OK("RAM aman"),
    HIGH("RAM mulai penuh"),
    CRITICAL("RAM kritis")
}

fun ramWarningLevel(deviceRamPercent: Int, warmCount: Int, maxWarmWebViews: Int): RamWarningLevel =
    when {
        deviceRamPercent >= 92 -> RamWarningLevel.CRITICAL
        deviceRamPercent >= 82 || (maxWarmWebViews > 0 && warmCount >= maxWarmWebViews && deviceRamPercent >= 75) ->
            RamWarningLevel.HIGH
        else -> RamWarningLevel.OK
    }

/** Scheduled-backup cadence chosen in Settings (persisted preference). */
enum class BackupSchedule(val label: String, val intervalMs: Long) {
    OFF("Mati", 0L),
    DAILY("Harian", 24L * 60L * 60L * 1000L),
    WEEKLY("Mingguan", 7L * 24L * 60L * 60L * 1000L);

    companion object {
        fun fromName(name: String?): BackupSchedule =
            entries.firstOrNull { it.name == name } ?: OFF
    }
}

/** Summary shown before a restore is applied (safe-restore preview). */
@Immutable
data class BackupRestorePreview(
    val accountCount: Int = 0,
    val groupCount: Int = 0,
    val messageCount: Int = 0,
    val appVersion: String = "",
    val exportedAtText: String = "",
    val encrypted: Boolean = false,
    /** 1.9.12: counts only, never cookie values. */
    val sessionAccountCount: Int = 0,
    val sessionCookieCount: Int = 0
)

/** Accessible dark identity palette; tint is derived with low alpha. */
object AccountIdentityColors {
    private val palette = listOf(
        Color(0xFF1B6B3A), Color(0xFF1756A9), Color(0xFF8A3B12),
        Color(0xFF6D28A8), Color(0xFFA4133C), Color(0xFF0F766E),
        Color(0xFF9A3412), Color(0xFF1D4ED8), Color(0xFF7C2D12),
        Color(0xFF166534), Color(0xFF86198F), Color(0xFF0E7490)
    )

    fun forAccount(id: String, label: String): Color {
        val key = id.ifBlank { label }
        var hash = 0
        for (ch in key) hash = hash * 31 + ch.code
        return palette[((hash % palette.size) + palette.size) % palette.size]
    }
}
