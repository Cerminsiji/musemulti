package com.museai.container

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import androidx.webkit.WebViewCompat
import com.museai.container.ui.HomeTelemetry
import com.museai.container.ui.MuseAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TelemetryCollector(context: Context) {
    // Application context only: holding an Activity here would leak it for
    // as long as the collector lives.
    private val appContext: Context = context.applicationContext

    /** IO-dispatcher variant: storage sizing walks the filesystem. */
    suspend fun collectLocalSnapshotAsync(
        multiProfileSupported: Boolean,
        warmWebViewCount: Int,
        cookieProfileCount: Int,
        previous: HomeTelemetry
    ): HomeTelemetry = withContext(Dispatchers.IO) {
        collectLocalSnapshot(
            multiProfileSupported, warmWebViewCount, cookieProfileCount, previous
        )
    }

    fun collectLocalSnapshot(
        multiProfileSupported: Boolean,
        warmWebViewCount: Int,
        cookieProfileCount: Int,
        previous: HomeTelemetry
    ): HomeTelemetry {
        val runtime = Runtime.getRuntime()
        val heapUsedMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)).toInt()
        val heapMaxMb = (runtime.maxMemory() / (1024 * 1024)).toInt().coerceAtLeast(1)

        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalRamBytes = memInfo.totalMem.coerceAtLeast(1L)
        val usedRamBytes = (totalRamBytes - memInfo.availMem).coerceAtLeast(0L)
        val totalRamGb = totalRamBytes / (1024f * 1024f * 1024f)
        val usedRamGb = usedRamBytes / (1024f * 1024f * 1024f)
        val ramPercent = ((usedRamBytes * 100L) / totalRamBytes).toInt().coerceIn(0, 100)

        val storageBytes = calculateAppWebDataSize()
        val freeGb = runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            stat.availableBytes / (1024f * 1024f * 1024f)
        }.getOrDefault(0f)

        val webViewVersion = runCatching {
            WebViewCompat.getCurrentWebViewPackage(appContext)?.versionName ?: "System WebView"
        }.getOrDefault("System WebView")

        return previous.copy(
            appHeapUsedMb = heapUsedMb,
            appHeapMaxMb = heapMaxMb,
            deviceRamUsedGb = usedRamGb,
            deviceRamTotalGb = totalRamGb,
            deviceRamPercent = ramPercent,
            profileStorageBytes = storageBytes,
            deviceFreeGb = freeGb,
            webViewVersion = webViewVersion,
            multiProfileSupported = multiProfileSupported,
            warmWebViewCount = warmWebViewCount,
            cookieProfileCount = cookieProfileCount,
            lastUpdatedText = formatNow()
        )
    }

    suspend fun probeMuseEndpoint(current: HomeTelemetry): HomeTelemetry = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        var online = false
        var statusCode: Int? = null
        var latencyMs: Long? = null

        runCatching {
            val url = URL(MuseAccount.MUSE_BASE_URL)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 4500
                readTimeout = 4500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "WarkopMuseContainer/1.0")
            }
            try {
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_BAD_METHOD || code == HttpURLConnection.HTTP_NOT_IMPLEMENTED) {
                    val getConn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 4500
                        readTimeout = 4500
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "WarkopMuseContainer/1.0")
                        setRequestProperty("Range", "bytes=0-0")
                    }
                    try {
                        val getCode = getConn.responseCode
                        statusCode = getCode
                        online = getCode in 200..499
                    } finally {
                        getConn.disconnect()
                    }
                } else {
                    statusCode = code
                    online = code in 200..499
                }
                latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            } finally {
                conn.disconnect()
            }
        }

        current.copy(
            museOnline = online,
            museLatencyMs = latencyMs,
            museHttpStatus = statusCode,
            isProbing = false,
            lastUpdatedText = formatNow()
        )
    }

    private fun calculateAppWebDataSize(): Long {
        val dataDir = appContext.applicationInfo.dataDir?.let(::File)
        val webViewDirs = dataDir
            ?.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("app_webview") }
            .orEmpty()
        val candidates = webViewDirs + listOf(appContext.cacheDir, appContext.filesDir)
        // Shared visited-set: overlapping candidates (cache/files inside
        // the data dir) are never double-counted.
        val visited = mutableSetOf<String>()
        val budget = intArrayOf(MAX_STORAGE_SCAN_ENTRIES)
        return candidates.sumOf { dirSize(it, visited, budget, depth = 0) }
    }

    /**
     * Bounded recursive sizing: depth/entry caps and canonical-path
     * visited set, so symlink cycles or huge profile trees cannot hang
     * telemetry. The result is an estimate once a cap is hit.
     */
    private fun dirSize(
        file: File,
        visited: MutableSet<String>,
        budget: IntArray,
        depth: Int
    ): Long {
        if (depth > MAX_STORAGE_SCAN_DEPTH || budget[0] <= 0) return 0L
        val canonical = runCatching { file.canonicalPath }.getOrNull() ?: return 0L
        if (!visited.add(canonical)) return 0L
        budget[0]--
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        val children = file.listFiles() ?: return 0L
        var total = 0L
        for (child in children) {
            if (budget[0] <= 0) break
            total += dirSize(child, visited, budget, depth + 1)
        }
        return total
    }

    private companion object {
        const val MAX_STORAGE_SCAN_DEPTH = 12
        const val MAX_STORAGE_SCAN_ENTRIES = 20_000
    }

    private fun formatNow(): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        return fmt.format(Date())
    }
}
