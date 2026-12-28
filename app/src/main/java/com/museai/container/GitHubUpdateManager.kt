package com.museai.container

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
data class AppUpdateInfo(
    val latestTag: String,
    val latestVersion: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val releasePageUrl: String,
    /** Nama asset GitHub; spasi dapat ternormalisasi menjadi titik. */
    val assetName: String = "",
    /** URL asset pendamping "<assetName>.sha256", kosong bila tidak ada. */
    val sha256Url: String = "",
    val sha256SizeBytes: Long = 0L,
    /** Digest SHA-256 dari metadata asset GitHub API, kosong bila tidak ada. */
    val expectedSha256: String = "",
    /** True bila SHA-256 bisa diverifikasi (file .sha256 atau digest API). */
    val checksumAvailable: Boolean = false
)

sealed interface UpdateCheckResult {
    data class Available(val info: AppUpdateInfo) : UpdateCheckResult
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

/**
 * Update checker/unduhan APK dari GitHub Releases.
 *
 * Keamanan (fail-closed):
 * - Hanya HTTPS ke host GitHub yang dikenal; redirect dibatasi dan setiap
 *   lompatan divalidasi ulang, jadi tidak bisa downgrade ke HTTP atau
 *   dialihkan ke host lain.
 * - Hanya asset "Warkop Muse <versi> signed.APK" sesuai tag yang
 *   diterima, termasuk bentuk ternormalisasi GitHub
 *   "Warkop.Muse.<versi>.signed.APK", bukan file .apk pertama.
 * - Sebelum installer dibuka, APK diverifikasi: ukuran sama dengan asset
 *   GitHub, SHA-256 sama bila tersedia, package sama, versionCode lebih
 *   baru dari yang terpasang, versionName sama dengan tag, dan sertifikat
 *   signer sama persis dengan aplikasi terpasang.
 * - Unduhan bisa dibatalkan; file parsial (.part) selalu dihapus dan cache
 *   lama tidak pernah dipasang tanpa verifikasi ulang. Pembatalan coroutine
 *   pemanggil juga memutus koneksi HTTP yang sedang memblokir (bukan hanya
 *   berhenti di potongan berikutnya), dan unduhan bersifat single-flight:
 *   panggilan kedua selagi satu unduhan berjalan ditolak, bukan berlomba
 *   menulis file .part yang sama.
 */
object GitHubUpdateManager {
    private const val REPO_OWNER = "Cerminsiji"
    private const val REPO_NAME = "musemulti"
    private const val EXPECTED_PACKAGE = "com.cerminsiji.warkopmuse"
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val RELEASES_PAGE_URL =
        "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest"

    private val ALLOWED_HOSTS = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    private const val MAX_REDIRECTS = 5
    private const val MAX_API_BODY_BYTES = 2 * 1024 * 1024
    private const val MAX_SHA256_BODY_BYTES = 8 * 1024

    /** True selagi satu unduhan update berjalan (single-flight). */
    private val downloadInFlight = AtomicBoolean(false)

    fun isDownloadInProgress(): Boolean = downloadInFlight.get()

    private val TAG_REGEX = Regex("""^v(\d+(?:\.\d+)+)$""")
    private val SHA256_REGEX = Regex("""^[0-9a-fA-F]{64}$""")

    /** Nama asset yang sah: bentuk spasi dan normalisasi titik GitHub. */
    internal fun acceptedAssetNames(version: String): List<String> = listOf(
        "Warkop Muse $version signed.APK",
        "Warkop.Muse.$version.signed.APK"
    )

    // ------------------------------------------------------------------
    // Info aplikasi terpasang
    // ------------------------------------------------------------------

    fun getInstalledVersionName(context: Context): String {
        return runCatching {
            packageInfo(context, 0).versionName?.trim().orEmpty().ifEmpty { "1.0.0" }
        }.getOrDefault("1.0.0")
    }

    fun getInstalledVersionCode(context: Context): Long {
        return runCatching { versionCodeOf(packageInfo(context, 0)) }.getOrDefault(0L)
    }

    fun getSignerSha256(context: Context): String {
        return runCatching {
            signerDigests(packageInfo(context, signingFlags())).firstOrNull() ?: "-"
        }.getOrDefault("-")
    }

