package com.museai.container

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.WebResourceError
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.webkit.ProfileStore
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.museai.container.ui.MuseAccount
import com.museai.container.ui.MuseUsageQuota
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLDecoder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** RAM pressure for the warm-WebView budget (1.8.0). */
enum class RamWarningState { NONE, WARNING, CRITICAL }

/**
 * Device-memory based warm budget. [requestedMaxWarm] is what the user
 * picked in settings; [effectiveMaxWarm] is what eviction actually
 * enforces after the device cap. They differ on low-RAM devices or
 * under memory pressure, and [warning] tells the UI to say so.
 */
data class RamBudget(
    val totalMemBytes: Long,
    val availMemBytes: Long,
    val lowMemory: Boolean,
    val isLowRamDevice: Boolean,
    val requestedMaxWarm: Int,
    val recommendedMaxWarm: Int,
    val effectiveMaxWarm: Int,
    val warning: RamWarningState
)

/** Per-account health for monitor/diagnostics UI (1.8.0). */
enum class AccountHealthState {
    /** Warm, on a trusted Muse page, awake: usable right now. */
    READY,
    /** Warm but paused or still loading. */
    WARM,
    /** No live WebView; profile/cookies survive, wake on demand. */
    SLEEPING,
    /** Session expired or no Muse cookie: needs login first. */
    NOT_LOGGED_IN,
    /** Renderer died; WebView must be recreated. */
    RENDERER_DEAD,
    /** Blank/renderer-gone page is being recovered with backoff. */
    RECOVERING
}

data class AccountHealth(
    val accountId: String,
    val state: AccountHealthState,
    val isWarm: Boolean,
    val isForeground: Boolean,
    val isPinned: Boolean,
    val isProtectedGroupMember: Boolean,
    val isPaused: Boolean,
    val isOnTrustedMusePage: Boolean,
    /** Null when the caller did not supply cookie information. */
    val hasMuseCookie: Boolean?,
    val lastRendererGoneAtMs: Long?,
    val warmCount: Int,
    val effectiveMaxWarm: Int,
    val ramWarning: RamWarningState
)

class MuseWebViewManager {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cachedWebViews = LinkedHashMap<String, WebView>(4, 0.75f, true)
    private val progressCallbacks = mutableMapOf<String, (Int) -> Unit>()
    private val usageCallbacks = mutableMapOf<String, (MuseUsageQuota, Boolean) -> Unit>()
    private val syncFailedCallbacks = mutableMapOf<String, () -> Unit>()
    private val rendererGoneCallbacks = mutableMapOf<String, () -> Unit>()
    private val identityCallbacks = mutableMapOf<String, (String) -> Unit>()
    private val sessionStatusCallbacks = mutableMapOf<String, (String?, String?, Boolean) -> Unit>()
    private val incomingMessageCallbacks = mutableMapOf<String, (String) -> Unit>()
    private val approvalsCallbacks = mutableMapOf<String, (Int) -> Unit>()
    private val scheduledTasksCallbacks = mutableMapOf<String, (List<String>) -> Unit>()
    private val pageErrorCallbacks = mutableMapOf<String, (String) -> Unit>()
    private val permissionCallbacks = mutableMapOf<String, (PermissionRequest) -> Unit>()
    private val fileChooserCallbacks = mutableMapOf<
        String,
        (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams) -> Boolean
        >()
    private val pendingPermissionRequests = mutableMapOf<String, PermissionRequest>()

    /** Accounts whose main frame is currently on an exact trusted Muse origin. */
    private val trustedMuseAccounts: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val rendererGoneAccountIdSet: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val lastRendererGoneAtMs = ConcurrentHashMap<String, Long>()

    /** Accounts whose WebView we have onPause()d; resume only these. */
    private val pausedAccountIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Accounts currently hosted in the background host. */
    private val backgroundAccountIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Accounts whose page already has the observer JS for this load. */
    private val observerInjectedAccountIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Accounts that reported an expired session and have not recovered. */
    private val sessionExpiredAccountIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Accounts with a main-frame load in flight. */
    private val loadingAccountIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /**
     * Accounts whose event callbacks belong to the foreground page.
     * Background preparation must never overwrite them (1.8.0): the group
     * warm-up path registers callbacks before it knows the account is the
     * one on screen, which used to silently replace the foreground
     * page's identity/session/unread handlers.
     */
    private val foregroundEventCallbackOwners: MutableSet<String> =
        ConcurrentHashMap.newKeySet()
    /** Last sanitized URL persisted per account, to skip repeat writes. */
    private val lastSavedUrlByAccount = ConcurrentHashMap<String, String>()

