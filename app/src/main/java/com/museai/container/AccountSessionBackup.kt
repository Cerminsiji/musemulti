package com.museai.container

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.9.12 account-session backup rules (pure, testable).
 *
 * Fatih: a backup without the session is useless, so the local backup may
 * carry the muse.ai session cookies of each account profile. That makes
 * the file a login credential: it is only ever written inside the
 * passphrase-encrypted envelope, after explicit opt-in per export, and
 * cookie values are never logged, shown in previews, or put on the board.
 *
 * Honest limits: Android's CookieManager only exposes "name=value" pairs
 * for a URL, not the original expiry/path/SameSite attributes, and the
 * server may expire or revoke a session at any time. Restoring cookies
 * therefore cannot guarantee the session is still accepted. The app has
 * never stored account passwords, so no password can be recovered from a
 * cookie or from the login page; only the session cookie is backed up.
 */
object AccountSessionBackup {

    const val MIN_PASSPHRASE_LENGTH = 12
    const val MAX_COOKIES_PER_ACCOUNT = 200
    const val MAX_ACCOUNTS = 100

    /** Only these hosts may carry backed-up session cookies. */
    val ALLOWED_HOSTS = setOf("muse.ai", "www.muse.ai")

    data class CookieEntry(
        val accountId: String,
        val url: String,
        val domain: String,
        val name: String,
        val value: String,
        /** 0 = unknown (Android does not expose the original expiry). */
        val expiresAtEpochMs: Long = 0L
    ) {
        /** Redacted form safe for logs/previews: never the value. */
        fun redacted(): String =
            "cookie $name@$domain (nilai disembunyikan)"
    }

    data class Summary(
        val accountCount: Int,
        val cookieCount: Int,
        val expiredCount: Int
    ) {
        fun text(): String =
            "$accountCount akun dengan sesi • $cookieCount cookie" +
                if (expiredCount > 0) " • $expiredCount kedaluwarsa" else ""
    }

    private val NAME_REGEX = Regex("^[!#\$%&'*+\\-.^_`|~0-9A-Za-z]{1,128}$")
    private val ACCOUNT_ID_REGEX = Regex("^[A-Za-z0-9_\\-]{1,80}$")

    fun isAllowedDomain(domain: String): Boolean =
        domain.trim().lowercase().removePrefix(".") in ALLOWED_HOSTS

    fun urlForDomain(domain: String): String? {
        val host = domain.trim().lowercase().removePrefix(".")
        return if (host in ALLOWED_HOSTS) "https://$host" else null
    }

    /**
     * Parse a CookieManager "name=value; name2=value2" header for one
     * account+URL into validated entries. Invalid names/values and
     * foreign domains are dropped, never repaired into something else.
     */
    fun parseCookieHeader(
        accountId: String,
        url: String,
        header: String?
    ): List<CookieEntry> {
        if (!ACCOUNT_ID_REGEX.matches(accountId)) return emptyList()
        val host = runCatching { java.net.URI(url).host }.getOrNull()
            ?.lowercase() ?: return emptyList()
        if (host !in ALLOWED_HOSTS) return emptyList()
        if (header.isNullOrBlank()) return emptyList()
        val seen = mutableSetOf<String>()
        return header.split(';').mapNotNull { part ->
            val trimmed = part.trim()
            val eq = trimmed.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val name = trimmed.substring(0, eq).trim()
            val value = trimmed.substring(eq + 1).trim()
            if (!NAME_REGEX.matches(name)) return@mapNotNull null
            if (value.isEmpty() || value.length > 8192) {
                return@mapNotNull null
            }
            if (value.any { it == ';' || it == '\r' || it == '\n' || it.isISOControl() }) {
                return@mapNotNull null
            }
            if (!seen.add(name)) return@mapNotNull null
            CookieEntry(
                accountId = accountId,
                url = "https://$host",
                domain = host,
                name = name,
                value = value
            )
        }.take(MAX_COOKIES_PER_ACCOUNT)
    }

    fun encode(entries: List<CookieEntry>): JSONArray {
        val byAccount = entries
            .filter { isValid(it) }
            .groupBy { it.accountId }
        return JSONArray().apply {
            byAccount.keys.sorted().take(MAX_ACCOUNTS).forEach { accountId ->
                put(JSONObject().apply {
                    put("accountId", accountId)
                    put("cookies", JSONArray().apply {
                        byAccount[accountId].orEmpty()
                            .distinctBy { "${it.domain}|${it.name}" }
                            .take(MAX_COOKIES_PER_ACCOUNT)
                            .forEach { entry ->
                                put(JSONObject().apply {
                                    put("url", entry.url)
                                    put("domain", entry.domain)
                                    put("name", entry.name)
                                    put("value", entry.value)
                                    if (entry.expiresAtEpochMs > 0L) {
                                        put("expiresAtEpochMs", entry.expiresAtEpochMs)
                                    }
                                })
                            }
                    })
                })
            }
        }
    }

