package com.museai.container

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.museai.container.ui.AccentPreset
import com.museai.container.ui.AccountStatus
import com.museai.container.ui.AvatarIconPreset
import com.museai.container.ui.DailyActivityPoint
import com.museai.container.ui.MuseAccount
import com.museai.container.ui.MuseUsageQuota
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

class AccountRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadAccounts(): List<MuseAccount> {
        if (!prefs.contains(KEY_ACCOUNTS)) {
            val initial = listOf(
                MuseAccount(
                    id = "muse_profile_1",
                    label = "Muse 1",
                    status = AccountStatus.NEW,
                    accentId = AccentPreset.TEAL.id,
                    lastOpenedText = "Belum dibuka"
                )
            )
            saveAccounts(initial)
            return initial
        }

        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        val parsed = runCatching {
            val array = JSONArray(raw)
            val seenIds = mutableSetOf<String>()
            val seenLabels = mutableSetOf<String>()
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    // Skip invalid/duplicate ids instead of failing the
                    // whole load or creating ambiguous accounts.
                    if (!id.matches(ACCOUNT_ID_REGEX) || !seenIds.add(id)) continue
                    var label = cleanLabel(obj.optString("label", ""))
                    if (label.isBlank()) continue
                    var suffix = 2
                    val baseLabel = label
                    while (!seenLabels.add(label.lowercase(Locale.ROOT))) {
                        label = "$baseLabel ${suffix++}"
                    }
                    val statusName = obj.optString("status", AccountStatus.NEW.name)
                    val status = AccountStatus.entries.firstOrNull { it.name == statusName }
                        ?: AccountStatus.NEW
                    add(
                        MuseAccount(
                            id = id,
                            label = label,
                            status = status,
                            accentId = validAccentId(
                                obj.optString("accentId", AccentPreset.ORANGE.id)
                            ),
                            avatarPath = obj.optString("avatarPath", "")
                                .takeIf { it.isNotBlank() && isOwnAvatarFile(it) },
                            avatarIconId = validAvatarIconId(
                                obj.optString("avatarIconId", AvatarIconPreset.INITIALS.id)
                            ),
                            lastOpenedText = obj.optString("lastOpenedText", "Belum dibuka").take(80),
                            targetUrl = sanitizeTargetUrl(
                                obj.optString("targetUrl", MuseAccount.MUSE_BASE_URL)
                            ),
                            openCount = obj.optInt("openCount", 0).coerceAtLeast(0),
                            totalSessionSeconds = obj.optLong("totalSessionSeconds", 0L).coerceAtLeast(0L),
                            lastOpenedEpochMs = obj.optLong("lastOpenedEpochMs", 0L).coerceAtLeast(0L),
                            detectedName = obj.optString("detectedName", "").takeIf { it.isNotBlank() },
                            vmState = obj.optString("vmState", "").takeIf { it.isNotBlank() },
                            vmName = obj.optString("vmName", "").takeIf { it.isNotBlank() },
                            sessionExpired = obj.optBoolean("sessionExpired", false),
                            unreadCount = obj.optInt("unreadCount", 0).coerceAtLeast(0),
                            pendingApprovalsCount = obj.optInt("pendingApprovalsCount", 0).coerceAtLeast(0),
                            isPinned = obj.optBoolean("isPinned", false),
                            sortOrder = obj.optInt("sortOrder", 0).coerceIn(0, 10_000),
                            scheduledTasks = obj.optJSONArray("scheduledTasks")?.let { arr ->
                                buildList(arr.length()) {
                                    for (j in 0 until minOf(arr.length(), 50)) {
                                        val item = arr.optString(j, "").trim().take(200)
                                        if (item.isNotEmpty()) add(item)
                                    }
                                }
                            } ?: emptyList(),
                            usageQuota = obj.optJSONObject("usageQuota")?.let { q ->
                                MuseUsageQuota(
                                    planName = q.optString("planName", ""),
                                    weeklyUsedPercent = if (q.has("weeklyUsedPercent") && !q.isNull("weeklyUsedPercent")) {
                                        q.optInt("weeklyUsedPercent").coerceIn(0, 100)
                                    } else {
                                        null
                                    },
                                    weeklyResetText = q.optString("weeklyResetText", ""),
                                    additionalUsedPercent = if (q.has("additionalUsedPercent") && !q.isNull("additionalUsedPercent")) {
                                        q.optInt("additionalUsedPercent").coerceIn(0, 100)
                                    } else {
                                        null
                                    },
                                    additionalLeftText = q.optString("additionalLeftText", ""),
                                    additionalPermanent = q.optBoolean("additionalPermanent", false),
                                    syncedAtEpochMs = q.optLong("syncedAtEpochMs", 0L),
                                    syncedAtText = q.optString("syncedAtText", "")
                                )
                            }
                        )
                    )
                }
            }
        }
        return parsed.getOrElse {
            // Corrupt accounts JSON: quarantine the exact raw value so a
            // later saveAccounts cannot silently overwrite the only copy.
            if (prefs.getString(KEY_ACCOUNTS_QUARANTINE, null) != raw) {
                prefs.edit()
                    .putString(KEY_ACCOUNTS_QUARANTINE, raw)
                    .putLong(KEY_ACCOUNTS_QUARANTINE_AT, System.currentTimeMillis())
                    .commit()
            }
            emptyList()
        }
    }

    fun saveAccounts(accounts: List<MuseAccount>) {
        val array = JSONArray()
        accounts.distinctBy { it.id }.forEach { account ->
            array.put(
                JSONObject().apply {
                    put("id", account.id)
                    put("label", account.label)
                    put("status", account.status.name)
                    put("accentId", account.accentId)
                    if (!account.avatarPath.isNullOrBlank()) {
                        put("avatarPath", account.avatarPath)
                    }
                    put("avatarIconId", account.avatarIconId)
                    put("lastOpenedText", account.lastOpenedText)
                    put("targetUrl", sanitizeTargetUrl(account.targetUrl))
                    put("openCount", account.openCount)
                    put("totalSessionSeconds", account.totalSessionSeconds)
                    put("lastOpenedEpochMs", account.lastOpenedEpochMs)
                    if (!account.detectedName.isNullOrBlank()) {
                        put("detectedName", account.detectedName)
                    }
                    if (!account.vmState.isNullOrBlank()) {
                        put("vmState", account.vmState)
                    }
                    if (!account.vmName.isNullOrBlank()) {
                        put("vmName", account.vmName)
                    }
                    put("sessionExpired", account.sessionExpired)
                    put("unreadCount", account.unreadCount)
                    put("pendingApprovalsCount", account.pendingApprovalsCount)
                    put("isPinned", account.isPinned)
                    put("sortOrder", account.sortOrder)
                    if (account.scheduledTasks.isNotEmpty()) {
                        put("scheduledTasks", JSONArray(account.scheduledTasks))
                    }
                    account.usageQuota?.let { quota ->
                        put(
                            "usageQuota",
                            JSONObject().apply {
                                put("planName", quota.planName)
                                if (quota.weeklyUsedPercent != null) {
                                    put("weeklyUsedPercent", quota.weeklyUsedPercent)
                                }
                                put("weeklyResetText", quota.weeklyResetText)
                                if (quota.additionalUsedPercent != null) {
                                    put("additionalUsedPercent", quota.additionalUsedPercent)
                                }
                                put("additionalLeftText", quota.additionalLeftText)
                                put("additionalPermanent", quota.additionalPermanent)
                                put("syncedAtEpochMs", quota.syncedAtEpochMs)
                                put("syncedAtText", quota.syncedAtText)
                            }
                        )
                    }
                }
            )
        }
        prefs.edit().putString(KEY_ACCOUNTS, array.toString()).apply()
    }

    /**
     * Account metadata export (1.9.12): name, pin, order, weekly, status,
     * schedule, and per-account settings. Session cookies are added by
     * the caller only inside the encrypted envelope; passwords are never
     * stored by the app and cannot be exported. Avatar photo files stay
     * local (only the icon/accent reference travels).
     */
    fun exportConfigJson(accounts: List<MuseAccount>): JSONArray {
        val array = JSONArray()
        accounts.forEach { account ->
            array.put(JSONObject().apply {
                put("id", account.id)
                put("label", account.label)
                put("status", account.status.name)
                put("accentId", validAccentId(account.accentId))
                put("avatarIconId", validAvatarIconId(account.avatarIconId))
                put("targetUrl", sanitizeTargetUrl(account.targetUrl))
                put("isPinned", account.isPinned)
                put("sortOrder", account.sortOrder)
                put("lastOpenedText", account.lastOpenedText)
                put("openCount", account.openCount)
                put("totalSessionSeconds", account.totalSessionSeconds)
                put("lastOpenedEpochMs", account.lastOpenedEpochMs)
                account.detectedName?.let { put("detectedName", it) }
                account.vmState?.let { put("vmState", it) }
                account.vmName?.let { put("vmName", it) }
                put("sessionExpired", account.sessionExpired)
                put("unreadCount", account.unreadCount)
                put("pendingApprovalsCount", account.pendingApprovalsCount)
                if (account.scheduledTasks.isNotEmpty()) {
                    put("scheduledTasks", JSONArray(account.scheduledTasks))
                }
                account.usageQuota?.let { quota ->
                    put("usageQuota", JSONObject().apply {
                        put("planName", quota.planName)
                        quota.weeklyUsedPercent?.let {
                            put("weeklyUsedPercent", it)
                        }
                        put("weeklyResetText", quota.weeklyResetText)
                        quota.additionalUsedPercent?.let {
                            put("additionalUsedPercent", it)
                        }
                        put("additionalLeftText", quota.additionalLeftText)
                        put("additionalPermanent", quota.additionalPermanent)
                        put("syncedAtEpochMs", quota.syncedAtEpochMs)
                        put("syncedAtText", quota.syncedAtText)
                    })
                }
            })
        }
        return array
    }

    fun importConfigJson(array: JSONArray, existing: List<MuseAccount>): List<MuseAccount> {
        val byId = existing.distinctBy { it.id }.associateBy { it.id }.toMutableMap()
        val usedLabels = existing
            .associate { it.label.lowercase(Locale.ROOT) to it.id }
            .toMutableMap()
        val seenImportIds = mutableSetOf<String>()
        val entryCount = minOf(array.length(), MAX_IMPORT_ENTRIES)
        for (i in 0 until entryCount) {
            val obj = array.optJSONObject(i) ?: continue
            val rawId = obj.optString("id", "").trim()
            // Duplicate ids inside one import file: first entry wins,
            // later ones never silently overwrite it.
            if (rawId.isNotEmpty() && !seenImportIds.add(rawId)) continue
            val label = cleanLabel(obj.optString("label", ""))
            if (label.isBlank()) continue
            val targetUrl = sanitizeTargetUrl(
                obj.optString("targetUrl", MuseAccount.MUSE_BASE_URL)
            )
            val status = AccountStatus.entries.firstOrNull {
                it.name == obj.optString("status", AccountStatus.NEW.name)
            } ?: AccountStatus.NEW
            val current = byId[rawId]
            if (current != null) {
                val uniqueLabel = uniquifyLabel(label, current.id, usedLabels)
                byId[rawId] = current.copy(
                    label = uniqueLabel,
                    status = status,
                    accentId = validAccentId(
                        obj.optString("accentId", current.accentId), current.accentId
                    ),
                    avatarIconId = validAvatarIconId(
                        obj.optString("avatarIconId", current.avatarIconId),
                        current.avatarIconId
                    ),
                    targetUrl = targetUrl,
                    isPinned = obj.optBoolean("isPinned", current.isPinned),
                    sortOrder = obj.optInt("sortOrder", current.sortOrder)
                        .coerceIn(0, 10_000),
                    lastOpenedText = obj.optString(
                        "lastOpenedText", current.lastOpenedText
                    ).take(80),
                    openCount = obj.optInt("openCount", current.openCount)
                        .coerceAtLeast(0),
                    totalSessionSeconds = obj.optLong(
                        "totalSessionSeconds", current.totalSessionSeconds
                    ).coerceAtLeast(0L),
                    lastOpenedEpochMs = obj.optLong(
                        "lastOpenedEpochMs", current.lastOpenedEpochMs
                    ).coerceAtLeast(0L),
                    detectedName = obj.optString("detectedName", "")
                        .takeIf { it.isNotBlank() } ?: current.detectedName,
                    vmState = obj.optString("vmState", "")
                        .takeIf { it.isNotBlank() } ?: current.vmState,
                    vmName = obj.optString("vmName", "")
                        .takeIf { it.isNotBlank() } ?: current.vmName,
                    sessionExpired = obj.optBoolean(
                        "sessionExpired", current.sessionExpired
                    ),
                    unreadCount = obj.optInt(
                        "unreadCount", current.unreadCount
                    ).coerceAtLeast(0),
                    pendingApprovalsCount = obj.optInt(
                        "pendingApprovalsCount",
                        current.pendingApprovalsCount
                    ).coerceAtLeast(0),
                    scheduledTasks = importedScheduledTasks(obj)
                        ?: current.scheduledTasks,
                    usageQuota = importedUsageQuota(obj) ?: current.usageQuota
                )
            } else {
                if (byId.size >= MAX_ACCOUNTS) continue
                val id = rawId.takeIf { it.matches(ACCOUNT_ID_REGEX) }
                    ?: newProfileId()
                if (byId.containsKey(id)) continue
                val uniqueLabel = uniquifyLabel(label, id, usedLabels)
                byId[id] = MuseAccount(
                    id = id,
                    label = uniqueLabel,
                    status = status,
                    accentId = validAccentId(
                        obj.optString("accentId", AccentPreset.ORANGE.id)
                    ),
                    avatarIconId = validAvatarIconId(
                        obj.optString("avatarIconId", AvatarIconPreset.INITIALS.id)
                    ),
                    targetUrl = targetUrl,
                    isPinned = obj.optBoolean("isPinned", false),
                    sortOrder = obj.optInt("sortOrder", byId.size).coerceIn(0, 10_000),
                    lastOpenedText = obj.optString(
                        "lastOpenedText", "Belum dibuka"
                    ).take(80),
                    openCount = obj.optInt("openCount", 0).coerceAtLeast(0),
                    totalSessionSeconds = obj.optLong(
                        "totalSessionSeconds", 0L
                    ).coerceAtLeast(0L),
                    lastOpenedEpochMs = obj.optLong(
                        "lastOpenedEpochMs", 0L
                    ).coerceAtLeast(0L),
                    detectedName = obj.optString("detectedName", "")
                        .takeIf { it.isNotBlank() },
                    vmState = obj.optString("vmState", "")
                        .takeIf { it.isNotBlank() },
                    vmName = obj.optString("vmName", "")
                        .takeIf { it.isNotBlank() },
                    sessionExpired = obj.optBoolean("sessionExpired", false),
                    unreadCount = obj.optInt("unreadCount", 0)
                        .coerceAtLeast(0),
                    pendingApprovalsCount = obj.optInt(
                        "pendingApprovalsCount", 0
                    ).coerceAtLeast(0),
                    scheduledTasks = importedScheduledTasks(obj)
                        ?: emptyList(),
                    usageQuota = importedUsageQuota(obj)
                )
            }
        }
        return byId.values.toList()
    }

    private fun importedScheduledTasks(obj: JSONObject): List<String>? =
        obj.optJSONArray("scheduledTasks")?.let { arr ->
            buildList(arr.length()) {
                for (j in 0 until minOf(arr.length(), 50)) {
                    val item = arr.optString(j, "").trim().take(200)
                    if (item.isNotEmpty()) add(item)
                }
            }
        }

    private fun importedUsageQuota(obj: JSONObject): MuseUsageQuota? =
        obj.optJSONObject("usageQuota")?.let { q ->
            MuseUsageQuota(
                planName = q.optString("planName", ""),
                weeklyUsedPercent = if (
                    q.has("weeklyUsedPercent") && !q.isNull("weeklyUsedPercent")
                ) {
                    q.optInt("weeklyUsedPercent").coerceIn(0, 100)
                } else {
                    null
                },
                weeklyResetText = q.optString("weeklyResetText", ""),
                additionalUsedPercent = if (
                    q.has("additionalUsedPercent") &&
                    !q.isNull("additionalUsedPercent")
                ) {
                    q.optInt("additionalUsedPercent").coerceIn(0, 100)
                } else {
                    null
                },
                additionalLeftText = q.optString("additionalLeftText", ""),
                additionalPermanent = q.optBoolean(
                    "additionalPermanent", false
                ),
                syncedAtEpochMs = q.optLong("syncedAtEpochMs", 0L),
                syncedAtText = q.optString("syncedAtText", "")
            )
        }

    private fun uniquifyLabel(
        label: String,
        ownerId: String,
        usedLabels: MutableMap<String, String>
    ): String {
        var candidate = label
        var suffix = 2
        while (true) {
            val key = candidate.lowercase(Locale.ROOT)
            val owner = usedLabels[key]
            if (owner == null || owner == ownerId) {
                usedLabels[key] = ownerId
                return candidate
            }
            candidate = "$label ${suffix++}"
        }
    }

    private fun cleanLabel(raw: String): String = raw
        .filter { !it.isISOControl() }
        .trim()
        .replace(Regex("\\s+"), " ")
        .take(60)

    private fun validAccentId(raw: String, fallback: String = AccentPreset.ORANGE.id): String =
        AccentPreset.entries.firstOrNull { it.id == raw }?.id
            ?: AccentPreset.entries.firstOrNull { it.id == fallback }?.id
            ?: AccentPreset.ORANGE.id

    private fun validAvatarIconId(
        raw: String,
        fallback: String = AvatarIconPreset.INITIALS.id
    ): String =
        AvatarIconPreset.entries.firstOrNull { it.id == raw }?.id
            ?: AvatarIconPreset.entries.firstOrNull { it.id == fallback }?.id
            ?: AvatarIconPreset.INITIALS.id

    /**
     * Account WebViews carry logged-in muse.ai sessions, so a target URL
     * from storage/import must stay on muse.ai over HTTPS: no other host,
     * no credentials in the URL, no non-standard port.
     */
    internal fun sanitizeTargetUrl(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return MuseAccount.MUSE_BASE_URL
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull()
            ?: return MuseAccount.MUSE_BASE_URL
        val host = uri.host?.lowercase(Locale.ROOT) ?: return MuseAccount.MUSE_BASE_URL
        val hostOk = host == "muse.ai" || host.endsWith(".muse.ai")
        val portOk = uri.port == -1 || uri.port == 443
        if (uri.scheme?.lowercase(Locale.ROOT) != "https" || !hostOk || !portOk ||
            !uri.userInfo.isNullOrEmpty()
        ) {
            return MuseAccount.MUSE_BASE_URL
        }
        return Uri.Builder()
            .scheme("https")
            .authority(host)
            .path(uri.path?.takeIf { it.isNotBlank() } ?: "/")
            .apply { uri.query?.let { encodedQuery(it) } }
            .build()
            .toString()
            .removeSuffix("/")
            .ifEmpty { MuseAccount.MUSE_BASE_URL }
    }

    private fun isOwnAvatarFile(path: String): Boolean = runCatching {
        val file = File(path)
        val avatarsDir = File(appContext.filesDir, "avatars").canonicalPath
        file.exists() && file.canonicalPath.startsWith(avatarsDir + File.separator)
    }.getOrDefault(false)

    fun recordDailyOpen() {
        val keyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todayKey = keyFormat.format(Date())
        val map = loadDailyMap().toMutableMap()
        map[todayKey] = (map[todayKey] ?: 0) + 1

        // Retain last 14 days only
        val validKeys = recentDayKeys(14).toSet()
        val trimmed = JSONObject()
        map.filterKeys { it in validKeys }.forEach { (k, v) -> trimmed.put(k, v) }
        prefs.edit().putString(KEY_DAILY_OPENS, trimmed.toString()).apply()
    }

    fun loadRecentDailyActivity(days: Int = 7): List<DailyActivityPoint> {
        val map = loadDailyMap()
        val keyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelFormat = SimpleDateFormat("EE", Locale("id", "ID"))
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -(days - 1))

        return buildList(days) {
            repeat(days) {
                val date = cal.time
                val key = keyFormat.format(date)
                val label = labelFormat.format(date).replace(".", "").take(3)
                add(DailyActivityPoint(dayLabel = label, count = map[key] ?: 0))
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
    }

    private fun loadDailyMap(): Map<String, Int> {
        val raw = prefs.getString(KEY_DAILY_OPENS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, obj.optInt(key, 0))
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun recentDayKeys(days: Int): List<String> {
        val keyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -(days - 1))
        return buildList(days) {
            repeat(days) {
                add(keyFormat.format(cal.time))
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
    }

    fun nextSuggestedLabel(accounts: List<MuseAccount>): String {
        val existing = accounts.map { it.label.trim().lowercase(Locale.ROOT) }.toSet()
        var index = 1
        while (existing.contains("muse $index")) {
            index++
        }
        return "Muse $index"
    }

    fun newProfileId(): String =
        "muse_${UUID.randomUUID().toString().replace("-", "").take(12)}"

    fun formatOpenedTimestamp(): String {
        val formatter = SimpleDateFormat("dd MMM, HH:mm", Locale("id", "ID"))
        return "Dibuka ${formatter.format(Date())}"
    }

    fun formatSyncTimestamp(): String {
        val formatter = SimpleDateFormat("dd MMM, HH:mm", Locale("id", "ID"))
        return formatter.format(Date())
    }

    fun saveAvatarImage(accountId: String, sourceUri: Uri): String? {
        return runCatching {
            val dir = File(appContext.filesDir, "avatars").apply { mkdirs() }
            val input = appContext.contentResolver.openInputStream(sourceUri) ?: return null
            val original = input.use { BitmapFactory.decodeStream(it) } ?: return null

            val maxSide = 256
            val width = original.width
            val height = original.height
            val scale = maxSide.toFloat() / maxOf(width, height).coerceAtLeast(1)
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    original,
                    (width * scale).toInt().coerceAtLeast(1),
                    (height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                original
            }

            val safeAccountId = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val outFile = File(dir, "${safeAccountId}_${System.currentTimeMillis()}.jpg")
            dir.listFiles { f -> f.name.startsWith("${safeAccountId}_") }?.forEach { it.delete() }
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            if (scaled !== original) scaled.recycle()
            original.recycle()
            outFile.absolutePath
        }.getOrNull()
    }

    fun deleteAvatarImage(avatarPath: String?) {
        if (avatarPath.isNullOrBlank()) return
        // Only ever delete inside our own avatar directory.
        if (isOwnAvatarFile(avatarPath)) {
            runCatching { File(avatarPath).delete() }
        }
    }

    companion object {
        private const val PREFS_NAME = "muse_multi_accounts"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_DAILY_OPENS = "daily_opens_json"
        private const val KEY_ACCOUNTS_QUARANTINE = "accounts_json_quarantine"
        private const val KEY_ACCOUNTS_QUARANTINE_AT = "accounts_json_quarantine_at"
        private const val MAX_IMPORT_ENTRIES = 100
        private const val MAX_ACCOUNTS = 100
        private val ACCOUNT_ID_REGEX = Regex("[A-Za-z0-9_-]{3,80}")
    }
}
