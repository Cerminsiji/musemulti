package com.museai.container

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import java.util.Calendar
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Warkop Muse 1.9.6 pure logic (original implementation):
 * idempotent outbox + receipts, duplicate-production warning + takeover,
 * wake budget + held queue, encrypted board backup without cookies,
 * notification digest + daily summary. Local only, no backend.
 */
object Warkop196Logic {
    const val OUTBOX_MAX_ATTEMPTS = 5
    const val WAKE_WINDOW_MS = 10 * 60 * 1000L
    const val WAKE_PAIR_LIMIT = 6
    const val WAKE_GROUP_LIMIT = 20
    const val TAKEOVER_SILENT_MS = 2 * 60 * 60 * 1000L
    const val OVERLAP_THRESHOLD = 55

    // ---------- 1. Outbox idempoten + receipt ----------

    fun enqueueOutbox(
        state: TeamWorkspaceState,
        entries: List<OutboxEntry>,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        var next = state
        entries.forEach { entry ->
            val exists = next.outbox.any {
                it.messageId == entry.messageId &&
                    it.recipientAccountId == entry.recipientAccountId
            }
            if (!exists && entry.recipientAccountId.isNotBlank()) {
                next = next.copy(
                    outbox = (next.outbox + entry.copy(
                        status = OutboxStatus.QUEUED,
                        createdAtEpochMs = if (entry.createdAtEpochMs > 0) {
                            entry.createdAtEpochMs
                        } else now,
                        updatedAtEpochMs = now
                    )).takeLast(500)
                )
            }
        }
        return next
    }