    // ---- 1.9.1 strict sleep + wake lease + blank recovery ----
    /** Members of the active Ruang Ngopi group; only they may stay awake. */
    @Volatile var activeGroupMemberIds: Set<String> = emptySet()
    /** Stage owners / editor-lock holders inside the active group. */
    @Volatile var leaseAccountIds: Set<String> = emptySet()
    /** UI hook: "Memulihkan…", "Gagal memulihkan", or "" when healthy. */
    var onRecoveryStatus: ((String, String) -> Unit)? = null
    private val recoveringAccountIds: MutableSet<String> =
        ConcurrentHashMap.newKeySet()
    private val recoveryFailedAccountIds: MutableSet<String> =
        ConcurrentHashMap.newKeySet()
    private val recoveryAttempts = ConcurrentHashMap<String, Int>()
    /**
     * Incident generation per account (1.9.8): delayed recreation and
     * load-timeout timers carry the generation they were scheduled under,
     * so a manual retry or a newer incident makes stale timers no-ops
     * instead of double-recreating or counting one death twice.
     */
    private val recoveryGenerations = ConcurrentHashMap<String, Long>()
    private val lastRecoveryReloadAtMs = ConcurrentHashMap<String, Long>()
    private val lastDomHeartbeatAtMs = ConcurrentHashMap<String, Long>()
    private val preservedDrafts = ConcurrentHashMap<String, String>()
    private var heartbeatScheduled = false
    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            heartbeatScheduled = false
            if (!isAppInForeground) return
            checkDomHeartbeats()
            scheduleDomHeartbeat()
        }
    }

    /**
     * Whether the app itself is in the foreground. The UI should mirror
     * onResume/onPause here; camera/mic requests are denied while false
     * and any pending request is dropped the moment it flips to false.
     */
    var isAppInForeground: Boolean = true
        set(value) {
            field = value
            if (!value) {
                denyAllPendingPermissions()
                mainHandler.removeCallbacks(heartbeatRunnable)
                heartbeatScheduled = false
            } else {
                scheduleDomHeartbeat()
            }
        }

    /**
     * Called when the system cancels a pending camera/mic request so the UI
     * can clear its own pending request. Set once by the UI layer.
     */
    var onPermissionRequestCanceledCallback: ((accountId: String) -> Unit)? = null

    /** Account currently shown in the foreground, if any. */
    var foregroundAccountId: String? = null
        private set

    /**
     * In the shared-cookie fallback (no multi-profile support) this is the
     * single account that owns the shared session. Other accounts must not
     * run concurrently (group/call) because their logins would mix.
     */
    var fallbackActiveAccountId: String? = null
        private set

    // Bounded single-thread executor for every blob/data download. Chunk
    // writes, decoding, and the final copy to Downloads run here in FIFO
    // order; no thread is created per bridge call.
    private val downloadExecutor = ThreadPoolExecutor(
        1, 1, 30L, TimeUnit.SECONDS,
        ArrayBlockingQueue(MAX_QUEUED_DOWNLOAD_TASKS),
        ThreadFactory { runnable ->
            Thread(runnable, "warkop-download-io").apply { isDaemon = true }
        },
        ThreadPoolExecutor.AbortPolicy()
    )
    private val downloadSessions = ConcurrentHashMap<String, BlobDownloadSession>()
    private val downloadStartTimesMs = ConcurrentHashMap<String, ArrayDeque<Long>>()

    /** What the user asked for in settings (1..4), before the RAM cap. */
    var requestedMaxWarmWebViews: Int = DEFAULT_MAX_WARM_WEBVIEWS
        private set

    /** Device-memory cap from [applySmartRamLimit]; null until applied. */
    @Volatile
    private var ramCapMaxWarm: Int? = null

    @Volatile
    private var lastRamBudget: RamBudget? = null

    /**
     * Effective warm cap that eviction enforces: the user's setting
     * lowered by the device RAM cap when one is known. Setting it (from
     * settings) updates the requested value and trims immediately.
     */
    var maxWarmWebViews: Int
        get() = minOf(requestedMaxWarmWebViews, ramCapMaxWarm ?: requestedMaxWarmWebViews)
            .coerceIn(1, 3)
        set(value) {
            requestedMaxWarmWebViews = value.coerceIn(1, 3)
            trimWarmWebViews()
        }

    /** Latest RAM warning, from the last budget check or live overflow. */
    val ramWarningState: RamWarningState
        get() = lastRamBudget?.warning
            ?: if (isWarmLimitExceeded) RamWarningState.WARNING else RamWarningState.NONE

    /**
     * Compute the smart warm budget from device memory and apply it as a
     * cap (never above the user's setting). Call at startup and when the
     * app returns to the foreground; safe to call repeatedly — the cap
     * can rise again when memory recovers because the requested value is
     * kept separately. Returns the budget so the UI can warn honestly
     * when the effective cap is below what the user picked.
     */
    fun applySmartRamLimit(context: Context): RamBudget {
        val budget = ramBudget(context)
        ramCapMaxWarm = budget.recommendedMaxWarm
        lastRamBudget = budget.copy(effectiveMaxWarm = maxWarmWebViews)
        trimWarmWebViews()
        return lastRamBudget!!
    }

    /** Current RAM budget without applying it. */
    fun ramBudget(context: Context): RamBudget {
        val activityManager =
            context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE)
                as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        val read = activityManager != null &&
            runCatching { activityManager.getMemoryInfo(info) }.isSuccess
        val total = if (read) info.totalMem else 0L
        val avail = if (read) info.availMem else 0L
        val lowMemory = read && info.lowMemory
        val lowRamDevice = activityManager?.isLowRamDevice == true
        val gib = 1024L * 1024L * 1024L
        var recommended = when {
            total <= 0L -> DEFAULT_MAX_WARM_WEBVIEWS
            total < 2 * gib -> 1
            total < 4 * gib -> 2
            else -> 3
        }
        if (lowRamDevice) recommended = minOf(recommended, 2)
        val warning = when {
            lowMemory || (avail in 1 until 512L * 1024L * 1024L) ->
                RamWarningState.CRITICAL
            avail in 1 until 1024L * 1024L * 1024L -> RamWarningState.WARNING
            else -> RamWarningState.NONE
        }
        when (warning) {
            RamWarningState.CRITICAL -> recommended = minOf(recommended, 1)
            RamWarningState.WARNING -> recommended = minOf(recommended, 2)
            RamWarningState.NONE -> Unit
        }
        recommended = recommended.coerceIn(1, 3)
        return RamBudget(
            totalMemBytes = total,
            availMemBytes = avail,
            lowMemory = lowMemory,
            isLowRamDevice = lowRamDevice,
            requestedMaxWarm = requestedMaxWarmWebViews,
            recommendedMaxWarm = recommended,
            effectiveMaxWarm = minOf(requestedMaxWarmWebViews, recommended),
            warning = warning
        )
    }

    /**
     * Forward Activity.onTrimMemory here. Returns how many warm WebViews
     * were evicted. Foreground is never evicted; pinned (live turn/call)
     * accounts go only at critical levels, LRU first.
     */
    fun onTrimMemory(level: Int): Int {
        val before = cachedWebViews.size
        when {
            level >= TRIM_LEVEL_COMPLETE -> {
                ramCapMaxWarm = 1
                trimWarmWebViews()
            }
            level >= TRIM_LEVEL_MODERATE -> {
                ramCapMaxWarm = minOf(ramCapMaxWarm ?: 2, 2)
                trimWarmWebViews()
            }
            level >= TRIM_LEVEL_RUNNING_CRITICAL -> {
                ramCapMaxWarm = minOf(ramCapMaxWarm ?: 2, 2)
                trimWarmWebViews()
            }
            level >= TRIM_LEVEL_RUNNING_LOW -> {
                // Shed only idle, unprotected warm WebViews above the cap.
                trimWarmWebViews()
            }
            else -> Unit
        }
        return (before - cachedWebViews.size).coerceAtLeast(0)
    }

    /**
     * Active-group members are evicted only after non-members. Setting
     * this does not trim by itself: callers refresh protection right
     * before pinning dispatch accounts, and trimming in between could
     * evict a member that is about to be pinned. The next eviction,
     * pin update, or limit change enforces the cap.
     */
    var protectedAccountIds: Set<String> = emptySet()

    /**
     * Accounts in a live turn/call are evicted last (only when the warm
     * cap cannot be met otherwise, LRU first; the foreground account is
     * never evicted). Setting this enforces the cap immediately.
     */
    var pinnedAccountIds: Set<String> = emptySet()
        set(value) {
            field = value
            trimWarmWebViews()
        }

    /**
     * Register identity/session/unread/approval/task callbacks.
     *
     * Foreground protection (1.8.0): once an account is on screen its
     * callbacks are owned by the foreground page and later registrations
     * for the same account are ignored until it leaves the foreground
     * (another account opens, it moves to the background host, or it is
     * destroyed). This stops group warm-up — which registers callbacks
     * before checking whether the account is the visible one — from
     * replacing the foreground handlers. Returns true when registered.
     * Pass [force] only for a genuine foreground re-registration.
     */
    fun setAccountEventCallbacks(
        accountId: String,
        onIdentityDetected: (String) -> Unit,
        onSessionStatus: (vmState: String?, vmName: String?, expired: Boolean) -> Unit,
        onIncomingMessage: (String) -> Unit,
        onApprovalsUpdated: (Int) -> Unit,
        onScheduledTasksUpdated: (List<String>) -> Unit,
        forBackground: Boolean = false,
        force: Boolean = false
    ): Boolean {
        if (!force && accountId in foregroundEventCallbackOwners) {
            // Owned by the foreground page; background (or duplicate
            // foreground) registration must not overwrite it.
            return false
        }
        if (forBackground && accountId == foregroundAccountId && !force) return false
        identityCallbacks[accountId] = onIdentityDetected
        sessionStatusCallbacks[accountId] = onSessionStatus
        incomingMessageCallbacks[accountId] = onIncomingMessage
        approvalsCallbacks[accountId] = onApprovalsUpdated
        scheduledTasksCallbacks[accountId] = onScheduledTasksUpdated
        return true
    }

    /** Drop account-scoped event callbacks (account deleted/reset). */
    fun clearAccountEventCallbacks(accountId: String) {
        identityCallbacks.remove(accountId)
        sessionStatusCallbacks.remove(accountId)
        incomingMessageCallbacks.remove(accountId)
        approvalsCallbacks.remove(accountId)
        scheduledTasksCallbacks.remove(accountId)
        foregroundEventCallbackOwners.remove(accountId)
        sessionExpiredAccountIds.remove(accountId)
    }

    /**
     * Deny and forget a pending camera/mic request, telling the UI to
     * drop its copy too. Safe to call when nothing is pending.
     */
    fun denyPendingPermission(accountId: String, notifyUi: Boolean = true) {
        val pending = pendingPermissionRequests.remove(accountId) ?: return
        runCatching { pending.deny() }
        if (notifyUi) onPermissionRequestCanceledCallback?.invoke(accountId)
    }

    /** Deny every pending camera/mic request (app backgrounded, etc.). */
    fun denyAllPendingPermissions() {
        pendingPermissionRequests.keys.toList().forEach { denyPendingPermission(it) }
    }

    fun hasPendingPermission(accountId: String): Boolean =
        pendingPermissionRequests.containsKey(accountId)

    fun triggerWebAction(accountId: String, testId: String): Boolean {
        val webView = cachedWebViews[accountId] ?: return false
        if (!MuseSecurityPolicy.isTrustedMuseUrl(webView.url)) return false
        val safeId = JSONObject.quote(testId)
        webView.post {
            webView.evaluateJavascript(
                "(function(){var el=document.querySelector('[data-testid='+$safeId+']');if(el){el.click();return true;}return false;})()",
                null
            )
        }
        return true
    }

    val isMultiProfileSupported: Boolean
        // 1.9.14: a missing/broken System WebView must degrade to the
        // shared-fallback warning, not force-close during startup.
        get() = runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        }.getOrDefault(false)

    /** True when each account really gets an isolated cookie/storage profile. */
    val isProfileIsolationSupported: Boolean
        get() = isMultiProfileSupported

    val profileIsolationState: ProfileIsolationState
        get() = if (isMultiProfileSupported) {
            ProfileIsolationState.ISOLATED
        } else {
            ProfileIsolationState.SHARED_FALLBACK
        }

    /**
     * Whether [accountId] may run at the same time as other accounts
     * (group room, call, background dispatch). Always true with isolated
     * profiles; in the shared fallback only the account that claimed the
     * shared session may run, everyone else would share its login.
     */
    fun canRunAccountConcurrently(accountId: String): Boolean =
        isMultiProfileSupported || fallbackActiveAccountId == accountId

    /**
     * Claim the shared fallback session for [accountId]. Returns false when
     * another account already owns it; the UI should then warn/block instead
     * of silently mixing logins. No-op (true) with isolated profiles.
     */
    fun claimFallbackAccount(accountId: String): Boolean {
        if (isMultiProfileSupported) return true
        val current = fallbackActiveAccountId
        if (current == null || current == accountId) {
            fallbackActiveAccountId = accountId
            return true
        }
        return false
    }

    /** Release the shared fallback claim (e.g. after an explicit shared reset). */
    fun releaseFallbackAccount(accountId: String) {
        if (fallbackActiveAccountId == accountId) fallbackActiveAccountId = null
    }

    /** Accounts whose renderer died and have not been recreated yet. */
    val rendererGoneAccountIds: Set<String>
        get() = rendererGoneAccountIdSet.toSet()

    fun lastRendererGoneAtMs(accountId: String): Long? = lastRendererGoneAtMs[accountId]

    /** Warm WebViews above the configured cap because every candidate was pinned. */
    val warmOverflowCount: Int
        get() = (cachedWebViews.size - maxWarmWebViews).coerceAtLeast(0)

    val isWarmLimitExceeded: Boolean
        get() = warmOverflowCount > 0

    val warmAccountIds: Set<String>
        get() = cachedWebViews.keys.toSet()

    val warmCount: Int
        get() = cachedWebViews.size

    /**
     * Health of one account for monitor/diagnostics UI. Pass
     * [hasMuseCookie] from [accountsWithMuseCookies] when known so a
     * sleeping, never-logged-in account reports NOT_LOGGED_IN instead of
     * a misleading SLEEPING. Renderer-dead wins over every other state.
     */
    fun healthStatus(accountId: String, hasMuseCookie: Boolean? = null): AccountHealth {
        val isWarm = cachedWebViews.containsKey(accountId)
        val state = when {
            accountId in recoveringAccountIds -> AccountHealthState.RECOVERING
            accountId in rendererGoneAccountIdSet -> AccountHealthState.RENDERER_DEAD
            accountId in sessionExpiredAccountIds -> AccountHealthState.NOT_LOGGED_IN
            hasMuseCookie == false -> AccountHealthState.NOT_LOGGED_IN
            !isWarm -> AccountHealthState.SLEEPING
            accountId in pausedAccountIds || accountId in loadingAccountIds ||
                accountId !in trustedMuseAccounts -> AccountHealthState.WARM
            else -> AccountHealthState.READY
        }
        return AccountHealth(
            accountId = accountId,
            state = state,
            isWarm = isWarm,
            isForeground = accountId == foregroundAccountId,
            isPinned = accountId in pinnedAccountIds,
            isProtectedGroupMember = accountId in protectedAccountIds,
            isPaused = accountId in pausedAccountIds,
            isOnTrustedMusePage = accountId in trustedMuseAccounts,
            hasMuseCookie = hasMuseCookie,
            lastRendererGoneAtMs = lastRendererGoneAtMs[accountId],
            warmCount = cachedWebViews.size,
            effectiveMaxWarm = maxWarmWebViews,
            ramWarning = ramWarningState
        )
    }

    /** Health of many accounts; [cookieAccountIds] null = cookie unknown. */
    fun healthStatuses(
        accountIds: List<String>,
        cookieAccountIds: Set<String>? = null
    ): List<AccountHealth> = accountIds.map { id ->
        healthStatus(id, hasMuseCookie = cookieAccountIds?.let { id in it })
    }

    fun isAccountWarm(accountId: String): Boolean = cachedWebViews.containsKey(accountId)

    fun isAccountPaused(accountId: String): Boolean = accountId in pausedAccountIds

    /**
     * Accounts that hold cookies for muse.ai itself (not just any cookie).
     * This is a hint that a session may exist, not proof of login. In the
     * shared fallback only the claimed account can be reported; reporting
     * every account would pretend the shared session belongs to all of them.
     */
    fun accountsWithCookies(accountIds: List<String>): Set<String> {
        if (!isMultiProfileSupported) {
            val owner = fallbackActiveAccountId ?: return emptySet()
            if (owner !in accountIds) return emptySet()
            val hasMuseCookie = runCatching {
                !CookieManager.getInstance().getCookie("https://muse.ai").isNullOrBlank()
            }.getOrDefault(false)
            return if (hasMuseCookie) setOf(owner) else emptySet()
        }
        val store = runCatching { ProfileStore.getInstance() }.getOrNull()
            ?: return emptySet()
        return buildSet {
            accountIds.forEach { id ->
                val hasMuseCookie = runCatching {
                    val cookies = store.getProfile(id)?.cookieManager
                    !cookies?.getCookie("https://muse.ai").isNullOrBlank() ||
                        !cookies?.getCookie("https://www.muse.ai").isNullOrBlank()
                }.getOrDefault(false)
                if (hasMuseCookie) add(id)
            }
        }
    }

    /** Alias with honest semantics; see [accountsWithCookies]. */
    fun accountsWithMuseCookies(accountIds: List<String>): Set<String> =
        accountsWithCookies(accountIds)

    /**
     * 1.9.12 session-cookie backup export. Reads each account profile's
     * CookieManager directly: no WebView is created or woken. Values are
     * returned only to the encrypted-backup caller and never logged. In
     * the shared fallback only the claimed owner's session can be told
     * apart, so only that account is exported.
     */
    fun exportSessionCookies(
        accountIds: List<String>
    ): List<AccountSessionBackup.CookieEntry> {
        val urls = listOf("https://muse.ai", "https://www.muse.ai")
        if (!isMultiProfileSupported) {
            val owner = fallbackActiveAccountId ?: return emptyList()
            if (owner !in accountIds) return emptyList()
            val manager = CookieManager.getInstance()
            return urls.flatMap { url ->
                AccountSessionBackup.parseCookieHeader(
                    owner, url, runCatching { manager.getCookie(url) }
                        .getOrNull()
                )
            }.distinctBy { "${it.domain}|${it.name}" }
        }
        val store = runCatching { ProfileStore.getInstance() }.getOrNull()
            ?: return emptyList()
        return accountIds.distinct().flatMap { id ->
            val manager = runCatching {
                store.getProfile(id)?.cookieManager
            }.getOrNull() ?: return@flatMap emptyList<AccountSessionBackup.CookieEntry>()
            urls.flatMap { url ->
                AccountSessionBackup.parseCookieHeader(
                    id, url, runCatching { manager.getCookie(url) }
                        .getOrNull()
                )
            }.distinctBy { "${it.domain}|${it.name}" }
        }
    }

    /**
     * Restore validated session cookies into each account profile without
     * waking any WebView. Returns counts only. The server may still
     * expire/revoke a restored session; that is reported honestly by the
     * caller, never hidden.
     */
    fun restoreSessionCookies(
        entries: List<AccountSessionBackup.CookieEntry>
    ): Pair<Int, Int> {
        val valid = entries.filter { AccountSessionBackup.isValid(it) }
        if (valid.isEmpty()) return 0 to 0
        var restored = 0
        val restoredAccounts = mutableSetOf<String>()
        if (!isMultiProfileSupported) {
            // Shared fallback: only the claimed owner may receive a
            // session, otherwise logins would silently mix.
            val owner = fallbackActiveAccountId ?: return 0 to 0
            val manager = CookieManager.getInstance()
            manager.setAcceptCookie(true)
            valid.filter { it.accountId == owner }.forEach { entry ->
                runCatching {
                    manager.setCookie(
                        entry.url,
                        "${entry.name}=${entry.value}; Domain=${entry.domain}" +
                            "; Path=/; Secure; HttpOnly"
                    )
                    restored++
                    restoredAccounts += entry.accountId
                }
            }
            runCatching { manager.flush() }
            return restoredAccounts.size to restored
        }
        val store = ProfileStore.getInstance()
        valid.groupBy { it.accountId }.forEach { (accountId, cookies) ->
            val manager = runCatching {
                store.getOrCreateProfile(accountId).cookieManager
            }.getOrNull() ?: return@forEach
            manager.setAcceptCookie(true)
            cookies.forEach { entry ->
                runCatching {
                    manager.setCookie(
                        entry.url,
                        "${entry.name}=${entry.value}; Domain=${entry.domain}" +
                            "; Path=/; Secure; HttpOnly"
                    )
                    restored++
                    restoredAccounts += accountId
                }
            }
            runCatching { manager.flush() }
        }
        return restoredAccounts.size to restored
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    fun getOrCreateWebView(
        context: Context,
        account: MuseAccount,
        onProgressChanged: (Int) -> Unit,
        onUsageCaptured: (MuseUsageQuota, isManual: Boolean) -> Unit,
        onUsageSyncFailed: () -> Unit,
        onRendererGone: () -> Unit,
        onShowFileChooser: (
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: WebChromeClient.FileChooserParams
        ) -> Boolean,
        onPageError: (String) -> Unit = {},
        onPermissionRequest: (PermissionRequest) -> Unit = { it.deny() },
        forBackground: Boolean = false
    ): WebView {
        // Background preparation must not overwrite the foreground page's
        // callbacks (progress/usage/error/renderer/permission/file chooser).
        // It may register only when the account has no callbacks at all;
        // a partial set means the foreground (or an earlier preparation)
        // owns them and none of them may be replaced piecemeal.
        val hasAnyCallbacks = account.id in progressCallbacks ||
            account.id in usageCallbacks || account.id in syncFailedCallbacks ||
            account.id in rendererGoneCallbacks || account.id in pageErrorCallbacks ||
            account.id in permissionCallbacks || account.id in fileChooserCallbacks
        val registerCallbacks = !forBackground || !hasAnyCallbacks
        if (registerCallbacks) {
            progressCallbacks[account.id] = onProgressChanged
            usageCallbacks[account.id] = onUsageCaptured
            syncFailedCallbacks[account.id] = onUsageSyncFailed
            rendererGoneCallbacks[account.id] = onRendererGone
            pageErrorCallbacks[account.id] = onPageError
            permissionCallbacks[account.id] = onPermissionRequest
            fileChooserCallbacks[account.id] = onShowFileChooser
        }
        if (!forBackground) {
            val previousForeground = foregroundAccountId
            if (previousForeground != null && previousForeground != account.id) {
                // The previous page is no longer visible: its pending
                // camera/mic prompt must not survive the switch, and its
                // event callbacks are no longer foreground-owned.
                denyPendingPermission(previousForeground)
                foregroundEventCallbackOwners.remove(previousForeground)
            }
            foregroundAccountId = account.id
            foregroundEventCallbackOwners.add(account.id)
            backgroundAccountIds.remove(account.id)
            if (!isMultiProfileSupported) fallbackActiveAccountId = account.id
        }
        rendererGoneAccountIdSet.remove(account.id)

        cachedWebViews[account.id]?.let { existing ->
            if (!forBackground) {
                (existing.parent as? ViewGroup)?.removeView(existing)
                setWebViewFocusability(existing, allowFocus = true)
            } else if (account.id != foregroundAccountId) {
                // Background preparation of the visible account must not
                // steal its focusability either.
                setWebViewFocusability(existing, allowFocus = false)
            }
            existing.post {
                existing.visibility = android.view.View.VISIBLE
                existing.alpha = 1f
                // Resume only when we actually paused it; unconditional
                // resumeTimers()/onResume() on every reuse also unpauses
                // timers globally for accounts meant to stay asleep.
                resumeWebViewIfPaused(account.id, existing)
                if (!forBackground) {
                    setAccountBackgroundState(account.id, inBackground = false)
                }
                existing.requestLayout()
                existing.invalidate()
                nudgeWebViewPaint(existing)
                if (existing.url.isNullOrBlank() || existing.url == "about:blank") {
                    existing.loadUrl(getSavedOrDefaultUrl(context, account))
                } else if (!forBackground && MuseSecurityPolicy.isTrustedMuseUrl(existing.url)) {
                    existing.evaluateJavascript("window.__museSyncUsageNow && window.__museSyncUsageNow(false)", null)
                }
            }
            trimWarmWebViews(exceptId = account.id)
            return existing
        }

        evictOldestWarmIfNeeded(exceptId = account.id)

        if (isMultiProfileSupported) {
            ProfileStore.getInstance().getOrCreateProfile(account.id)
        }

        val webView = WebView(context).apply {
            // Assign isolated profile immediately before touching WebSettings or navigation
            configureIsolatedProfile(this, account.id)

            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            // Match the (light) muse.ai page so loading never looks like a
            // dead black screen while switching accounts.
            setBackgroundColor(0xFFF4F6FA.toInt())
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setWebViewFocusability(this, allowFocus = !forBackground)

            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    val wv = v as? WebView ?: return
                    nudgeWebViewPaint(wv)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    // Do not onPause() here: detaching is how account
                    // switching reparents the WebView, and pausing mid-swap
                    // leaves a blank surface when it comes back.
                }
            })

            // Renderer background boleh dibunuh sistem lebih dulu;
            // foreground penting agar tidak blank saat dibuka.
            runCatching {
                setRendererPriorityPolicy(
                    if (forBackground) {
                        android.webkit.WebView.RENDERER_PRIORITY_WAIVED
                    } else {
                        android.webkit.WebView.RENDERER_PRIORITY_IMPORTANT
                    },
                    true
                )
            }
            settings.apply {
                javaScriptEnabled = true
                // Halaman Muse tidak butuh geolocation/zoom berat di latar.
                setGeolocationEnabled(false)
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                // The file chooser hands the page a picked File; it does not
                // need file/content URL access. Keep both off so a hostile
                // page cannot reach local files or content providers.
                allowFileAccess = false
                allowContentAccess = false
                allowFileAccessFromFileURLs = false
                allowUniversalAccessFromFileURLs = false
                safeBrowsingEnabled = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                useWideViewPort = true
                loadWithOverviewMode = true
                javaScriptCanOpenWindowsAutomatically = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
            }

            installBridge(this, context.applicationContext, account.id)

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    if (request.isForMainFrame != true) {
                        // Subframes (captcha/auth embeds) may load http(s)/
                        // blob/data, but never local or intent schemes. The
                        // bridge is origin-restricted regardless of frames.
                        val subScheme = uri.scheme?.lowercase()
                        return subScheme !in setOf("https", "http", "about", "blob", "data")
                    }
                    return handleMainFrameNavigation(context, account.id, view, request)
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    updateTrustedMuseState(account.id, url)
                    loadingAccountIds.add(account.id)
                    // New document: observer hooks must be reinstalled.
                    observerInjectedAccountIds.remove(account.id)
                    // Navigating away invalidates any pending camera/mic
                    // request minted by the previous page.
                    denyPendingPermission(account.id)
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    updateTrustedMuseState(account.id, url)
                    if (MuseSecurityPolicy.isTrustedMuseUrl(url)) {
                        saveLastMuseUrl(context, account.id, url)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    updateTrustedMuseState(account.id, url)
                    loadingAccountIds.remove(account.id)
                    if (view != null && MuseSecurityPolicy.isTrustedMuseUrl(url)) {
                        rendererGoneAccountIdSet.remove(account.id)
                        saveLastMuseUrl(context, account.id, url)
                        injectObserverOnce(account.id, view)
                        if (recoveringAccountIds.remove(account.id)) {
                            recoveryFailedAccountIds.remove(account.id)
                            recoveryAttempts.remove(account.id)
                            // Invalidate any pending timeout timer.
                            recoveryGenerations[account.id] =
                                (recoveryGenerations[account.id] ?: 0L) + 1L
                            onRecoveryStatus?.invoke(account.id, "")
                        }
                        restorePreservedDraft(account.id, view)
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        loadingAccountIds.remove(account.id)
                        val detail = error?.description?.toString()?.takeIf { it.isNotBlank() }
                            ?: "Halaman gagal dimuat"
                        pageErrorCallbacks[account.id]?.invoke(detail)
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    // Capture the callback BEFORE destroying: destroyWebView
                    // clears every callback map, so reading it afterwards
                    // (the 1.7.0 bug) meant the UI was never told and the
                    // account stayed blank. Invoke exactly once.
                    val callback = rendererGoneCallbacks[account.id]
                    rendererGoneAccountIdSet.add(account.id)
                    lastRendererGoneAtMs[account.id] = System.currentTimeMillis()
                    // 1.9.8: bounded recreation. Android killed this
                    // renderer (memory pressure, waived background
                    // priority, or a renderer crash); recreating
                    // immediately forever loops behind a stuck overlay
                    // on a RAM-short device. At most 3 automatic
                    // recreations with a growing pause, then give up
                    // honestly and wait for the owner's manual retry.
                    // Session cookies, the outbox, and preserved drafts
                    // live outside the renderer and survive.
                    val decision = RendererRecoveryPolicy.onRendererGone(
                        recoveryAttempts[account.id] ?: 0
                    )
                    val generation =
                        (recoveryGenerations[account.id] ?: 0L) + 1L
                    recoveryGenerations[account.id] = generation
                    if (decision.decision ==
                        RendererRecoveryPolicy.Decision.GIVE_UP
                    ) {
                        recoveringAccountIds.remove(account.id)
                        recoveryFailedAccountIds.add(account.id)
                        onRecoveryStatus?.invoke(
                            account.id, RendererRecoveryPolicy.failedText()
                        )
                        destroyWebView(
                            account.id, clearCache = false, rendererGone = true
                        )
                        // Notify UI of the failed state; the UI must not
                        // recreate while isRecoveryFailed (manual only).
                        callback?.invoke()
                        return true
                    }
                    recoveryAttempts[account.id] = decision.attempt
                    recoveringAccountIds.add(account.id)
                    recoveryFailedAccountIds.remove(account.id)
                    onRecoveryStatus?.invoke(
                        account.id,
                        RendererRecoveryPolicy.recoveringText(decision.attempt)
                    )
                    destroyWebView(
                        account.id, clearCache = false, rendererGone = true
                    )
                    if (decision.delayMs <= 0L) {
                        callback?.invoke()
                    } else {
                        mainHandler.postDelayed({
                            if (RendererRecoveryPolicy.isCurrentGeneration(
                                    generation,
                                    recoveryGenerations[account.id] ?: 0L
                                ) && account.id in recoveringAccountIds
                            ) {
                                callback?.invoke()
                            }
                        }, decision.delayMs)
                    }
                    return true
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressCallbacks[account.id]?.invoke(newProgress)
                }

                override fun onCloseWindow(window: WebView?) {
                    returnToMuseChat(context, account.id, account.targetUrl, showToast = true)
                }

                override fun onPermissionRequest(request: PermissionRequest?) {
                    if (request == null) return
                    val supported = setOf(
                        PermissionRequest.RESOURCE_VIDEO_CAPTURE,
                        PermissionRequest.RESOURCE_AUDIO_CAPTURE
                    )
                    val resources = request.resources?.toSet().orEmpty()
                    // Strict (1.8.0): camera/mic only for the account on
                    // screen while the app is foregrounded — pinned/group
                    // accounts in the background get nothing — only from
                    // the exact origin of the visible page (a trusted
                    // subdomain is a different origin), and only when
                    // every requested resource is camera or mic, so a
                    // bundled unsupported resource cannot ride along.
                    if (!isAppInForeground ||
                        account.id != foregroundAccountId ||
                        account.id in backgroundAccountIds ||
                        !MuseSecurityPolicy.isExactOriginMatch(request.origin, this@apply.url) ||
                        resources.isEmpty() ||
                        !resources.all { it in supported }
                    ) {
                        request.deny()
                        return
                    }
                    val callback = permissionCallbacks[account.id]
                    if (callback == null) {
                        request.deny()
                        return
                    }
                    // A new request supersedes the old one: deny the old
                    // instead of leaking it unanswered.
                    denyPendingPermission(account.id)
                    pendingPermissionRequests[account.id] = request
                    callback.invoke(request)
                }

                override fun onPermissionRequestCanceled(request: PermissionRequest?) {
                    super.onPermissionRequestCanceled(request)
                    // Only notify when this was the pending request; a
                    // stale cancellation must not clear a newer prompt
                    // the UI is currently showing.
                    if (pendingPermissionRequests[account.id] === request) {
                        pendingPermissionRequests.remove(account.id)
                        onPermissionRequestCanceledCallback?.invoke(account.id)
                    }
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    if (filePathCallback == null || fileChooserParams == null) {
                        return false
                    }
                    // Uploads only from an exact trusted Muse page, and via
                    // the latest registered callback (not the closure from
                    // whichever call created the WebView first).
                    if (!MuseSecurityPolicy.isTrustedMuseUrl(webView?.url)) {
                        filePathCallback.onReceiveValue(null)
                        return true
                    }
                    val callback = fileChooserCallbacks[account.id]
                    if (callback == null) {
                        filePathCallback.onReceiveValue(null)
                        return true
                    }
                    return callback.invoke(filePathCallback, fileChooserParams)
                }
            }

            setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                // Downloads only when the visible page is exact trusted
                // Muse; auth/connector/attacker pages get nothing.
                if (!MuseSecurityPolicy.isTrustedMuseUrl(this.url)) {
                    Toast.makeText(
                        context,
                        "Unduhan hanya diizinkan dari muse.ai",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setDownloadListener
                }
                enqueueDownload(
                    context = context,
                    webView = this,
                    profileId = account.id,
                    url = url,
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimeType = mimetype
                )
            }
        }

        cachedWebViews[account.id] = webView
        pausedAccountIds.remove(account.id)
        // 1.9.8: a recreated page must finish loading in time, otherwise
        // the attempt counts as failed instead of hanging on the overlay.
        if (account.id in recoveringAccountIds) {
            scheduleRecoveryLoadTimeout(account.id)
        }
        // Hard guarantee: whatever eviction could not free beforehand
        // (e.g. only pinned accounts were warm), the cap holds now.
        trimWarmWebViews(exceptId = account.id)
        return webView
    }

    private fun configureIsolatedProfile(webView: WebView, profileId: String) {
        if (isMultiProfileSupported) {
            bindIsolatedProfile(webView, profileId)
        } else {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(webView, true)
        }
    }

    internal fun bindIsolatedProfile(webView: WebView, profileId: String) {
        check(isMultiProfileSupported)
        val profile = ProfileStore.getInstance().getOrCreateProfile(profileId)
        WebViewCompat.setProfile(webView, profileId)
        profile.cookieManager.setAcceptCookie(true)
        profile.cookieManager.setAcceptThirdPartyCookies(webView, true)
    }

    private fun updateTrustedMuseState(accountId: String, url: String?) {
        if (MuseSecurityPolicy.isTrustedMuseUrl(url)) {
            trustedMuseAccounts.add(accountId)
        } else {
            trustedMuseAccounts.remove(accountId)
        }
    }

    private fun openExternal(context: Context, uri: Uri) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        }.onFailure {
            Toast.makeText(context, "Tidak ada aplikasi untuk membuka tautan ini", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Main-frame navigation policy. Exact Muse HTTPS stays inside; known
     * login hosts and redirect/programmatic auth-or-connector chains stay
     * inside but contained (no bridge, observer, permission, chooser, or
     * download — those all re-check the exact origin). A user-tapped link
     * to any other site opens in the external browser. Dangerous schemes
     * and userinfo tricks are blocked.
     */
    private fun handleMainFrameNavigation(
        context: Context,
        accountId: String,
        view: WebView?,
        request: WebResourceRequest
    ): Boolean {
        val uri = request.url ?: return true
        val scheme = uri.scheme?.lowercase().orEmpty()

        if (!uri.userInfo.isNullOrEmpty()) {
            Toast.makeText(context, "Tautan dengan kredensial tersembunyi diblokir", Toast.LENGTH_SHORT).show()
            return true
        }

        when (scheme) {
            "https" -> {
                if (MuseSecurityPolicy.isTrustedMuseUri(uri)) return false
                if (MuseSecurityPolicy.isKnownAuthUri(uri)) return false
                val currentUrl = view?.url
                val fromTrustedOrAuth = MuseSecurityPolicy.isTrustedMuseUrl(currentUrl) ||
                    MuseSecurityPolicy.isKnownAuthUri(
                        runCatching { Uri.parse(currentUrl.orEmpty()) }.getOrNull()
                    )
                // Server redirects and script-driven hops of an auth or
                // connector flow that started on Muse: render contained.
                if (request.isRedirect || (!request.hasGesture() && fromTrustedOrAuth)) {
                    return false
                }
                openExternal(context, uri)
                return true
            }
            "http" -> {
                if (MuseSecurityPolicy.isMuseHost(uri.host)) {
                    // Never load Muse over plaintext; upgrade in place.
                    val upgraded = uri.buildUpon().scheme("https").build()
                    view?.loadUrl(upgraded.toString())
                    return true
                }
                if (request.hasGesture()) openExternal(context, uri)
                return true
            }
            "about" -> return uri.toString() != "about:blank"
            "blob" -> {
                // Blob previews minted by a Muse page only:
                // blob:https://muse.ai/<uuid>
                val inner = uri.toString().removePrefix("blob:")
                return !MuseSecurityPolicy.isTrustedMuseUrl(inner)
            }
            "tel", "mailto", "sms", "geo", "market" -> {
                openExternal(context, uri)
                return true
            }
            else -> {
                Toast.makeText(
                    context,
                    "Tautan skema $scheme diblokir demi keamanan",
                    Toast.LENGTH_SHORT
                ).show()
                return true
            }
        }
    }

    private val isWebMessageBridgeSupported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

    /**
     * Install the JS bridge. Preferred path: AndroidX WebKit
     * addWebMessageListener with exact origin rules, so the native object
     * simply does not exist on non-Muse origins; every message is still
     * re-validated against its source origin and must come from the main
     * frame. Fallback for very old WebViews: a classic JavascriptInterface
     * whose every entry point re-checks that the account's main frame is
     * currently on a trusted Muse page.
     */
    private fun installBridge(webView: WebView, appContext: Context, accountId: String) {
        if (isWebMessageBridgeSupported) {
            val installed = runCatching {
                WebViewCompat.addWebMessageListener(
                    webView,
                    NATIVE_BRIDGE_NAME,
                    MuseSecurityPolicy.TRUSTED_ORIGIN_RULES
                ) { _, message, sourceOrigin, isMainFrame, _ ->
                    if (!isMainFrame) return@addWebMessageListener
                    if (!MuseSecurityPolicy.isTrustedMuseUri(sourceOrigin)) {
                        return@addWebMessageListener
                    }
                    if (message.type != WebMessageCompat.TYPE_STRING) {
                        return@addWebMessageListener
                    }
                    val data = message.data ?: return@addWebMessageListener
                    if (data.length > MAX_BRIDGE_MESSAGE_CHARS) return@addWebMessageListener
                    val envelope = runCatching { JSONObject(data) }.getOrNull()
                        ?: return@addWebMessageListener
                    val type = envelope.optString("type", "")
                    val args = envelope.optJSONArray("args") ?: JSONArray()
                    handleBridgeMessage(appContext, accountId, type, args)
                }
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    WebViewCompat.addDocumentStartJavaScript(
                        webView,
                        BRIDGE_SHIM_JS,
                        MuseSecurityPolicy.TRUSTED_ORIGIN_RULES
                    )
                }
            }.isSuccess
            if (installed) return
        }
        webView.addJavascriptInterface(
            MuseUsageBridge(appContext, accountId),
            "MuseContainerBridge"
        )
    }

    /** Shim is only needed (and only injected) on the WebMessage path. */
    private fun bridgeShimJs(): String =
        if (isWebMessageBridgeSupported) BRIDGE_SHIM_JS else ""

    /**
     * Single dispatch for every bridge call, reached only after origin
     * validation. Argument sizes are capped here so a compromised Muse
     * page (XSS) still cannot flood native code or storage.
     */
    private fun handleBridgeMessage(
        appContext: Context,
        accountId: String,
        type: String,
        args: JSONArray
    ) {
        fun str(index: Int, maxChars: Int): String =
            args.optString(index, "").take(maxChars)
        when (type) {
            "onUrlChanged" -> saveLastMuseUrl(appContext, accountId, str(0, 4096))
            "onConnectorComplete" -> {
                val reason = str(0, 64)
                returnToMuseChat(appContext, accountId, showToast = reason == "connected")
            }
            "onBlobDownloadStart" -> startBlobDownloadSession(
                appContext = appContext,
                accountId = accountId,
                sessionId = str(0, 64),
                suggestedFileName = str(1, 512),
                mimeType = str(2, 256),
                totalBytes = args.optLong(3, -1L)
            )
            "onBlobDownloadChunk" -> appendBlobDownloadChunk(
                accountId = accountId,
                sessionId = str(0, 64),
                index = args.optInt(1, -1),
                totalChunks = args.optInt(2, -1),
                base64Chunk = args.optString(3, "")
            )
            "onBlobDownloadFinish" -> finishBlobDownloadSession(str(0, 64))
            "onBlobDownloadAbort" -> abortBlobDownloadSession(str(0, 64), notify = false)
            "onBlobDownloadData" -> saveDataUrlAsync(
                appContext = appContext,
                accountId = accountId,
                dataUrl = args.optString(0, ""),
                suggestedFileName = str(1, 512),
                fallbackMimeType = str(2, 256)
            )
            "onBlobDownloadFailed" -> {
                val reason = str(0, 200)
                mainHandler.post {
                    Toast.makeText(
                        appContext,
                        reason.ifBlank { "Gagal mengunduh file dari Muse" },
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            "onUsageParsed" -> {
                val jsonPayload = args.optString(0, "")
                if (jsonPayload.length > MAX_BRIDGE_JSON_CHARS) return
                val parsed = runCatching {
                    val obj = JSONObject(jsonPayload)
                    MuseUsageQuota(
                        planName = obj.optString("planName", "").trim().take(120),
                        weeklyUsedPercent = if (obj.has("weeklyUsedPercent") && !obj.isNull("weeklyUsedPercent")) {
                            obj.optInt("weeklyUsedPercent").coerceIn(0, 100)
                        } else {
                            null
                        },
                        weeklyResetText = obj.optString("weeklyResetText", "").trim().take(120),
                        additionalUsedPercent = if (obj.has("additionalUsedPercent") && !obj.isNull("additionalUsedPercent")) {
                            obj.optInt("additionalUsedPercent").coerceIn(0, 100)
                        } else {
                            null
                        },
                        additionalLeftText = obj.optString("additionalLeftText", "").trim().take(120),
                        additionalPermanent = obj.optBoolean("additionalPermanent", false),
                        syncedAtEpochMs = System.currentTimeMillis()
                    )
                }.getOrNull() ?: return
                if (parsed.weeklyUsedPercent == null && parsed.additionalUsedPercent == null) return
                sessionExpiredAccountIds.remove(accountId)
                val isManual = args.optBoolean(1, false)
                mainHandler.post { usageCallbacks[accountId]?.invoke(parsed, isManual) }
            }
            "onSyncFailed" -> mainHandler.post { syncFailedCallbacks[accountId]?.invoke() }
            "onIdentityDetected" -> {
                val clean = str(0, 200).trim()
                if (clean.isNotEmpty()) {
                    sessionExpiredAccountIds.remove(accountId)
                    mainHandler.post { identityCallbacks[accountId]?.invoke(clean) }
                }
            }
            "onSessionStatus" -> {
                val cleanState = str(0, 200).trim().takeIf { it.isNotEmpty() }
                val cleanName = str(1, 200).trim().takeIf { it.isNotEmpty() }
                val expired = args.optBoolean(2, false)
                if (expired) {
                    sessionExpiredAccountIds.add(accountId)
                } else if (cleanState != null || cleanName != null) {
                    sessionExpiredAccountIds.remove(accountId)
                }
                mainHandler.post {
                    sessionStatusCallbacks[accountId]?.invoke(cleanState, cleanName, expired)
                }
            }
            "onIncomingMessage" -> {
                val clean = str(0, 1000).trim()
                mainHandler.post { incomingMessageCallbacks[accountId]?.invoke(clean) }
            }
            "onApprovalsUpdated" -> {
                val count = args.optInt(0, 0).coerceIn(0, 10_000)
                mainHandler.post { approvalsCallbacks[accountId]?.invoke(count) }
            }
            "onScheduledTasksUpdated" -> {
                val tasksJson = args.optString(0, "")
                if (tasksJson.length > MAX_BRIDGE_JSON_CHARS) return
                val list = runCatching {
                    val arr = JSONArray(tasksJson)
                    buildList {
                        for (i in 0 until minOf(arr.length(), 100)) {
                            val item = arr.optString(i, "").trim().take(500)
                            if (item.isNotEmpty()) add(item)
                        }
                    }
                }.getOrDefault(emptyList())
                mainHandler.post { scheduledTasksCallbacks[accountId]?.invoke(list) }
            }
            else -> Unit // Unknown bridge call: ignore.
        }
    }

    /** Rate limit shared by blob/data/HTTPS download starts per account. */
    private fun tryAcquireDownloadSlot(accountId: String): Boolean {
        val now = System.currentTimeMillis()
        val starts = downloadStartTimesMs.getOrPut(accountId) { ArrayDeque() }
        synchronized(starts) {
            while (starts.isNotEmpty() && now - starts.first() > DOWNLOAD_RATE_WINDOW_MS) {
                starts.removeFirst()
            }
            if (starts.size >= MAX_DOWNLOAD_STARTS_PER_WINDOW) return false
            starts.addLast(now)
            return true
        }
    }

    private fun enqueueDownload(
        context: Context,
        webView: WebView,
        profileId: String,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String
    ) {
        // Caller (download listener) already verified the visible page is
        // exact trusted Muse. Re-check here so no other path can skip it.
        if (!MuseSecurityPolicy.isTrustedMuseUrl(webView.url)) return
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
        val scheme = uri.scheme?.lowercase()

        if (scheme == "blob") {
            val inner = url.removePrefix("blob:")
            if (!MuseSecurityPolicy.isTrustedMuseUrl(inner)) {
                Toast.makeText(context, "Unduhan blob dari asal tidak dikenal diblokir", Toast.LENGTH_SHORT).show()
                return
            }
            fetchBlobDownload(
                context = context,
                webView = webView,
                blobUrl = url,
                contentDisposition = contentDisposition,
                mimeType = mimeType
            )
            return
        }

        if (scheme == "data") {
            val suggested = URLUtil.guessFileName(url, contentDisposition, mimeType)
            saveDataUrlAsync(
                appContext = context.applicationContext,
                accountId = profileId,
                dataUrl = url,
                suggestedFileName = suggested,
                fallbackMimeType = mimeType
            )
            return
        }

        if (scheme == "http") {
            // No plaintext downgrade for file downloads.
            Toast.makeText(context, "Unduhan HTTP diblokir; gunakan tautan HTTPS", Toast.LENGTH_SHORT).show()
            return
        }
        if (scheme != "https" || !uri.userInfo.isNullOrEmpty()) {
            Toast.makeText(
                context,
                "Unduhan skema $scheme belum didukung langsung.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        if (!tryAcquireDownloadSlot(profileId)) {
            Toast.makeText(context, "Terlalu banyak unduhan; tunggu sebentar", Toast.LENGTH_SHORT).show()
            return
        }

        runCatching {
            val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val fileName = resolveSafeDownloadFileName(guessed, mimeType)
                ?: run {
                    Toast.makeText(
                        context,
                        "Jenis file ini diblokir demi keamanan",
                        Toast.LENGTH_SHORT
                    ).show()
                    return
                }
            // Cookies are only ever attached for exact Muse hosts, never
            // leaked to a CDN or third-party download host.
            val cookie = if (MuseSecurityPolicy.isTrustedMuseUri(uri)) {
                if (isMultiProfileSupported) {
                    runCatching { ProfileStore.getInstance().getProfile(profileId) }
                        .getOrNull()
                        ?.cookieManager
                        ?.getCookie(url)
                } else {
                    CookieManager.getInstance().getCookie(url)
                }
            } else {
                null
            }

            val request = DownloadManager.Request(uri).apply {
                setMimeType(MuseSecurityPolicy.normalizedMimeType(mimeType).ifBlank { null })
                if (!cookie.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookie)
                }
                if (userAgent.isNotBlank()) {
                    addRequestHeader("User-Agent", userAgent)
                }
                setTitle(fileName)
                setDescription("Mengunduh dari Muse AI")
                setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }

            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
            Toast.makeText(context, "Mengunduh $fileName", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, "Gagal memulai unduhan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun fetchBlobDownload(
        context: Context,
        webView: WebView,
        blobUrl: String,
        contentDisposition: String,
        mimeType: String
    ) {
        Toast.makeText(context, "Menyiapkan unduhan...", Toast.LENGTH_SHORT).show()
        val guessed = runCatching {
            URLUtil.guessFileName(blobUrl, contentDisposition, mimeType)
        }.getOrDefault("")
        val qUrl = JSONObject.quote(blobUrl)
        val qName = JSONObject.quote(guessed)
        val qMime = JSONObject.quote(mimeType)
        // The blob is streamed to native code in bounded base64 chunks
        // (256 KiB raw each) after a size check, instead of one giant
        // data-URL string that could OOM the renderer or the app.
        val script = bridgeShimJs() + """
            (async function() {
              var sessionId = 'dl' + Date.now().toString(36) + Math.random().toString(36).slice(2, 12);
              try {
                var targetUrl = $qUrl;
                var cachedEntry = window.__museBlobCache && window.__museBlobCache[targetUrl];
                var blob = cachedEntry && cachedEntry.blob ? cachedEntry.blob : null;
                if (!blob) {
                  var res = await fetch(targetUrl);
                  if (!res.ok) throw new Error('HTTP ' + res.status);
                  blob = await res.blob();
                }
                var preferredName = (window.__museBlobNames && window.__museBlobNames[targetUrl]) || $qName || '';
                var resolvedMime = (blob && blob.type) || $qMime || 'application/octet-stream';
                if (!window.MuseContainerBridge || !window.MuseContainerBridge.onBlobDownloadStart) {
                  throw new Error('Bridge unduhan tidak tersedia');
                }
                if (blob.size > $MAX_DOWNLOAD_BYTES) {
                  window.MuseContainerBridge.onBlobDownloadFailed(
                    'File melebihi batas ' + Math.round($MAX_DOWNLOAD_BYTES / 1048576) + ' MB');
                  return;
                }
                window.MuseContainerBridge.onBlobDownloadStart(
                  sessionId, String(preferredName || ''), String(resolvedMime || ''), blob.size);
                var buffer = await blob.arrayBuffer();
                var bytes = new Uint8Array(buffer);
                var chunkSize = $BLOB_CHUNK_RAW_BYTES;
                var totalChunks = Math.max(1, Math.ceil(bytes.length / chunkSize));
                for (var index = 0; index < totalChunks; index++) {
                  var slice = bytes.subarray(index * chunkSize, Math.min(bytes.length, (index + 1) * chunkSize));
                  var binary = '';
                  for (var offset = 0; offset < slice.length; offset += 32768) {
                    binary += String.fromCharCode.apply(
                      null, slice.subarray(offset, Math.min(slice.length, offset + 32768)));
                  }
                  window.MuseContainerBridge.onBlobDownloadChunk(
                    sessionId, index, totalChunks, btoa(binary));
                  await new Promise(function(resolve) { setTimeout(resolve, 0); });
                }
                window.MuseContainerBridge.onBlobDownloadFinish(sessionId);
              } catch (e) {
                try {
                  if (window.MuseContainerBridge && window.MuseContainerBridge.onBlobDownloadAbort) {
                    window.MuseContainerBridge.onBlobDownloadAbort(sessionId);
                  }
                  if (window.MuseContainerBridge && window.MuseContainerBridge.onBlobDownloadFailed) {
                    window.MuseContainerBridge.onBlobDownloadFailed(
                      String((e && e.message) || e || 'error'));
                  }
                } catch (ignored) {}
              }
            })();
        """.trimIndent()
        webView.post {
            if (MuseSecurityPolicy.isTrustedMuseUrl(webView.url)) {
                webView.evaluateJavascript(script, null)
            }
        }
    }

    private class BlobDownloadSession(
        val appContext: Context,
        val accountId: String,
        val sessionId: String,
        val fileName: String,
        val mimeType: String,
        val totalBytes: Long,
        val tempFile: File
    ) {
        var expectedIndex: Int = 0
        var acceptedBytes: Long = 0L
        var writtenBytes: Long = 0L
        var output: BufferedOutputStream? = null
        @Volatile var failed: Boolean = false
        @Volatile var lastActivityMs: Long = System.currentTimeMillis()
    }

    private fun downloadTempDir(appContext: Context): File =
        File(appContext.cacheDir, "muse-downloads").apply { mkdirs() }

    private fun cleanupStaleDownloadSessions() {
        val now = System.currentTimeMillis()
        downloadSessions.values
            .filter { now - it.lastActivityMs > DOWNLOAD_SESSION_TIMEOUT_MS }
            .forEach { abortBlobDownloadSession(it.sessionId, notify = false) }
    }

    private fun startBlobDownloadSession(
        appContext: Context,
        accountId: String,
        sessionId: String,
        suggestedFileName: String,
        mimeType: String,
        totalBytes: Long
    ) {
        cleanupStaleDownloadSessions()
        fun reject(message: String) {
            mainHandler.post { Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show() }
        }
        if (!SESSION_ID_REGEX.matches(sessionId)) return
        if (totalBytes <= 0L || totalBytes > MAX_DOWNLOAD_BYTES) {
            reject("Ukuran file tidak valid atau melebihi batas 50 MB")
            return
        }
        val fileName = resolveSafeDownloadFileName(suggestedFileName, mimeType)
        if (fileName == null) {
            reject("Jenis file ini diblokir demi keamanan")
            return
        }
        if (downloadSessions.size >= MAX_CONCURRENT_DOWNLOADS ||
            downloadSessions.values.count { it.accountId == accountId } >= MAX_CONCURRENT_DOWNLOADS_PER_ACCOUNT
        ) {
            reject("Unduhan lain masih berjalan; tunggu sebentar")
            return
        }
        if (!tryAcquireDownloadSlot(accountId)) {
            reject("Terlalu banyak unduhan; tunggu sebentar")
            return
        }
        downloadAppContext = appContext
        val session = BlobDownloadSession(
            appContext = appContext,
            accountId = accountId,
            sessionId = sessionId,
            fileName = fileName,
            mimeType = MuseSecurityPolicy.normalizedMimeType(mimeType)
                .ifBlank { "application/octet-stream" },
            totalBytes = totalBytes,
            tempFile = File(downloadTempDir(appContext), "$sessionId.part")
        )
        if (downloadSessions.putIfAbsent(sessionId, session) != null) return
        try {
            downloadExecutor.execute {
                runCatching {
                    session.tempFile.delete()
                    session.output = BufferedOutputStream(FileOutputStream(session.tempFile))
                }.onFailure { session.failed = true }
            }
        } catch (e: RejectedExecutionException) {
            downloadSessions.remove(sessionId)
            reject("Antrean unduhan penuh; coba lagi")
        }
    }

    private fun appendBlobDownloadChunk(
        accountId: String,
        sessionId: String,
        index: Int,
        totalChunks: Int,
        base64Chunk: String
    ) {
        val session = downloadSessions[sessionId] ?: return
        if (session.accountId != accountId || session.failed) return
        if (base64Chunk.length > MAX_BLOB_CHUNK_BASE64_CHARS ||
            totalChunks <= 0 || totalChunks > MAX_BLOB_CHUNKS
        ) {
            abortBlobDownloadSession(sessionId, notify = true)
            return
        }
        synchronized(session) {
            if (index != session.expectedIndex) {
                abortBlobDownloadSession(sessionId, notify = true)
                return
            }
            val estimatedBytes = base64Chunk.length.toLong() * 3L / 4L
            if (session.acceptedBytes + estimatedBytes > session.totalBytes + BLOB_CHUNK_RAW_BYTES ||
                session.acceptedBytes + estimatedBytes > MAX_DOWNLOAD_BYTES
            ) {
                abortBlobDownloadSession(sessionId, notify = true)
                return
            }
            session.expectedIndex += 1
            session.acceptedBytes += estimatedBytes
            session.lastActivityMs = System.currentTimeMillis()
        }
        try {
            downloadExecutor.execute {
                if (session.failed) return@execute
                runCatching {
                    val bytes = Base64.decode(base64Chunk, Base64.DEFAULT)
                    val out = session.output ?: error("Sesi unduhan belum siap")
                    out.write(bytes)
                    session.writtenBytes += bytes.size
                    if (session.writtenBytes > session.totalBytes) {
                        error("Data unduhan melebihi ukuran yang dinyatakan")
                    }
                }.onFailure { session.failed = true }
            }
        } catch (e: RejectedExecutionException) {
            abortBlobDownloadSession(sessionId, notify = true)
        }
    }

    private fun finishBlobDownloadSession(sessionId: String) {
        val session = downloadSessions.remove(sessionId) ?: return
        try {
            downloadExecutor.execute {
                val result = runCatching {
                    session.output?.flush()
                    session.output?.close()
                    session.output = null
                    check(!session.failed) { "Unduhan gagal di tengah jalan" }
                    check(session.writtenBytes == session.totalBytes) {
                        "Ukuran file tidak lengkap (${session.writtenBytes}/${session.totalBytes})"
                    }
                    session.tempFile
                }
                result.onSuccess { tempFile ->
                    saveFinishedDownload(session, tempFile)
                }.onFailure { err ->
                    runCatching { session.output?.close() }
                    session.tempFile.delete()
                    mainHandler.post {
                        val msg = err.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: "Gagal menyimpan unduhan"
                        Toast.makeText(session.appContext, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        } catch (e: RejectedExecutionException) {
            session.failed = true
            runCatching { session.output?.close() }
            session.tempFile.delete()
        }
    }

    // Application context of the most recent download, for executor-side
    // saving/toasts. Application context only; never an Activity.
    @Volatile
    private var downloadAppContext: Context? = null

    private fun saveFinishedDownload(session: BlobDownloadSession, tempFile: File) {
        val appContext = session.appContext
        runCatching {
            saveFileToDownloads(appContext, session.fileName, session.mimeType, tempFile)
        }.onSuccess {
            tempFile.delete()
            mainHandler.post {
                Toast.makeText(
                    appContext,
                    "Tersimpan di Download: ${session.fileName}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }.onFailure { err ->
            tempFile.delete()
            mainHandler.post {
                val msg = err.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Gagal menyimpan unduhan"
                Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun abortBlobDownloadSession(sessionId: String, notify: Boolean) {
        val session = downloadSessions.remove(sessionId) ?: return
        session.failed = true
        runCatching {
            downloadExecutor.execute {
                runCatching { session.output?.close() }
                session.output = null
                session.tempFile.delete()
            }
        }.onFailure {
            runCatching { session.output?.close() }
            session.tempFile.delete()
        }
        if (notify) {
            mainHandler.post {
                downloadAppContext?.let {
                    Toast.makeText(it, "Unduhan dibatalkan demi keamanan", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun abortDownloadSessionsForAccount(accountId: String) {
        downloadSessions.values
            .filter { it.accountId == accountId }
            .forEach { abortBlobDownloadSession(it.sessionId, notify = false) }
    }

    private fun saveDataUrlAsync(
        appContext: Context,
        accountId: String,
        dataUrl: String,
        suggestedFileName: String,
        fallbackMimeType: String
    ) {
        downloadAppContext = appContext
        // Reject oversized payloads before any decoding: base64 expands by
        // ~4/3, so cap the string itself well below OOM territory.
        if (dataUrl.length > MAX_DATA_URL_CHARS) {
            mainHandler.post {
                Toast.makeText(appContext, "File melebihi batas 50 MB", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (!tryAcquireDownloadSlot(accountId)) {
            mainHandler.post {
                Toast.makeText(appContext, "Terlalu banyak unduhan; tunggu sebentar", Toast.LENGTH_SHORT).show()
            }
            return
        }
        try {
            downloadExecutor.execute {
                var tempFile: File? = null
                runCatching {
                    val commaIdx = dataUrl.indexOf(',')
                    require(commaIdx > 0) { "Format data unduhan tidak valid" }
                    val meta = dataUrl.substring(5, commaIdx) // strip "data:"
                    val payload = dataUrl.substring(commaIdx + 1)
                    val isBase64 = meta.endsWith(";base64", ignoreCase = true)
                    val extractedMime = meta.substringBefore(';').trim()
                    val mimeType = MuseSecurityPolicy.normalizedMimeType(
                        extractedMime.ifBlank { fallbackMimeType }
                    ).ifBlank { "application/octet-stream" }
                    val finalName = resolveSafeDownloadFileName(suggestedFileName, mimeType)
                        ?: error("Jenis file ini diblokir demi keamanan")

                    val temp = File.createTempFile("muse-data-", ".part", downloadTempDir(appContext))
                    tempFile = temp
                    var written = 0L
                    BufferedOutputStream(FileOutputStream(temp)).use { out ->
                        if (isBase64) {
                            // Stream-decode in bounded chunks; never hold the
                            // whole decoded file plus base64 in RAM at once.
                            val decoder = android.util.Base64InputStream(
                                ByteArrayInputStream(payload.toByteArray(Charsets.US_ASCII)),
                                Base64.DEFAULT
                            )
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = decoder.read(buffer)
                                if (read < 0) break
                                written += read
                                require(written <= MAX_DOWNLOAD_BYTES) {
                                    "File melebihi batas 50 MB"
                                }
                                out.write(buffer, 0, read)
                            }
                        } else {
                            val bytes = URLDecoder.decode(payload, "UTF-8")
                                .toByteArray(Charsets.UTF_8)
                            require(bytes.size <= MAX_DOWNLOAD_BYTES) {
                                "File melebihi batas 50 MB"
                            }
                            written = bytes.size.toLong()
                            out.write(bytes)
                        }
                    }
                    require(written > 0L) { "File kosong" }
                    saveFileToDownloads(appContext, finalName, mimeType, temp)
                    temp.delete()
                    mainHandler.post {
                        Toast.makeText(
                            appContext,
                            "Tersimpan di Download: $finalName",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }.onFailure { err ->
                    tempFile?.delete()
                    mainHandler.post {
                        val msg = err.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: "Gagal menyimpan unduhan"
                        Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        } catch (e: RejectedExecutionException) {
            mainHandler.post {
                Toast.makeText(appContext, "Antrean unduhan penuh; coba lagi", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * Sanitized download name, or null when the extension/MIME is dangerous
     * and the file must be blocked outright. Double extensions are flattened
     * (`file.apk.pdf` -> `file_apk.pdf`) and length is capped.
     */
    private fun resolveSafeDownloadFileName(rawName: String, mimeType: String): String? {
        val normalizedMime = MuseSecurityPolicy.normalizedMimeType(mimeType)
        if (MuseSecurityPolicy.isDangerousMimeType(normalizedMime)) return null
        val cleaned = rawName.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[\\/:*?\"<>|\u0000-\u001F]+"), "_")
            .trim()
            .trimStart('.')
        if (MuseSecurityPolicy.isDangerousFileName(cleaned)) return null
        val extFromMime = MimeTypeMap.getSingleton()
            .getExtensionFromMimeType(normalizedMime)
            ?.takeIf { it.isNotBlank() }
            ?: when (normalizedMime) {
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
                "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
                "text/markdown" -> "md"
                "text/csv" -> "csv"
                "application/json" -> "json"
                "application/pdf" -> "pdf"
                "application/zip" -> "zip"
                else -> null
            }
        if (extFromMime != null && extFromMime in MuseSecurityPolicy.DANGEROUS_EXTENSIONS) {
            return null
        }

        val isGeneric = cleaned.isBlank() ||
            cleaned.equals("downloadfile.bin", ignoreCase = true) ||
            cleaned.equals("downloadfile", ignoreCase = true) ||
            cleaned.matches(Regex("^[0-9a-f]{8}-[0-9a-f-]{20,}(\\.bin)?$", RegexOption.IGNORE_CASE))

        var baseName = if (isGeneric) {
            "muse_file_${System.currentTimeMillis()}"
        } else {
            cleaned
        }

        if (baseName.endsWith(".bin", ignoreCase = true) && extFromMime != null && extFromMime != "bin") {
            baseName = baseName.dropLast(4) + ".$extFromMime"
        } else if (!baseName.contains('.') && extFromMime != null) {
            baseName = "$baseName.$extFromMime"
        }

        val ext = MuseSecurityPolicy.extensionOf(baseName)
        if (ext in MuseSecurityPolicy.DANGEROUS_EXTENSIONS) return null
        val stem = if (ext.isNotEmpty()) {
            baseName.dropLast(ext.length + 1)
        } else {
            baseName
        }.replace('.', '_').trim().trimStart('.')
            .ifBlank { "muse_file_${System.currentTimeMillis()}" }
        val cappedStem = stem.take(MAX_DOWNLOAD_NAME_CHARS)
        return if (ext.isNotEmpty()) "$cappedStem.$ext" else cappedStem
    }

    /** Stream [source] into Downloads; partial files are removed on failure. */
    private fun saveFileToDownloads(
        appContext: Context,
        fileName: String,
        mimeType: String,
        source: File
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Tidak bisa membuat file di folder Download")
            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    FileInputStream(source).use { input -> input.copyTo(out) }
                    out.flush()
                } ?: error("Gagal membuka aliran tulis file")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
            } catch (t: Throwable) {
                runCatching { resolver.delete(itemUri, null, null) }
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                ?.takeIf { it.exists() || it.mkdirs() }
                ?: appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: appContext.filesDir
            var target = File(dir, fileName)
            var suffix = 1
            while (target.exists()) {
                val stem = fileName.substringBeforeLast('.', fileName)
                val ext = fileName.substringAfterLast('.', "")
                target = File(dir, if (ext.isNotEmpty() && fileName.contains('.')) "${stem}_$suffix.$ext" else "${stem}_$suffix")
                suffix++
            }
            try {
                FileOutputStream(target).use { out ->
                    FileInputStream(source).use { input -> input.copyTo(out) }
                    out.flush()
                }
            } catch (t: Throwable) {
                target.delete()
                throw t
            }
            runCatching {
                MediaScannerConnection.scanFile(appContext, arrayOf(target.absolutePath), arrayOf(mimeType), null)
            }
        }
    }

    /**
     * Pause [webView] only if it is not already paused. Pausing also
     * drops any pending camera/mic request: a paused page is not the
     * visible foreground page anymore.
     */
    private fun pauseWebViewIfNeeded(accountId: String, webView: WebView) {
        denyPendingPermission(accountId)
        if (pausedAccountIds.add(accountId)) {
            runCatching { webView.onPause() }
        }
    }

    /**
     * Resume [webView] only if we paused it. resumeTimers() is global to
     * every WebView, so calling it unconditionally (the old behaviour on
     * every reuse/nudge) also woke timers of accounts meant to sleep.
     */
    private fun resumeWebViewIfPaused(accountId: String, webView: WebView) {
        if (pausedAccountIds.remove(accountId)) {
            runCatching { webView.resumeTimers() }
            runCatching { webView.onResume() }
        }
    }

    fun pauseOtherWebViews(exceptId: String? = null) {
        cachedWebViews.forEach { (id, webView) ->
            if (id != exceptId) pauseWebViewIfNeeded(id, webView)
        }
    }

    fun pauseAllWebViews(exceptIds: Set<String> = emptySet()) {
        cachedWebViews.forEach { (id, webView) ->
            if (id !in exceptIds) pauseWebViewIfNeeded(id, webView)
        }
    }

    fun nudgeWarmWebViews(accountIds: Set<String>) {
        accountIds.forEach { id ->
            val webView = cachedWebViews[id] ?: return@forEach
            runCatching {
                resumeWebViewIfPaused(id, webView)
                nudgeWebViewPaint(webView)
                webView.evaluateJavascript("window.dispatchEvent(new Event('focus'));", null)
            }
        }
    }

    fun resumeActiveWebView(accountId: String) {
        val webView = cachedWebViews[accountId] ?: return
        runCatching {
            resumeWebViewIfPaused(accountId, webView)
            setWebViewFocusability(webView, allowFocus = true)
            nudgeWebViewPaint(webView)
        }
    }

    fun resumeAllWarmWebViews() {
        // Strict sleep: only the manually opened foreground account and
        // active-group members (pinned/lease) stay awake. Warm accounts
        // outside the active group are paused here and slept by
        // enforceStrictSleep; heartbeat/recovery never wakes them.
        cachedWebViews.forEach { (id, webView) ->
            val mayStayAwake = id == foregroundAccountId ||
                (id in activeGroupMemberIds &&
                    (id in pinnedAccountIds || id in protectedAccountIds ||
                        id in leaseAccountIds))
            if (mayStayAwake) {
                resumeWebViewIfPaused(id, webView)
            } else {
                pauseWebViewIfNeeded(id, webView)
            }
        }
        scheduleDomHeartbeat()
    }

    /**
     * Sleep one background account (cookies/profile survive). Refuses for
     * the foreground account and wake-lease holders inside the group.
     */
    fun sleepAccount(accountId: String): Boolean {
        if (accountId == foregroundAccountId) return false
        if (accountId in leaseAccountIds &&
            accountId in activeGroupMemberIds
        ) {
            return false
        }
        if (!cachedWebViews.containsKey(accountId)) return true
        destroyWebView(accountId, clearCache = false)
        return true
    }

    /**
     * Enforce the strict rule now: every warm background account outside
     * the active group sleeps. Returns how many were slept.
     */
    fun enforceStrictSleep(): Int {
        val victims = cachedWebViews.keys.filter { accountId ->
            WakePolicy.mustSleep(
                accountId = accountId,
                activeGroupMemberIds = activeGroupMemberIds,
                leaseAccountIds = leaseAccountIds,
                dispatchAccountIds = pinnedAccountIds,
                foregroundAccountId = foregroundAccountId,
                idleDelayPassed = false
            )
        }
        victims.forEach { destroyWebView(it, clearCache = false) }
        return victims.size
    }

    fun isRecovering(accountId: String): Boolean =
        accountId in recoveringAccountIds

    fun isRecoveryFailed(accountId: String): Boolean =
        accountId in recoveryFailedAccountIds

    /**
     * Manual retry starts a fresh automatic budget and cancels every
     * pending recreation/timeout timer from the old incident.
     */
    fun resetRecovery(accountId: String) {
        recoveryAttempts.remove(accountId)
        recoveryFailedAccountIds.remove(accountId)
        recoveryGenerations[accountId] =
            (recoveryGenerations[accountId] ?: 0L) + 1L
    }

    /**
     * Watchdog for one recreation: if the page has not finished loading
     * (trusted URL) within the timeout, count the attempt as failed and
     * either recreate once more within budget or give up honestly.
     */
    private fun scheduleRecoveryLoadTimeout(accountId: String) {
        val generation = recoveryGenerations[accountId] ?: 0L
        mainHandler.postDelayed({
            if (!RendererRecoveryPolicy.isCurrentGeneration(
                    generation, recoveryGenerations[accountId] ?: 0L
                )
            ) return@postDelayed
            if (accountId !in recoveringAccountIds) return@postDelayed
            if (accountId != foregroundAccountId &&
                accountId !in activeGroupMemberIds
            ) return@postDelayed
            val callback = rendererGoneCallbacks[accountId]
            val decision = RendererRecoveryPolicy.onLoadTimeout(
                recoveryAttempts[accountId] ?: 0
            )
            recoveryGenerations[accountId] = generation + 1L
            if (decision.decision ==
                RendererRecoveryPolicy.Decision.GIVE_UP
            ) {
                recoveringAccountIds.remove(accountId)
                recoveryFailedAccountIds.add(accountId)
                onRecoveryStatus?.invoke(
                    accountId, RendererRecoveryPolicy.failedText()
                )
                destroyWebView(accountId, clearCache = false, rendererGone = true)
                callback?.invoke()
            } else {
                recoveryAttempts[accountId] = decision.attempt
                onRecoveryStatus?.invoke(
                    accountId,
                    RendererRecoveryPolicy.recoveringText(decision.attempt)
                )
                destroyWebView(accountId, clearCache = false, rendererGone = true)
                callback?.invoke()
            }
        }, RendererRecoveryPolicy.LOAD_TIMEOUT_MS)
    }

    private fun scheduleDomHeartbeat() {
        if (heartbeatScheduled || !isAppInForeground) return
        heartbeatScheduled = true
        mainHandler.postDelayed(
            heartbeatRunnable, WebViewRecoveryPolicy.HEARTBEAT_INTERVAL_MS
        )
    }

    /**
     * Lightweight DOM heartbeat, foreground only: visible account + wake
     * lease group members. Blank/white-screen pages enter controlled
     * recovery; sleeping/outside-group accounts are never touched.
     */
    fun checkDomHeartbeats() {
        if (!isAppInForeground) return
        cachedWebViews.keys.toList().forEach { accountId ->
            if (WebViewRecoveryPolicy.shouldHeartbeat(
                    accountId, isAppInForeground, foregroundAccountId,
                    activeGroupMemberIds, leaseAccountIds
                )
            ) {
                checkDomHeartbeat(accountId)
            }
        }
    }

    /** Verify renderer/DOM right after resume, before showing a blank page. */
    fun verifyOnResume() {
        if (!isAppInForeground) return
        resumeAllWarmWebViews()
        checkDomHeartbeats()
    }

    fun checkDomHeartbeat(accountId: String) {
        val webView = cachedWebViews[accountId] ?: return
        val now = System.currentTimeMillis()
        val lastBeat = lastDomHeartbeatAtMs[accountId] ?: 0L
        lastDomHeartbeatAtMs[accountId] = now
        val url = webView.url ?: ""
        if (url.isBlank() || url == "about:blank") {
            maybeRecover(
                accountId,
                WebViewRecoveryPolicy.DomHeartbeat(
                    url = url, idleMs = now - lastBeat,
                    rendererGone = accountId in rendererGoneAccountIdSet
                )
            )
            return
        }
        if (!MuseSecurityPolicy.isTrustedMuseUrl(url)) return
        webView.evaluateJavascript(
            "(function(){try{var t=(document.body&&document.body.innerText)||'';" +
                "var c=document.querySelector('textarea,[contenteditable=\"true\"]');" +
                "var d=c?(c.value||c.innerText||''):'';" +
                "return t.trim().length+'|'+document.readyState+'|'+(c?1:0)+'|'+encodeURIComponent(d.slice(0,8000));}catch(e){return '0|complete|0|';}})()"
        ) { raw ->
            val parts = (raw ?: "").trim('"').split('|')
            // Keep the latest composer draft outside the renderer, so a
            // renderer death does not lose what the owner was typing.
            // Restored as text only, never sent automatically.
            val capturedDraft = runCatching {
                java.net.URLDecoder.decode(
                    (parts.getOrNull(3) ?: "").replace("+", "%2B"), "UTF-8"
                )
            }.getOrDefault("")
            val cleanDraft = WebViewRecoveryPolicy.sanitizeDraft(capturedDraft)
            if (cleanDraft.isNotBlank()) {
                preservedDrafts[accountId] = cleanDraft
            }
            val heartbeat = WebViewRecoveryPolicy.DomHeartbeat(
                url = url,
                bodyTextLength = parts.getOrNull(0)?.toIntOrNull() ?: 0,
                readyState = parts.getOrNull(1) ?: "",
                hasComposer = parts.getOrNull(2) == "1",
                rendererGone = accountId in rendererGoneAccountIdSet,
                isLoading = accountId in loadingAccountIds,
                idleMs = now - lastBeat
            )
            maybeRecover(accountId, heartbeat)
        }
    }

    private fun maybeRecover(
        accountId: String,
        heartbeat: WebViewRecoveryPolicy.DomHeartbeat,
        manual: Boolean = false
    ): Boolean {
        // Recovery never wakes an outside-group background account.
        if (accountId != foregroundAccountId &&
            accountId !in activeGroupMemberIds
        ) {
            return false
        }
        val now = System.currentTimeMillis()
        val decision = WebViewRecoveryPolicy.decide(
            heartbeat,
            attempts = recoveryAttempts[accountId] ?: 0,
            lastReloadAtEpochMs = lastRecoveryReloadAtMs[accountId] ?: 0L,
            now = now,
            manual = manual
        )
        return when (decision.decision) {
            WebViewRecoveryPolicy.Decision.HEALTHY -> {
                if (recoveringAccountIds.remove(accountId)) {
                    onRecoveryStatus?.invoke(accountId, "")
                }
                false
            }
            WebViewRecoveryPolicy.Decision.WAIT -> {
                recoveringAccountIds.add(accountId)
                onRecoveryStatus?.invoke(
                    accountId, "Memulihkan halaman, menunggu jeda aman…"
                )
                mainHandler.postDelayed(
                    { checkDomHeartbeat(accountId) }, decision.waitMs
                )
                true
            }
            WebViewRecoveryPolicy.Decision.GIVE_UP -> {
                recoveringAccountIds.remove(accountId)
                recoveryFailedAccountIds.add(accountId)
                onRecoveryStatus?.invoke(
                    accountId,
                    "Halaman masih blank. Ketuk Muat ulang untuk mencoba lagi."
                )
                false
            }
            WebViewRecoveryPolicy.Decision.RELOAD -> {
                recoverAccount(accountId, manual)
                true
            }
        }
    }

    /**
     * Controlled recovery reload: preserves the composer draft and the
     * login session/cookies, never resends a message or repeats a task.
     */
    fun recoverAccount(accountId: String, manual: Boolean = false): Boolean {
        val webView = cachedWebViews[accountId] ?: return false
        if (accountId != foregroundAccountId &&
            accountId !in activeGroupMemberIds
        ) {
            return false
        }
        recoveringAccountIds.add(accountId)
        recoveryFailedAccountIds.remove(accountId)
        onRecoveryStatus?.invoke(accountId, "Memulihkan halaman…")
        val now = System.currentTimeMillis()
        recoveryAttempts[accountId] =
            if (manual) 1 else (recoveryAttempts[accountId] ?: 0) + 1
        lastRecoveryReloadAtMs[accountId] = now
        captureDraftThenReload(accountId, webView)
        return true
    }

    private fun captureDraftThenReload(accountId: String, webView: WebView) {
        val reload = {
            webView.post {
                resumeWebViewIfPaused(accountId, webView)
                val url = webView.url
                if (url.isNullOrBlank() || url == "about:blank") {
                    webView.loadUrl("https://muse.ai")
                } else {
                    webView.reload()
                }
            }
        }
        if (!MuseSecurityPolicy.isTrustedMuseUrl(webView.url)) {
            reload()
            return
        }
        webView.evaluateJavascript(
            "(function(){try{var els=document.querySelectorAll(" +
                "'textarea,[contenteditable=\"true\"]');" +
                "for(var i=0;i<els.length;i++){var v=els[i].value||els[i].innerText||'';" +
                "if(v.trim())return v;}return '';}catch(e){return '';}})()"
        ) { raw ->
            val draft = WebViewRecoveryPolicy.sanitizeDraft(
                (raw ?: "").trim('"')
                    .replace("\\n", "\n")
                    .replace("\\\"", "\"")
            )
            if (draft.isNotBlank()) preservedDrafts[accountId] = draft
            reload()
        }
    }

    private fun restorePreservedDraft(accountId: String, webView: WebView) {
        val draft = preservedDrafts.remove(accountId) ?: return
        if (draft.isBlank()) return
        val quoted = JSONObject.quote(draft)
        webView.postDelayed({
            webView.evaluateJavascript(
                "(function(){try{var els=document.querySelectorAll(" +
                    "'textarea,[contenteditable=\"true\"]');" +
                    "for(var i=0;i<els.length;i++){var el=els[i];" +
                    "var cur=el.value||el.innerText||'';if(cur.trim())continue;" +
                    "if('value' in el){el.value=$quoted;}else{el.innerText=$quoted;}" +
                    "el.dispatchEvent(new Event('input',{bubbles:true}));" +
                    "return true;}return false;}catch(e){return false;}})()",
                null
            )
        }, 1200L)
    }


    private fun setWebViewFocusability(webView: WebView, allowFocus: Boolean) {
        if (!allowFocus) {
            webView.clearFocus()
        }
        webView.isFocusable = allowFocus
        webView.isFocusableInTouchMode = allowFocus
        webView.descendantFocusability = if (allowFocus) {
            ViewGroup.FOCUS_BEFORE_DESCENDANTS
        } else {
            ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
    }

    fun attachToBackgroundHost(accountId: String, host: ViewGroup) {
        val webView = cachedWebViews[accountId] ?: return
        runCatching {
            setWebViewFocusability(webView, allowFocus = false)
            val currentParent = webView.parent as? ViewGroup
            if (currentParent !== host) {
                currentParent?.removeView(webView)
                host.addView(
                    webView,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }
            webView.visibility = View.VISIBLE
            resumeWebViewIfPaused(accountId, webView)
            nudgeWebViewPaint(webView)
            backgroundAccountIds.add(accountId)
            if (foregroundAccountId == accountId) {
                foregroundAccountId = null
                foregroundEventCallbackOwners.remove(accountId)
            }
            denyPendingPermission(accountId)
            setAccountBackgroundState(accountId, inBackground = true)
        }
    }

    fun setAccountBackgroundState(accountId: String, inBackground: Boolean) {
        if (inBackground) {
            backgroundAccountIds.add(accountId)
            denyPendingPermission(accountId)
        } else {
            backgroundAccountIds.remove(accountId)
        }
        val webView = cachedWebViews[accountId] ?: return
        // 1.9.8: priority follows visibility, not just creation time. A
        // page created in the background and later opened must become
        // IMPORTANT so the system does not kill the visible renderer;
        // a page sent to the background becomes WAIVED so it is the
        // first candidate under memory pressure, not the foreground.
        runCatching {
            webView.setRendererPriorityPolicy(
                if (inBackground) {
                    android.webkit.WebView.RENDERER_PRIORITY_WAIVED
                } else {
                    android.webkit.WebView.RENDERER_PRIORITY_IMPORTANT
                },
                true
            )
        }
        if (!MuseSecurityPolicy.isTrustedMuseUrl(webView.url)) return
        runCatching {
            webView.evaluateJavascript(
                "window.__museSetBackground && window.__museSetBackground($inBackground);",
                null
            )
        }
    }

    fun resetUnreadBaseline(accountId: String) {
        val webView = cachedWebViews[accountId] ?: return
        if (!MuseSecurityPolicy.isTrustedMuseUrl(webView.url)) return
        runCatching {
            webView.post {
                webView.evaluateJavascript(
                    "window.__museResetUnreadBaseline && window.__museResetUnreadBaseline();",
                    null
                )
            }
        }
    }

    fun syncAccountUsageById(accountId: String): Boolean {
        val webView = cachedWebViews[accountId] ?: return false
        scanUsageNow(webView)
        return true
    }

    private fun nudgeWebViewPaint(webView: WebView) {
        // Paint only. Resuming here used to wake paused accounts (and,
        // via resumeTimers, every account's timers) on mere repaints.
        webView.post {
            webView.requestLayout()
            webView.invalidate()
            webView.evaluateJavascript(
                "(function(){try{requestAnimationFrame(function(){if(document.documentElement){document.documentElement.style.opacity='0.999';requestAnimationFrame(function(){document.documentElement.style.opacity='';});}});}catch(e){}})()",
                null
            )
        }
    }

    /**
     * Next eviction victim, or null when only the foreground/[exceptId]
     * accounts are warm. Priority (RAM first, active group last):
     * idle non-group, then idle group members, then pinned live
     * turn/call accounts — paused before awake, LRU within each tier.
     * The foreground account is never a victim.
     */
    private fun pickEvictionVictim(exceptId: String?): String? {
        val candidates = cachedWebViews.keys
            .filter { it != exceptId }
            .map { accountId ->
                WakePolicy.EvictionCandidate(
                    accountId = accountId,
                    isForeground = accountId == foregroundAccountId,
                    hasLease = accountId in leaseAccountIds &&
                        accountId in activeGroupMemberIds,
                    isPinned = accountId in pinnedAccountIds,
                    isGroupMember = accountId in activeGroupMemberIds ||
                        accountId in protectedAccountIds,
                    isPaused = accountId in pausedAccountIds
                )
            }
        return WakePolicy.evictionVictim(candidates)
    }

    /**
     * Free a slot before creating [exceptId]'s WebView. Unlike the old
     * version this guarantees room even when every warm account is a
     * group member or pinned (LRU pinned goes last) instead of silently
     * exceeding the cap and blowing the RAM budget; only a warm
     * foreground account plus the new one can exceed a cap of 1.
     */
    private fun evictOldestWarmIfNeeded(exceptId: String) {
        while (cachedWebViews.size >= maxWarmWebViews) {
            val victim = pickEvictionVictim(exceptId) ?: break
            destroyWebView(victim, clearCache = false)
        }
    }

    fun flushAllCookies() {
        if (isMultiProfileSupported) {
            val store = ProfileStore.getInstance()
            cachedWebViews.keys.forEach { id ->
                runCatching { store.getProfile(id)?.cookieManager?.flush() }
            }
        } else {
            runCatching { CookieManager.getInstance().flush() }
        }
    }

    fun destroyWebView(
        profileId: String,
        clearCache: Boolean = true,
        rendererGone: Boolean = false
    ) {
        progressCallbacks.remove(profileId)
        usageCallbacks.remove(profileId)
        syncFailedCallbacks.remove(profileId)
        rendererGoneCallbacks.remove(profileId)
        pageErrorCallbacks.remove(profileId)
        permissionCallbacks.remove(profileId)
        fileChooserCallbacks.remove(profileId)
        pendingPermissionRequests.remove(profileId)?.let { runCatching { it.deny() } }
        trustedMuseAccounts.remove(profileId)
        pausedAccountIds.remove(profileId)
        backgroundAccountIds.remove(profileId)
        observerInjectedAccountIds.remove(profileId)
        loadingAccountIds.remove(profileId)
        if (!rendererGone) {
            recoveringAccountIds.remove(profileId)
            recoveryFailedAccountIds.remove(profileId)
            recoveryAttempts.remove(profileId)
            lastRecoveryReloadAtMs.remove(profileId)
        }
        foregroundEventCallbackOwners.remove(profileId)
        abortDownloadSessionsForAccount(profileId)
        if (foregroundAccountId == profileId) foregroundAccountId = null
        val webView = cachedWebViews.remove(profileId) ?: return
        (webView.parent as? ViewGroup)?.removeView(webView)
        runCatching { webView.stopLoading() }
        if (!rendererGone) {
            // A dead renderer must not be navigated or queried; just destroy.
            runCatching { webView.loadUrl("about:blank") }
            runCatching { webView.clearHistory() }
            if (clearCache) {
                runCatching { webView.clearCache(true) }
            }
        }
        runCatching { webView.removeAllViews() }
        runCatching { webView.destroy() }
    }

    /**
     * Reset/delete one account's profile. Returns true when its stored
     * session data was actually cleared. In the shared fallback the global
     * cookie/storage is NOT wiped on behalf of a single account (that would
     * log out every account); it returns false so the UI can warn, unless
     * the user explicitly confirmed a shared reset via
     * [allowSharedFallbackReset].
     */
    fun resetOrDeleteProfile(
        profileId: String,
        allowSharedFallbackReset: Boolean = false
    ): Boolean {
        destroyWebView(profileId, clearCache = true)
        clearAccountEventCallbacks(profileId)

        if (isMultiProfileSupported) {
            val profileStore = ProfileStore.getInstance()
            val profile = runCatching { profileStore.getProfile(profileId) }.getOrNull()
            if (profile != null) {
                profile.cookieManager.removeAllCookies(null)
                profile.cookieManager.flush()
                profile.webStorage.deleteAllData()
                runCatching { profileStore.deleteProfile(profileId) }
            }
            if (fallbackActiveAccountId == profileId) fallbackActiveAccountId = null
            return true
        }
        if (!allowSharedFallbackReset) return false
        val cookieManager = CookieManager.getInstance()
        cookieManager.removeAllCookies(null)
        cookieManager.flush()
        WebStorage.getInstance().deleteAllData()
        fallbackActiveAccountId = null
        return true
    }

    /**
     * Enforce the effective warm cap now, evicting by [pickEvictionVictim]
     * priority. Guarantees size <= cap unless the only warm accounts are
     * the foreground and [exceptId] themselves.
     */
    fun trimWarmWebViews(exceptId: String? = null) {
        while (cachedWebViews.size > maxWarmWebViews) {
            val victim = pickEvictionVictim(exceptId) ?: break
            destroyWebView(victim, clearCache = false)
        }
    }

    fun clearAllWebViewCache(context: Context): Long {
        var freed = 0L
        cachedWebViews.values.forEach { webView ->
            runCatching { webView.clearCache(true) }
        }
        fun deleteTree(file: File): Long {
            if (!file.exists()) return 0L
            if (file.isDirectory) {
                return file.listFiles()?.sumOf { deleteTree(it) } ?: 0L
            }
            val size = file.length()
            return if (file.delete()) size else 0L
        }
        // Cache only: cookies/profile storage and login sessions are preserved.
        freed += deleteTree(File(context.cacheDir, "WebView"))
        freed += deleteTree(File(context.codeCacheDir, "WebView"))
        return freed
    }

    fun reloadAccount(accountId: String): Boolean {
        // 1.9.8: manual retry always starts a fresh budget. When the
        // renderer died the WebView no longer exists, so there is nothing
        // to reload here: return false and the UI recreates the page
        // (render epoch) instead of the button silently doing nothing.
        resetRecovery(accountId)
        if (!cachedWebViews.containsKey(accountId)) return false
        // Manual reload still preserves draft/session and is never used to
        // wake an outside-group background account.
        return recoverAccount(accountId, manual = true)
    }

    fun destroyAll() {
        val keys = cachedWebViews.keys.toList()
        keys.forEach { destroyWebView(it, clearCache = false) }
        downloadSessions.keys.toList().forEach {
            abortBlobDownloadSession(it, notify = false)
        }
    }

    fun getSavedOrDefaultUrl(context: Context, account: MuseAccount): String =
        resolveInitialUrl(context, account)

    private fun saveLastMuseUrl(context: Context, accountId: String, rawUrl: String?) {
        val url = rawUrl?.trim() ?: return
        if (isTransientMuseAuthOrCallbackUrl(url)) return
        // Persist only scheme+host+path. The full URL can carry query/
        // fragment tokens, codes, or search text and must not sit in
        // plaintext SharedPreferences (1.8.0).
        val sanitized = MuseSecurityPolicy.sanitizeSavedMuseUrl(url) ?: return
        if (lastSavedUrlByAccount[accountId] == sanitized) return
        lastSavedUrlByAccount[accountId] = sanitized
        context.applicationContext
            .getSharedPreferences(PREFS_LAST_URLS, Context.MODE_PRIVATE)
            .edit()
            .putString(accountId, sanitized)
            .apply()
    }

    /**
     * Read a saved URL, migrating legacy values that still contain a
     * query/fragment: the stored copy is rewritten sanitized (or removed
     * when it is not a trusted, non-transient Muse URL at all).
     */
    private fun readSanitizedSavedUrl(context: Context, accountId: String): String? {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_LAST_URLS, Context.MODE_PRIVATE)
        val saved = prefs.getString(accountId, null)?.trim() ?: return null
        val sanitized = MuseSecurityPolicy.sanitizeSavedMuseUrl(saved)
            ?.takeUnless { isTransientMuseAuthOrCallbackUrl(saved) }
        if (sanitized != saved) {
            if (sanitized == null) {
                prefs.edit().remove(accountId).apply()
                lastSavedUrlByAccount.remove(accountId)
            } else {
                prefs.edit().putString(accountId, sanitized).apply()
                lastSavedUrlByAccount[accountId] = sanitized
            }
        }
        return sanitized
    }

    fun returnToMuseChat(
        context: Context,
        accountId: String,
        fallbackUrl: String = "https://muse.ai/",
        showToast: Boolean = false
    ) {
        val saved = readSanitizedSavedUrl(context, accountId)
        val safeFallback = fallbackUrl.takeIf {
            MuseSecurityPolicy.isTrustedMuseUrl(it)
        } ?: MuseSecurityPolicy.MUSE_HOME_URL
        val targetUrl = saved ?: safeFallback
        mainHandler.post {
            val webView = cachedWebViews[accountId] ?: return@post
            if (showToast) {
                Toast.makeText(context.applicationContext, "Terhubung, kembali ke chat Muse...", Toast.LENGTH_SHORT).show()
            }
            webView.loadUrl(targetUrl)
        }
    }

    fun clearSavedUrl(context: Context, accountId: String) {
        lastSavedUrlByAccount.remove(accountId)
        context.applicationContext
            .getSharedPreferences(PREFS_LAST_URLS, Context.MODE_PRIVATE)
            .edit()
            .remove(accountId)
            .apply()
    }

    /**
     * Install the observer JS at most once per document load. The script
     * is large and self-guards, but re-evaluating (parsing) it on every
     * page finish / manual sync was pure CPU on low-end devices.
     */
    private fun injectObserverOnce(accountId: String, webView: WebView) {
        if (!observerInjectedAccountIds.add(accountId)) return
        webView.evaluateJavascript(bridgeShimJs() + USAGE_OBSERVER_JS, null)
    }

    fun scanUsageNow(webView: WebView) {
        if (!MuseSecurityPolicy.isTrustedMuseUrl(webView.url)) return
        val accountId = cachedWebViews.entries
            .firstOrNull { it.value === webView }?.key
        if (accountId != null && accountId in observerInjectedAccountIds) {
            webView.evaluateJavascript(
                "window.__museSyncUsageNow && window.__museSyncUsageNow(true)",
                null
            )
            return
        }
        webView.evaluateJavascript(bridgeShimJs() + USAGE_OBSERVER_JS) {
            if (accountId != null) observerInjectedAccountIds.add(accountId)
            webView.evaluateJavascript("window.__museSyncUsageNow && window.__museSyncUsageNow(true)", null)
        }
    }

    /**
     * Fallback bridge for WebViews without WEB_MESSAGE_LISTENER support.
     * A classic JavascriptInterface is visible to every origin, so every
     * entry point first verifies the account's main frame is currently on
     * an exact trusted Muse page; calls from any other origin are dropped.
     */
    private inner class MuseUsageBridge(
        private val appContext: Context,
        private val accountId: String
    ) {
        private fun dispatch(type: String, vararg values: Any?) {
            if (accountId !in trustedMuseAccounts) return
            val args = JSONArray()
            values.forEach { args.put(it ?: "") }
            handleBridgeMessage(appContext, accountId, type, args)
        }

        @JavascriptInterface
        fun onUrlChanged(url: String) = dispatch("onUrlChanged", url)

        @JavascriptInterface
        fun onConnectorComplete(reason: String) = dispatch("onConnectorComplete", reason)

        @JavascriptInterface
        fun onBlobDownloadStart(
            sessionId: String,
            suggestedFileName: String,
            mimeType: String,
            totalBytes: Long
        ) = dispatch("onBlobDownloadStart", sessionId, suggestedFileName, mimeType, totalBytes)

        @JavascriptInterface
        fun onBlobDownloadChunk(
            sessionId: String,
            index: Int,
            totalChunks: Int,
            base64Chunk: String
        ) = dispatch("onBlobDownloadChunk", sessionId, index, totalChunks, base64Chunk)

        @JavascriptInterface
        fun onBlobDownloadFinish(sessionId: String) =
            dispatch("onBlobDownloadFinish", sessionId)

        @JavascriptInterface
        fun onBlobDownloadAbort(sessionId: String) =
            dispatch("onBlobDownloadAbort", sessionId)

        @JavascriptInterface
        fun onBlobDownloadData(dataUrl: String, suggestedFileName: String, mimeType: String) =
            dispatch("onBlobDownloadData", dataUrl, suggestedFileName, mimeType)

        @JavascriptInterface
        fun onBlobDownloadFailed(reason: String) = dispatch("onBlobDownloadFailed", reason)

        @JavascriptInterface
        fun onUsageParsed(jsonPayload: String, isManual: Boolean) =
            dispatch("onUsageParsed", jsonPayload, isManual)

        @JavascriptInterface
        fun onSyncFailed() = dispatch("onSyncFailed")

        @JavascriptInterface
        fun onIdentityDetected(name: String) = dispatch("onIdentityDetected", name)

        @JavascriptInterface
        fun onSessionStatus(vmState: String?, vmName: String?, expired: Boolean) =
            dispatch("onSessionStatus", vmState ?: "", vmName ?: "", expired)

        @JavascriptInterface
        fun onIncomingMessage(preview: String) = dispatch("onIncomingMessage", preview)

        @JavascriptInterface
        fun onApprovalsUpdated(count: Int) = dispatch("onApprovalsUpdated", count)

        @JavascriptInterface
        fun onScheduledTasksUpdated(tasksJson: String) =
            dispatch("onScheduledTasksUpdated", tasksJson)
    }

    companion object {
        // Active account + up to two dispatching accounts; the rest sleep.
        private const val DEFAULT_MAX_WARM_WEBVIEWS = 3
        // ComponentCallbacks2 trim levels (inlined to avoid an import
        // solely for constants).
        private const val TRIM_LEVEL_RUNNING_LOW = 10
        private const val TRIM_LEVEL_RUNNING_CRITICAL = 15
        private const val TRIM_LEVEL_MODERATE = 60
        private const val TRIM_LEVEL_COMPLETE = 80
        private const val PREFS_LAST_URLS = "muse_last_urls"
        private const val NATIVE_BRIDGE_NAME = "__MuseContainerNative"

        // Download limits (blob/data): 50 MB total, streamed in chunks.
        private const val MAX_DOWNLOAD_BYTES = 50L * 1024L * 1024L
        private const val BLOB_CHUNK_RAW_BYTES = 256 * 1024
        private const val MAX_BLOB_CHUNK_BASE64_CHARS = 400_000
        private const val MAX_BLOB_CHUNKS = 256
        private const val MAX_DATA_URL_CHARS = 72_000_000
        private const val MAX_CONCURRENT_DOWNLOADS = 3
        private const val MAX_CONCURRENT_DOWNLOADS_PER_ACCOUNT = 2
        private const val MAX_QUEUED_DOWNLOAD_TASKS = 64
        private const val MAX_DOWNLOAD_STARTS_PER_WINDOW = 6
        private const val DOWNLOAD_RATE_WINDOW_MS = 60_000L
        private const val DOWNLOAD_SESSION_TIMEOUT_MS = 120_000L
        private const val MAX_DOWNLOAD_NAME_CHARS = 120
        private const val MAX_BRIDGE_MESSAGE_CHARS = 500_000
        private const val MAX_BRIDGE_JSON_CHARS = 16_384
        private val SESSION_ID_REGEX = Regex("^[A-Za-z0-9_-]{8,64}$")

        /**
         * Defines window.MuseContainerBridge on top of the origin-restricted
         * WebMessage listener, preserving the 1.7.0 call surface for the
         * observer and blob-download scripts.
         */
        private val BRIDGE_SHIM_JS = """
            (function() {
              if (window.__museBridgeShimInstalled) return;
              window.__museBridgeShimInstalled = true;
              var send = function(type, args) {
                try {
                  window.__MuseContainerNative.postMessage(
                    JSON.stringify({ type: type, args: args }));
                } catch (e) {}
              };
              window.MuseContainerBridge = {
                onUrlChanged: function(u) { send('onUrlChanged', [String(u || '')]); },
                onConnectorComplete: function(r) { send('onConnectorComplete', [String(r || '')]); },
                onBlobDownloadStart: function(id, name, mime, total) {
                  send('onBlobDownloadStart', [String(id), String(name || ''), String(mime || ''), Number(total) || 0]);
                },
                onBlobDownloadChunk: function(id, index, totalChunks, data) {
                  send('onBlobDownloadChunk', [String(id), Number(index) || 0, Number(totalChunks) || 0, String(data || '')]);
                },
                onBlobDownloadFinish: function(id) { send('onBlobDownloadFinish', [String(id)]); },
                onBlobDownloadAbort: function(id) { send('onBlobDownloadAbort', [String(id)]); },
                onBlobDownloadData: function(data, name, mime) {
                  send('onBlobDownloadData', [String(data || ''), String(name || ''), String(mime || '')]);
                },
                onBlobDownloadFailed: function(r) { send('onBlobDownloadFailed', [String(r || '')]); },
                onUsageParsed: function(json, isManual) { send('onUsageParsed', [String(json || ''), !!isManual]); },
                onSyncFailed: function() { send('onSyncFailed', []); },
                onIdentityDetected: function(name) { send('onIdentityDetected', [String(name || '')]); },
                onSessionStatus: function(state, name, expired) {
                  send('onSessionStatus', [state == null ? '' : String(state), name == null ? '' : String(name), !!expired]);
                },
                onIncomingMessage: function(preview) { send('onIncomingMessage', [String(preview || '')]); },
                onApprovalsUpdated: function(count) { send('onApprovalsUpdated', [Number(count) || 0]); },
                onScheduledTasksUpdated: function(json) { send('onScheduledTasksUpdated', [String(json || '')]); }
              };
            })();
        """.trimIndent()

        private fun isTransientMuseAuthOrCallbackUrl(url: String): Boolean {
            val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return true
            val segments = uri.pathSegments.map { it.lowercase() }.toSet()
            val transientSegments = setOf(
                "login", "signin", "sign-in", "auth", "oauth", "logout",
                "callback", "connected", "connector", "connectors",
                "integration", "integrations"
            )
            if (segments.any { it in transientSegments }) return true
            val queryNames = runCatching { uri.queryParameterNames }.getOrDefault(emptySet())
            return "code" in queryNames && "state" in queryNames
        }

        fun resolveInitialUrl(context: Context, account: MuseAccount): String {
            val prefs = context.applicationContext
                .getSharedPreferences(PREFS_LAST_URLS, Context.MODE_PRIVATE)
            val saved = prefs.getString(account.id, null)?.trim()
            // Legacy values may still hold a full URL with query/fragment;
            // use and store only the sanitized scheme+host+path form.
            val sanitized = saved
                ?.takeUnless { isTransientMuseAuthOrCallbackUrl(it) }
                ?.let { MuseSecurityPolicy.sanitizeSavedMuseUrl(it) }
            if (saved != null && sanitized != saved) {
                if (sanitized == null) {
                    prefs.edit().remove(account.id).apply()
                } else {
                    prefs.edit().putString(account.id, sanitized).apply()
                }
            }
            return sanitized
                ?: account.targetUrl.takeIf { MuseSecurityPolicy.isTrustedMuseUrl(it) }
                ?: MuseSecurityPolicy.MUSE_HOME_URL
        }
        private val USAGE_OBSERVER_JS = """
            (function() {
              var __museHost = String(location.hostname || '').toLowerCase();
              if (location.protocol !== 'https:' ||
                  (__museHost !== 'muse.ai' && !__museHost.endsWith('.muse.ai'))) return;
              var __museIsMuseUrl = function(raw) {
                try {
                  var parsed = new URL(String(raw || ''), location.href);
                  var host = String(parsed.hostname || '').toLowerCase();
                  return parsed.protocol === 'https:' &&
                    (host === 'muse.ai' || host.endsWith('.muse.ai'));
                } catch (e) { return false; }
              };

              if (!window.__museVisibilityPatched) {
                window.__museVisibilityPatched = true;
                try {
                  Object.defineProperty(document, 'hidden', { configurable: true, get: function() { return false; } });
                  Object.defineProperty(document, 'visibilityState', { configurable: true, get: function() { return 'visible'; } });
                } catch (e) {}
              }

              if (!window.__museClosePatched) {
                window.__museClosePatched = true;
                try {
                  var origWinClose = typeof window.close === 'function' ? window.close.bind(window) : null;
                  window.close = function() {
                    try {
                      if (window.MuseContainerBridge && window.MuseContainerBridge.onConnectorComplete) {
                        window.MuseContainerBridge.onConnectorComplete('close');
                        return;
                      }
                    } catch (e) {}
                    if (origWinClose) {
                      try { origWinClose(); } catch (e) {}
                    }
                  };
                } catch (e) {}
              }

              if (!window.__museBlobHookInstalled) {
                window.__museBlobHookInstalled = true;
                window.__museBlobCache = {};
                window.__museBlobNames = {};
                try {
                  var origCreateObjUrl = URL.createObjectURL.bind(URL);
                  var origRevokeObjUrl = URL.revokeObjectURL.bind(URL);
                  URL.createObjectURL = function(obj) {
                    var resUrl = origCreateObjUrl(obj);
                    try {
                      if (obj instanceof Blob && obj.size <= 52428800 && typeof resUrl === 'string' && resUrl.indexOf('blob:') === 0) {
                        window.__museBlobCache[resUrl] = { blob: obj, createdAt: Date.now() };
                        var keys = Object.keys(window.__museBlobCache);
                        if (keys.length > 8) {
                          keys.sort(function(a, b) {
                            return (window.__museBlobCache[a].createdAt || 0) - (window.__museBlobCache[b].createdAt || 0);
                          });
                          while (keys.length > 8) {
                            var oldKey = keys.shift();
                            delete window.__museBlobCache[oldKey];
                            delete window.__museBlobNames[oldKey];
                          }
                        }
                      }
                    } catch (e) {}
                    return resUrl;
                  };
                  URL.revokeObjectURL = function(targetUrl) {
                    if (window.__museBlobCache && window.__museBlobCache[targetUrl]) {
                      setTimeout(function() {
                        try {
                          delete window.__museBlobCache[targetUrl];
                          delete window.__museBlobNames[targetUrl];
                          origRevokeObjUrl(targetUrl);
                        } catch (e) {}
                      }, 12000);
                      return;
                    }
                    origRevokeObjUrl(targetUrl);
                  };
                  var origAnchorClick = HTMLAnchorElement.prototype.click;
                  HTMLAnchorElement.prototype.click = function() {
                    try {
                      if (this.href && this.href.indexOf('blob:') === 0 && this.download) {
                        window.__museBlobNames[this.href] = String(this.download).trim();
                      }
                    } catch (e) {}
                    return origAnchorClick.apply(this, arguments);
                  };
                  document.addEventListener('click', function(ev) {
                    try {
                      var a = ev.target && ev.target.closest ? ev.target.closest('a[href^="blob:"]') : null;
                      if (a && a.href && a.download) {
                        window.__museBlobNames[a.href] = String(a.download).trim();
                      }
                    } catch (e) {}
                  }, true);
                } catch (e) {}
              }

              if (!window.__museUrlTrackerInstalled) {
                window.__museUrlTrackerInstalled = true;
                var lastNotifiedUrl = '';
                var notifyUrl = function() {
                  try {
                    // Path only: query/fragment can carry tokens and are
                    // stripped natively before saving anyway; do not even
                    // bridge them, and skip repeat notifications.
                    var cleanUrl = location.protocol + '//' + location.host + location.pathname;
                    if (cleanUrl === lastNotifiedUrl) return;
                    lastNotifiedUrl = cleanUrl;
                    if (window.MuseContainerBridge && window.MuseContainerBridge.onUrlChanged) {
                      window.MuseContainerBridge.onUrlChanged(cleanUrl);
                    }
                  } catch (e) {}
                };
                var origPush = history.pushState;
                var origReplace = history.replaceState;
                if (origPush) {
                  history.pushState = function() {
                    var r = origPush.apply(this, arguments);
                    notifyUrl();
                    return r;
                  };
                }
                if (origReplace) {
                  history.replaceState = function() {
                    var r = origReplace.apply(this, arguments);
                    notifyUrl();
                    return r;
                  };
                }
                window.addEventListener('popstate', notifyUrl);
                notifyUrl();
              }

              var FALLBACK_SUB_ACTION_ID = '406cd44441421b58cea8309747129141947de9f499';

              function parseSubscriptionObject(sub) {
                if (!sub || typeof sub !== 'object') return null;
                var usage = sub.usage || {};
                var weeklyPct = typeof usage.percentUsed === 'number' ? Math.round(usage.percentUsed) : null;
                if (weeklyPct === null && typeof sub.usageRowValueLabel === 'string') {
                  var wm = sub.usageRowValueLabel.match(/(\d{1,3})\s*%/);
                  if (wm) weeklyPct = parseInt(wm[1], 10);
                }

                var resetText = '';
                if (typeof sub.statusSubtitle === 'string' && sub.statusSubtitle.trim()) {
                  resetText = sub.statusSubtitle
                    .replace(/^weekly\s+limit\s+resets?(?:\s+on)?\s+/i, '')
                    .replace(/^resets?(?:\s+on)?\s+/i, '')
                    .trim();
                } else if (typeof usage.resetsAt === 'number' && usage.resetsAt > 0) {
                  try {
                    var d = new Date(usage.resetsAt * 1000);
                    resetText = d.toLocaleDateString('en-US', { month: 'short', day: 'numeric' });
                  } catch (e) {}
                }

                var planName = '';
                if (typeof sub.usageRowLabel === 'string' && sub.usageRowLabel.trim()) {
                  planName = sub.usageRowLabel.trim();
                } else if (sub.tier && typeof sub.tier.name === 'string') {
                  planName = sub.tier.name.trim();
                }

                var addPct = null;
                var addLeft = '';
                if (typeof sub.topupRowValueLabel === 'string' && sub.topupRowValueLabel.trim()) {
                  var am = sub.topupRowValueLabel.match(/(\d{1,3})\s*%\s*used(?:\s*\(([^)]+)\))?/i);
                  if (am) {
                    addPct = parseInt(am[1], 10);
                    if (am[2]) addLeft = am[2].trim();
                  } else {
                    addLeft = sub.topupRowValueLabel.trim();
                  }
                }
                if (addPct === null && typeof sub.topupTotal === 'number' && sub.topupTotal > 0 && typeof sub.topupBalance === 'number') {
                  addPct = Math.max(0, Math.min(100, Math.round((1 - (sub.topupBalance / sub.topupTotal)) * 100)));
                }
                var addPermanent = !!(
                  (typeof sub.topupTotal === 'number' && sub.topupTotal > 0) ||
                  (typeof sub.topupBalance === 'number' && sub.topupBalance > 0) ||
                  (typeof sub.topupRowLabel === 'string' && sub.topupRowLabel.trim())
                );

                if (weeklyPct === null && addPct === null) return null;
                return {
                  planName: planName,
                  weeklyUsedPercent: weeklyPct,
                  weeklyResetText: resetText,
                  additionalUsedPercent: addPct,
                  additionalLeftText: addLeft,
                  additionalPermanent: addPermanent
                };
              }

              function parseRscText(text) {
                if (!text || text.indexOf('"subscription"') === -1) return null;
                var lines = text.split(/\r?\n/);
                for (var i = 0; i < lines.length; i++) {
                  var line = lines[i].trim();
                  var colonIdx = line.indexOf(':');
                  var jsonPart = colonIdx > 0 && colonIdx <= 4 ? line.slice(colonIdx + 1) : line;
                  if (jsonPart.charAt(0) !== '{') continue;
                  try {
                    var parsed = JSON.parse(jsonPart);
                    if (parsed && parsed.subscription) {
                      return parseSubscriptionObject(parsed.subscription);
                    }
                  } catch (e) {}
                }
                return null;
              }

              function extractDomUsage() {
                var body = document.body;
                if (!body) return null;
                var rawText = String(body.innerText || '').slice(0, 60000);
                if (!rawText || (rawText.indexOf('% used') === -1 && rawText.indexOf('Weekly limit') === -1)) {
                  return null;
                }

                var lines = rawText.split(/\r?\n/).map(function(s) { return s.trim(); }).filter(Boolean);
                var usageIdx = -1;
                for (var i = 0; i < lines.length; i++) {
                  if (/^usage$/i.test(lines[i])) {
                    usageIdx = i;
                    break;
                  }
                }

                var slice = usageIdx >= 0 ? lines.slice(usageIdx + 1, usageIdx + 24) : lines;
                var endIdx = slice.length;
                for (var j = 0; j < slice.length; j++) {
                  if (/^(language|appearance|meta account|redeem invite code)$/i.test(slice[j])) {
                    endIdx = j;
                    break;
                  }
                }
                var block = slice.slice(0, endIdx);
                var addIdx = -1;
                for (var k = 0; k < block.length; k++) {
                  if (/additional\s+tokens/i.test(block[k])) {
                    addIdx = k;
                    break;
                  }
                }

                var weeklyLines = addIdx >= 0 ? block.slice(0, addIdx) : block;
                var addLines = addIdx >= 0 ? block.slice(addIdx) : [];

                var weeklyText = weeklyLines.join('\n');
                var addText = addLines.join('\n');

                var weeklyPctMatch = weeklyText.match(/(\d{1,3})\s*%\s*used/i);
                var weeklyResetMatch = weeklyText.match(/weekly\s+limit\s+resets?(?:\s+on)?\s+([^\n]+)/i);
                var planName = '';
                for (var p = 0; p < weeklyLines.length; p++) {
                  var line = weeklyLines[p];
                  if (/%|\bweekly\b|\bupgrade\b|\bnever expires\b/i.test(line)) continue;
                  if (line.length >= 2 && line.length <= 36) {
                    planName = line;
                    break;
                  }
                }

                var addPctMatch = addText.match(/(\d{1,3})\s*%\s*used(?:\s*\(([^)]+)\))?/i);
                var addLeftMatch = addText.match(/\(([^)]*(?:left|tokens)[^)]*)\)/i);
                var addPermanent = /never\s+expires/i.test(addText);

                var weeklyPct = weeklyPctMatch ? parseInt(weeklyPctMatch[1], 10) : null;
                var addPct = addPctMatch ? parseInt(addPctMatch[1], 10) : null;
                if (weeklyPct === null && addPct === null) return null;

                return {
                  planName: planName,
                  weeklyUsedPercent: weeklyPct,
                  weeklyResetText: weeklyResetMatch ? weeklyResetMatch[1].trim() : '',
                  additionalUsedPercent: addPct,
                  additionalLeftText: addPctMatch && addPctMatch[2]
                    ? addPctMatch[2].trim()
                    : (addLeftMatch ? addLeftMatch[1].trim() : ''),
                  additionalPermanent: addPermanent
                };
              }

              function emitQuota(parsed, isManual) {
                if (!parsed) return false;
                var key = JSON.stringify(parsed);
                if (isManual || window.__museLastUsagePayload !== key) {
                  window.__museLastUsagePayload = key;
                  if (window.MuseContainerBridge && window.MuseContainerBridge.onUsageParsed) {
                    window.MuseContainerBridge.onUsageParsed(key, !!isManual);
                  }
                }
                return true;
              }

              async function resolveSubscriptionActionId() {
                if (window.__museSubActionId) return window.__museSubActionId;
                try {
                  var scripts = document.querySelectorAll('script[src*="/_next/static/"]');
                  for (var i = 0; i < scripts.length; i++) {
                    var src = scripts[i].src;
                    if (!src) continue;
                    try {
                      var res = await window.__museRawFetch(src, { cache: 'force-cache' });
                      var txt = await res.text();
                      var m = txt.match(/["']([0-9a-f]{40,42})["'][^;\n]{0,120}"fetchSubscriptionAction"/);
                      if (m && m[1]) {
                        window.__museSubActionId = m[1];
                        return m[1];
                      }
                    } catch (e) {}
                  }
                } catch (e) {}
                return FALLBACK_SUB_ACTION_ID;
              }

              async function fetchQuotaDirect(isManual) {
                if (window.__museQuotaFetching) return false;
                window.__museQuotaFetching = true;
                try {
                  var actionId = await resolveSubscriptionActionId();
                  var endpoints = [location.pathname || '/', '/'];
                  for (var ei = 0; ei < endpoints.length; ei++) {
                    var res = await window.__museRawFetch(endpoints[ei], {
                      method: 'POST',
                      credentials: 'include',
                      headers: {
                        'Accept': 'text/x-component',
                        'Content-Type': 'text/plain;charset=UTF-8',
                        'Next-Action': actionId
                      },
                      body: JSON.stringify([{ includeAgreement: false }])
                    });
                    if (res && res.ok) {
                      var txt = await res.text();
                      var parsed = parseRscText(txt);
                      if (parsed) {
                        return emitQuota(parsed, isManual);
                      }
                    }
                  }
                } catch (e) {
                } finally {
                  window.__museQuotaFetching = false;
                }
                return false;
              }

              window.__museSyncUsageNow = async function(isManual) {
                var ok = await fetchQuotaDirect(isManual);
                if (!ok) {
                  var domParsed = extractDomUsage();
                  ok = emitQuota(domParsed, isManual);
                }
                if (!ok && isManual && window.MuseContainerBridge && window.MuseContainerBridge.onSyncFailed) {
                  window.MuseContainerBridge.onSyncFailed();
                }
                return ok;
              };

              if (!window.__museRawFetch) {
                window.__museRawFetch = window.fetch.bind(window);
                window.fetch = async function() {
                  var args = arguments;
                  var url = typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url) || '';
                  var res = await window.__museRawFetch.apply(window, args);
                  try {
                    if (url && url.indexOf('/api/session') !== -1) {
                      var sClone = res.clone();
                      sClone.json().then(function(sData) {
                        if (window.MuseContainerBridge && window.MuseContainerBridge.onSessionStatus) {
                          window.MuseContainerBridge.onSessionStatus(
                            sData && (sData.vm_state || sData.status) ? String(sData.vm_state || sData.status) : '',
                            sData && sData.vm_name ? String(sData.vm_name) : '',
                            res.status === 401
                          );
                        }
                      }).catch(function() {
                        if (res.status === 401 && window.MuseContainerBridge && window.MuseContainerBridge.onSessionStatus) {
                          window.MuseContainerBridge.onSessionStatus('', '', true);
                        }
                      });
                    } else if (res.status === 401 && url && __museIsMuseUrl(url)) {
                      if (window.MuseContainerBridge && window.MuseContainerBridge.onSessionStatus) {
                        window.MuseContainerBridge.onSessionStatus('', '', true);
                      }
                    }
                    var __museContentType = '';
                    try { __museContentType = String(res.headers.get('content-type') || ''); } catch (e) {}
                    var __museContentLength = 0;
                    try { __museContentLength = Number(res.headers.get('content-length') || 0); } catch (e) {}
                    var __museWorthCloning = url && __museIsMuseUrl(url) &&
                      url.indexOf('/api/falco') === -1 &&
                      (__museContentType.indexOf('text/x-component') !== -1 ||
                       /\/api\/hatch\/.*(chat|message|run|agent|stream)/i.test(url)) &&
                      !(__museContentLength > 2097152);
                    if (__museWorthCloning) {
                      var clone = res.clone();
                      clone.text().then(function(txt) {
                        var subParsed = parseRscText(txt);
                        if (subParsed) {
                          emitQuota(subParsed, false);
                        } else if (/\/api\/hatch\/.*(chat|message|run|agent|stream)/i.test(url)) {
                          if (window.__musePostChatTimer) clearTimeout(window.__musePostChatTimer);
                          window.__musePostChatTimer = setTimeout(function() {
                            window.__museSyncUsageNow(false);
                          }, 2200);
                        }
                      }).catch(function() {});
                    }
                  } catch (e) {}
                  return res;
                };
              }

              if (!window.__museUsageObserverInstalled) {
                window.__museUsageObserverInstalled = true;
                var timer = null;
                var lastUsageScanAt = 0;
                var observer = new MutationObserver(function() {
                  if (timer) return;
                  var wait = Math.max(0, 4000 - (Date.now() - lastUsageScanAt));
                  timer = setTimeout(function() {
                    timer = null;
                    lastUsageScanAt = Date.now();
                    var domParsed = extractDomUsage();
                    if (domParsed) emitQuota(domParsed, false);
                  }, Math.max(wait, 800));
                });
                if (document.body) {
                  observer.observe(document.body, { childList: true, subtree: true });
                }
              }

              if (!window.__museExtendedObserversInstalled) {
                window.__museExtendedObserversInstalled = true;
                window.__musePageSettled = false;
                window.__museInBackground = false;
                window.__museBgBaselineText = '';
                window.__museBgLastEmittedText = '';
                window.__museBgPollTimer = null;
                window.__museLastAssistantCount = 0;
                window.__museLastAssistantText = '';
                window.__musePendingPreview = '';
                window.__museReplyDebounce = null;
                window.__museLastIdentity = '';
                window.__museLastApprovals = -1;
                window.__museLastTasksJson = '';

                function queryAssistantNodes() {
                  var primary = document.querySelectorAll(
                    '[data-message-item][data-message-role="assistant"], ' +
                    '[data-message-author-role="assistant"], ' +
                    '[data-testid*="assistant-message" i], ' +
                    '[aria-label*="Assistant message" i], ' +
                    '[data-role="assistant"]'
                  );
                  if (primary && primary.length > 0) return primary;
                  return document.querySelectorAll('main [class*="prose"], main article');
                }

                function extractCleanText(el) {
                  if (!el) return '';
                  return String(el.innerText || el.textContent || '').slice(0, 4000).replace(/\s+/g, ' ').trim();
                }

                function getReadableBodyText() {
                  try {
                    var root = document.querySelector('main') || document.body;
                    if (!root) return '';
                    var raw = String(root.innerText || '').slice(-12000).replace(/\b\d{1,2}:\d{2}(?::\d{2})?\b/g, '').replace(/\s+/g, ' ').trim();
                    return raw;
                  } catch (e) {
                    return '';
                  }
                }

                function checkBackgroundBodyDelta() {
                  try {
                    if (!window.__museInBackground || !window.__museBgReady || !window.__musePageSettled) return;
                    // When structured assistant message nodes exist, rely strictly on detectIncomingAssistant()
                    // so UI banners, hydration, status text, or modals never trigger false unread badges.
                    var structuredNodes = queryAssistantNodes();
                    if (structuredNodes && structuredNodes.length > 0) return;
                    var nowText = getReadableBodyText();
                    if (!nowText) return;
                    if (!window.__museBgBaselineText || window.__museBgBaselineText.length < 20) {
                      window.__museBgBaselineText = nowText;
                      window.__museBgLastEmittedText = nowText.slice(-140);
                      return;
                    }
                    // Only trigger when genuinely new reply text is added (length grows by >= 20 chars)
                    var grew = nowText.length - window.__museBgBaselineText.length >= 20;
                    var tailNow = nowText.slice(-140);
                    if (grew && tailNow !== window.__museBgLastEmittedText) {
                      window.__museBgBaselineText = nowText;
                      window.__museBgLastEmittedText = tailNow;
                      if (window.MuseContainerBridge && window.MuseContainerBridge.onIncomingMessage) {
                        window.MuseContainerBridge.onIncomingMessage(tailNow);
                      }
                    }
                  } catch (e) {}
                }

                window.__museResetUnreadBaseline = function() {
                  try {
                    if (window.__museReplyDebounce) {
                      clearTimeout(window.__museReplyDebounce);
                      window.__museReplyDebounce = null;
                    }
                    var msgs = queryAssistantNodes();
                    window.__museLastAssistantCount = msgs.length;
                    window.__museLastAssistantText = msgs.length > 0 ? extractCleanText(msgs[msgs.length - 1]) : '';
                    window.__museBgBaselineText = getReadableBodyText();
                    window.__museBgLastEmittedText = window.__museBgBaselineText.slice(-140);
                  } catch (e) {}
                };

                window.__museSetBackground = function(inBg) {
                  window.__museInBackground = !!inBg;
                  window.__museBgReady = false;
                  if (window.__museBgPollTimer) {
                    clearInterval(window.__museBgPollTimer);
                    window.__museBgPollTimer = null;
                  }
                  if (window.__museBgArmTimer) {
                    clearTimeout(window.__museBgArmTimer);
                    window.__museBgArmTimer = null;
                  }
                  if (window.__museReplyDebounce) {
                    clearTimeout(window.__museReplyDebounce);
                    window.__museReplyDebounce = null;
                  }
                  if (window.__museInBackground) {
                    // Snapshot baseline immediately and re-snapshot after settle so hydration/transitions are ignored
                    window.__museResetUnreadBaseline();
                    window.__museBgArmTimer = setTimeout(function() {
                      if (!window.__museInBackground) return;
                      window.__museResetUnreadBaseline();
                      window.__museBgReady = true;
                      window.__museBgPollTimer = setInterval(checkBackgroundBodyDelta, 6000);
                    }, 1200);
                  } else {
                    window.__museBgBaselineText = '';
                    window.__museBgLastEmittedText = '';
                    var msgs = queryAssistantNodes();
                    window.__museLastAssistantCount = msgs.length;
                    window.__museLastAssistantText = msgs.length > 0 ? extractCleanText(msgs[msgs.length - 1]) : '';
                  }
                };

                function probeSessionOnce() {
                  try {
                    if (window.__museSessionProbed) return;
                    window.__museSessionProbed = true;
                    window.__museRawFetch('/api/session', { credentials: 'include' }).then(function(r) {
                      if (!r.ok) {
                        if (r.status === 401 && window.MuseContainerBridge && window.MuseContainerBridge.onSessionStatus) {
                          window.MuseContainerBridge.onSessionStatus('', '', true);
                        }
                        return null;
                      }
                      return r.json();
                    }).then(function(sData) {
                      if (sData && window.MuseContainerBridge && window.MuseContainerBridge.onSessionStatus) {
                        var st = sData.vm_state || sData.status || (sData.vm && sData.vm.state) || '';
                        var nm = sData.vm_name || (sData.vm && sData.vm.name) || '';
                        if (st || nm) {
                          window.MuseContainerBridge.onSessionStatus(String(st), String(nm), false);
                        }
                      }
                    }).catch(function() {});
                  } catch (e) {}
                }

                function detectIdentity() {
                  try {
                    var t = document.title || '';
                    var m = t.match(/Chat\s*[—\-]\s*(.+)$/i);
                    var name = m && m[1] ? m[1].trim() : '';
                    if (!name) {
                      var idEl = document.querySelector('[data-testid="hatch-status-panel-sliding-surface"] [data-testid*="identity"], header [data-testid*="user"]');
                      if (idEl && idEl.textContent) name = idEl.textContent.trim().split('\n')[0].trim();
                    }
                    if (name && name !== window.__museLastIdentity && window.MuseContainerBridge && window.MuseContainerBridge.onIdentityDetected) {
                      window.__museLastIdentity = name;
                      window.MuseContainerBridge.onIdentityDetected(name);
                    }
                  } catch (e) {}
                }

                function detectPanelState() {
                  try {
                    var panel = document.querySelector('[data-testid="hatch-status-panel-sliding-surface"]');
                    if (!panel) return;
                    var text = String(panel.innerText || '').slice(0, 4000);
                    var apprMatch = text.match(/Approvals?\s*\(?(\d+)\)?/i);
                    var apprCount = apprMatch ? parseInt(apprMatch[1], 10) : 0;
                    if (apprCount !== window.__museLastApprovals && window.MuseContainerBridge && window.MuseContainerBridge.onApprovalsUpdated) {
                      window.__museLastApprovals = apprCount;
                      window.MuseContainerBridge.onApprovalsUpdated(apprCount);
                    }
                    var tasks = [];
                    var headings = panel.querySelectorAll('h3');
                    for (var i = 0; i < headings.length; i++) {
                      var ht = (headings[i].textContent || '').trim();
                      if (/scheduled tasks?/i.test(ht)) {
                        tasks.push(ht);
                        var nextEl = headings[i].nextElementSibling;
                        if (nextEl) {
                          var items = nextEl.querySelectorAll('li, [role="listitem"], p');
                          for (var j = 0; j < items.length && tasks.length < 6; j++) {
                            var it = (items[j].textContent || '').trim();
                            if (it) tasks.push(it);
                          }
                        }
                      }
                    }
                    var tJson = JSON.stringify(tasks);
                    if (tJson !== window.__museLastTasksJson && window.MuseContainerBridge && window.MuseContainerBridge.onScheduledTasksUpdated) {
                      window.__museLastTasksJson = tJson;
                      window.MuseContainerBridge.onScheduledTasksUpdated(tJson);
                    }
                  } catch (e) {}
                }

                function detectIncomingAssistant() {
                  try {
                    if (!window.__museInBackground) return;
                    var msgs = queryAssistantNodes();
                    var count = msgs.length;
                    var last = count > 0 ? msgs[count - 1] : null;
                    var lastText = extractCleanText(last);

                    if (!window.__musePageSettled) {
                      window.__museLastAssistantCount = count;
                      window.__museLastAssistantText = lastText;
                      return;
                    }

                    var countIncreased = count > window.__museLastAssistantCount;
                    var textChangedSignificantly = count > 0 &&
                      lastText.length >= 6 &&
                      lastText !== window.__museLastAssistantText &&
                      (lastText.length - window.__museLastAssistantText.length >= 6 || countIncreased);

                    if (countIncreased || textChangedSignificantly) {
                      window.__museLastAssistantCount = count;
                      window.__musePendingPreview = lastText.slice(0, 140) || 'Pesan baru dari Muse';
                      if (window.__museReplyDebounce) clearTimeout(window.__museReplyDebounce);
                      window.__museReplyDebounce = setTimeout(function() {
                        var latestMsgs = queryAssistantNodes();
                        var latestEl = latestMsgs.length > 0 ? latestMsgs[latestMsgs.length - 1] : null;
                        var finalText = extractCleanText(latestEl) || window.__musePendingPreview;
                        if (finalText && finalText !== window.__museLastAssistantText) {
                          window.__museLastAssistantText = finalText;
                          if (window.MuseContainerBridge && window.MuseContainerBridge.onIncomingMessage) {
                            window.MuseContainerBridge.onIncomingMessage(finalText.slice(0, 140));
                          }
                        }
                      }, 1400);
                    }
                  } catch (e) {}
                }

                if (window.Notification && !window.__museNotifHooked) {
                  window.__museNotifHooked = true;
                  var OrigNotif = window.Notification;
                  window.Notification = function(title, opts) {
                    try {
                      var body = (opts && opts.body) ? String(opts.body) : String(title || '');
                      if (window.MuseContainerBridge && window.MuseContainerBridge.onIncomingMessage) {
                        window.MuseContainerBridge.onIncomingMessage(body.slice(0, 140));
                      }
                    } catch (e) {}
                    return new OrigNotif(title, opts);
                  };
                  window.Notification.permission = OrigNotif.permission;
                  window.Notification.requestPermission = OrigNotif.requestPermission ? OrigNotif.requestPermission.bind(OrigNotif) : undefined;
                }

                function detectConnectorComplete() {
                  try {
                    if (window.__museConnectorReturnScheduled) return;
                    if (document.querySelector('textarea, [contenteditable="true"]')) return;
                    var bodyText = String((document.body && document.body.innerText) || '').replace(/\s+/g, ' ').trim();
                    if (!bodyText || bodyText.length > 420) return;
                    var lower = bodyText.toLowerCase();
                    var isConnectedId = lower.indexOf('terhubung') !== -1 && (
                      lower.indexOf('aplikasi terhubung') !== -1 ||
                      lower.indexOf('meminta muse') !== -1 ||
                      lower.indexOf('tutup jendela') !== -1 ||
                      lower.indexOf('tutup tab') !== -1
                    );
                    var isConnectedEn = lower.indexOf('connected') !== -1 && (
                      lower.indexOf('connected apps') !== -1 ||
                      lower.indexOf('ask muse') !== -1 ||
                      lower.indexOf('close this window') !== -1 ||
                      lower.indexOf('close this tab') !== -1
                    );
                    if (isConnectedId || isConnectedEn) {
                      window.__museConnectorReturnScheduled = true;
                      setTimeout(function() {
                        if (!document.querySelector('textarea, [contenteditable="true"]') &&
                            window.MuseContainerBridge && window.MuseContainerBridge.onConnectorComplete) {
                          window.MuseContainerBridge.onConnectorComplete('connected');
                        }
                      }, 1800);
                    }
                  } catch (e) {}
                }

                detectConnectorComplete();

                setTimeout(function() {
                  window.__musePageSettled = true;
                  detectIdentity();
                  detectPanelState();
                  detectConnectorComplete();
                  probeSessionOnce();
                  window.__museResetUnreadBaseline();
                }, 3200);

                var extTimer = null;
                var lastExtRunAt = 0;
                var extObserver = new MutationObserver(function() {
                  if (extTimer) return;
                  var wait = Math.max(600, 1200 - (Date.now() - lastExtRunAt));
                  extTimer = setTimeout(function() {
                    extTimer = null;
                    lastExtRunAt = Date.now();
                    detectIdentity();
                    detectPanelState();
                    detectConnectorComplete();
                    detectIncomingAssistant();
                    checkBackgroundBodyDelta();
                  }, wait);
                });
                if (document.body) {
                  extObserver.observe(document.body, { childList: true, subtree: true, characterData: true });
                }
              }

              // Auto-sync once shortly after page load without needing to open General
              if (!window.__museInitialSyncScheduled) {
                window.__museInitialSyncScheduled = true;
                setTimeout(function() {
                  window.__museSyncUsageNow(false);
                }, 1400);
              }
            })();
        """.trimIndent()
    }
}

/** Whether accounts get isolated profiles or share one fallback session. */
enum class ProfileIsolationState {
    ISOLATED,
    SHARED_FALLBACK
}
