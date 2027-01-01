package com.museai.container

import java.util.Locale

/**
 * 1.9.13 anticipation policies, pure and testable.
 *
 * Screenshot that drove this: Muse 2 chip said "Gagal • ketuk
 * Bangunkan" while the queue banner said "Sedang beraksi: Muse 2"
 * and the Status button said "3 jalan", eco mode capped warm
 * WebViews at 2 yet the queue claimed 3 ready, and two tagged
 * messages sat unanswered with no stuck owner, elapsed time, or
 * recovery path. Root causes: chip, banner, and count were derived
 * from three different sources; the queue plan admitted queued
 * accounts as "active" although only one heavy action runs; eco
 * capacity never reached the queue; and dispatch had no watchdog
 * heartbeat, so a stuck turn held the serial slot indefinitely.
 *
 * Fixes encoded here: one queue-truth derivation every surface
 * reads, a watchdog with bounded recovery, eco-aware capacity, and
 * a failure classifier that turns raw errors into a human status
 * plus the recovery route.
 */
object QueueTruthPolicy {

    enum class TurnState { ACTING, READY, WAITING, FAILED }

    data class Turn(
        val accountId: String,
        val label: String,
        val state: TurnState,
        val startedAtEpochMs: Long = 0L,
        val lastProgressAtEpochMs: Long = 0L,
        val detail: String = ""
    )

    data class Truth(
        val acting: Turn?,
        val ready: List<Turn>,
        val waiting: List<Turn>,
        val failed: List<Turn>,
        /** Ready capacity in force (eco mode can lower it). */
        val capacity: Int
    ) {
        /** Accounts that may stay warm/protected: acting + ready. */
        val activeAccountIds: Set<String> =
            (listOfNotNull(acting) + ready).map { it.accountId }.toSet()
        val queuedCount: Int get() = ready.size + waiting.size
        /** Status-button label: acting is "jalan", never the ready set. */
        fun statusButtonText(): String {
            val parts = mutableListOf<String>()
            if (acting != null) parts += "1 jalan"
            if (queuedCount > 0) parts += "$queuedCount antre"
            if (failed.isNotEmpty()) parts += "${failed.size} gagal"
            return if (parts.isEmpty()) "Status"
            else "Status • " + parts.joinToString(" • ")
        }
    }

    /**
     * One derivation for chip, banner, and counts. A failed turn is
     * never acting/ready/waiting, at most one account acts, ready is
     * capped by [capacity] (acting included), the rest wait in
     * order, duplicates per account collapse to the newest turn.
     */
    fun derive(turns: List<Turn>, capacity: Int): Truth {
        val cap = capacity.coerceIn(1, WakeQueuePolicy.MAX_ACTIVE)
        val newestByAccount = LinkedHashMap<String, Turn>()
        turns.forEach { turn ->
            // Later entries are newer turns for the same account.
            newestByAccount.remove(turn.accountId)
            newestByAccount[turn.accountId] = turn
        }
        val live = newestByAccount.values.toList()
        val failed = live.filter { it.state == TurnState.FAILED }
        val acting = live.firstOrNull { it.state == TurnState.ACTING }
        val rest = live.filter {
            it.state == TurnState.READY || it.state == TurnState.WAITING ||
                (it.state == TurnState.ACTING && it != acting)
        }
        val readySlots = (cap - if (acting != null) 1 else 0)
            .coerceAtLeast(0)
        return Truth(
            acting = acting,
            ready = rest.take(readySlots),
            waiting = rest.drop(readySlots),
            failed = failed,
            capacity = cap
        )
    }

    /** Elapsed text that survives clock changes: never negative. */
    fun elapsedText(startedAtEpochMs: Long, now: Long): String {
        if (startedAtEpochMs <= 0L) return ""
        val seconds = ((now - startedAtEpochMs) / 1000L).coerceAtLeast(0L)
        return if (seconds < 60L) "${seconds}d"
        else "${seconds / 60L}:${"%02d".format(seconds % 60L)}"
    }