    fun markOutboxSending(
        state: TeamWorkspaceState, messageId: String, recipientAccountId: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState = state.copy(outbox = state.outbox.map {
        if (it.messageId == messageId && it.recipientAccountId == recipientAccountId &&
            it.status != OutboxStatus.DELIVERED
        ) it.copy(status = OutboxStatus.SENDING, updatedAtEpochMs = now) else it
    })

    /** Delivered once: receipt deduped by messageId+recipient. */
    fun markOutboxDelivered(
        state: TeamWorkspaceState, messageId: String, recipientAccountId: String,
        recipientLabel: String = "", now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val entry = state.outbox.firstOrNull {
            it.messageId == messageId && it.recipientAccountId == recipientAccountId
        } ?: return state
        var next = state.copy(outbox = state.outbox.map {
            if (it.messageId == messageId &&
                it.recipientAccountId == recipientAccountId
            ) it.copy(
                status = OutboxStatus.DELIVERED, updatedAtEpochMs = now,
                lastError = "", nextRetryAtEpochMs = 0L
            ) else it
        })
        val receiptExists = next.messageReceipts.any {
            it.messageId == messageId && it.recipientAccountId == recipientAccountId
        }
        if (!receiptExists) {
            next = next.copy(
                messageReceipts = (next.messageReceipts + MessageReceipt(
                    messageId = messageId, groupId = entry.groupId,
                    senderLabel = entry.senderLabel,
                    recipientAccountId = recipientAccountId,
                    recipientLabel = recipientLabel.ifBlank { entry.recipientLabel },
                    atEpochMs = now,
                    detail = "Diterima ${recipientLabel.ifBlank { entry.recipientLabel }}"
                )).takeLast(500),
                audit = next.audit + TeamHistoryEntry(
                    now, entry.senderLabel, "Receipt pesan diterima",
                    "${entry.recipientLabel} menerima pesan ${messageId.take(8)}"
                )
            )
        }
        return next
    }

    fun backoffMs(attempts: Int): Long =
        minOf(60_000L, 2_000L shl attempts.coerceIn(0, 5))

    fun markOutboxFailed(
        state: TeamWorkspaceState, messageId: String, recipientAccountId: String,
        error: String, permanent: Boolean = false,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState = state.copy(outbox = state.outbox.map { entry ->
        if (entry.messageId != messageId ||
            entry.recipientAccountId != recipientAccountId ||
            entry.status == OutboxStatus.DELIVERED
        ) entry else {
            val attempts = entry.attempts + 1
            val dead = permanent || attempts >= OUTBOX_MAX_ATTEMPTS
            entry.copy(
                status = if (dead) OutboxStatus.FAILED_PERMANENT
                else OutboxStatus.QUEUED,
                attempts = attempts, updatedAtEpochMs = now,
                nextRetryAtEpochMs = if (dead) 0L else now + backoffMs(attempts),
                lastError = error.take(240)
            )
        }
    })

    /**
     * Entries due for dispatch. Dispatcher membership check lives here:
     * recipients outside the active group stay queued, never woken.
     * SENDING entries older than 3 minutes are crash leftovers -> due again
     * (same messageId, recipient dedupes by receipt).
     */
    fun dueOutbox(
        state: TeamWorkspaceState, groupId: String,
        activeMemberIds: Set<String>, now: Long = System.currentTimeMillis()
    ): List<OutboxEntry> = state.outbox.filter { entry ->
        entry.groupId == groupId &&
            entry.recipientAccountId in activeMemberIds &&
            entry.nextRetryAtEpochMs <= now &&
            (entry.status == OutboxStatus.QUEUED ||
                (entry.status == OutboxStatus.SENDING &&
                    now - entry.updatedAtEpochMs > 3 * 60 * 1000L))
    }

    // ---------- 2. Anti dobel produksi ----------

    private val stopwords = setOf(
        "yang", "dan", "untuk", "dengan", "dari", "pada", "ini", "itu",
        "tolong", "buatkan", "buat", "kerjakan", "tugas", "video", "the",
        "a", "an", "di", "ke", "atau", "sudah", "akan", "muse"
    )

    fun fingerprint(text: String): Set<String> = text.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .split(' ')
        .filter { it.length >= 3 && it !in stopwords }
        .toSet()

    fun similarityPercent(a: String, b: String): Int {
        val fa = fingerprint(a); val fb = fingerprint(b)
        if (fa.isEmpty() || fb.isEmpty()) return 0
        val inter = fa.intersect(fb).size
        val union = fa.union(fb).size
        val jaccard = inter * 100 / union
        val containment = inter * 100 / minOf(fa.size, fb.size)
        return maxOf(jaccard, containment * 3 / 4)
    }

    data class Overlap(val task: TeamTask, val score: Int, val reason: String)

    fun findOverlap(
        state: TeamWorkspaceState, groupId: String, title: String,
        fileName: String = "", evidenceFileId: String = "",
        excludeTaskId: String = ""
    ): Overlap? {
        val running = TeamLogic.boardTasks(state, groupId).filter {
            it.status != TeamTaskStatus.DONE && it.id != excludeTaskId
        }
        var best: Overlap? = null
        running.forEach { task ->
            var score = similarityPercent(title, task.title)
            var reason = "judul mirip $score%"
            if (evidenceFileId.isNotBlank() &&
                task.evidenceFileId == evidenceFileId
            ) {
                score = maxOf(score, 90); reason = "file aktif sama"
            }
            if (fileName.isNotBlank()) {
                val fileScore = similarityPercent(fileName, task.title)
                if (fileScore > score) {
                    score = fileScore; reason = "nama file mirip judul $score%"
                }
                val activeFile = state.files.firstOrNull {
                    it.id == task.evidenceFileId
                }
                if (activeFile != null &&
                    activeFile.name.equals(fileName, ignoreCase = true)
                ) {
                    score = maxOf(score, 90); reason = "file aktif sama"
                }
            }
            if (score >= OVERLAP_THRESHOLD &&
                (best == null || score > best!!.score)
            ) {
                best = Overlap(task, score, reason)
            }
        }
        return best
    }

    fun ownerSilentSince(state: TeamWorkspaceState, task: TeamTask): Long {
        val cardBeat = state.roleCards.firstOrNull {
            it.accountId == task.ownerAccountId && it.groupId == task.groupId
        }?.heartbeatAtEpochMs ?: 0L
        return maxOf(task.updatedAtEpochMs, cardBeat)
    }

    fun canTakeover(
        state: TeamWorkspaceState, task: TeamTask,
        now: Long = System.currentTimeMillis()
    ): Boolean = task.status != TeamTaskStatus.DONE &&
        task.ownerAccountId.isNotBlank() &&
        now - ownerSilentSince(state, task) >= TAKEOVER_SILENT_MS

    /** Takeover wajib alasan; lock follows, receipt in audit + history. */
    fun takeoverTask(
        state: TeamWorkspaceState, taskId: String,
        newOwnerAccountId: String, newOwnerLabel: String,
        reason: String, actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        require(reason.isNotBlank()) { "Alasan ambil alih wajib diisi" }
        val task = state.tasks.firstOrNull { it.id == taskId } ?: return state
        if (!canTakeover(state, task, now)) return state
        val oldOwner = task.ownerAccountId
        var next = TeamLogic.upsertTask(
            state,
            task.copy(
                ownerAccountId = newOwnerAccountId,
                status = if (task.status == TeamTaskStatus.BLOCKER) {
                    TeamTaskStatus.RUNNING
                } else task.status,
                history = task.history + TeamHistoryEntry(
                    now, actor, "Tugas diambil alih",
                    "Dari $oldOwner ke $newOwnerLabel. Alasan: ${reason.trim()}"
                )
            ),
            actor, now
        )
        next = TeamLogic.syncTaskLockToOwner(
            next, taskId, newOwnerAccountId, newOwnerLabel, now
        )
        return next.copy(
            audit = next.audit + TeamHistoryEntry(
                now, actor, "Receipt ambil alih tugas",
                "${task.title}: $oldOwner -> $newOwnerLabel. ${reason.trim()}"
            )
        )
    }

    // ---------- 3. Anggaran bangun + antrean tertahan ----------

    sealed interface WakeDecision {
        data class Allowed(val state: TeamWorkspaceState) : WakeDecision
        data class Held(val state: TeamWorkspaceState, val held: HeldWake) :
            WakeDecision
    }

    /**
     * Gate one agent->agent wake inside the active group. Owner wakes are
     * always allowed and clear the held queue (human action resets counts).
     * Stage owners with a wake lease are never held.
     */
    fun gateWake(
        state: TeamWorkspaceState, groupId: String,
        senderAccountId: String, senderLabel: String,
        targetAccountId: String, targetLabel: String,
        messageId: String, text: String, rootMessageId: Long,
        relayDepth: Int, activeMemberIds: Set<String>,
        leaseAccountIds: Set<String> = emptySet(),
        now: Long = System.currentTimeMillis()
    ): WakeDecision {
        if (targetAccountId !in activeMemberIds) {
            // Outside group: held forever until membership changes; the
            // dispatcher re-checks membership before any wake.
            val held = HeldWake(
                groupId = groupId, senderAccountId = senderAccountId,
                senderLabel = senderLabel, targetAccountId = targetAccountId,
                targetLabel = targetLabel, messageId = messageId, text = text,
                rootMessageId = rootMessageId, relayDepth = relayDepth,
                reason = "Target bukan anggota grup aktif; tidak dibangunkan",
                heldAtEpochMs = now, releaseAtEpochMs = Long.MAX_VALUE
            )
            return WakeDecision.Held(holdOnce(state, held), held)
        }
        if (senderAccountId == TEAM_OWNER_ID || senderAccountId.isBlank()) {
            val cleared = state.copy(
                heldWakes = state.heldWakes.filterNot { it.groupId == groupId },
                wakeEvents = state.wakeEvents.filterNot {
                    it.groupId == groupId && now - it.atEpochMs <= WAKE_WINDOW_MS
                }
            )
            return WakeDecision.Allowed(recordWake(
                cleared, groupId, senderAccountId, targetAccountId, now
            ))
        }
        if (targetAccountId in leaseAccountIds) {
            return WakeDecision.Allowed(recordWake(
                state, groupId, senderAccountId, targetAccountId, now
            ))
        }
        val window = state.wakeEvents.filter {
            it.groupId == groupId && now - it.atEpochMs in 0..WAKE_WINDOW_MS
        }
        val pairCount = window.count {
            it.senderAccountId == senderAccountId &&
                it.targetAccountId == targetAccountId
        }
        val groupCount = window.size
        if (pairCount < WAKE_PAIR_LIMIT && groupCount < WAKE_GROUP_LIMIT) {
            return WakeDecision.Allowed(recordWake(
                state, groupId, senderAccountId, targetAccountId, now
            ))
        }
        val oldest = window.minOfOrNull { it.atEpochMs } ?: now
        val held = HeldWake(
            groupId = groupId, senderAccountId = senderAccountId,
            senderLabel = senderLabel, targetAccountId = targetAccountId,
            targetLabel = targetLabel, messageId = messageId, text = text,
            rootMessageId = rootMessageId, relayDepth = relayDepth,
            reason = if (pairCount >= WAKE_PAIR_LIMIT) {
                "Anggaran bangun pasangan $senderLabel -> $targetLabel habis"
            } else {
                "Anggaran bangun grup habis"
            },
            heldAtEpochMs = now,
            releaseAtEpochMs = oldest + WAKE_WINDOW_MS
        )
        return WakeDecision.Held(holdOnce(state, held), held)
    }

    private fun holdOnce(
        state: TeamWorkspaceState, held: HeldWake
    ): TeamWorkspaceState {
        if (state.heldWakes.any {
                it.messageId == held.messageId &&
                    it.targetAccountId == held.targetAccountId
            }
        ) return state
        return state.copy(heldWakes = (state.heldWakes + held).takeLast(200))
    }

    private fun recordWake(
        state: TeamWorkspaceState, groupId: String,
        senderAccountId: String, targetAccountId: String, now: Long
    ): TeamWorkspaceState = state.copy(
        wakeEvents = (state.wakeEvents + WakeEvent(
            groupId, senderAccountId, targetAccountId, now
        )).filter { now - it.atEpochMs <= WAKE_WINDOW_MS * 2 }.takeLast(500)
    )

    /** Held wakes releasable now (gradual: oldest first, capped). */
    fun releasableHeld(
        state: TeamWorkspaceState, groupId: String,
        activeMemberIds: Set<String>, now: Long = System.currentTimeMillis(),
        cap: Int = 2
    ): List<HeldWake> = state.heldWakes
        .filter {
            it.groupId == groupId && it.targetAccountId in activeMemberIds &&
                it.releaseAtEpochMs <= now
        }
        .sortedBy { it.heldAtEpochMs }
        .take(cap)

    fun releaseHeld(
        state: TeamWorkspaceState, heldIds: Set<String>
    ): TeamWorkspaceState =
        state.copy(heldWakes = state.heldWakes.filterNot { it.id in heldIds })

    const val BLOCKER_ESCALATION_MS = 4 * 3600 * 1000L

    /** Overdue blockers escalate on the board + immediate notification. */
    fun escalateOverdueBlockers(
        state: TeamWorkspaceState, now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        var next = state
        state.tasks.filter {
            it.status == TeamTaskStatus.BLOCKER && !it.escalated &&
                it.escalationDueEpochMs in 1..now
        }.forEach { task ->
            next = next.copy(tasks = next.tasks.map {
                if (it.id == task.id) it.copy(escalated = true) else it
            })
            next = TeamLogic.notify(
                next, TeamNotifKind.BLOCKER,
                "Eskalasi blocker: ${task.title}",
                "Penghambat: ${task.blockerReason.ifBlank { task.evidenceText }}. " +
                    "Pembuka: ${task.blockerOpenerLabel.ifBlank { "pemilik" }}. " +
                    "Workaround: ${task.workaroundText.ifBlank { "belum dicatat" }}. " +
                    "Info diteruskan: ${task.forwardedInfoText.ifBlank { "belum" }}.",
                dedupeKey = "escalation:${task.id}:${task.blockerSinceEpochMs}",
                now = now, groupId = task.groupId, taskId = task.id
            )
            next = next.copy(
                audit = next.audit + TeamHistoryEntry(
                    now, "Papan Kerja", "Blocker dieskalasi", task.title
                )
            )
        }
        return next
    }

    // ---------- 5. Digest + ringkasan harian ----------

    fun isImmediate(kind: TeamNotifKind): Boolean =
        kind == TeamNotifKind.BLOCKER || kind == TeamNotifKind.CONFIRMATION

    /** Non-urgent notifications go to digest instead of alerting. */
    fun routeNotification(
        state: TeamWorkspaceState, kind: TeamNotifKind, title: String,
        body: String = "", dedupeKey: String = "", groupId: String = "",
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        if (isImmediate(kind)) {
            return TeamLogic.notify(
                state, kind, title, body, dedupeKey, now, groupId
            )
        }
        if (dedupeKey.isNotBlank() && state.digestEntries.any {
                it.dedupeKey == dedupeKey && now - it.atEpochMs < WAKE_WINDOW_MS
            }
        ) return state
        return state.copy(
            digestEntries = (state.digestEntries + DigestEntry(
                groupId = groupId, kind = kind.name, title = title, body = body,
                atEpochMs = now, dedupeKey = dedupeKey
            )).takeLast(300)
        )
    }

    data class DailySummary(
        val done: Int, val blockers: Int, val decisions: Int,
        val handoffs: Int, val receipts: Int, val text: String
    )

    fun dailySummary(
        state: TeamWorkspaceState, groupId: String,
        now: Long = System.currentTimeMillis()
    ): DailySummary {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val dayStart = cal.timeInMillis
        val tasks = TeamLogic.boardTasks(state, groupId)
        val done = tasks.count { task ->
            task.status == TeamTaskStatus.DONE &&
                task.history.any {
                    it.atEpochMs >= dayStart &&
                        it.detail.contains("Selesai", ignoreCase = true)
                } || (task.status == TeamTaskStatus.DONE &&
                task.updatedAtEpochMs >= dayStart)
        }
        val blockers = tasks.count {
            it.status == TeamTaskStatus.BLOCKER &&
                it.updatedAtEpochMs >= dayStart
        }
        val decisions = TeamLogic.boardDecisions(state, groupId).count {
            it.createdAtEpochMs >= dayStart
        }
        val handoffs = tasks.sumOf { task ->
            task.history.count {
                it.atEpochMs >= dayStart &&
                    (it.action.contains("handoff", ignoreCase = true) ||
                        it.action.contains("diambil alih", ignoreCase = true) ||
                        it.action.contains("Serah", ignoreCase = true))
            }
        }
        val receipts = state.messageReceipts.count {
            it.groupId == groupId && it.atEpochMs >= dayStart
        }
        val text = "Hari ini: $done selesai • $blockers blocker • " +
            "$decisions keputusan • $handoffs handoff • $receipts receipt"
        return DailySummary(done, blockers, decisions, handoffs, receipts, text)
    }

    /** Digest text for entries since last digest; empty when nothing new. */
    fun digestText(
        state: TeamWorkspaceState, groupId: String,
        now: Long = System.currentTimeMillis()
    ): String {
        val fresh = state.digestEntries.filter {
            (groupId.isBlank() || it.groupId == groupId) &&
                it.atEpochMs > state.lastDigestAtEpochMs
        }
        if (fresh.isEmpty()) return ""
        val summary = dailySummary(state, groupId, now)
        return buildString {
            appendLine("Ringkasan Papan Kerja")
            appendLine(summary.text)
            fresh.takeLast(10).forEach { appendLine("• ${it.title}") }
        }.trim()
    }

    fun markDigestSent(
        state: TeamWorkspaceState, now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState = state.copy(
        lastDigestAtEpochMs = now,
        digestEntries = state.digestEntries.filter {
            now - it.atEpochMs < 7 * 24 * 3600 * 1000L
        }
    )

    // ---------- 4. Backup terenkripsi tanpa cookie ----------

    data class BackupPreview(
        val exportedAtEpochMs: Long, val tasks: Int, val decisions: Int,
        val files: Int, val receipts: Int, val groups: Int, val accounts: Int
    )

    /** Sanitized state: no local paths, no Drive URIs, no cookies/secrets. */
    fun sanitizedForBackup(state: TeamWorkspaceState): TeamWorkspaceState =
        state.copy(
            files = state.files.map { file ->
                file.copy(versions = file.versions.map { version ->
                    version.copy(localPath = "", driveUri = "")
                })
            },
            locks = emptyList(),
            wakeEvents = emptyList()
        )

    fun backupPayload(
        state: TeamWorkspaceState,
        groupsJson: JSONArray,
        accountsJson: JSONArray,
        now: Long = System.currentTimeMillis()
    ): JSONObject = JSONObject().apply {
        put("format", "warkop-muse-board-backup")
        put("formatVersion", 1)
        put("exportedAt", now)
        put("board", JSONObject(TeamWorkspaceCodec.encode(sanitizedForBackup(state))))
        put("groups", groupsJson)
        put("accounts", accountsJson)
    }

    private const val PBKDF2_ITERATIONS = 120_000

    fun encryptBackup(payload: JSONObject, passphrase: CharArray): JSONObject {
        require(passphrase.size >= 8) { "Passphrase backup minimal 8 karakter" }
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            deriveKey(passphrase, salt, PBKDF2_ITERATIONS),
            GCMParameterSpec(128, iv)
        )
        val ciphertext = cipher.doFinal(
            payload.toString().toByteArray(Charsets.UTF_8)
        )
        val enc = Base64.getEncoder()
        return JSONObject().apply {
            put("format", "warkop-muse-board-backup-encrypted")
            put("formatVersion", 1)
            put("kdf", "PBKDF2WithHmacSHA256")
            put("iterations", PBKDF2_ITERATIONS)
            put("salt", enc.encodeToString(salt))
            put("iv", enc.encodeToString(iv))
            put("ciphertext", enc.encodeToString(ciphertext))
            put("warning", "Tanpa passphrase, backup ini tidak bisa dibuka. " +
                "Tidak berisi cookie sesi atau kredensial login.")
        }
    }

    fun decryptBackup(envelope: JSONObject, passphrase: CharArray): JSONObject {
        require(
            envelope.optString("format") == "warkop-muse-board-backup-encrypted"
        ) { "File ini bukan backup Papan Kerja terenkripsi Warkop Muse" }
        val iterations = envelope.optInt("iterations", 0)
        require(iterations in 50_000..600_000) { "Parameter backup tidak valid" }
        val dec = Base64.getDecoder()
        val salt = dec.decode(envelope.optString("salt"))
        val iv = dec.decode(envelope.optString("iv"))
        val ciphertext = dec.decode(envelope.optString("ciphertext"))
        require(salt.size in 16..64 && iv.size in 12..16 && ciphertext.isNotEmpty()) {
            "Parameter backup tidak valid"
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, deriveKey(passphrase, salt, iterations),
            GCMParameterSpec(128, iv)
        )
        val plain = try {
            cipher.doFinal(ciphertext)
        } catch (error: Exception) {
            throw IllegalArgumentException(
                "Backup gagal dibuka (passphrase salah atau file rusak)", error
            )
        }
        val payload = JSONObject(String(plain, Charsets.UTF_8))
        require(payload.optString("format") == "warkop-muse-board-backup") {
            "Isi backup tidak dikenal"
        }
        return payload
    }

    private fun deriveKey(
        passphrase: CharArray, salt: ByteArray, iterations: Int
    ): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        return try {
            SecretKeySpec(
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).encoded, "AES"
            )
        } finally {
            spec.clearPassword()
        }
    }

