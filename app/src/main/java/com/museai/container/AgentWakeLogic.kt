package com.museai.container

/**
 * Wake/sleep + WebView blank-recovery policy (1.9.1), pure and testable.
 *
 * Strict sleep rule: only members of the active Ruang Ngopi group may be
 * awake in the background. Accounts outside the active group must sleep and
 * are never woken by @semua, workflow, heartbeat, group notifications, wake
 * leases, or WebView recovery. Inside the group, stage owners / editor-lock
 * holders hold a wake lease while their task runs and for a grace window
 * after handoff, and are never evicted for RAM. A manually opened foreground
 * account is the owner's explicit action and is exempt from background
 * sleep enforcement.
 */
object WakePolicy {

    const val HANDOFF_GRACE_MS = 10 * 60 * 1000L
    const val LEASE_RENEW_MS = 5 * 60 * 1000L

    data class GroupSwitchPlan(
        val sleepAccountIds: List<String>,
        val wakeAccountIds: List<String>
    )

    /** Background wake is allowed only for active-group members. */
    fun mayWakeInBackground(
        accountId: String,
        activeGroupMemberIds: Set<String>
    ): Boolean = accountId in activeGroupMemberIds

    /**
     * Must this account sleep now? True for every warm account outside the
     * active group (except the manually opened foreground account), and for
     * group members with no lease/dispatch/call once their idle delay passed.
     */
    fun mustSleep(
        accountId: String,
        activeGroupMemberIds: Set<String>,
        leaseAccountIds: Set<String>,
        dispatchAccountIds: Set<String> = emptySet(),
        callAccountIds: Set<String> = emptySet(),
        foregroundAccountId: String? = null,
        idleDelayPassed: Boolean = true
    ): Boolean {
        if (accountId == foregroundAccountId) return false
        if (accountId !in activeGroupMemberIds) return true
        if (accountId in leaseAccountIds) return false
        if (accountId in dispatchAccountIds) return false
        if (accountId in callAccountIds) return false
        return idleDelayPassed
    }

    /** Lease expiry: while the task runs, plus grace after handoff. */
    fun leaseExpiresAt(
        taskActive: Boolean,
        handoffAtEpochMs: Long,
        now: Long
    ): Long = when {
        taskActive -> now + LEASE_RENEW_MS
        handoffAtEpochMs > 0L -> handoffAtEpochMs + HANDOFF_GRACE_MS
        else -> 0L
    }

    fun leaseActive(expiresAtEpochMs: Long, now: Long): Boolean =
        expiresAtEpochMs > now

    /**
     * Switching the active group: old members sleep, new members wake in
     * stages. The manually opened foreground account is left alone.
     */
    fun groupSwitchPlan(
        previousMemberIds: Set<String>,
        newMemberIds: Set<String>,
        warmAccountIds: Set<String>,
        foregroundAccountId: String? = null
    ): GroupSwitchPlan {
        val sleep = warmAccountIds.filter { accountId ->
            accountId != foregroundAccountId && accountId !in newMemberIds
        }
        val wake = newMemberIds.filter { it !in warmAccountIds }
        return GroupSwitchPlan(
            sleepAccountIds = sleep.sorted(),
            wakeAccountIds = wake.sorted()
        )
    }

    data class EvictionCandidate(
        val accountId: String,
        val isForeground: Boolean = false,
        val hasLease: Boolean = false,
        val isPinned: Boolean = false,
        val isGroupMember: Boolean = false,
        val isPaused: Boolean = false
    )

    /**
     * RAM eviction victim: never the foreground account and never a wake
     * lease holder (stage owner / editor-lock holder). Outside-group idle
     * accounts go first, then idle group members, pinned live turns last.
     * Returns null when only protected accounts are warm (cap may overflow
     * rather than evicting a lease holder mid-task).
     */
    fun evictionVictim(candidates: List<EvictionCandidate>): String? {
        val eligible = candidates.filter { !it.isForeground && !it.hasLease }
        if (eligible.isEmpty()) return null
        fun tier(candidate: EvictionCandidate): Int = when {
            candidate.isPinned -> 2
            candidate.isGroupMember -> 1
            else -> 0
        }
        return eligible.minWithOrNull(
            compareBy<EvictionCandidate> { tier(it) }
                .thenBy { if (it.isPaused) 0 else 1 }
        )?.accountId
    }