    /**
     * Compact banner. Names who acts and since when, who queues,
     * who failed and what to do; eco capacity is stated once here
     * instead of a permanent paragraph above the composer.
     */
    fun bannerText(
        truth: Truth,
        now: Long,
        paused: Boolean = false,
        ecoLabel: String = "",
        offline: Boolean = false
    ): String {
        if (truth.acting == null && truth.queuedCount == 0 &&
            truth.failed.isEmpty()
        ) {
            return if (offline) {
                "Offline • pesan tersimpan di antrean, dikirim saat " +
                    "jaringan kembali"
            } else ""
        }
        val parts = mutableListOf<String>()
        if (offline) parts += "Offline, antrean menunggu jaringan"
        truth.acting?.let { acting ->
            val elapsed = elapsedText(acting.startedAtEpochMs, now)
            parts += "Beraksi: ${acting.label}" +
                if (elapsed.isNotBlank()) " ($elapsed)" else ""
        }
        val queue = truth.ready + truth.waiting
        if (queue.isNotEmpty()) {
            parts += "Antre: " + queue.mapIndexed { index, turn ->
                "${index + 1}. ${turn.label}"
            }.joinToString(", ")
        }
        if (truth.failed.isNotEmpty()) {
            parts += "Gagal: " + truth.failed.joinToString(", ") {
                it.label
            } + " • ketuk chip-nya untuk pulihkan"
        }
        if (paused) parts += "dijeda"
        if (ecoLabel.isNotBlank()) parts += ecoLabel
        return parts.joinToString(" • ")
    }

    /** Member chip status from the same truth; failed wins over stale. */
    fun chipStatus(
        accountId: String,
        truth: Truth,
        now: Long,
        fallback: String
    ): String = when {
        truth.failed.any { it.accountId == accountId } ->
            "Gagal • ketuk untuk pulihkan"
        truth.acting?.accountId == accountId -> {
            val elapsed = elapsedText(truth.acting.startedAtEpochMs, now)
            "Beraksi" + if (elapsed.isNotBlank()) " • $elapsed" else ""
        }
        truth.ready.any { it.accountId == accountId } -> "Siap antre"
        truth.waiting.any { it.accountId == accountId } -> {
            val position = (truth.ready + truth.waiting)
                .indexOfFirst { it.accountId == accountId } + 1
            "Antre #$position"
        }
        else -> fallback
    }
}

/**
 * Dispatch watchdog: a turn that stops reporting progress is
 * recovered once (poke/warm), then released so the serial queue
 * advances; a turn that reports progress forever still hits a hard
 * cap. Recovery never resends a prompt that may already be sent:
 * the outbox entry fails temporarily and the board gets a blocker
 * escalation instead of a duplicate send.
 */
object DispatchWatchdogPolicy {

    /** No progress for this long = stuck. */
    const val STALE_PROGRESS_MS = 45_000L
    /** Grace after the single recovery poke. */
    const val RECOVERY_GRACE_MS = 30_000L
    /** Warn in the banner after this long even with progress. */
    const val LONG_RUNNING_WARN_MS = 120_000L
    /** Hard cap: release the slot whatever the progress says. */
    const val HARD_CAP_MS = 8 * 60_000L

    enum class Decision { OK, WARN_LONG, RECOVER_ONCE, RELEASE_STUCK }

    data class Verdict(
        val decision: Decision,
        val reason: String = ""
    )

    fun decide(
        startedAtEpochMs: Long,
        lastProgressAtEpochMs: Long,
        recoveryAttemptedAtEpochMs: Long,
        paused: Boolean,
        now: Long
    ): Verdict {
        if (paused || startedAtEpochMs <= 0L) return Verdict(Decision.OK)
        // Clock moved backwards: treat elapsed as zero, never stuck.
        val elapsed = (now - startedAtEpochMs).coerceAtLeast(0L)
        val sinceProgress = (now - maxOf(
            lastProgressAtEpochMs, startedAtEpochMs
        )).coerceAtLeast(0L)
        if (elapsed >= HARD_CAP_MS) {
            return Verdict(
                Decision.RELEASE_STUCK,
                "Beraksi lebih dari ${HARD_CAP_MS / 60_000} menit " +
                    "tanpa selesai; slot dilepas ke antrean berikutnya"
            )
        }
        if (sinceProgress >= STALE_PROGRESS_MS) {
            return if (recoveryAttemptedAtEpochMs <= 0L) {
                Verdict(
                    Decision.RECOVER_ONCE,
                    "Tidak ada kemajuan ${sinceProgress / 1000} detik; " +
                        "mencoba memulihkan sekali"
                )
            } else if (now - recoveryAttemptedAtEpochMs >=
                RECOVERY_GRACE_MS
            ) {
                Verdict(
                    Decision.RELEASE_STUCK,
                    "Macet dan pemulihan sekali tidak menolong; slot " +
                        "dilepas, tugas jadi blocker untuk handoff"
                )
            } else {
                Verdict(Decision.WARN_LONG, "Memulihkan akun macet…")
            }
        }
        if (elapsed >= LONG_RUNNING_WARN_MS) {
            return Verdict(
                Decision.WARN_LONG,
                "Sudah beraksi ${QueueTruthPolicy.elapsedText(
                    startedAtEpochMs, now
                )}; masih ada kemajuan"
            )
        }
        return Verdict(Decision.OK)
    }
}

