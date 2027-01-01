package com.museai.container

import android.content.Context
import android.util.Log
import java.io.File
import java.security.MessageDigest

/** One isolated startup failure, shown in human language in recovery UI. */
internal data class StartupIssue(
    val stage: String,
    val message: String,
    val atEpochMs: Long = System.currentTimeMillis()
)

/**
 * 1.9.14 safe-startup helpers.
 *
 * Startup is split into isolated stages: an optional feature (TTS,
 * telemetry, update checker, wake lease, notification intent) may fail
 * without taking the account UI down with it. Failures are recorded in a
 * small local log the owner can copy. The log is redacted before it is
 * written: cookies, passwords, passphrases, tokens and Authorization
 * values never reach disk, clipboard, or chat.
 */
internal object SafeStartupPolicy {
    private val secretPatterns = listOf(
        Regex("(?i)(cookie|set-cookie)\\s*[:=]\\s*[^\\s;,]+"),
        Regex("(?i)(password|passphrase|token|secret|api[_-]?key)\\s*[:=]\\s*\\S+"),
        Regex("(?i)authorization\\s*[:=]\\s*\\S+(?:\\s+\\S+)?"),
        Regex("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+"),
        Regex("(?i)(session|auth)[A-Za-z0-9_-]*\\s*=\\s*[^\\s;,]+")
    )

    fun redact(raw: String?): String {
        var text = (raw ?: "").replace(Regex("[\\r\\n\\t]+"), " ").trim()
        secretPatterns.forEach { pattern ->
            text = pattern.replace(text) { match ->
                val head = match.value.substringBefore('=')
                    .substringBefore(':').trim()
                if (head.isBlank() || head.length > 32) "[tersembunyi]"
                else "$head=[tersembunyi]"
            }
        }
        return text.take(500).ifBlank { "tanpa detail" }
    }

    fun issueLine(issue: StartupIssue): String =
        "${issue.atEpochMs} • ${redact(issue.stage)} • ${redact(issue.message)}"

    fun humanMessage(stage: String): String = when (stage) {
        "tts" -> "Suara bacaan (TTS) dimatikan sementara; aplikasi tetap dibuka."
        "telemetri" -> "Info perangkat tidak terbaca; daftar akun tetap dibuka."
        "update" -> "Pemeriksaan update dilewati; aplikasi tetap dibuka."
        "papan" -> "Sebagian data Papan Kerja tidak terbaca dan dikarantina; data lain tetap aman."
        "grup" -> "Ruang Ngopi belum bisa disiapkan; daftar akun tetap dibuka."
        "notifikasi" -> "Tujuan notifikasi dilewati; aplikasi dibuka di daftar akun."
        "wake" -> "Bangun bergilir ditunda; akun luar grup tetap tidur."
        else -> "Sebagian fitur startup dilewati agar aplikasi tetap terbuka."
    }
}

/**
 * v2.0.0 popup acknowledgement.
 *
 * Closing "Mode aman startup" acknowledges the exact issue set for the
 * installed version. Republishing the same issues (tab switch, resume,
 * deferred startup, reopening the app) must not resurrect the popup.
 * A new stage/message, or the same issue on a new app version, is a
 * different key and may be shown once again. The recovery log itself is
 * never deleted by acknowledgement; Fatih can still open/copy it from
 * diagnostics.
 */
internal object StartupRecoveryAckPolicy {
    fun issueKey(issue: StartupIssue, versionName: String): String {
        val normalized = listOf(
            versionName.trim(),
            issue.stage.trim().lowercase(),
            SafeStartupPolicy.redact(issue.message)
                .lowercase()
                .replace(Regex("\\s+"), " ")
                .trim()
        ).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun unacknowledged(
        issues: List<StartupIssue>,
        versionName: String,
        acknowledgedKeys: Set<String>
    ): List<StartupIssue> = issues
        .distinctBy { issueKey(it, versionName) }
        .filter { issueKey(it, versionName) !in acknowledgedKeys }

    fun shouldShow(
        issues: List<StartupIssue>,
        versionName: String,
        acknowledgedKeys: Set<String>
    ): Boolean = unacknowledged(issues, versionName, acknowledgedKeys)
        .isNotEmpty()

    fun acknowledge(
        issues: List<StartupIssue>,
        versionName: String,
        acknowledgedKeys: Set<String>
    ): Set<String> = (acknowledgedKeys +
        issues.map { issueKey(it, versionName) }).toList().takeLast(MAX_KEYS).toSet()

    private const val MAX_KEYS = 100
}

/** Persistent acknowledgement keys; hashes only, no issue text/secrets. */
internal class StartupRecoveryAckStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): Set<String> = runCatching {
        prefs.getStringSet(KEY_ACKED, emptySet())?.toSet() ?: emptySet()
    }.getOrDefault(emptySet())

    fun save(keys: Set<String>) {
        runCatching {
            prefs.edit()
                .putStringSet(KEY_ACKED, keys.toList().takeLast(100).toSet())
                .apply()
        }
    }

    private companion object {
        const val PREFS_NAME = "startup_recovery_ack"
        const val KEY_ACKED = "acknowledged_issue_keys"
    }
}

internal class StartupCrashLog(context: Context) {
    private val file = File(context.applicationContext.filesDir, "startup-recovery.log")

    @Synchronized
    fun record(issue: StartupIssue) {
        runCatching {
            file.parentFile?.mkdirs()
            val previous = if (file.isFile) file.readText() else ""
            val lines = (previous.lineSequence().filter { it.isNotBlank() }.toList() +
                SafeStartupPolicy.issueLine(issue)).takeLast(MAX_LINES)
            file.writeText(lines.joinToString("\n") + "\n")
        }
    }

    @Synchronized
    fun recordThrowable(stage: String, error: Throwable) {
        record(
            StartupIssue(
                stage = stage,
                message = "${error.javaClass.simpleName}: " +
                    SafeStartupPolicy.redact(error.message)
            )
        )
    }

    @Synchronized
    fun read(): String = runCatching {
        if (file.isFile) file.readText().trim() else ""
    }.getOrDefault("")

    @Synchronized
    fun clear() {
        runCatching { if (file.exists()) file.delete() }
    }

    private companion object { const val MAX_LINES = 40 }
}

/** Run one startup stage in isolation; failure becomes a recorded issue. */
internal inline fun <T> safeStartupStage(
    stage: String,
    issues: MutableList<StartupIssue>,
    log: StartupCrashLog?,
    fallback: () -> T,
    block: () -> T
): T = try {
    block()
} catch (error: Throwable) {
    if (error is VirtualMachineError || error is ThreadDeath) throw error
    val issue = StartupIssue(
        stage = stage,
        message = "${error.javaClass.simpleName}: " +
            SafeStartupPolicy.redact(error.message)
    )
    issues += issue
    log?.record(issue)
    runCatching { Log.w("WarkopMuseStartup", "Stage $stage isolated: ${issue.message}") }
    fallback()
}