    /** Human label for role cards / Kesehatan Akun. */
    fun wakeLabel(
        accountId: String,
        activeGroupMemberIds: Set<String>,
        leaseAccountIds: Set<String>,
        isWarm: Boolean,
        isRecovering: Boolean = false,
        foregroundAccountId: String? = null
    ): String = when {
        isRecovering -> "Memulihkan • anggota grup aktif"
        accountId == foregroundAccountId -> "Aktif • dibuka manual"
        accountId !in activeGroupMemberIds ->
            "Tidur wajib • di luar grup aktif"
        accountId in leaseAccountIds ->
            "Aktif • wake lease tugas grup aktif"
        isWarm -> "Aktif • anggota grup aktif"
        else -> "Antre bangun • anggota grup aktif"
    }
}

/**
 * Blank/renderer-gone detection and controlled reload policy. Reloads are
 * bounded with backoff so a dead page never drains the battery, and a
 * recovery reload never resends a message or repeats a task.
 */
object WebViewRecoveryPolicy {

    const val MAX_AUTO_RELOADS = 3
    const val MIN_RELOAD_GAP_MS = 15_000L
    const val HEARTBEAT_INTERVAL_MS = 60_000L
    const val IDLE_BLANK_MS = 90_000L

    data class DomHeartbeat(
        val url: String = "",
        val bodyTextLength: Int = 0,
        val hasComposer: Boolean = false,
        val readyState: String = "",
        val rendererGone: Boolean = false,
        val isLoading: Boolean = false,
        val idleMs: Long = 0L,
        val visible: Boolean = true
    )

    enum class Decision { RELOAD, WAIT, GIVE_UP, HEALTHY }

    data class RecoveryDecision(
        val decision: Decision,
        val waitMs: Long = 0L,
        val reason: String = ""
    )

    fun isBlank(heartbeat: DomHeartbeat): Boolean {
        if (heartbeat.rendererGone) return true
        val url = heartbeat.url.trim()
        if (url.isEmpty() || url == "about:blank") return true
        if (heartbeat.isLoading) return false
        // White screen: document finished but renders (almost) nothing and
        // has no composer, especially after sitting idle for a long time.
        val emptyDom = heartbeat.bodyTextLength < 20 && !heartbeat.hasComposer
        return emptyDom &&
            (heartbeat.readyState == "complete" || heartbeat.idleMs >= IDLE_BLANK_MS)
    }

    /** Exponential backoff: 15s, 30s, 60s (capped), never a reload storm. */
    fun backoffMs(attempt: Int): Long {
        val shift = attempt.coerceIn(0, 3)
        return minOf(60_000L, MIN_RELOAD_GAP_MS shl shift)
    }

    fun decide(
        heartbeat: DomHeartbeat,
        attempts: Int,
        lastReloadAtEpochMs: Long,
        now: Long,
        manual: Boolean = false
    ): RecoveryDecision {
        if (!isBlank(heartbeat)) {
            return RecoveryDecision(Decision.HEALTHY, reason = "DOM sehat")
        }
        if (manual) {
            return RecoveryDecision(Decision.RELOAD, reason = "Muat ulang manual")
        }
        if (attempts >= MAX_AUTO_RELOADS) {
            return RecoveryDecision(
                Decision.GIVE_UP,
                reason = "Pemulihan otomatis berhenti setelah $MAX_AUTO_RELOADS percobaan"
            )
        }
        val wait = backoffMs(attempts) - (now - lastReloadAtEpochMs)
        if (lastReloadAtEpochMs > 0L && wait > 0L) {
            return RecoveryDecision(
                Decision.WAIT, waitMs = wait,
                reason = "Menunggu jeda anti reload beruntun"
            )
        }
        return RecoveryDecision(
            Decision.RELOAD,
            reason = if (heartbeat.rendererGone) "Renderer mati"
            else "Halaman blank terdeteksi"
        )
    }

    /**
     * Heartbeat only where it matters and only while the app is foreground:
     * the visible account and wake-lease group members. Sleeping or
     * outside-group accounts are never heartbeated (battery).
     */
    fun shouldHeartbeat(
        accountId: String,
        appForeground: Boolean,
        foregroundAccountId: String?,
        activeGroupMemberIds: Set<String>,
        leaseAccountIds: Set<String>
    ): Boolean {
        if (!appForeground) return false
        if (accountId == foregroundAccountId) return true
        return accountId in activeGroupMemberIds && accountId in leaseAccountIds
    }

    /**
     * Composer draft preserved across a recovery reload: capped, control
     * characters stripped, restored as text only (never sent automatically).
     */
    fun sanitizeDraft(draft: String?): String =
        (draft ?: "")
            .filter { it == '\n' || it == '\t' || !it.isISOControl() }
            .take(8000)
}
