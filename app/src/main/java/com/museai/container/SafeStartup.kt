package com.museai.container

import android.content.Context
import android.util.Log
import java.io.File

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
