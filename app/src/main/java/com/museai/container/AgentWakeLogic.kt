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
            "Aktif mengerjakan tugas grup"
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

/**
 * Renderer-process death recovery (1.9.8), pure and testable.
 *
 * Android kills a WebView renderer process under memory pressure, when a
 * background renderer has waived priority, or when the renderer crashes.
 * The old path recreated the WebView immediately on every death with no
 * attempt cap, no backoff, and no load timeout, so a device short on RAM
 * could loop recreate -> die -> recreate behind a permanent
 * "Memulihkan halaman (renderer mati)…" overlay, and the manual button
 * reloaded a WebView that had already been destroyed.
 *
 * This policy bounds automatic recreation: at most [MAX_AUTO_ATTEMPTS]
 * recreations with a growing pause, each recreation must finish loading
 * within [LOAD_TIMEOUT_MS], then recovery gives up honestly and waits for
 * the owner's manual retry. A manual retry always starts a fresh budget.
 * Recovery never resends a message: the outbox and the login session live
 * outside the renderer and survive its death.
 */
object RendererRecoveryPolicy {

    const val MAX_AUTO_ATTEMPTS = 3
    const val LOAD_TIMEOUT_MS = 25_000L

    enum class Decision { RECREATE, GIVE_UP }

    data class RendererDecision(
        val decision: Decision,
        /** Pause before recreating, so RAM can settle. 0 = now. */
        val delayMs: Long = 0L,
        val attempt: Int = 0
    )

    /** Pause before recreation number [attempt] (1-based). */
    fun delayBeforeAttemptMs(attempt: Int): Long = when (attempt) {
        1 -> 0L
        2 -> 3_000L
        else -> 8_000L
    }

    /**
     * A renderer just died. [attemptsSoFar] counts recreations already
     * tried in this incident; the returned attempt is the next one.
     */
    fun onRendererGone(attemptsSoFar: Int): RendererDecision {
        val next = attemptsSoFar + 1
        return if (next > MAX_AUTO_ATTEMPTS) {
            RendererDecision(Decision.GIVE_UP, attempt = attemptsSoFar)
        } else {
            RendererDecision(
                Decision.RECREATE,
                delayMs = delayBeforeAttemptMs(next),
                attempt = next
            )
        }
    }

    /**
     * A recreated page did not finish loading within [LOAD_TIMEOUT_MS].
     * That recreation counts as failed; retry while budget remains.
     */
    fun onLoadTimeout(attemptsSoFar: Int): RendererDecision =
        onRendererGone(attemptsSoFar)

    /**
     * Dedup guard: one renderer death must be counted once. Callbacks and
     * timeout timers carry the incident generation they were scheduled
     * under; a stale generation (superseded by a manual retry or a newer
     * incident) must not act.
     */
    fun isCurrentGeneration(scheduledGeneration: Long, currentGeneration: Long): Boolean =
        scheduledGeneration == currentGeneration

    /** Human status while an automatic recreation is in flight. */
    fun recoveringText(attempt: Int): String =
        "Halaman tertutup oleh sistem untuk menghemat memori. " +
            "Membuka lagi… (percobaan $attempt dari $MAX_AUTO_ATTEMPTS)"

    /** Human status when automatic recovery stops; manual retry remains. */
    fun failedText(): String =
        "Halaman belum bisa dibuka lagi. Sesi login dan pesan antre tetap " +
            "aman. Ketuk Muat ulang manual, atau kembali ke Akun."

    fun isFailedText(status: String): Boolean =
        status.startsWith("Halaman belum bisa dibuka lagi")
}

/**
 * Staged wake queue (1.9.8, Fatih: maksimal 3, aksi antre).
 *
 * At most [MAX_ACTIVE] active-group Muse may be awake/ready in the
 * active queue, but heavy actions never run simultaneously: prompt
 * dispatch, WebView loading, polling, and task execution are dispatched
 * one at a time ([MAX_PARALLEL_ACTION]) so RAM/CPU/WebView load stays
 * light and renderers stop dying. The next Muse starts only after the
 * previous action finishes, hands off, forwards a blocker workaround,
 * or hits a safe timeout. The queue keeps moving on its own until
 * everyone tagged has answered or done their stage. A stage owner
 * already acting is never cut off. Accounts outside the active group
 * never enter the queue.
 */
object WakeQueuePolicy {

    const val MAX_ACTIVE = 3
    /** Heavy actions are serialized: one Muse acts at a time. */
    const val MAX_PARALLEL_ACTION = 1