    fun previewBackup(payload: JSONObject): BackupPreview {
        val board = payload.optJSONObject("board") ?: JSONObject()
        fun count(key: String) = board.optJSONArray(key)?.length() ?: 0
        return BackupPreview(
            exportedAtEpochMs = payload.optLong("exportedAt"),
            tasks = count("tasks"), decisions = count("decisions"),
            files = count("files"),
            receipts = count("receipts") + count("messageReceipts"),
            groups = payload.optJSONArray("groups")?.length() ?: 0,
            accounts = payload.optJSONArray("accounts")?.length() ?: 0
        )
    }

    fun importedState(payload: JSONObject): TeamWorkspaceState =
        TeamWorkspaceCodec.decode(
            (payload.optJSONObject("board") ?: JSONObject()).toString()
        )

    /** Merge by ID: importing twice never duplicates. */
    fun mergeStates(
        current: TeamWorkspaceState, imported: TeamWorkspaceState
    ): TeamWorkspaceState {
        fun <T> mergeBy(
            mine: List<T>, theirs: List<T>, key: (T) -> String
        ): List<T> {
            val seen = mine.map(key).toMutableSet()
            return mine + theirs.filter { seen.add(key(it)) }
        }
        return current.copy(
            tasks = mergeBy(current.tasks, imported.tasks) { it.id },
            files = mergeBy(current.files, imported.files) { it.id },
            receipts = mergeBy(current.receipts, imported.receipts) { it.id },
            decisions = mergeBy(current.decisions, imported.decisions) { it.id },
            permissions = mergeBy(current.permissions, imported.permissions) {
                "${it.category.name}|${it.memberAccountId}"
            },
            approvals = mergeBy(current.approvals, imported.approvals) { it.id },
            notifications = mergeBy(
                current.notifications, imported.notifications
            ) { it.id },
            roleCards = mergeBy(current.roleCards, imported.roleCards) {
                "${it.groupId}|${it.accountId}"
            },
            outbox = mergeBy(current.outbox, imported.outbox) {
                "${it.messageId}|${it.recipientAccountId}"
            },
            messageReceipts = mergeBy(
                current.messageReceipts, imported.messageReceipts
            ) { "${it.messageId}|${it.recipientAccountId}" },
            heldWakes = mergeBy(current.heldWakes, imported.heldWakes) { it.id },
            digestEntries = mergeBy(
                current.digestEntries, imported.digestEntries
            ) { it.id },
            pendingConfirmations = mergeBy(
                current.pendingConfirmations, imported.pendingConfirmations
            ) { it.id },
            importedSkills = mergeBy(
                current.importedSkills, imported.importedSkills
            ) { it.id },
            networkLinks = mergeBy(
                current.networkLinks, imported.networkLinks
            ) { MuseNetworkLogic.pairKey(it.groupId, it.accountAId, it.accountBId) },
            networkOptInGroups = (
                current.networkOptInGroups + imported.networkOptInGroups
                ).distinct(),
            boardUpdates = mergeBy(
                current.boardUpdates, imported.boardUpdates
            ) { it.id },
            processedMessageKeys = (
                current.processedMessageKeys + imported.processedMessageKeys
                ).distinct().takeLast(1000),
            audit = current.audit + imported.audit.filter { entry ->
                current.audit.none {
                    it.atEpochMs == entry.atEpochMs &&
                        it.action == entry.action && it.detail == entry.detail
                }
            }
        )
    }
}