    private fun packageInfo(context: Context, flags: Int): PackageInfo {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(flags.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, flags)
        }
    }

    private fun archiveInfo(context: Context, apkFile: File, flags: Int): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.PackageInfoFlags.of(flags.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags)
        }
    }

    /**
     * GET_SIGNING_CERTIFICATES dan PackageInfo.signingInfo baru ada di API 28;
     * minSdk aplikasi 26, jadi API 26-27 memakai GET_SIGNATURES lama.
     */
    @Suppress("DEPRECATION")
    private fun signingFlags(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
    }

    private fun versionCodeOf(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    /** Digest SHA-256 (hex) tiap sertifikat signer pada PackageInfo. */
    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): List<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.toList().orEmpty()
        } else {
            info.signatures?.toList().orEmpty()
        }
        return signatures.map { sha256Hex(it.toByteArray()) }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }

    // ------------------------------------------------------------------
    // HTTP HTTPS-only dengan redirect terbatas
    // ------------------------------------------------------------------

    private fun validateAllowedUrl(raw: String, what: String): URL {
        val url = try {
            URL(raw)
        } catch (e: Exception) {
            error("$what tidak valid")
        }
        require(url.protocol.equals("https", ignoreCase = true)) {
            "$what harus HTTPS, ditolak: ${url.protocol}://${url.host}"
        }
        require(url.host?.lowercase(Locale.ROOT) in ALLOWED_HOSTS) {
            "$what mengarah ke host tidak dikenal (${url.host}); hanya host GitHub yang diterima"
        }
        require(url.userInfo.isNullOrEmpty()) { "$what tidak boleh berisi user-info" }
        require(url.port == -1 || url.port == 443) {
            "$what memakai port tidak standar (${url.port})"
        }
        return url
    }

    /**
     * Membuka koneksi GET mengikuti redirect manual maksimal [MAX_REDIRECTS]
     * kali. Setiap URL (awal dan tiap Location, termasuk relatif) divalidasi
     * HTTPS + host GitHub, sehingga downgrade HTTP/host asing selalu ditolak.
     * Pemanggil wajib disconnect() koneksi yang dikembalikan.
     */
    private suspend fun openFollowingRedirects(
        initialUrl: String,
        what: String,
        accept: String,
        userAgent: String
    ): HttpURLConnection {
        var current = validateAllowedUrl(initialUrl, what)
        var redirects = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val conn = (current.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12000
                readTimeout = 20000
                instanceFollowRedirects = false
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", userAgent)
            }
            // Blokir di responseCode()/read() tidak berhenti hanya karena
            // coroutine dibatalkan; putus koneksinya agar pembatalan
            // benar-benar menghentikan unduhan saat itu juga.
            val cancelHandle = currentCoroutineContext()[
                Job
            ]?.invokeOnCompletion { cause -> if (cause is CancellationException) runCatching { conn.disconnect() } }
            val code = try {
                conn.responseCode
            } catch (e: Exception) {
                conn.disconnect()
                // Disconnect akibat pembatalan muncul sebagai IOException;
                // kembalikan sebagai CancellationException agar pemanggil
                // tidak menganggapnya kegagalan unduhan biasa.
                currentCoroutineContext().ensureActive()
                throw e
            } finally {
                cancelHandle?.dispose()
            }
            if (code !in REDIRECT_CODES) return conn

            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (location.isNullOrBlank()) error("Redirect $what tidak memiliki tujuan")
            redirects++
            if (redirects > MAX_REDIRECTS) {
                error("Terlalu banyak redirect saat membuka $what (maksimal $MAX_REDIRECTS)")
            }
            // URL relatif diselesaikan terhadap URL saat ini, lalu divalidasi
            // ulang penuh: skema harus tetap HTTPS dan host tetap GitHub.
            current = validateAllowedUrl(URL(current, location).toString(), what)
        }
    }

    private suspend fun readBodyLimited(
        conn: HttpURLConnection,
        maxBytes: Int,
        what: String
    ): ByteArray {
        val cancelHandle = currentCoroutineContext()[
            Job
        ]?.invokeOnCompletion { cause -> if (cause is CancellationException) runCatching { conn.disconnect() } }
        try {
        conn.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read == -1) break
                if (out.size() + read > maxBytes) error("$what terlalu besar, ditolak")
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            throw e
        } finally {
            cancelHandle?.dispose()
        }
    }

    // ------------------------------------------------------------------
    // Cek update
    // ------------------------------------------------------------------

    suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult {
        return try {
            withContext(Dispatchers.IO) { checkForUpdateBlocking(currentVersion) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Gagal terhubung ke GitHub")
        }
    }

    private suspend fun checkForUpdateBlocking(currentVersion: String): UpdateCheckResult {
        val conn = openFollowingRedirects(
            initialUrl = LATEST_RELEASE_API,
            what = "URL API GitHub",
            accept = "application/vnd.github+json",
            userAgent = "WarkopMuse-Android/$currentVersion"
        )
        try {
            when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_NOT_FOUND -> return UpdateCheckResult.Error(
                    "Belum ada GitHub Release Warkop Muse di $REPO_OWNER/$REPO_NAME. " +
                        "Auto-update belum aktif sampai Release latest bertanda tangan " +
                        "persisten diterbitkan."
                )
                !in 200..299 -> return UpdateCheckResult.Error(
                    "GitHub merespons HTTP $code saat memeriksa update"
                )
            }

            val body = readBodyLimited(conn, MAX_API_BODY_BYTES, "Respons API GitHub")
                .toString(Charsets.UTF_8)
            val json = JSONObject(body)

            if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                return UpdateCheckResult.Error(
                    "Rilis latest GitHub masih draft/prerelease, belum ditawarkan sebagai update"
                )
            }

            val tag = json.optString("tag_name", "").trim()
            val tagMatch = TAG_REGEX.matchEntire(tag)
                ?: return UpdateCheckResult.Error(
                    "Tag rilis \"$tag\" tidak berformat v<versi> (contoh v1.7.1), update ditolak"
                )
            val latestVersion = tagMatch.groupValues[1]

            if (!isNewerVersion(latestVersion, currentVersion)) {
                return UpdateCheckResult.UpToDate(currentVersion)
            }

            // GitHub menormalisasi spasi nama asset Release menjadi titik.
            // Terima hanya pasangan APK/.sha256 dari salah satu bentuk sah.
            val acceptedNames = acceptedAssetNames(latestVersion)
            val assetsByName = mutableMapOf<String, JSONObject>()
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val item = assets.optJSONObject(i) ?: continue
                    val name = item.optString("name", "")
                    if (name in acceptedNames || acceptedNames.any { name == "$it.sha256" }) {
                        assetsByName[name] = item
                    }
                }
            }
            // Bentuk titik adalah yang benar-benar disimpan GitHub; bentuk
            // spasi dipertahankan untuk rilis/asset lama yang belum ternormalisasi.
            val assetName = acceptedNames.lastOrNull { assetsByName.containsKey(it) }
                ?: acceptedNames.first()
            val apkAsset = assetsByName[assetName]
            val shaAsset = assetsByName["$assetName.sha256"]
            val apkUrl = apkAsset?.optString("browser_download_url", "")?.trim().orEmpty()
            val apkSize = apkAsset?.optLong("size", 0L) ?: 0L
            val digest = apkAsset?.optString("digest", "")?.trim()
                ?.removePrefix("sha256:").orEmpty()
            val apiDigest = if (SHA256_REGEX.matches(digest)) {
                digest.lowercase(Locale.ROOT)
            } else ""
            val sha256Url = shaAsset?.optString("browser_download_url", "")?.trim().orEmpty()
            val sha256Size = shaAsset?.optLong("size", 0L) ?: 0L

            if (apkUrl.isEmpty()) {
                return UpdateCheckResult.Error(
                    "Rilis $tag tidak berisi asset sah " +
                        acceptedNames.joinToString(" atau ") { "\"$it\"" } +
                        "; file APK lain tidak ditawarkan sebagai update"
                )
            }
            if (apkSize <= 0L) {
                return UpdateCheckResult.Error(
                    "Ukuran asset \"$assetName\" di rilis $tag tidak valid, update ditolak"
                )
            }
            // Validasi awal URL asset; redirect-nya divalidasi lagi saat unduh.
            validateAllowedUrl(apkUrl, "URL unduhan APK")
            if (sha256Url.isNotEmpty()) {
                validateAllowedUrl(sha256Url, "URL file .sha256")
            }

            val checksumAvailable = sha256Url.isNotEmpty() || apiDigest.isNotEmpty()
            val title = json.optString("name", "").trim().ifEmpty { "Warkop Muse $tag" }
            var notes = json.optString("body", "").trim()
            if (!checksumAvailable) {
                val honestyNote = "Catatan: rilis ini tidak menyediakan file .sha256, " +
                    "jadi checksum tidak bisa diverifikasi. APK tetap diverifikasi " +
                    "(ukuran, package, versionCode, versionName, dan tanda tangan) " +
                    "sebelum ditawarkan untuk dipasang."
                notes = if (notes.isEmpty()) honestyNote else "$notes\n\n$honestyNote"
            }

            val htmlUrl = json.optString("html_url", "").trim()
            val releasePageUrl = runCatching {
                val parsed = validateAllowedUrl(htmlUrl, "URL halaman rilis")
                require(parsed.host.equals("github.com", ignoreCase = true))
                htmlUrl
            }.getOrDefault(RELEASES_PAGE_URL)

            return UpdateCheckResult.Available(
                AppUpdateInfo(
                    latestTag = tag,
                    latestVersion = latestVersion,
                    releaseTitle = title,
                    releaseNotes = notes,
                    apkUrl = apkUrl,
                    apkSizeBytes = apkSize,
                    releasePageUrl = releasePageUrl,
                    assetName = assetName,
                    sha256Url = sha256Url,
                    sha256SizeBytes = sha256Size,
                    expectedSha256 = apiDigest,
                    checksumAvailable = checksumAvailable
                )
            )
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------------
    // Unduh + verifikasi
    // ------------------------------------------------------------------

    /**
     * Mengunduh APK update ke cache, memverifikasinya, dan hanya
     * mengembalikan file final bila semua pemeriksaan lolos. Bisa dibatalkan
     * lewat pembatalan coroutine pemanggil; file parsial selalu dihapus.
     */
    suspend fun downloadApk(
        context: Context,
        info: AppUpdateInfo,
        onProgress: (Int) -> Unit
    ): Result<File> {
        if (!downloadInFlight.compareAndSet(false, true)) {
            return Result.failure(
                IllegalStateException(
                    "Unduhan update lain sedang berjalan; tunggu selesai atau batalkan dulu"
                )
            )
        }
        try {
            return downloadApkSingleFlight(context, info, onProgress)
        } finally {
            downloadInFlight.set(false)
        }
    }

    private suspend fun downloadApkSingleFlight(
        context: Context,
        info: AppUpdateInfo,
        onProgress: (Int) -> Unit
    ): Result<File> {
        val acceptedNames = acceptedAssetNames(info.latestVersion)
        if (info.assetName.isNotEmpty() && info.assetName !in acceptedNames) {
            return Result.failure(
                IllegalStateException(
                    "Nama asset \"${info.assetName}\" tidak sesuai pola " +
                        acceptedNames.joinToString(" atau ")
                )
            )
        }
        // Nama file lokal selalu bentuk spasi yang diminta Fatih.
        val expectedAssetName = acceptedNames.first()
        val updatesDir = File(context.cacheDir, "updates")
        val partFile = File(updatesDir, "$expectedAssetName.part")
        val finalFile = File(updatesDir, expectedAssetName)
        return try {
            val verified = withContext(Dispatchers.IO) {
                updatesDir.mkdirs()
                // Cache lama tidak boleh ikut terpasang: bersihkan dulu.
                updatesDir.listFiles()?.forEach { it.delete() }

                val expectedSha256 = resolveExpectedSha256(info, expectedAssetName)
                downloadToPartFile(info, partFile, onProgress)
                verifyDownloadedApk(context, partFile, info, expectedSha256)

                // Jangan promosikan .part menjadi file final bila pemanggil
                // sudah membatalkan selagi verifikasi berjalan.
                currentCoroutineContext().ensureActive()
                if (!partFile.renameTo(finalFile)) {
                    error("Gagal menyiapkan file APK hasil unduhan")
                }
                withContext(Dispatchers.Main) { onProgress(100) }
                finalFile
            }
            Result.success(verified)
        } catch (e: CancellationException) {
            partFile.delete()
            finalFile.delete()
            throw e
        } catch (e: Exception) {
            partFile.delete()
            finalFile.delete()
            Result.failure(e)
        }
    }

    /**
     * SHA-256 yang diharapkan: dari file .sha256 pendamping bila ada
     * (fail-closed bila file itu rusak/tidak cocok), else digest metadata
     * API, else null (checksum tidak tersedia; verifikasi APK tetap jalan).
     */
    private suspend fun resolveExpectedSha256(
        info: AppUpdateInfo,
        assetName: String
    ): String? {
        if (info.sha256Url.isBlank()) {
            return info.expectedSha256.takeIf { SHA256_REGEX.matches(it) }
                ?.lowercase(Locale.ROOT)
        }
        val conn = openFollowingRedirects(
            initialUrl = info.sha256Url,
            what = "URL file .sha256",
            accept = "text/plain, application/octet-stream",
            userAgent = "WarkopMuse-Android/${info.latestVersion}"
        )
        try {
            if (conn.responseCode !in 200..299) {
                error("Gagal mengunduh file .sha256 (HTTP ${conn.responseCode})")
            }
            val text = readBodyLimited(conn, MAX_SHA256_BODY_BYTES, "File .sha256")
                .toString(Charsets.UTF_8).trim()
            val hash = text.split(Regex("""\s+""")).firstOrNull().orEmpty()
            if (!SHA256_REGEX.matches(hash)) {
                error("Isi file .sha256 tidak valid, update ditolak")
            }
            // Sisa teks setelah hash adalah nama file (boleh berawalan path
            // dan/atau '*'); basename-nya harus asset yang sedang diunduh.
            val remainder = text.removePrefix(hash).trim().removePrefix("*").trim()
            if (remainder.isNotEmpty()) {
                val namedFile = remainder.substringAfterLast('/')
                val acceptedShaNames = setOf(assetName, assetName.replace(" ", "."))
                if (namedFile !in acceptedShaNames) {
                    error(
                        "File .sha256 menyebut \"$namedFile\", bukan \"$assetName\"; " +
                            "update ditolak"
                    )
                }
            }
            return hash.lowercase(Locale.ROOT)
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun downloadToPartFile(
        info: AppUpdateInfo,
        partFile: File,
        onProgress: (Int) -> Unit
    ) {
        if (info.apkSizeBytes <= 0L) {
            error("Ukuran asset update tidak valid, unduhan ditolak")
        }
        val conn = openFollowingRedirects(
            initialUrl = info.apkUrl,
            what = "URL unduhan APK",
            accept = "application/octet-stream",
            userAgent = "WarkopMuse-Android/${info.latestVersion}"
        )
        try {
            if (conn.responseCode !in 200..299) {
                error("Gagal mengunduh APK (HTTP ${conn.responseCode})")
            }
            var downloaded = 0L
            var lastPct = -1
            val cancelHandle = currentCoroutineContext()[
                Job
            ]?.invokeOnCompletion { cause -> if (cause is CancellationException) runCatching { conn.disconnect() } }
            try {
            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        downloaded += read
                        if (downloaded > info.apkSizeBytes) {
                            error(
                                "Unduhan melebihi ukuran asset GitHub " +
                                    "(${info.apkSizeBytes} byte), file dibuang"
                            )
                        }
                        output.write(buffer, 0, read)
                        // 100% hanya setelah verifikasi lolos.
                        val pct = ((downloaded * 100L) / info.apkSizeBytes)
                            .toInt().coerceIn(0, 99)
                        if (pct != lastPct) {
                            lastPct = pct
                            withContext(Dispatchers.Main) { onProgress(pct) }
                        }
                    }
                }
            }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                throw e
            } finally {
                cancelHandle?.dispose()
            }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        info: AppUpdateInfo,
        expectedSha256: String?
    ) {
        if (apkFile.length() != info.apkSizeBytes) {
            error(
                "Ukuran APK terunduh (${apkFile.length()} byte) tidak sama dengan " +
                    "asset GitHub (${info.apkSizeBytes} byte), file dibuang"
            )
        }
        if (expectedSha256 != null) {
            val actual = sha256Hex(apkFile)
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                error("SHA-256 APK tidak cocok dengan file .sha256 rilis, file dibuang")
            }
        }
        verifyArchive(context, apkFile, expectedVersionName = info.latestVersion)
    }

    private suspend fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Verifikasi APK arsip terhadap aplikasi terpasang. Melempar
     * IllegalStateException berpesan jelas bila ada yang tidak cocok:
     * package, versionCode harus lebih baru, versionName (bila diharapkan)
     * sama persis, dan himpunan sertifikat signer sama persis.
     */
    private fun verifyArchive(
        context: Context,
        apkFile: File,
        expectedVersionName: String?
    ) {
        if (!apkFile.isFile || apkFile.length() == 0L) {
            error("File APK update tidak ditemukan atau kosong")
        }
        val archive = archiveInfo(context, apkFile, signingFlags())
            ?: error("File hasil unduhan bukan APK yang valid, file dibuang")

        if (archive.packageName != EXPECTED_PACKAGE ||
            archive.packageName != context.packageName
        ) {
            error(
                "Package APK (${archive.packageName}) bukan $EXPECTED_PACKAGE, file dibuang"
            )
        }

        val installed = packageInfo(context, signingFlags())
        val archiveCode = versionCodeOf(archive)
        val installedCode = versionCodeOf(installed)
        if (archiveCode <= installedCode) {
            error(
                "versionCode APK ($archiveCode) tidak lebih baru dari yang " +
                    "terpasang ($installedCode), file dibuang"
            )
        }

        if (expectedVersionName != null &&
            archive.versionName?.trim() != expectedVersionName
        ) {
            error(
                "versionName APK (${archive.versionName}) tidak cocok dengan " +
                    "tag rilis v$expectedVersionName, file dibuang"
            )
        }

        val archiveSigners = signerDigests(archive).toSet()
        val installedSigners = signerDigests(installed).toSet()
        if (archiveSigners.isEmpty() || installedSigners.isEmpty()) {
            error("Tanda tangan APK tidak terbaca, file dibuang")
        }
        if (archiveSigners != installedSigners) {
            error(
                "Sertifikat signer APK berbeda dari aplikasi terpasang, file dibuang. " +
                    "Update hanya diterima dari keystore persisten yang sama."
            )
        }
    }

    // ------------------------------------------------------------------
    // Pasang
    // ------------------------------------------------------------------

    fun installApk(context: Context, apkFile: File): Boolean {
        // Verifikasi ulang di sini juga: file cache lama yang tidak cocok
        // (package/versionCode/signer) tidak pernah sampai ke installer.
        val problem = runCatching {
            verifyArchive(context, apkFile, expectedVersionName = null)
            null
        }.getOrElse { it.message ?: "APK tidak lolos verifikasi" }
        if (problem != null) {
            Toast.makeText(
                context,
                "APK update ditolak: $problem",
                Toast.LENGTH_LONG
            ).show()
            deleteIfInUpdateCache(context, apkFile)
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            Toast.makeText(
                context,
                "Aktifkan 'Izinkan dari sumber ini' untuk Warkop Muse, lalu tekan Pasang lagi.",
                Toast.LENGTH_LONG
            ).show()
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settingsIntent) }
            return false
        }

        return runCatching {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            true
        }.onFailure {
            Toast.makeText(context, "Tidak dapat membuka installer Android", Toast.LENGTH_SHORT)
                .show()
        }.getOrDefault(false)
    }

    private fun deleteIfInUpdateCache(context: Context, apkFile: File) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").canonicalFile
            val target = apkFile.canonicalFile
            if (target.path.startsWith(updatesDir.path + File.separator)) {
                target.delete()
            }
        }
    }

    // ------------------------------------------------------------------
    // Perbandingan versi
    // ------------------------------------------------------------------

    private fun extractNumericVersion(raw: String): String {
        val match = Regex("""(\d+(?:\.\d+)*)""").find(raw)
        return match?.groupValues?.getOrNull(1) ?: raw.trimStart('v', 'V')
    }

    internal fun isNewerVersion(latest: String, current: String): Boolean {
        val latestParts = extractNumericVersion(latest).split(".").map { it.toIntOrNull() ?: 0 }
        val currentParts = extractNumericVersion(current).split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }
}