    data class QueueEntry(
        val accountId: String,
        /** 1-based position among those still waiting. */
        val position: Int,
        val reason: String
    )

    data class QueuePlan(
        val activeAccountIds: List<String>,
        val waiting: List<QueueEntry>
    )

    /**
     * Who may run now and who waits, in order. [runningAccountIds] keep
     * their slots (never cut off); [queuedAccountIds] is FIFO. Duplicates
     * collapse, already-running accounts are not re-queued, and accounts
     * outside [activeGroupMemberIds] are excluded entirely.
     */
    fun plan(
        runningAccountIds: List<String>,
        queuedAccountIds: List<String>,
        activeGroupMemberIds: Set<String>,
        maxActive: Int = MAX_ACTIVE
    ): QueuePlan {
        val running = runningAccountIds
            .filter { it in activeGroupMemberIds }
            .distinct()
        val slots = (maxActive - running.size).coerceAtLeast(0)
        val candidates = queuedAccountIds
            .filter { it in activeGroupMemberIds && it !in running }
            .distinct()
        val admitted = candidates.take(slots)
        val waiting = candidates.drop(slots).mapIndexed { index, accountId ->
            QueueEntry(
                accountId = accountId,
                position = index + 1,
                reason = "Antre aksi, menunggu giliran (maks $maxActive siap)"
            )
        }
        return QueuePlan(
            activeAccountIds = running + admitted,
            waiting = waiting
        )
    }

    /**
     * One-line queue summary for Ruang Ngopi / Papan Kerja. The first
     * active label is the one Muse currently acting; the rest of the
     * ready set and the queue wait their turn.
     */
    fun summaryText(
        activeLabels: List<String>,
        waitingLabels: List<String>
    ): String {
        if (activeLabels.isEmpty() && waitingLabels.isEmpty()) return ""
        val acting = activeLabels.firstOrNull()
        val ready = activeLabels.drop(1)
        val parts = mutableListOf<String>()
        if (acting != null) parts += "Sedang beraksi: $acting"
        if (ready.isNotEmpty()) {
            parts += "Siap antre: ${ready.joinToString(", ")}"
        }
        if (waitingLabels.isNotEmpty()) {
            parts += "Antre berikutnya: " + waitingLabels
                .mapIndexed { index, label -> "${index + 1}. $label" }
                .joinToString(", ")
        }
        return parts.joinToString(" • ")
    }
}

/**
 * 1.9.12 (Fatih): halaman Akun tidak membangunkan semua akun. Daftar akun
 * hanya metadata/status terakhir; anggota grup dibangunkan bergilir hanya
 * saat grup dibuka di Ruang Ngopi (atau aksi dispatch/panggilan yang
 * memang sedang berjalan). Membuka satu akun eksplisit hanya membangunkan
 * akun itu.
 */
object GroupWakeGatePolicy {

    /** Tab names mirror HomeTab without coupling this pure file to UI. */
    fun mayInitiateGroupWake(
        homeTabName: String,
        activeDispatchCount: Int,
        callMemberCount: Int
    ): Boolean =
        homeTabName == "GROUP_ROOM" ||
            activeDispatchCount > 0 || callMemberCount > 0

    /** Opening the account list wakes nobody. */
    fun accountListWakeIds(accountIds: List<String>): List<String> =
        emptyList()

    data class WakePlan(
        val wakeNowIds: List<String>,
        val waitingIds: List<String>
    )

    /**
     * Rotating wake when a group opens: lease/dispatch owners first, at
     * most [maxReady] ready, heavy loads still serial in the caller.
     * Accounts outside the group never enter the plan.
     */
    fun planGroupWake(
        memberIds: List<String>,
        warmIds: Set<String>,
        priorityIds: Set<String>,
        maxReady: Int = WakeQueuePolicy.MAX_ACTIVE
    ): WakePlan {
        val members = memberIds.distinct()
        val ordered = members.sortedByDescending { it in priorityIds }
        val readySlots = (maxReady - ordered.count { it in warmIds })
            .coerceAtLeast(0)
        val sleeping = ordered.filter { it !in warmIds }
        return WakePlan(
            wakeNowIds = sleeping.take(readySlots),
            waitingIds = sleeping.drop(readySlots)
        )
    }
}