/** Raw failure -> human status + recovery route + retry safety. */
object FailureClassifier {

    enum class Kind {
        OFFLINE, SESSION_EXPIRED, RENDERER_DEAD, PAGE_BLANK,
        WEEKLY_EXHAUSTED, LEFT_GROUP, NOT_LOGGED_IN, UNKNOWN
    }

    data class Classified(
        val kind: Kind,
        val humanStatus: String,
        val recoveryAction: String,
        /** Permanent outbox failure: retrying unchanged cannot help. */
        val permanent: Boolean
    )

    fun classify(rawMessage: String?, label: String): Classified {
        val msg = (rawMessage ?: "").lowercase(Locale.ROOT)
        return when {
            listOf(
                "offline", "tidak ada jaringan", "jaringan",
                "dns", "koneksi", "timeout jaringan", "unable to resolve"
            ).any { msg.contains(it) } -> Classified(
                Kind.OFFLINE,
                "$label gagal: jaringan tidak tersedia",
                "Pesan tetap di antrean; kirim ulang otomatis saat " +
                    "jaringan kembali",
                permanent = false
            )
            listOf(
                "sesi kedaluwarsa", "session expired", "login ulang",
                "sesi berakhir"
            ).any { msg.contains(it) } -> Classified(
                Kind.SESSION_EXPIRED,
                "$label gagal: sesi login kedaluwarsa",
                "Buka tab Akun, masuk $label sekali untuk login ulang",
                permanent = true
            )
            listOf("belum login", "login required").any {
                msg.contains(it)
            } -> Classified(
                Kind.NOT_LOGGED_IN,
                "$label belum login di muse.ai",
                "Buka tab Akun untuk login dulu",
                permanent = true
            )
            listOf("renderer", "halaman tertutup oleh sistem").any {
                msg.contains(it)
            } -> Classified(
                Kind.RENDERER_DEAD,
                "$label gagal: halaman ditutup sistem (memori)",
                "Ketuk chip $label untuk membuka lagi; antrean lanjut " +
                    "ke Muse berikutnya",
                permanent = false
            )
            listOf("blank", "belum siap", "composer", "kotak chat").any {
                msg.contains(it)
            } -> Classified(
                Kind.PAGE_BLANK,
                "$label gagal: halaman chat belum siap",
                "Ketuk chip $label sekali, tunggu halaman tampil, " +
                    "lalu kirim lagi",
                permanent = false
            )
            listOf("weekly", "kuota", "limit").any {
                msg.contains(it)
            } -> Classified(
                Kind.WEEKLY_EXHAUSTED,
                "$label gagal: weekly/kuota hampir habis",
                "Handoff tugas ke anggota grup aktif lain",
                permanent = true
            )
            listOf("bukan lagi anggota", "keluar grup").any {
                msg.contains(it)
            } -> Classified(
                Kind.LEFT_GROUP,
                "$label tidak lagi anggota grup aktif",
                "Tidak dibangunkan; tambahkan lagi ke grup bila perlu",
                permanent = true
            )
            else -> Classified(
                Kind.UNKNOWN,
                "$label gagal menjawab",
                "Ketuk chip $label untuk pulihkan, atau kirim lagi",
                permanent = false
            )
        }
    }

    /** Human text for app-level failures outside dispatch. */
    fun appFailureText(area: String, rawMessage: String?): String {
        val detail = rawMessage?.takeIf { it.isNotBlank() }
        return when (area) {
            "backup" -> "Backup gagal" +
                (detail?.let { ": $it" } ?: "") +
                ". Data lama tidak berubah; coba lagi dengan " +
                "passphrase yang sama."
            "restore" -> "Restore gagal" +
                (detail?.let { ": $it" } ?: "") +
                ". Papan saat ini tidak ditimpa."
            "update" -> "Update APK gagal" +
                (detail?.let { ": $it" } ?: "") +
                ". Versi terpasang tetap bisa dipakai; coba lagi " +
                "saat jaringan stabil."
            "board" -> "Data papan tidak terbaca" +
                (detail?.let { ": $it" } ?: "") +
                ". Salinan rusak disimpan terpisah, papan tidak " +
                "ditimpa diam-diam; pulihkan dari backup bila perlu."
            else -> detail ?: "Terjadi kegagalan; coba lagi."
        }
    }
}

/** Board counts from one source: current state, not change date. */
object BoardCountsPolicy {

    data class Counts(
        val doneToday: Int,
        val activeBlockers: Int,
        val decisionsToday: Int,
        val handoffsToday: Int,
        val receiptsToday: Int,
        val unreadNotifications: Int,
        val queuedTasks: Int
    ) {
        fun summaryText(): String =
            "Hari ini: $doneToday selesai • $activeBlockers blocker " +
                "aktif • $decisionsToday keputusan • " +
                "$handoffsToday handoff • $receiptsToday receipt"
    }

