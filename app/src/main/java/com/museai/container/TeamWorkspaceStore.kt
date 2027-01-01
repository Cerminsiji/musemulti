package com.museai.container

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Persistence + Satu Meja local board (1.9.1).
 *
 * One Ruang Ngopi group = one board, auto-filled from that group's chat.
 * Shared files live once in app-local storage on this device, shared across
 * the Muse accounts inside the app, with a single active version and local
 * receipts. The Google Drive connector was removed: no folder picker, no
 * Drive sync, no Drive manifest. Legacy Drive metadata is migrated to an
 * inactive provenance note without deleting tasks/decisions/receipts.
 */
class TeamWorkspaceStore(private val context: Context) {

    private val lock = Any()
    private val baseDir = File(context.filesDir, "team-workspace")
    private val stateFile = File(baseDir, "workspace.json")
    private val filesDir = File(baseDir, "files")

    /** Entries skipped by lenient decode; original copy quarantined. */
    var skippedCorruptEntries: Int = 0
        private set

    var state by mutableStateOf(loadInitial())
        private set

    var statusMessage by mutableStateOf<String?>(null)
        private set

    init {
        // 1.9.14 safe startup: permission seeding/notifications/persist
        // failures must never force-close the account UI.
        runCatching {
        // v2.0.0: ordinary confirmations queued by older versions
        // apply automatically; only important ones wait for Fatih.
        if (state.pendingConfirmations.any {
                !BoardAutoFill.isImportantConfirmation(it)
            }
        ) {
            mutate { BoardAutoFill.autoResolveOrdinaryConfirmations(it) }
        }
        if (state.permissions.isEmpty()) {
            mutate { current ->
                var next = current
                listOf(
                    TeamDataCategory.TASKS,
                    TeamDataCategory.FILES,
                    TeamDataCategory.DECISIONS,
                    TeamDataCategory.ACCOUNT_STATUS
                ).forEach { category ->
                    next = TeamLogic.setPermission(
                        next,
                        SharePermission(category, TEAM_ALL_MEMBERS, allowed = true)
                    )
                }
                next
            }
        }
        }.onFailure {
            statusMessage = "Papan Kerja dibuka dalam mode aman; " +
                "sebagian pengaturan tim belum diterapkan."
        }
    }

    /** Board summary injected into group prompts (source of truth). */
    fun boardSummaryFor(
        groupId: String,
        accountId: String,
        accountLabels: Map<String, String>
    ): String = TeamLogic.boardSummary(state, groupId, accountId, accountLabels)

    /** Flag chat that contradicts the board; the board/decision wins. */
    fun flagChatConflicts(text: String, groupId: String = "") {
        val conflicts = TeamLogic.chatBoardConflicts(state, text, groupId)
        if (conflicts.isEmpty()) return
        mutate { current ->
            var next = current
            conflicts.forEach { conflict ->
                next = TeamLogic.notify(
                    next, TeamNotifKind.BLOCKER,
                    "Konflik chat vs Papan Kerja", conflict,
                    dedupeKey = "conflict:${conflict.hashCode()}"
                )
            }
            next.copy(
                audit = next.audit + conflicts.map {
                    TeamHistoryEntry(
                        System.currentTimeMillis(), "Papan Kerja",
                        "Konflik chat vs papan ditandai", it
                    )
                }
            )
        }
        statusMessage = "Ada konflik chat vs Papan Kerja. Papan/keputusan aktif menang; " +
            "cek notifikasi Tim."
    }