/** Eco mode (1.9.9): low RAM or battery below 20% lightens the app. */
object EcoModePolicy {
    data class EcoState(
        val active: Boolean,
        val reason: String,
        val maxWarmWebViews: Int,
        val pollMultiplier: Int
    )
    fun evaluate(
        batteryPercent: Int?,
        ramWarningCritical: Boolean,
        ramWarning: Boolean,
        requestedMaxWarm: Int
    ): EcoState {
        val lowBattery = batteryPercent != null && batteryPercent < 20
        return when {
            ramWarningCritical || (lowBattery && ramWarning) -> EcoState(
                true,
                if (ramWarningCritical) "RAM rendah" else "Baterai di bawah 20% dan RAM ketat",
                1, 3
            )
            lowBattery -> EcoState(
                true, "Baterai di bawah 20%",
                minOf(requestedMaxWarm, 2), 2
            )
            ramWarning -> EcoState(
                true, "RAM ketat", minOf(requestedMaxWarm, 2), 2
            )
            else -> EcoState(false, "", requestedMaxWarm, 1)
        }
    }
    fun label(state: EcoState): String =
        if (!state.active) "" else
            "Mode hemat aktif (${state.reason}): WebView hangat maks " +
                "${state.maxWarmWebViews}, polling diperlambat"

    /**
     * 1.9.13: eco capacity reaches the queue. Warm cap 2 means at
     * most 2 ready (1 acting + 1 ready), never a banner claiming 3
     * ready/jalan while RAM only allows 2 warm.
     */
    fun readyCapacity(state: EcoState): Int =
        minOf(WakeQueuePolicy.MAX_ACTIVE, state.maxWarmWebViews)
            .coerceAtLeast(1)

    /** Short eco note for the queue banner, not a composer paragraph. */
    fun shortLabel(state: EcoState): String =
        if (!state.active) "" else
            "mode hemat maks ${readyCapacity(state)} siap"
}

/** Queue priority (1.9.9): blocker, stage owner, deadline, then FIFO. */
object QueuePriorityPolicy {
    data class Item(
        val accountId: String,
        val isBlocker: Boolean = false,
        val isStageOwner: Boolean = false,
        val dueAtEpochMs: Long = 0L,
        val sequence: Long = 0L
    )
    fun sort(items: List<Item>): List<Item> = items.sortedWith(
        compareByDescending<Item> { it.isBlocker }
            .thenByDescending { it.isStageOwner }
            .thenBy { if (it.dueAtEpochMs > 0L) it.dueAtEpochMs else Long.MAX_VALUE }
            .thenBy { it.sequence }
    )
}

/** WebView health score per account (1.9.9). */
object WebViewHealthPolicy {
    enum class Health { READY, SLOW, RENDERER_DEAD, NEEDS_RELOAD, SLEEPING }
    fun evaluate(
        isWarm: Boolean,
        isRecovering: Boolean,
        recoveryFailed: Boolean,
        rendererDead: Boolean,
        loadProgress: Int
    ): Pair<Health, String> = when {
        recoveryFailed || rendererDead ->
            Health.RENDERER_DEAD to "Renderer mati • ketuk Muat ulang manual"
        isRecovering ->
            Health.NEEDS_RELOAD to "Memulihkan • tunggu atau muat ulang manual"
        !isWarm -> Health.SLEEPING to "Tidur • bangun saat giliran antre"
        loadProgress in 1..90 -> Health.SLOW to "Lambat memuat • tunggu sebentar"
        else -> Health.READY to "Siap"
    }
    fun score(health: Health): Int = when (health) {
        Health.READY -> 100
        Health.SLOW -> 60
        Health.SLEEPING -> 50
        Health.NEEDS_RELOAD -> 30
        Health.RENDERER_DEAD -> 0
    }
}

/**
 * Weekly guard (1.9.9): a Muse whose weekly quota is nearly gone is
 * warned and deprioritized for heavy work with a handoff suggestion to
 * another active-group member. Never wakes outside-group accounts and
 * never rotates accounts to bypass quota.
 */
object WeeklyGuardPolicy {
    enum class Guard { OK, WARN, NO_HEAVY }
    fun evaluate(weeklyRemainingPercent: Int?): Guard = when {
        weeklyRemainingPercent == null -> Guard.OK
        weeklyRemainingPercent <= 10 -> Guard.NO_HEAVY
        weeklyRemainingPercent <= 20 -> Guard.WARN
        else -> Guard.OK
    }
    fun warningText(label: String, remainingPercent: Int): String =
        "$label weekly tersisa $remainingPercent%. Tugas berat sebaiknya " +
            "handoff ke anggota grup aktif lain."
}