    fun counts(
        state: TeamWorkspaceState,
        groupId: String,
        now: Long = System.currentTimeMillis()
    ): Counts {
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val dayStart = cal.timeInMillis
        val tasks = TeamLogic.boardTasks(state, groupId)
        return Counts(
            doneToday = tasks.count { task ->
                task.status == TeamTaskStatus.DONE &&
                    task.updatedAtEpochMs >= dayStart
            },
            // Current blockers, whenever they started: the attention
            // card and the summary must never disagree.
            activeBlockers = tasks.count {
                it.status == TeamTaskStatus.BLOCKER
            },
            decisionsToday = TeamLogic.boardDecisions(state, groupId)
                .count { it.createdAtEpochMs >= dayStart },
            handoffsToday = tasks.sumOf { task ->
                task.history.count {
                    it.atEpochMs >= dayStart &&
                        (it.action.contains("handoff", true) ||
                            it.action.contains("diambil alih", true) ||
                            it.action.contains("Serah", true))
                }
            },
            receiptsToday = state.messageReceipts.count {
                it.groupId == groupId && it.atEpochMs >= dayStart
            },
            unreadNotifications = state.notifications.count {
                !it.read && (it.groupId.isBlank() || it.groupId == groupId)
            },
            queuedTasks = tasks.count {
                it.status == TeamTaskStatus.QUEUE ||
                    it.status == TeamTaskStatus.PENDING
            }
        )
    }
}

/**
 * 1.9.13 clear handoff/takeover: who owned it, who receives it,
 * which task/stage, why, active file, evidence, completion
 * condition, and the acceptance receipt. Pending handoff keeps
 * the old owner responsible; nobody takes over silently.
 */
object HandoffPolicy {

    fun isPending(task: TeamTask): Boolean =
        task.handoffToAccountId.isNotBlank() &&
            task.handoffToAccountId != task.ownerAccountId

    fun packet(
        task: TeamTask,
        fromLabel: String,
        toLabel: String,
        reason: String = "",
        activeFileLabel: String = "",
        completionCondition: String = ""
    ): String = buildString {
        append("Handoff \"${task.title}\"")
        if (task.stageName.isNotBlank()) {
            append(" tahap ${task.stageName}")
        }
        append(": $fromLabel → $toLabel")
        append("; alasan: ${reason.ifBlank { "tahap berikutnya" }}")
        if (activeFileLabel.isNotBlank()) {
            append("; file aktif: $activeFileLabel")
        }
        if (task.evidenceText.isNotBlank()) {
            append("; bukti: ${task.evidenceText.take(160)}")
        }
        if (task.blockerReason.isNotBlank()) {
            append("; blocker: ${task.blockerReason.take(160)}")
        }
        if (task.workaroundText.isNotBlank()) {
            append("; workaround: ${task.workaroundText.take(160)}")
        }
        append(
            "; syarat selesai: " + completionCondition.ifBlank {
                "hasil tahap ini terkirim + UPDATE PAPAN"
            }
        )
        append("; menunggu receipt penerimaan $toLabel")
    }

    /** Owner chain from history, newest last, for the task card. */
    fun ownerChainText(
        task: TeamTask,
        labels: Map<String, String>
    ): String {
        val chain = mutableListOf<String>()
        task.history.forEach { entry ->
            if (entry.action.contains("Handoff", true) ||
                entry.action.contains("diambil alih", true) ||
                entry.action.contains("Receipt handoff", true)
            ) {
                chain += entry.detail.take(120)
            }
        }
        val current = labels[task.ownerAccountId]
            ?: task.ownerAccountId.ifBlank { "belum ada pemilik" }
        val pending = if (isPending(task)) {
            " • menunggu diterima " +
                (labels[task.handoffToAccountId]
                    ?: task.handoffToAccountId)
        } else ""
        return "Pemilik sekarang: $current$pending" +
            if (chain.isNotEmpty()) {
                "\nRantai: " + chain.takeLast(3).joinToString(" → ")
            } else ""
    }

    /** Natural acceptance phrases from the recipient. */
    fun isAcceptance(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return listOf(
            "handoff diterima", "terima handoff", "handoff saya terima",
            "siap lanjutkan", "saya lanjutkan tugas",
            "tugas diterima", "receipt handoff"
        ).any { lower.contains(it) }
    }

    /** Natural takeover phrases; reason extraction stays in parser. */
    fun isTakeover(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return listOf(
            "ambil alih", "take over", "takeover",
            "saya ambil tugas", "aku ambil tugas"
        ).any { lower.contains(it) }
    }
}