    private fun loadInitial(): TeamWorkspaceState {
        return try {
            if (!stateFile.exists()) return TeamWorkspaceState()
            val raw = stateFile.readText()
            val result = TeamWorkspaceCodec.decodeLenient(raw)
            skippedCorruptEntries = result.skippedEntries
            if (result.skippedEntries > 0) {
                // Quarantine a copy of the original per-section damage;
                // valid board data stays loaded and usable.
                runCatching {
                    baseDir.mkdirs()
                    File(
                        baseDir,
                        "workspace.partial-corrupt-" +
                            "${System.currentTimeMillis()}.json"
                    ).writeText(raw)
                }
            }
            result.state
        } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
            // Wholly corrupt state is quarantined, never overwritten.
            runCatching {
                val stamp = System.currentTimeMillis()
                if (!stateFile.renameTo(File(baseDir, "workspace.corrupt-$stamp.json"))) {
                    stateFile.copyTo(
                        File(baseDir, "workspace.corrupt-$stamp.json"),
                        overwrite = false
                    )
                }
            }
            TeamWorkspaceState()
        }
    }

    private fun persistLocked(next: TeamWorkspaceState) {
        baseDir.mkdirs()
        val tmp = File(baseDir, "workspace.json.tmp")
        tmp.writeText(TeamWorkspaceCodec.encode(next))
        if (!tmp.renameTo(stateFile)) {
            stateFile.writeText(TeamWorkspaceCodec.encode(next))
            tmp.delete()
        }
    }

    /** Apply a pure TeamLogic transform, persist atomically, notify new items. */
    fun mutate(transform: (TeamWorkspaceState) -> TeamWorkspaceState) {
        synchronized(lock) {
          runCatching {
            val beforeIds = state.notifications.map { it.id }.toSet()
            val next = Warkop196Logic.escalateOverdueBlockers(transform(state))
            state = next
            runCatching { persistLocked(next) }
                .onFailure { statusMessage = "Gagal menyimpan workspace: ${it.message}" }
            // 1.9.6 digest: blocker/konfirmasi langsung, sisanya digest.
            val fresh = next.notifications.filter { it.id !in beforeIds && !it.read }
            val immediate = fresh.filter { Warkop196Logic.isImmediate(it.kind) }
            val digested = fresh.filterNot { Warkop196Logic.isImmediate(it.kind) }
            if (digested.isNotEmpty()) {
                var routed = next
                digested.forEach { notif ->
                    routed = Warkop196Logic.routeNotification(
                        routed, notif.kind, notif.title, notif.body,
                        notif.dedupeKey, notif.groupId, notif.atEpochMs
                    )
                }
                routed = routed.copy(notifications = routed.notifications.map {
                    if (it.id in digested.map { d -> d.id }.toSet()) {
                        it.copy(read = true)
                    } else it
                })
                state = routed
                runCatching { persistLocked(routed) }
            }
            immediate.forEach { runCatching { showAndroidNotification(it) } }
            runCatching { maybeShowDigest() }
          }.onFailure {
              statusMessage = "Perubahan papan dilewati agar aplikasi tetap terbuka; " +
                  "data lama tidak dihapus."
          }
        }
    }

    fun setStatus(message: String?) {
        statusMessage = message
    }

    // ---- Ruang Ngopi integration ----

    fun createTaskFromMessage(text: String, groupId: String, actor: String) {
        val title = text.lineSequence().firstOrNull { it.isNotBlank() }
            ?.take(90)?.ifBlank { "Tugas dari Ruang Ngopi" } ?: "Tugas dari Ruang Ngopi"
        mutate {
            TeamLogic.upsertTask(
                it,
                TeamTask(
                    groupId = groupId, title = title, description = text,
                    createdBy = actor
                ),
                actor
            )
        }
        statusMessage = "Tugas dibuat manual di papan grup ini: $title"
    }

    fun createDecisionFromMessage(text: String, groupId: String, actor: String) {
        val title = text.lineSequence().firstOrNull { it.isNotBlank() }
            ?.take(90)?.ifBlank { "Keputusan dari Ruang Ngopi" }
            ?: "Keputusan dari Ruang Ngopi"
        mutate {
            TeamLogic.addDecision(
                it,
                TeamDecision(
                    groupId = groupId, title = title, body = text, createdBy = actor
                )
            )
        }
        statusMessage = "Keputusan dicatat dan berlaku: $title"
    }

    fun createBlockerFromMessage(text: String, groupId: String, actor: String) {
        val title = text.lineSequence().firstOrNull { it.isNotBlank() }
            ?.take(90)?.ifBlank { "Blocker dari Ruang Ngopi" }
            ?: "Blocker dari Ruang Ngopi"
        mutate {
            TeamLogic.upsertTask(
                it,
                TeamTask(
                    groupId = groupId, title = title, description = text,
                    status = TeamTaskStatus.BLOCKER, createdBy = actor
                ),
                actor
            )
        }
        statusMessage = "Blocker dicatat di Team Workspace: $title"
    }

    /**
     * Make sure this group's board exists: migrate legacy 1.9.0 data into
     * the active/first group and create role cards for its members.
     */
    fun ensureGroupBoard(
        groupId: String,
        members: List<BoardAutoFill.MemberRef>
    ) {
        if (groupId.isBlank()) return
        val needsMigration = state.schemaVersion <
            TeamWorkspaceState.CURRENT_SCHEMA ||
            state.tasks.any { it.groupId.isBlank() } ||
            state.files.any { it.groupId.isBlank() } ||
            state.decisions.any { it.groupId.isBlank() } ||
            state.connectors.any { ConnectorLogic.isRemovedDriveConnector(it) }
        val missingCards = members.any { member ->
            state.roleCards.none {
                it.accountId == member.accountId && it.groupId == groupId
            }
        }
        if (!needsMigration && !missingCards) return
        mutate { current ->
            TeamLogic.ensureGroupRoleCards(
                TeamLogic.migrateLegacyBoard(current, groupId),
                groupId,
                members.map { it.accountId to it.label }
            )
        }
    }

    /**
     * Auto-fill this group's board from one chat message (owner or Muse).
     * Idempotent per [BoardAutoFill.IngestInput.messageKey].
     */
    fun ingestChatMessage(input: BoardAutoFill.IngestInput) {
        if (input.messageKey in state.processedMessageKeys) return
        mutate { BoardAutoFill.ingest(it, input) }
        // One source of truth: total pending for this group, matching
        // the header and the confirmation queue count.
        val pending = state.pendingConfirmations.count {
            it.groupId == input.groupId
        }
        if (pending > 0) {
            statusMessage =
                "$pending update perlu konfirmasi di Papan Kerja."
        }
    }

    fun acceptConfirmation(confirmationId: String, actor: String) {
        mutate { BoardAutoFill.acceptConfirmation(it, confirmationId, actor) }
        statusMessage = "Update diterima dan masuk Papan Kerja."
    }

    fun rejectConfirmation(confirmationId: String, actor: String) {
        mutate { BoardAutoFill.rejectConfirmation(it, confirmationId, actor) }
        statusMessage = "Update ditolak; papan tidak berubah."
    }

    /** Wake/sleep/recovering heartbeat on a member's role card. */
    fun heartbeatAgent(
        groupId: String,
        accountId: String,
        accountLabel: String,
        wakeStatus: String
    ) {
        val card = state.roleCards.firstOrNull {
            it.accountId == accountId && it.groupId == groupId
        }
        val now = System.currentTimeMillis()
        if (card != null && card.wakeStatus == wakeStatus &&
            now - card.heartbeatAtEpochMs < 45_000L
        ) {
            return
        }
        mutate {
            TeamLogic.heartbeatRoleCard(
                it, groupId, accountId, accountLabel, wakeStatus, now
            )
        }
    }

    /** Wake-lease holders inside the active group (stage/lock owners). */
    fun wakeLeaseAccountIds(
        groupId: String,
        groupMemberIds: Set<String>
    ): Set<String> = TeamLogic.wakeLeaseAccountIds(state, groupId, groupMemberIds)

    /** Blocker notification when a lease agent cannot be woken. */
    fun notifyAgentWakeFailed(
        groupId: String,
        accountId: String,
        accountLabel: String
    ) {
        mutate {
            TeamLogic.notify(
                it, TeamNotifKind.BLOCKER,
                "Agen $accountLabel tidak bangun",
                "Punya tugas aktif di grup ini tetapi gagal dibangunkan " +
                    "setelah percobaan bertahap. Cek Kesehatan Akun / " +
                    "pengecualian optimalisasi baterai.",
                dedupeKey = "wake-failed:$groupId:$accountId"
            )
        }
    }


    // ---- 1.9.6: outbox, wake budget, takeover, backup, digest ----

    fun enqueueOutbox(entries: List<OutboxEntry>) {
        if (entries.isEmpty()) return
        mutate { Warkop196Logic.enqueueOutbox(it, entries) }
    }

    fun markOutboxSending(messageId: String, recipientAccountId: String) {
        mutate { Warkop196Logic.markOutboxSending(it, messageId, recipientAccountId) }
    }

    fun markOutboxDelivered(
        messageId: String, recipientAccountId: String, recipientLabel: String
    ) {
        mutate {
            Warkop196Logic.markOutboxDelivered(
                it, messageId, recipientAccountId, recipientLabel
            )
        }
    }

    fun markOutboxFailed(
        messageId: String, recipientAccountId: String,
        error: String, permanent: Boolean = false
    ) {
        mutate {
            Warkop196Logic.markOutboxFailed(
                it, messageId, recipientAccountId, error, permanent
            )
        }
    }

    fun dueOutbox(groupId: String, activeMemberIds: Set<String>): List<OutboxEntry> =
        Warkop196Logic.dueOutbox(state, groupId, activeMemberIds)

    /** True = boleh bangun sekarang; false = tertahan di Papan Kerja. */
    fun gateWake(
        groupId: String, senderAccountId: String, senderLabel: String,
        targetAccountId: String, targetLabel: String,
        messageId: String, text: String, rootMessageId: Long,
        relayDepth: Int, activeMemberIds: Set<String>
    ): Boolean {
        val leases = wakeLeaseAccountIds(groupId, activeMemberIds)
        var allowed = false
        mutate { current ->
            when (val decision = Warkop196Logic.gateWake(
                current, groupId, senderAccountId, senderLabel,
                targetAccountId, targetLabel, messageId, text,
                rootMessageId, relayDepth, activeMemberIds, leases
            )) {
                is Warkop196Logic.WakeDecision.Allowed -> {
                    allowed = true; decision.state
                }
                is Warkop196Logic.WakeDecision.Held -> {
                    allowed = false; decision.state
                }
            }
        }
        if (!allowed) {
            statusMessage = "Bangun $targetLabel tertahan anggaran; " +
                "terlihat di Papan Kerja dan bisa dilepas manual."
        }
        return allowed
    }

    fun releasableHeld(
        groupId: String, activeMemberIds: Set<String>
    ): List<HeldWake> =
        Warkop196Logic.releasableHeld(state, groupId, activeMemberIds)

    fun releaseHeld(heldIds: Set<String>) {
        mutate { Warkop196Logic.releaseHeld(it, heldIds) }
    }

    fun takeoverTask(
        taskId: String, newOwnerAccountId: String, newOwnerLabel: String,
        reason: String, actor: String
    ): String {
        val task = state.tasks.firstOrNull { it.id == taskId }
            ?: return "Tugas tidak ditemukan."
        if (reason.isBlank()) return "Alasan ambil alih wajib diisi."
        if (!Warkop196Logic.canTakeover(state, task)) {
            return "Pemilik belum diam cukup lama; ambil alih belum dibuka."
        }
        mutate {
            Warkop196Logic.takeoverTask(
                it, taskId, newOwnerAccountId, newOwnerLabel, reason, actor
            )
        }
        statusMessage = "Tugas ${task.title} diambil alih $newOwnerLabel. " +
            "Receipt tercatat di papan."
        return statusMessage!!
    }

    fun exportBoardBackup(
        passphrase: CharArray,
        groupsJson: org.json.JSONArray,
        accountsJson: org.json.JSONArray
    ): org.json.JSONObject = Warkop196Logic.encryptBackup(
        Warkop196Logic.backupPayload(state, groupsJson, accountsJson),
        passphrase
    )

    fun previewBoardBackup(
        envelope: org.json.JSONObject, passphrase: CharArray
    ): Pair<org.json.JSONObject, Warkop196Logic.BackupPreview> {
        val payload = Warkop196Logic.decryptBackup(envelope, passphrase)
        return payload to Warkop196Logic.previewBackup(payload)
    }

    /** replace=false merges by ID (no duplicates); true swaps the board. */
    fun applyBoardBackup(payload: org.json.JSONObject, replace: Boolean) {
        val imported = Warkop196Logic.importedState(payload)
        mutate { current ->
            if (replace) {
                imported.copy(
                    schemaVersion = TeamWorkspaceState.CURRENT_SCHEMA,
                    locks = emptyList(), wakeEvents = emptyList()
                )
            } else {
                Warkop196Logic.mergeStates(current, imported)
            }
        }
        statusMessage = if (replace) {
            "Backup Papan Kerja dipulihkan (ganti)."
        } else {
            "Backup Papan Kerja digabung tanpa duplikat."
        }
    }

    fun dailySummary(groupId: String): Warkop196Logic.DailySummary =
        Warkop196Logic.dailySummary(state, groupId)

    /** Scheduled digest: at most every 4 hours, never wakes any Muse. */
    fun maybeShowDigest(now: Long = System.currentTimeMillis()) {
        if (state.digestEntries.none { it.atEpochMs > state.lastDigestAtEpochMs }) {
            return
        }
        if (now - state.lastDigestAtEpochMs < 4 * 3600 * 1000L) return
        val text = Warkop196Logic.digestText(state, "", now)
        if (text.isBlank()) return
        showAndroidNotification(
            TeamNotification(
                kind = TeamNotifKind.TASK_CHANGED,
                title = "Ringkasan Papan Kerja",
                body = text, atEpochMs = now,
                dedupeKey = "digest:$now"
            )
        )
        synchronized(lock) {
            val next = Warkop196Logic.markDigestSent(state, now)
            state = next
            runCatching { persistLocked(next) }
        }
    }

    // ---- shared files ----

    private fun querySourceMeta(uri: Uri): Pair<String, Long> {
        var name = "file-bersama"
        var size = -1L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: name
                    if (!cursor.isNull(1)) size = cursor.getLong(1)
                }
            }
        }
        return name to size
    }

    private fun hashAndCopy(input: InputStream, target: File?): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        val buffer = ByteArray(64 * 1024)
        val out = target?.outputStream()
        try {
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > TEAM_MAX_FILE_BYTES) {
                    throw IllegalStateException(
                        "File melebihi batas ${TEAM_MAX_FILE_BYTES / 1024 / 1024} MB"
                    )
                }
                digest.update(buffer, 0, read)
                out?.write(buffer, 0, read)
            }
        } finally {
            out?.close()
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        return hash to total
    }

    /**
     * Add a shared file (or a new version of [existingFileId]) to the
     * app-local Satu Meja store. Blocking IO; call off the main thread.
     * Returns a user message.
     */
    fun addSharedFile(
        sourceUri: Uri,
        groupId: String,
        actorLabel: String,
        existingFileId: String? = null
    ): String = addSharedFileInternal(
        sourceUri, groupId, TEAM_OWNER_ID, actorLabel, existingFileId
    ).first

    /**
     * Register a chat attachment automatically as a local shared file with
     * an active version and a local receipt. Idempotent per message+name:
     * reprocessing the same chat message never creates a duplicate version.
     * Blocking IO; call off the main thread. Returns message to file id.
     */
    fun registerChatAttachment(
        sourceUri: Uri,
        groupId: String,
        actorAccountId: String,
        actorLabel: String,
        messageKey: String
    ): Pair<String, String?> {
        val (name, _) = querySourceMeta(sourceUri)
        val already = state.files.firstOrNull {
            it.groupId == groupId && it.sourceMessageKey == messageKey &&
                it.name.equals(name, ignoreCase = true)
        }
        if (already != null) {
            return "File \"$name\" sudah terdaftar lokal v${already.activeVersion}." to
                already.id
        }
        return addSharedFileInternal(
            sourceUri, groupId, actorAccountId, actorLabel,
            existingFileId = null, sourceMessageKey = messageKey,
            sourceLabel = "Ruang Ngopi • $actorLabel", autoExtracted = true
        )
    }

    private fun addSharedFileInternal(
        sourceUri: Uri,
        groupId: String,
        actorAccountId: String,
        actorLabel: String,
        existingFileId: String?,
        sourceMessageKey: String = "",
        sourceLabel: String = "",
        autoExtracted: Boolean = false
    ): Pair<String, String?> {
        val (rawName, declaredSize) = querySourceMeta(sourceUri)
        val existing = existingFileId?.let { id ->
            state.files.firstOrNull { it.id == id }
        }
        val name = existing?.name ?: rawName
        if (TeamLogic.isDangerousFileName(name)) {
            return "File ditolak: ekstensi berbahaya tidak boleh dibagikan di Papan Kerja." to null
        }
        if (declaredSize > TEAM_MAX_FILE_BYTES) {
            return "File ditolak: ukuran melebihi batas ${TEAM_MAX_FILE_BYTES / 1024 / 1024} MB." to null
        }
        val mime = context.contentResolver.getType(sourceUri)
            ?: existing?.mimeType ?: "application/octet-stream"
        val nextVersion = (existing?.versions?.maxOfOrNull { it.version } ?: 0) + 1

        // One content-addressed copy in app-local storage, shared across
        // the accounts in this app on this device.
        filesDir.mkdirs()
        val temp = File(filesDir, "upload-${System.currentTimeMillis()}.tmp")
        val (hash, size) = try {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                hashAndCopy(input, temp)
            } ?: return "File sumber tidak bisa dibuka." to null
        } catch (error: Exception) {
            temp.delete()
            return "Gagal membaca file: ${error.message}" to null
        }
        val cached = File(filesDir, hash)
        if (cached.exists()) temp.delete() else temp.renameTo(cached)

        val version = TeamFileVersion(
            version = nextVersion,
            sha256 = hash,
            sizeBytes = size,
            storage = TeamFileStorage.LOCAL,
            localPath = cached.absolutePath,
            uploadedBy = actorLabel
        )
        mutate {
            TeamLogic.addFileVersion(
                it, existing?.id, groupId, name, mime, version, actorLabel,
                sourceMessageKey = sourceMessageKey,
                sourceLabel = sourceLabel,
                sourceConfidence = if (autoExtracted) 95 else 0,
                autoExtracted = autoExtracted
            )
        }
        val saved = state.files.firstOrNull {
            it.groupId == groupId && it.name.equals(name, ignoreCase = true) &&
                it.active?.sha256 == hash
        } ?: existing
        // Local receipt: registered, single active version, hash verified.
        if (saved != null) {
            val active = saved.active
            if (active != null) {
                mutate {
                    TeamLogic.recordReceipt(
                        it,
                        FileReceipt(
                            fileId = saved.id,
                            fileName = saved.name,
                            version = active.version,
                            sha256 = active.sha256,
                            sizeBytes = active.sizeBytes,
                            senderLabel = actorLabel,
                            recipientAccountId = actorAccountId,
                            recipientLabel = actorLabel,
                            openable = true,
                            detail = "Terdaftar di file bersama lokal Papan Kerja"
                        )
                    )
                }
            }
        }
        val savedVersion = saved?.activeVersion ?: nextVersion
        return "File \"$name\" versi $savedVersion tersimpan di file bersama lokal Papan Kerja." to
            saved?.id
    }

    /**
     * Verify + open the active local version, record the receipt for the
     * recipient. Legacy Drive-only metadata is inactive: it is reported
     * honestly, never claimed as stored locally. Blocking IO (hash).
     */
    fun openSharedFile(
        file: TeamFile,
        recipientAccountId: String,
        recipientLabel: String
    ): String {
        val active = file.active
            ?: return "File \"${file.name}\" belum punya versi aktif."
        if (TeamLogic.isDangerousFileName(file.name)) {
            recordReceipt(file, active, recipientAccountId, recipientLabel, false,
                "Ekstensi berbahaya ditolak")
            return "File ditolak dibuka: ekstensi berbahaya."
        }
        var openUri: Uri? = null
        var detail = ""
        val cached = active.localPath.takeIf { it.isNotBlank() }?.let { File(it) }
        if (cached != null && cached.exists()) {
            val (hash, _) = runCatching {
                cached.inputStream().use { hashAndCopy(it, null) }
            }.getOrElse { "" to 0L }
            if (hash == active.sha256) {
                openUri = FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", cached
                )
                detail = "Dibuka dari file bersama lokal terverifikasi hash"
            } else {
                detail = "File lokal hash tidak cocok dengan versi aktif"
            }
        } else if (active.storage == TeamFileStorage.DRIVE ||
            active.driveUri.isNotBlank()
        ) {
            detail = "Sumber lama Drive tidak aktif dan tidak ada salinan lokal; " +
                "lampirkan ulang file ini di chat agar terdaftar lokal"
        } else {
            detail = "Salinan lokal file bersama tidak ditemukan"
        }
        if (openUri == null) {
            recordReceipt(file, active, recipientAccountId, recipientLabel, false, detail)
            return "File \"${file.name}\" v${active.version} tidak bisa dibuka. $detail"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(openUri, file.mimeType)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_ACTIVITY_NEW_TASK
            )
        }
        val launched = runCatching { context.startActivity(intent); true }
            .getOrDefault(false)
        recordReceipt(
            file, active, recipientAccountId, recipientLabel, launched,
            if (launched) detail else "Tidak ada aplikasi pembuka untuk tipe file ini"
        )
        return if (launched) {
            "Membuka \"${file.name}\" v${active.version}. Receipt tercatat untuk $recipientLabel."
        } else {
            "Tidak ada aplikasi pembuka untuk \"${file.name}\". Receipt gagal tercatat."
        }
    }

    private fun recordReceipt(
        file: TeamFile,
        version: TeamFileVersion,
        recipientAccountId: String,
        recipientLabel: String,
        openable: Boolean,
        detail: String
    ) {
        mutate {
            TeamLogic.recordReceipt(
                it,
                FileReceipt(
                    fileId = file.id,
                    fileName = file.name,
                    version = version.version,
                    sha256 = version.sha256,
                    sizeBytes = version.sizeBytes,
                    senderLabel = version.uploadedBy,
                    recipientAccountId = recipientAccountId,
                    recipientLabel = recipientLabel,
                    openable = openable,
                    detail = detail
                )
            )
        }
    }


    // ---- Rak Konektor actions (built-ins run via official intents) ----

    fun recordConnectorUse(
        connector: TeamConnector,
        accountId: String,
        accountLabel: String,
        inputSummary: String,
        outputSummary: String,
        success: Boolean,
        taskId: String = "",
        taskTitle: String = "",
        evidenceLink: String = ""
    ) {
        mutate {
            ConnectorLogic.recordConnectorReceipt(
                it,
                ConnectorReceipt(
                    connectorId = connector.id,
                    connectorName = connector.name,
                    taskId = taskId, taskTitle = taskTitle,
                    accountId = accountId, accountLabel = accountLabel,
                    inputSummary = inputSummary,
                    outputSummary = outputSummary,
                    success = success, evidenceLink = evidenceLink
                )
            )
        }
    }

    /** Open a connector through its official route. Returns a user message. */
    fun openConnector(
        connector: TeamConnector,
        accountId: String,
        accountLabel: String
    ): String {
        if (!ConnectorLogic.canUseConnector(state, connector.id, accountId)) {
            recordConnectorUse(
                connector, accountId, accountLabel,
                "Buka konektor", "Ditolak: izin berbagi konektor belum diberikan", false
            )
            return "Konektor ${connector.name} belum diizinkan untuk $accountLabel."
        }
        val lock = TeamLogic.activeLock(
            state, ConnectorLogic.connectorSurface(connector.id)
        )
        if (lock != null && lock.holderAccountId != accountId &&
            accountId != TEAM_OWNER_ID
        ) {
            return "Permukaan ${connector.name} sedang dikunci editor oleh " +
                "${lock.holderLabel}. Baca saja sampai kunci dilepas."
        }
        val intent: Intent? = when (connector.id) {
            "kalender-android" -> Intent(Intent.ACTION_INSERT).apply {
                data = android.provider.CalendarContract.Events.CONTENT_URI
                putExtra(android.provider.CalendarContract.Events.TITLE, "Tugas tim Warkop Muse")
            }
            "email-intent" -> Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:")
                putExtra(Intent.EXTRA_SUBJECT, "Team Workspace Warkop Muse")
            }
            "share-sheet" -> Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Dari Team Workspace Warkop Muse")
                },
                "Bagikan dari Papan Kerja"
            )
            else -> connector.officialUrl
                .takeIf { it.startsWith("https://") }
                ?.let { url ->
                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                }
        }
        if (intent == null) {
            recordConnectorUse(
                connector, accountId, accountLabel,
                "Buka konektor", "Tidak ada jalur buka resmi", false
            )
            return "Konektor ${connector.name} belum punya jalur buka resmi."
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = runCatching { context.startActivity(intent); true }
            .getOrDefault(false)
        recordConnectorUse(
            connector, accountId, accountLabel,
            "Buka ${connector.name}",
            if (launched) "Terbuka lewat jalur resmi" else "Gagal membuka aplikasi tujuan",
            launched,
            evidenceLink = connector.officialUrl
        )
        return if (launched) {
            "Membuka ${connector.name} lewat jalur resmi. Receipt tercatat."
        } else {
            "Gagal membuka ${connector.name}. Receipt gagal tercatat."
        }
    }

    /** GitHub Release connector: check Warkop Muse update, with receipt. */
    suspend fun checkGitHubReleaseConnector(
        accountId: String,
        accountLabel: String
    ): String {
        val connector = ConnectorLogic.registry(state)
            .first { it.id == "github-release" }
        val current = GitHubUpdateManager.getInstalledVersionName(context)
        return when (val result = GitHubUpdateManager.checkForUpdate(current)) {
            is UpdateCheckResult.Available -> {
                recordConnectorUse(
                    connector, accountId, accountLabel,
                    "Cek release (terpasang $current)",
                    "Update tersedia: ${result.info.latestVersion}", true,
                    evidenceLink = connector.officialUrl
                )
                "GitHub Release: update ${result.info.latestVersion} tersedia."
            }
            is UpdateCheckResult.UpToDate -> {
                recordConnectorUse(
                    connector, accountId, accountLabel,
                    "Cek release (terpasang $current)",
                    "Sudah versi terbaru", true,
                    evidenceLink = connector.officialUrl
                )
                "GitHub Release: Warkop Muse $current sudah terbaru."
            }
            is UpdateCheckResult.Error -> {
                recordConnectorUse(
                    connector, accountId, accountLabel,
                    "Cek release (terpasang $current)",
                    "Gagal: ${result.message}", false
                )
                "GitHub Release gagal dicek: ${result.message}"
            }
        }
    }

    // ---- Android notifications: filtered kinds only, private lockscreen ----

    private fun showAndroidNotification(notif: TeamNotification) {
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_TEAM, "Team Workspace",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Tugas berubah, file diterima, blocker, keputusan baru"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }
            manager.createNotificationChannel(channel)
            val publicVersion = NotificationCompat.Builder(context, CHANNEL_TEAM)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Warkop Muse")
                .setContentText("Ada pembaruan Team Workspace")
                .build()
            // Tapping opens the Satu Meja board of the related group.
            val intent = android.content.Intent(
                context, MainActivity::class.java
            ).apply {
                flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                    android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MuseNotificationHelper.EXTRA_OPEN_TEAM_BOARD, true)
                putExtra(
                    MuseNotificationHelper.EXTRA_TEAM_GROUP_ID, notif.groupId
                )
                putExtra(
                    MuseNotificationHelper.EXTRA_TEAM_TASK_ID, notif.taskId
                )
                data = android.net.Uri.parse(
                    "warkop://team-board/${notif.groupId}/${notif.taskId}"
                )
            }
            val pendingIntent = android.app.PendingIntent.getActivity(
                context, notif.id.hashCode(), intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_TEAM)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(notif.title)
                .setContentText(notif.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(notif.body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()
            // Stable ID per dedupe key: repeats replace, never stack.
            val notifId = if (notif.dedupeKey.isNotBlank()) {
                notif.dedupeKey.hashCode()
            } else {
                notif.id.hashCode()
            }
            NotificationManagerCompat.from(context)
                .notify(notifId, notification)
        }
    }

    companion object {
        private const val CHANNEL_TEAM = "team_workspace"
    }
}