    /**
     * Decode + validate a backup's session section. Entries for accounts
     * not in [knownAccountIds] (after account restore), foreign domains,
     * malformed names/values, and expired cookies are rejected. Duplicate
     * account+domain+name collapses to the first entry, so importing the
     * same backup twice never duplicates cookies.
     */
    fun decode(
        array: JSONArray?,
        knownAccountIds: Set<String>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<CookieEntry> {
        if (array == null) return emptyList()
        val seen = mutableSetOf<String>()
        val out = mutableListOf<CookieEntry>()
        val accountLimit = minOf(array.length(), MAX_ACCOUNTS)
        for (i in 0 until accountLimit) {
            val accountObj = array.optJSONObject(i) ?: continue
            val accountId = accountObj.optString("accountId").trim()
            if (accountId !in knownAccountIds) continue
            val cookies = accountObj.optJSONArray("cookies") ?: continue
            val cookieLimit = minOf(cookies.length(), MAX_COOKIES_PER_ACCOUNT)
            for (j in 0 until cookieLimit) {
                val o = cookies.optJSONObject(j) ?: continue
                val domain = o.optString("domain").trim().lowercase()
                    .removePrefix(".")
                val url = urlForDomain(domain) ?: continue
                // The stored URL must agree with the validated domain.
                val storedHost = runCatching {
                    java.net.URI(o.optString("url")).host
                }.getOrNull()?.lowercase()
                if (storedHost != domain) continue
                val entry = CookieEntry(
                    accountId = accountId,
                    url = url,
                    domain = domain,
                    name = o.optString("name").trim(),
                    value = o.optString("value"),
                    expiresAtEpochMs = o.optLong("expiresAtEpochMs", 0L)
                )
                if (!isValid(entry)) continue
                if (entry.expiresAtEpochMs in 1..nowEpochMs) continue
                if (!seen.add("${entry.accountId}|${entry.domain}|${entry.name}")) {
                    continue
                }
                out += entry
            }
        }
        return out
    }

    fun isValid(entry: CookieEntry): Boolean =
        ACCOUNT_ID_REGEX.matches(entry.accountId) &&
            isAllowedDomain(entry.domain) &&
            urlForDomain(entry.domain) == entry.url &&
            NAME_REGEX.matches(entry.name) &&
            entry.value.isNotEmpty() && entry.value.length <= 8192 &&
            entry.value.none {
                it == ';' || it == '\r' || it == '\n' || it.isISOControl()
            }

    /** Counts only; safe for previews, toasts, and logs. */
    fun summary(
        array: JSONArray?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Summary {
        if (array == null) return Summary(0, 0, 0)
        var accounts = 0
        var cookies = 0
        var expired = 0
        for (i in 0 until minOf(array.length(), MAX_ACCOUNTS)) {
            val accountObj = array.optJSONObject(i) ?: continue
            val list = accountObj.optJSONArray("cookies") ?: continue
            var counted = 0
            for (j in 0 until minOf(list.length(), MAX_COOKIES_PER_ACCOUNT)) {
                val o = list.optJSONObject(j) ?: continue
                if (!isAllowedDomain(o.optString("domain"))) continue
                counted++
                val exp = o.optLong("expiresAtEpochMs", 0L)
                if (exp in 1..nowEpochMs) expired++
            }
            if (counted > 0) {
                accounts++
                cookies += counted
            }
        }
        return Summary(accounts, cookies, expired)
    }

    /**
     * A session backup may only leave the device encrypted, with a strong
     * passphrase and explicit opt-in. Anything else is refused before a
     * single cookie is read.
     */
    fun exportRefusalReason(
        includeSessionCookies: Boolean,
        encryptionEnabled: Boolean,
        passphraseLength: Int
    ): String? {
        if (!includeSessionCookies) return null
        if (!encryptionEnabled) {
            return "Backup berisi cookie sesi wajib terenkripsi. " +
                "Aktifkan Enkripsi Backup dulu."
        }
        if (passphraseLength < MIN_PASSPHRASE_LENGTH) {
            return "Backup berisi sesi login: passphrase minimal " +
                "$MIN_PASSPHRASE_LENGTH karakter."
        }
        return null
    }
}
