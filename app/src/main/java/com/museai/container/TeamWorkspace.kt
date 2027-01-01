package com.museai.container

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Muse Multi Team Workspace — model + pure logic.
 *
 * Local-first: state lives on this device for the Muse accounts inside
 * Warkop Muse. Satu Meja is the per-group board of the active Ruang Ngopi
 * group, auto-filled from that group's chat, with shared files kept in
 * app-local storage on this device. No third-party backend, no stored
 * credentials, and no Google Drive connector (removed in 1.9.1).
 */

const val TEAM_OWNER_ID = "owner"
const val TEAM_OWNER_LABEL = "Anda (pemilik)"
const val TEAM_ALL_MEMBERS = "*"
const val TEAM_LOCK_TTL_MS = 5 * 60 * 1000L
const val TEAM_MAX_FILE_BYTES = 100L * 1024 * 1024

enum class TeamTaskStatus(val label: String) {
    QUEUE("Antre"),
    PENDING("Pending"),
    RUNNING("Berjalan"),
    BLOCKER("Blocker"),
    REVIEW("Review"),
    DONE("Selesai");

    companion object {
        fun fromName(name: String?): TeamTaskStatus =
            entries.firstOrNull { it.name == name } ?: QUEUE
    }
}

data class TeamHistoryEntry(
    val atEpochMs: Long,
    val actor: String,
    val action: String,
    val detail: String = ""
)

data class TeamTask(
    val id: String = UUID.randomUUID().toString(),
    val groupId: String = "",
    val title: String,
    val description: String = "",
    val ownerAccountId: String = "",
    val dueAtEpochMs: Long = 0L,
    val status: TeamTaskStatus = TeamTaskStatus.QUEUE,
    val evidenceText: String = "",
    val evidenceFileId: String = "",
    val createdBy: String = TEAM_OWNER_LABEL,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val history: List<TeamHistoryEntry> = emptyList(),
    /** Workflow chain this task belongs to (blank = standalone task). */
    val workflowId: String = "",
    val workflowName: String = "",
    val stageIndex: Int = 0,
    val stageName: String = "",
    /** Stage gate: an active shared file + openable receipt is required. */
    val requiresFileReceipt: Boolean = false,
    val handoffToAccountId: String = "",
    /** Auto-fill provenance: chat message key, sender label, confidence 0..100. */
    val sourceMessageKey: String = "",
    val sourceLabel: String = "",
    val sourceConfidence: Int = 0,
    val autoExtracted: Boolean = false,
    // 1.9.7 blocker flow: never a dead end. Owner keeps working the
    // parts that can move, workaround + forwarded info are recorded.
    val blockerReason: String = "",
    val blockerOpenerLabel: String = "",
    val blockerSinceEpochMs: Long = 0L,
    val workaroundText: String = "",
    val forwardedInfoText: String = "",
    val escalationDueEpochMs: Long = 0L,
    val escalated: Boolean = false
)

/** Role card + journal per Muse on the Satu Meja board. */
data class TeamRoleCard(
    val accountId: String,
    val name: String,
    val role: String = "",
    val statusText: String = "",
    val lastUpdate: String = "",
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val journal: List<TeamHistoryEntry> = emptyList(),
    /** Board (Ruang Ngopi group) this card belongs to; blank = legacy. */
    val groupId: String = "",
    /** Wake/sleep/recovering label shown on the card and health screen. */
    val wakeStatus: String = "",
    val heartbeatAtEpochMs: Long = 0L
)

data class EditorLock(
    val surfaceKey: String,
    val holderAccountId: String,
    val holderLabel: String,
    val acquiredAtEpochMs: Long,
    val heartbeatAtEpochMs: Long,
    val expiresAtEpochMs: Long
) {
    fun isExpired(now: Long): Boolean = now >= expiresAtEpochMs
}

/** DRIVE only marks legacy 1.9.0 metadata; new files are always LOCAL. */
enum class TeamFileStorage { LOCAL, DRIVE }

data class TeamFileVersion(
    val version: Int,
    val sha256: String,
    val sizeBytes: Long,
    val storage: TeamFileStorage,
    /** App-private content-addressed copy (also the offline cache). */
    val localPath: String = "",
    /** Legacy 1.9.0 Drive document URI, kept as inactive provenance only. */
    val driveUri: String = "",
    val uploadedBy: String = TEAM_OWNER_LABEL,
    val uploadedAtEpochMs: Long = System.currentTimeMillis(),
    val superseded: Boolean = false,
    val note: String = ""
)

data class TeamFile(
    val id: String = UUID.randomUUID().toString(),
    val groupId: String = "",
    val name: String,
    val mimeType: String = "application/octet-stream",
    val activeVersion: Int = 1,
    val versions: List<TeamFileVersion> = emptyList(),
    val createdBy: String = TEAM_OWNER_LABEL,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val sourceMessageKey: String = "",
    val sourceLabel: String = "",
    val sourceConfidence: Int = 0,
    val autoExtracted: Boolean = false
) {
    val active: TeamFileVersion?
        get() = versions.firstOrNull { it.version == activeVersion && !it.superseded }
            ?: versions.maxByOrNull { it.version }

    /** Invariant: exactly one non-superseded (active) version. */
    val activeVersionCount: Int get() = versions.count { !it.superseded }
}

data class FileReceipt(
    val id: String = UUID.randomUUID().toString(),
    val fileId: String,
    val fileName: String,
    val version: Int,
    val sha256: String,
    val sizeBytes: Long,
    val senderLabel: String,
    val recipientAccountId: String,
    val recipientLabel: String,
    val atEpochMs: Long = System.currentTimeMillis(),
    val openable: Boolean,
    val detail: String = ""
)

enum class TeamDecisionStatus(val label: String) {
    ACTIVE("Berlaku"),
    SUPERSEDED("Digantikan"),
    CANCELLED("Dibatalkan")
}

data class TeamDecision(
    val id: String = UUID.randomUUID().toString(),
    val groupId: String = "",
    val title: String,
    val body: String = "",
    val status: TeamDecisionStatus = TeamDecisionStatus.ACTIVE,
    val supersedesId: String = "",
    val supersededById: String = "",
    val createdBy: String = TEAM_OWNER_LABEL,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val sourceMessageKey: String = "",
    val sourceLabel: String = "",
    val sourceConfidence: Int = 0,
    val autoExtracted: Boolean = false
)

enum class TeamDataCategory(val label: String) {
    ANALYTICS("Data analitik"),
    TASKS("Tugas"),
    FILES("File bersama"),
    DECISIONS("Keputusan"),
    ACCOUNT_STATUS("Status akun")
}

data class SharePermission(
    val category: TeamDataCategory,
    /** Account id, or TEAM_ALL_MEMBERS for every team member. */
    val memberAccountId: String,
    val allowed: Boolean,
    val updatedBy: String = TEAM_OWNER_LABEL,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

data class RoutineApproval(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    /** Routine task kind, e.g. "riset-kompetitor" or "upload-video". */
    val taskKind: String,
    val groupId: String = "",
    /** Account id, or TEAM_ALL_MEMBERS. */
    val accountId: String = TEAM_ALL_MEMBERS,
    /** Connector scope; blank = any connector, otherwise only this id. */
    val connectorId: String = "",
    val maxUsesPerDay: Int = 0,
    val expiresAtEpochMs: Long = 0L,
    val grantedBy: String = TEAM_OWNER_LABEL,
    val grantedAtEpochMs: Long = System.currentTimeMillis(),
    val revoked: Boolean = false,
    val useTimestamps: List<Long> = emptyList()
)

enum class TeamNotifKind(val label: String) {
    TASK_CHANGED("Tugas berubah"),
    FILE_RECEIVED("File diterima"),
    BLOCKER("Blocker"),
    DECISION("Keputusan baru"),
    CONNECTOR_CHANGED("Konektor terhubung/terputus"),
    CONFIRMATION("Perlu konfirmasi papan")
}

data class TeamNotification(
    val id: String = UUID.randomUUID().toString(),
    val kind: TeamNotifKind,
    val title: String,
    val body: String = "",
    val atEpochMs: Long = System.currentTimeMillis(),
    val read: Boolean = false,
    val dedupeKey: String = "",
    /** Board group/task this notification opens when tapped. */
    val groupId: String = "",
    val taskId: String = ""
)

/** One auto-fill extraction, with its chat source, for the board UI. */
data class BoardSourceUpdate(
    val id: String = UUID.randomUUID().toString(),
    val groupId: String = "",
    val messageKey: String = "",
    val senderAccountId: String = "",
    val senderLabel: String = "",
    val atEpochMs: Long = System.currentTimeMillis(),
    val kind: String = "",
    val summary: String = "",
    val confidence: Int = 0,
    val applied: Boolean = true
)

/**
 * Ambiguous or conflicting extraction waiting for the owner's decision.
 * The board truth is never changed silently by one of these.
 */
data class PendingBoardConfirmation(
    val id: String = UUID.randomUUID().toString(),
    val groupId: String = "",
    val kind: String = "",
    val title: String = "",
    val detail: String = "",
    val reason: String = "",
    val confidence: Int = 0,
    val sourceMessageKey: String = "",
    val sourceLabel: String = "",
    val senderLabel: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val taskId: String = "",
    val taskTitle: String = "",
    val ownerAccountId: String = "",
    val statusName: String = "",
    val decisionTitle: String = "",
    val decisionBody: String = "",
    val supersedesId: String = "",
    val role: String = "",
    val roleAccountId: String = "",
    val handoffToAccountId: String = "",
    val dueAtEpochMs: Long = 0L,
    val evidenceText: String = ""
)


/** 1.9.6 outbox: grup/handoff message saved locally before dispatch. */
enum class OutboxStatus(val label: String) {
    QUEUED("Antre"), SENDING("Mengirim"), DELIVERED("Diterima"),
    FAILED_PERMANENT("Gagal permanen");
    companion object { fun fromName(n:String?)=entries.firstOrNull{it.name==n}?:QUEUED }
}
data class OutboxEntry(
    val messageId: String = UUID.randomUUID().toString(),
    val groupId: String = "",
    val rootMessageId: Long = 0L,
    val senderAccountId: String = TEAM_OWNER_ID,
    val senderLabel: String = TEAM_OWNER_LABEL,
    val recipientAccountId: String = "",
    val recipientLabel: String = "",
    val text: String = "",
    val status: OutboxStatus = OutboxStatus.QUEUED,
    val attempts: Int = 0,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val nextRetryAtEpochMs: Long = 0L,
    val lastError: String = "",
    val relayDepth: Int = 0
)
data class MessageReceipt(
    val id: String = UUID.randomUUID().toString(),
    val messageId: String,
    val groupId: String = "",
    val senderLabel: String = "",
    val recipientAccountId: String = "",
    val recipientLabel: String = "",
    val atEpochMs: Long = System.currentTimeMillis(),
    val detail: String = ""
)
data class WakeEvent(
    val groupId: String, val senderAccountId: String,
    val targetAccountId: String, val atEpochMs: Long
)
data class HeldWake(
    val id: String = UUID.randomUUID().toString(),
    val groupId: String = "",
    val senderAccountId: String = "",
    val senderLabel: String = "",
    val targetAccountId: String = "",
    val targetLabel: String = "",
    val messageId: String = "",
    val text: String = "",
    val rootMessageId: Long = 0L,
    val relayDepth: Int = 0,
    val reason: String = "",
    val heldAtEpochMs: Long = System.currentTimeMillis(),
    val releaseAtEpochMs: Long = 0L
)
data class DigestEntry(
    val id: String = UUID.randomUUID().toString(),
    val groupId: String = "",
    val kind: String = "",
    val title: String = "",
    val body: String = "",
    val atEpochMs: Long = System.currentTimeMillis(),
    val dedupeKey: String = ""
)

data class TeamWorkspaceState(
    val schemaVersion: Int = CURRENT_SCHEMA,
    val tasks: List<TeamTask> = emptyList(),
    val locks: List<EditorLock> = emptyList(),
    val files: List<TeamFile> = emptyList(),
    val receipts: List<FileReceipt> = emptyList(),
    val decisions: List<TeamDecision> = emptyList(),
    val permissions: List<SharePermission> = emptyList(),
    val approvals: List<RoutineApproval> = emptyList(),
    val notifications: List<TeamNotification> = emptyList(),
    /** Rak Konektor registry (saved entries override catalog seed). */
    val connectors: List<TeamConnector> = emptyList(),
    val connectorReceipts: List<ConnectorReceipt> = emptyList(),
    val connectorPermissions: List<ConnectorSharePermission> = emptyList(),
    val roleCards: List<TeamRoleCard> = emptyList(),
    val audit: List<TeamHistoryEntry> = emptyList(),
    /** Auto-fill provenance log (newest first, capped). */
    val boardUpdates: List<BoardSourceUpdate> = emptyList(),
    /** Ambiguous/conflicting extractions awaiting owner confirmation. */
    val pendingConfirmations: List<PendingBoardConfirmation> = emptyList(),
    /** Idempotency keys of chat messages already extracted (capped). */
    val processedMessageKeys: List<String> = emptyList(),
    /** Group that received migrated legacy (blank-group) 1.9.0 board data. */
    val migratedLegacyGroupId: String = "",
    val outbox: List<OutboxEntry> = emptyList(),
    val messageReceipts: List<MessageReceipt> = emptyList(),
    val wakeEvents: List<WakeEvent> = emptyList(),
    val heldWakes: List<HeldWake> = emptyList(),
    val digestEntries: List<DigestEntry> = emptyList(),
    val lastDigestAtEpochMs: Long = 0L,
    val importedSkills: List<TeamSkill> = emptyList(),
    val networkLinks: List<NetworkLink> = emptyList(),
    val networkOptInGroups: List<String> = emptyList()
) {
    companion object { const val CURRENT_SCHEMA = 3 }
}

sealed interface LockResult {
    data class Acquired(val state: TeamWorkspaceState, val lock: EditorLock) : LockResult
    data class Conflict(val holder: EditorLock) : LockResult
}

object TeamLogic {

    private val dangerousExtensions = setOf(
        "apk", "aab", "exe", "msi", "bat", "cmd", "com", "scr", "ps1", "vbs",
        "js", "jar", "sh", "dex", "so", "dll", "dmg", "pkg", "deb", "rpm",
        "html", "htm", "svg", "xhtml"
    )

    fun isDangerousFileName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in dangerousExtensions
    }

    fun taskSurface(taskId: String): String = "task:$taskId"
    fun fileSurface(fileId: String): String = "file:$fileId"

    // ---- notifications (filtered: never for ordinary chat messages) ----

    fun notify(
        state: TeamWorkspaceState,
        kind: TeamNotifKind,
        title: String,
        body: String = "",
        dedupeKey: String = "",
        now: Long = System.currentTimeMillis(),
        groupId: String = "",
        taskId: String = ""
    ): TeamWorkspaceState {
        if (dedupeKey.isNotBlank()) {
            // Same blocker phrase never notifies twice within a day, even
            // if the first one was already read.
            val windowMs = if (kind == TeamNotifKind.BLOCKER) {
                24 * 60 * 60 * 1000L
            } else {
                10 * 60 * 1000L
            }
            val duplicate = state.notifications.any {
                it.dedupeKey == dedupeKey &&
                    (kind == TeamNotifKind.BLOCKER || !it.read) &&
                    now - it.atEpochMs < windowMs
            }
            if (duplicate) return state
        }
        val notif = TeamNotification(
            kind = kind, title = title, body = body,
            atEpochMs = now, dedupeKey = dedupeKey,
            groupId = groupId, taskId = taskId
        )
        return state.copy(notifications = (listOf(notif) + state.notifications).take(200))
    }

    fun markNotificationsRead(state: TeamWorkspaceState): TeamWorkspaceState =
        state.copy(notifications = state.notifications.map { it.copy(read = true) })

    // ---- tasks ----

    fun upsertTask(
        state: TeamWorkspaceState,
        task: TeamTask,
        actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val existing = state.tasks.firstOrNull { it.id == task.id }
        val entry = TeamHistoryEntry(
            now, actor,
            if (existing == null) "Tugas dibuat" else "Tugas diubah",
            task.title
        )
        val saved = task.copy(
            updatedAtEpochMs = now,
            // Merge: packet/receipt entries added by caller must
            // survive upsert, not be replaced by generic entry.
            history = ((existing?.history ?: emptyList()) +
                task.history).distinct() + entry
        )
        var next = state.copy(
            tasks = if (existing == null) listOf(saved) + state.tasks
            else state.tasks.map { if (it.id == task.id) saved else it }
        )
        next = notify(
            next, TeamNotifKind.TASK_CHANGED,
            if (existing == null) "Tugas baru: ${task.title}" else "Tugas berubah: ${task.title}",
            "Status ${saved.status.label}",
            dedupeKey = "task:${task.id}:${saved.status.name}:$now",
            now = now
        )
        if (saved.status == TeamTaskStatus.BLOCKER &&
            existing?.status != TeamTaskStatus.BLOCKER
        ) {
            // Full blocker phrase, never truncated to its last word:
            // "Blocker Muse 1" / "paket Sabtu/long-form".
            val phrase = saved.evidenceText.ifBlank { saved.description }
                .ifBlank { saved.title }.trim()
            next = notify(
                next, TeamNotifKind.BLOCKER,
                "Blocker $actor", phrase,
                dedupeKey = "blocker:${saved.groupId}:${saved.id}:" +
                    phrase.lowercase().replace(Regex("\\s+"), " "),
                now = now, groupId = saved.groupId, taskId = saved.id
            )
        }
        return next
    }

    fun changeTaskStatus(
        state: TeamWorkspaceState,
        taskId: String,
        status: TeamTaskStatus,
        actor: String,
        evidenceText: String? = null,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val task = state.tasks.firstOrNull { it.id == taskId } ?: return state
        return upsertTask(
            state,
            task.copy(
                status = status,
                evidenceText = evidenceText ?: task.evidenceText
            ),
            actor, now
        )
    }

    fun deleteTask(
        state: TeamWorkspaceState,
        taskId: String,
        actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val task = state.tasks.firstOrNull { it.id == taskId } ?: return state
        return state.copy(
            tasks = state.tasks.filterNot { it.id == taskId },
            locks = state.locks.filterNot { it.surfaceKey == taskSurface(taskId) },
            audit = state.audit + TeamHistoryEntry(now, actor, "Tugas dihapus", task.title)
        )
    }

    // ---- editor locks ----

    fun activeLock(
        state: TeamWorkspaceState,
        surfaceKey: String,
        now: Long = System.currentTimeMillis()
    ): EditorLock? = state.locks.firstOrNull {
        it.surfaceKey == surfaceKey && !it.isExpired(now)
    }

    fun acquireLock(
        state: TeamWorkspaceState,
        surfaceKey: String,
        holderAccountId: String,
        holderLabel: String,
        now: Long = System.currentTimeMillis(),
        ttlMs: Long = TEAM_LOCK_TTL_MS
    ): LockResult {
        val current = activeLock(state, surfaceKey, now)
        if (current != null && current.holderAccountId != holderAccountId) {
            return LockResult.Conflict(current)
        }
        val lock = EditorLock(
            surfaceKey = surfaceKey,
            holderAccountId = holderAccountId,
            holderLabel = holderLabel,
            acquiredAtEpochMs = current?.acquiredAtEpochMs ?: now,
            heartbeatAtEpochMs = now,
            expiresAtEpochMs = now + ttlMs
        )
        val next = state.copy(
            locks = state.locks.filterNot { it.surfaceKey == surfaceKey } + lock
        )
        return LockResult.Acquired(next, lock)
    }

    fun heartbeatLock(
        state: TeamWorkspaceState,
        surfaceKey: String,
        holderAccountId: String,
        now: Long = System.currentTimeMillis(),
        ttlMs: Long = TEAM_LOCK_TTL_MS
    ): TeamWorkspaceState {
        val current = activeLock(state, surfaceKey, now) ?: return state
        if (current.holderAccountId != holderAccountId) return state
        return state.copy(
            locks = state.locks.map {
                if (it.surfaceKey == surfaceKey) {
                    it.copy(heartbeatAtEpochMs = now, expiresAtEpochMs = now + ttlMs)
                } else it
            }
        )
    }

    fun releaseLock(
        state: TeamWorkspaceState,
        surfaceKey: String,
        holderAccountId: String
    ): TeamWorkspaceState {
        val current = state.locks.firstOrNull { it.surfaceKey == surfaceKey }
            ?: return state
        if (current.holderAccountId != holderAccountId) return state
        return state.copy(locks = state.locks.filterNot { it.surfaceKey == surfaceKey })
    }

    /** Only the human owner may force-release, and it is audited. */
    fun forceReleaseLock(
        state: TeamWorkspaceState,
        surfaceKey: String,
        actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val current = state.locks.firstOrNull { it.surfaceKey == surfaceKey }
            ?: return state
        return state.copy(
            locks = state.locks.filterNot { it.surfaceKey == surfaceKey },
            audit = state.audit + TeamHistoryEntry(
                now, actor, "Kunci editor dilepas paksa",
                "$surfaceKey sebelumnya dipegang ${current.holderLabel}"
            )
        )
    }

    fun canEdit(
        state: TeamWorkspaceState,
        surfaceKey: String,
        accountId: String,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        val lock = activeLock(state, surfaceKey, now) ?: return true
        return lock.holderAccountId == accountId || accountId == TEAM_OWNER_ID
    }

    // ---- shared files: one active version, older superseded ----

    fun addFileVersion(
        state: TeamWorkspaceState,
        fileId: String?,
        groupId: String,
        name: String,
        mimeType: String,
        version: TeamFileVersion,
        actor: String,
        now: Long = System.currentTimeMillis(),
        sourceMessageKey: String = "",
        sourceLabel: String = "",
        sourceConfidence: Int = 0,
        autoExtracted: Boolean = false
    ): TeamWorkspaceState {
        val existing = fileId?.let { id -> state.files.firstOrNull { it.id == id } }
            ?: state.files.firstOrNull {
                it.groupId == groupId && it.name.equals(name, ignoreCase = true) &&
                    it.active?.sha256 == version.sha256
            }
        // Same content re-registered (e.g. chat reprocessed): no new version.
        if (existing != null && existing.active?.sha256 == version.sha256 &&
            fileId == null
        ) {
            return state
        }
        return if (existing == null) {
            val file = TeamFile(
                groupId = groupId, name = name, mimeType = mimeType,
                activeVersion = 1,
                versions = listOf(version.copy(version = 1, superseded = false)),
                createdBy = actor, createdAtEpochMs = now, updatedAtEpochMs = now,
                sourceMessageKey = sourceMessageKey,
                sourceLabel = sourceLabel,
                sourceConfidence = sourceConfidence,
                autoExtracted = autoExtracted
            )
            var next = state.copy(files = listOf(file) + state.files)
            next = notify(
                next, TeamNotifKind.FILE_RECEIVED,
                "File bersama baru: $name", "Versi 1 oleh $actor",
                dedupeKey = "file:${file.id}:v1", now = now
            )
            next
        } else {
            val nextVersion = (existing.versions.maxOfOrNull { it.version } ?: 0) + 1
            val updated = existing.copy(
                sourceMessageKey = sourceMessageKey.ifBlank { existing.sourceMessageKey },
                sourceLabel = sourceLabel.ifBlank { existing.sourceLabel },
                sourceConfidence = if (sourceConfidence > 0) sourceConfidence
                else existing.sourceConfidence,
                autoExtracted = autoExtracted || existing.autoExtracted,
                name = name.ifBlank { existing.name },
                mimeType = mimeType.ifBlank { existing.mimeType },
                activeVersion = nextVersion,
                versions = existing.versions.map { it.copy(superseded = true) } +
                    version.copy(version = nextVersion, superseded = false),
                updatedAtEpochMs = now
            )
            var next = state.copy(
                files = state.files.map { if (it.id == existing.id) updated else it }
            )
            next = notify(
                next, TeamNotifKind.FILE_RECEIVED,
                "Versi baru: ${updated.name}", "Versi $nextVersion oleh $actor",
                dedupeKey = "file:${existing.id}:v$nextVersion", now = now
            )
            next
        }
    }

    /** Receipt on first successful open per recipient+version; failures update. */
    fun recordReceipt(
        state: TeamWorkspaceState,
        receipt: FileReceipt
    ): TeamWorkspaceState {
        val existing = state.receipts.firstOrNull {
            it.fileId == receipt.fileId && it.version == receipt.version &&
                it.recipientAccountId == receipt.recipientAccountId
        }
        if (existing != null && existing.openable && receipt.openable) return state
        val next = if (existing == null) {
            state.copy(receipts = listOf(receipt) + state.receipts)
        } else {
            state.copy(
                receipts = state.receipts.map {
                    if (it.id == existing.id) receipt.copy(id = existing.id) else it
                }
            )
        }
        return if (receipt.openable) {
            notify(
                next, TeamNotifKind.FILE_RECEIVED,
                "Receipt: ${receipt.fileName} v${receipt.version}",
                "Diterima ${receipt.recipientLabel} dari ${receipt.senderLabel}",
                dedupeKey = "receipt:${receipt.fileId}:${receipt.version}:${receipt.recipientAccountId}",
                now = receipt.atEpochMs
            )
        } else next
    }

    // ---- decisions: newest supersedes older automatically ----

    fun addDecision(
        state: TeamWorkspaceState,
        decision: TeamDecision,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        var decisions = state.decisions
        if (decision.supersedesId.isNotBlank()) {
            decisions = decisions.map {
                if (it.id == decision.supersedesId &&
                    it.status == TeamDecisionStatus.ACTIVE
                ) {
                    it.copy(
                        status = TeamDecisionStatus.SUPERSEDED,
                        supersededById = decision.id
                    )
                } else it
            }
        }
        var next = state.copy(decisions = listOf(decision) + decisions)
        next = notify(
            next, TeamNotifKind.DECISION,
            "Keputusan berlaku: ${decision.title}", decision.body,
            dedupeKey = "decision:${decision.id}", now = now
        )
        return next
    }

    fun cancelDecision(
        state: TeamWorkspaceState,
        decisionId: String,
        actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState = state.copy(
        decisions = state.decisions.map {
            if (it.id == decisionId) it.copy(status = TeamDecisionStatus.CANCELLED) else it
        },
        audit = state.audit + TeamHistoryEntry(now, actor, "Keputusan dibatalkan", decisionId)
    )

    fun activeDecisions(state: TeamWorkspaceState): List<TeamDecision> =
        state.decisions.filter { it.status == TeamDecisionStatus.ACTIVE }

    // ---- sharing permissions: default private ----

    fun setPermission(
        state: TeamWorkspaceState,
        permission: SharePermission
    ): TeamWorkspaceState {
        val rest = state.permissions.filterNot {
            it.category == permission.category &&
                it.memberAccountId == permission.memberAccountId
        }
        return state.copy(
            permissions = rest + permission,
            audit = state.audit + TeamHistoryEntry(
                permission.updatedAtEpochMs, permission.updatedBy,
                "Izin berbagi diubah",
                "${permission.category.label} untuk ${permission.memberAccountId}: " +
                    if (permission.allowed) "boleh" else "tidak boleh"
            )
        )
    }

    fun canView(
        state: TeamWorkspaceState,
        category: TeamDataCategory,
        accountId: String
    ): Boolean {
        if (accountId == TEAM_OWNER_ID) return true
        val explicit = state.permissions.firstOrNull {
            it.category == category && it.memberAccountId == accountId
        }
        if (explicit != null) return explicit.allowed
        val all = state.permissions.firstOrNull {
            it.category == category && it.memberAccountId == TEAM_ALL_MEMBERS
        }
        return all?.allowed ?: false
    }

    // ---- one-time approval for routine team tasks ----

    fun grantApproval(
        state: TeamWorkspaceState,
        approval: RoutineApproval
    ): TeamWorkspaceState = state.copy(
        approvals = listOf(approval) + state.approvals,
        audit = state.audit + TeamHistoryEntry(
            approval.grantedAtEpochMs, approval.grantedBy,
            "Persetujuan rutin diberikan", approval.title
        )
    )

    fun revokeApproval(
        state: TeamWorkspaceState,
        approvalId: String,
        actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState = state.copy(
        approvals = state.approvals.map {
            if (it.id == approvalId) it.copy(revoked = true) else it
        },
        audit = state.audit + TeamHistoryEntry(
            now, actor, "Persetujuan rutin dicabut", approvalId
        )
    )

    fun approvalCovers(
        state: TeamWorkspaceState,
        taskKind: String,
        groupId: String,
        accountId: String,
        now: Long = System.currentTimeMillis(),
        connectorId: String = ""
    ): RoutineApproval? = state.approvals.firstOrNull { approval ->
        !approval.revoked &&
            approval.taskKind.equals(taskKind, ignoreCase = true) &&
            (approval.connectorId.isBlank() || approval.connectorId == connectorId) &&
            (approval.groupId.isBlank() || approval.groupId == groupId) &&
            (approval.accountId == TEAM_ALL_MEMBERS || approval.accountId == accountId) &&
            (approval.expiresAtEpochMs == 0L || now < approval.expiresAtEpochMs) &&
            (approval.maxUsesPerDay == 0 ||
                approval.useTimestamps.count { now - it < 24 * 60 * 60 * 1000L } <
                approval.maxUsesPerDay)
    }



    // ---- per-group board (1.9.1): one Ruang Ngopi group = one board ----

    fun boardTasks(state: TeamWorkspaceState, groupId: String): List<TeamTask> =
        state.tasks.filter { it.groupId == groupId }

    fun boardFiles(state: TeamWorkspaceState, groupId: String): List<TeamFile> =
        state.files.filter { it.groupId == groupId }

    fun boardDecisions(state: TeamWorkspaceState, groupId: String): List<TeamDecision> =
        state.decisions.filter { it.groupId == groupId }

    fun boardRoleCards(state: TeamWorkspaceState, groupId: String): List<TeamRoleCard> =
        state.roleCards.filter { it.groupId == groupId }

    fun boardConfirmations(
        state: TeamWorkspaceState, groupId: String
    ): List<PendingBoardConfirmation> =
        state.pendingConfirmations.filter { it.groupId == groupId }

    fun boardSourceUpdates(
        state: TeamWorkspaceState, groupId: String
    ): List<BoardSourceUpdate> =
        state.boardUpdates.filter { it.groupId == groupId }

    /**
     * Migrate a 1.9.0 board safely: blank-group tasks/files/decisions/role
     * cards move to [targetGroupId] (active group, else first group), the
     * Google Drive connector disappears from the registry, and legacy Drive
     * file metadata is marked inactive without deleting tasks, decisions,
     * files, or receipts. Idempotent.
     */
    fun migrateLegacyBoard(
        state: TeamWorkspaceState,
        targetGroupId: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        if (targetGroupId.isBlank()) return state
        fun groupOf(existing: String): String =
            existing.ifBlank { targetGroupId }
        val files = state.files.map { file ->
            file.copy(
                groupId = groupOf(file.groupId),
                versions = file.versions.map { version ->
                    when {
                        version.storage == TeamFileStorage.DRIVE &&
                            version.localPath.isNotBlank() -> version.copy(
                            storage = TeamFileStorage.LOCAL,
                            note = version.note.ifBlank {
                                "Sumber lama Drive tidak aktif; salinan lokal dipakai"
                            }
                        )
                        version.storage == TeamFileStorage.DRIVE -> version.copy(
                            note = version.note.ifBlank {
                                "Sumber lama Drive tidak aktif; metadata dipertahankan"
                            }
                        )
                        else -> version
                    }
                }
            )
        }
        val migrated = state.copy(
            schemaVersion = TeamWorkspaceState.CURRENT_SCHEMA,
            tasks = state.tasks.map { it.copy(groupId = groupOf(it.groupId)) },
            files = files,
            decisions = state.decisions.map { it.copy(groupId = groupOf(it.groupId)) },
            approvals = state.approvals.map { it.copy(groupId = groupOf(it.groupId)) },
            roleCards = state.roleCards.map { it.copy(groupId = groupOf(it.groupId)) },
            connectors = state.connectors.filterNot {
                ConnectorLogic.isRemovedDriveConnector(it)
            },
            connectorPermissions = state.connectorPermissions.filterNot {
                ConnectorLogic.isRemovedDriveConnectorId(it.connectorId)
            },
            migratedLegacyGroupId = state.migratedLegacyGroupId.ifBlank { targetGroupId }
        )
        return if (migrated == state) state else migrated.copy(
            audit = migrated.audit + TeamHistoryEntry(
                now, "Satu Meja", "Papan dimigrasi per grup",
                "Data lama masuk papan grup aktif; konektor Google Drive dihapus"
            )
        )
    }

    /** Ensure every active-group member has a role card on this board. */
    fun ensureGroupRoleCards(
        state: TeamWorkspaceState,
        groupId: String,
        members: List<Pair<String, String>>,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        if (groupId.isBlank()) return state
        var next = state
        members.forEach { (accountId, label) ->
            val exists = next.roleCards.any {
                it.accountId == accountId && it.groupId == groupId
            }
            if (!exists) {
                val legacy = next.roleCards.firstOrNull {
                    it.accountId == accountId && it.groupId.isBlank()
                }
                next = if (legacy != null) {
                    next.copy(roleCards = next.roleCards.map {
                        if (it === legacy) it.copy(groupId = groupId, name = label)
                        else it
                    })
                } else {
                    next.copy(
                        roleCards = next.roleCards + TeamRoleCard(
                            accountId = accountId, name = label,
                            groupId = groupId, updatedAtEpochMs = now
                        )
                    )
                }
            }
        }
        return next
    }

    /** Owners/handoff targets/lock holders of unfinished tasks in a group. */
    fun activeTaskOwnerIds(state: TeamWorkspaceState, groupId: String): Set<String> {
        val active = boardTasks(state, groupId)
            .filter { it.status != TeamTaskStatus.DONE }
        val owners = active.flatMap {
            listOf(it.ownerAccountId, it.handoffToAccountId)
        }.filter { it.isNotBlank() && it != TEAM_OWNER_ID }.toMutableSet()
        val surfaces = active.map { taskSurface(it.id) }.toSet()
        state.locks.filter { it.surfaceKey in surfaces }
            .forEach { owners += it.holderAccountId }
        return owners - TEAM_OWNER_ID
    }

    /**
     * Wake lease holders inside the active group: active stage owners plus
     * recent handoff recipients (grace window after handoff). Accounts
     * outside the active group never hold a lease.
     */
    fun wakeLeaseAccountIds(
        state: TeamWorkspaceState,
        groupId: String,
        groupMemberIds: Set<String>,
        now: Long = System.currentTimeMillis(),
        handoffGraceMs: Long = 10 * 60 * 1000L
    ): Set<String> {
        val leases = activeTaskOwnerIds(state, groupId).toMutableSet()
        boardTasks(state, groupId)
            .filter {
                it.handoffToAccountId.isNotBlank() &&
                    it.status != TeamTaskStatus.DONE &&
                    now - it.updatedAtEpochMs in 0..handoffGraceMs
            }
            .forEach { leases += it.handoffToAccountId }
        return leases.intersect(groupMemberIds)
    }

    /** Move the editor lock to the task's current owner (or release it). */
    fun syncTaskLockToOwner(
        state: TeamWorkspaceState,
        taskId: String,
        ownerAccountId: String,
        ownerLabel: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val surface = taskSurface(taskId)
        val without = state.copy(locks = state.locks.filterNot { it.surfaceKey == surface })
        if (ownerAccountId.isBlank() || ownerAccountId == TEAM_OWNER_ID) return without
        return without.copy(
            locks = without.locks + EditorLock(
                surfaceKey = surface,
                holderAccountId = ownerAccountId,
                holderLabel = ownerLabel,
                acquiredAtEpochMs = now,
                heartbeatAtEpochMs = now,
                expiresAtEpochMs = now + TEAM_LOCK_TTL_MS
            )
        )
    }

    /** Heartbeat/wake label on a member's role card (no journal spam). */
    fun heartbeatRoleCard(
        state: TeamWorkspaceState,
        groupId: String,
        accountId: String,
        accountLabel: String,
        wakeStatus: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val existing = state.roleCards.firstOrNull {
            it.accountId == accountId && it.groupId == groupId
        }
        return if (existing == null) {
            state.copy(
                roleCards = state.roleCards + TeamRoleCard(
                    accountId = accountId, name = accountLabel, groupId = groupId,
                    wakeStatus = wakeStatus, heartbeatAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            )
        } else {
            state.copy(roleCards = state.roleCards.map {
                if (it === existing) it.copy(
                    name = accountLabel.ifBlank { it.name },
                    wakeStatus = wakeStatus,
                    heartbeatAtEpochMs = now
                ) else it
            })
        }
    }

    // ---- Satu Meja board: single source of truth for group prompts ----

    /**
     * Compact, token-saving summary of THIS group's board for one account,
     * respecting sharing permissions: active tasks, active decisions,
     * active file versions, blockers, and the recipient's own stage only.
     * The board is auto-filled from this group's Ruang Ngopi chat.
     */
    fun boardSummary(
        state: TeamWorkspaceState,
        groupId: String,
        accountId: String,
        accountLabels: Map<String, String> = emptyMap(),
        maxItems: Int = 8
    ): String {
        fun label(id: String): String = when {
            id == TEAM_OWNER_ID -> TEAM_OWNER_LABEL
            id.isBlank() -> "belum ada pemilik"
            else -> accountLabels[id] ?: id
        }
        val lines = mutableListOf<String>()
        lines += "PAPAN SATU MEJA grup ini (terisi otomatis dari chat Ruang Ngopi " +
            "grup ini; sumber kebenaran tugas/pemilik/status/file/keputusan/bukti). " +
            "Bila chat bertentangan dengan keputusan aktif, papan menang dan " +
            "konfliknya masuk antrean konfirmasi pemilik."

        if (canView(state, TeamDataCategory.DECISIONS, accountId)) {
            val decisions = boardDecisions(state, groupId)
                .filter { it.status == TeamDecisionStatus.ACTIVE }
                .take(5)
            if (decisions.isNotEmpty()) {
                lines += "Keputusan berlaku:"
                decisions.forEach { lines += "- ${it.title}: ${it.body.take(140)}" }
            }
        }
        if (canView(state, TeamDataCategory.TASKS, accountId)) {
            val tasks = boardTasks(state, groupId)
                .filter { it.status != TeamTaskStatus.DONE }
                .sortedByDescending { it.updatedAtEpochMs }
                .take(maxItems)
            if (tasks.isNotEmpty()) {
                lines += "Tugas aktif:"
                tasks.forEach { task ->
                    val lock = activeLock(state, taskSurface(task.id))
                    lines += "- [${task.status.label}] ${task.title} " +
                        (if (task.status == TeamTaskStatus.BLOCKER) {
                            "[penghambat: ${task.blockerReason.ifBlank { task.evidenceText }}; " +
                                "pembuka: ${task.blockerOpenerLabel.ifBlank { "pemilik" }}; " +
                                "workaround: ${task.workaroundText.ifBlank { "belum dicatat, wajib isi" }}; " +
                                "diteruskan: ${task.forwardedInfoText.ifBlank { "belum, wajib teruskan" }}] "
                        } else "") +
                        "(pemilik: ${label(task.ownerAccountId)}" +
                        (if (task.dueAtEpochMs > 0) ", tenggat: ${task.dueAtEpochMs}" else "") +
                        (if (lock != null) ", kunci editor: ${lock.holderLabel}" else "") +
                        (if (task.evidenceText.isNotBlank())
                            ", bukti: ${task.evidenceText.take(100)}" else "") + ")"
                }
            }
            val blockers = boardTasks(state, groupId)
                .filter { it.status == TeamTaskStatus.BLOCKER }
                .take(5)
            if (blockers.isNotEmpty()) {
                lines += "Blocker: " + blockers.joinToString("; ") {
                    "${it.title} (${label(it.ownerAccountId)})"
                }
            }
        }
        if (canView(state, TeamDataCategory.FILES, accountId)) {
            val files = boardFiles(state, groupId).take(5)
            if (files.isNotEmpty()) {
                lines += "File bersama lokal (versi aktif tunggal):"
                files.forEach { file ->
                    lines += "- ${file.name} v${file.activeVersion} " +
                        "oleh ${file.active?.uploadedBy ?: "-"}"
                }
            }
        }
        val myTasks = boardTasks(state, groupId).filter {
            (it.ownerAccountId == accountId || it.handoffToAccountId == accountId) &&
                it.status != TeamTaskStatus.DONE
        }
        if (myTasks.isNotEmpty()) {
            lines += "Tahap/tugas milikmu (boleh kamu edit, tunduk kunci editor):"
            myTasks.take(5).forEach { task ->
                val gate = stageGateBlocker(state, task)
                lines += "- ${task.title} [${task.status.label}]" +
                    (if (task.stageName.isNotBlank()) " tahap ${task.stageName}" else "") +
                    (if (gate != null) "; bukti yang harus diserahkan: $gate"
                     else "; serahkan bukti selesai/file lokal di papan") +
                    ". Bagian Muse lain read-only."
            }
        }
        val cards = boardRoleCards(state, groupId)
            .filter { it.role.isNotBlank() || it.lastUpdate.isNotBlank() }
            .take(6)
        if (cards.isNotEmpty()) {
            lines += "Kartu peran grup ini:"
            cards.forEach { card ->
                lines += "- ${card.name} (${card.role.ifBlank { "peran belum diisi" }}): " +
                    "${card.statusText} — ${card.lastUpdate.take(120)}"
            }
        }
        val pending = boardConfirmations(state, groupId).size
        if (pending > 0) {
            lines += "Ada $pending update ambigu/konflik menunggu konfirmasi pemilik; " +
                "jangan anggap itu sudah berlaku."
        }
        lines += "WAJIB: setiap balasan, perbarui bagian papanmu sendiri " +
            "secara aktif. Tulis update terstruktur di akhir balasan: " +
            "UPDATE PAPAN: tugas=<judul tugasmu>; status=<antre|pending|" +
            "dikerjakan|blocker|review|selesai>; hasil=<bukti/file aktif>; " +
            "blocker=<penghambat bila ada>; pembuka=<siapa yang bisa " +
            "membuka>; workaround=<bagian yang tetap kamu kerjakan>; " +
            "diteruskan=<info yang sudah kamu teruskan ke siapa>; " +
            "handoff=<penerima tahap berikut>; keputusan=<keputusan baru " +
            "bila ada>. Bahasa natural Indonesia juga dikenali parser. " +
            "Hanya edit bagianmu; bagian Muse lain read-only, tunduk " +
            "kunci editor, izin berbagi, dan keputusan aktif. " +
            "BLOCKER BUKAN ALASAN BERHENTI: tetap kerjakan bagian yang " +
            "bisa jalan, siapkan workaround/fallback, dan teruskan " +
            "informasi ke pihak yang bisa membuka hambatan serta tahap " +
            "berikutnya, lalu laporkan ketiganya di update papan."
        if (lines.size <= 2) {
            lines += "Papan grup ini masih kosong atau izin berbagi belum dibuka pemilik."
        }
        return lines.joinToString("\n").take(2600)
    }

    /**
     * Heuristic chat-vs-board conflict flags for one group. The board wins;
     * conflicts are surfaced, never silently applied from chat.
     */
    fun chatBoardConflicts(
        state: TeamWorkspaceState,
        text: String,
        groupId: String = ""
    ): List<String> {
        val normalized = text.lowercase()
        val conflicts = mutableListOf<String>()
        val decisions = if (groupId.isBlank()) state.decisions
        else boardDecisions(state, groupId)
        val tasks = if (groupId.isBlank()) state.tasks else boardTasks(state, groupId)
        val files = if (groupId.isBlank()) state.files else boardFiles(state, groupId)
        decisions
            .filter { it.status != TeamDecisionStatus.ACTIVE }
            .forEach { decision ->
                val title = decision.title.lowercase().trim()
                if (title.length >= 8 && normalized.contains(title) &&
                    !normalized.contains("batal")
                ) {
                    conflicts += "Chat menyebut keputusan \u201c${decision.title}\u201d yang " +
                        "sudah ${decision.status.label.lowercase()}; keputusan aktif di papan menang."
                }
            }
        val claimsDone = listOf("sudah selesai", "telah selesai", "done", "beres")
            .any { normalized.contains(it) }
        if (claimsDone) {
            tasks
                .filter { it.status != TeamTaskStatus.DONE }
                .forEach { task ->
                    val title = task.title.lowercase().trim()
                    if (title.length >= 8 && normalized.contains(title)) {
                        conflicts += "Chat mengklaim tugas \u201c${task.title}\u201d selesai, " +
                            "tetapi papan menunjukkan status ${task.status.label}."
                    }
                }
        }
        val versionClaim = Regex("""\bv(\d+)\b""").find(normalized)
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (versionClaim != null) {
            files.forEach { file ->
                if (normalized.contains(file.name.lowercase()) &&
                    versionClaim != file.activeVersion
                ) {
                    conflicts += "Chat menyebut ${file.name} v$versionClaim, " +
                        "tetapi versi aktif terkunci di papan adalah v${file.activeVersion}."
                }
            }
        }
        return conflicts.distinct()
    }


    // ---- workflow model: antre → dikerjakan → review → selesai/blocker ----

    data class WorkflowStage(
        val name: String,
        val requiresFileReceipt: Boolean = false
    )

    data class WorkflowTemplate(
        val id: String,
        val name: String,
        val stages: List<WorkflowStage>
    )

    val workflowTemplates: List<WorkflowTemplate> = listOf(
        WorkflowTemplate(
            "riset", "Riset",
            listOf(
                WorkflowStage("Kumpulkan data"),
                WorkflowStage("Analisis & bukti", requiresFileReceipt = true),
                WorkflowStage("Review temuan"),
                WorkflowStage("Keputusan lanjut")
            )
        ),
        WorkflowTemplate(
            "produksi", "Produksi",
            listOf(
                WorkflowStage("Brief & bahan"),
                WorkflowStage("Produksi", requiresFileReceipt = true),
                WorkflowStage("Review hasil"),
                WorkflowStage("Final siap upload", requiresFileReceipt = true)
            )
        ),
        WorkflowTemplate(
            "review", "Review",
            listOf(
                WorkflowStage("Periksa bahan", requiresFileReceipt = true),
                WorkflowStage("Catat temuan"),
                WorkflowStage("Perbaikan"),
                WorkflowStage("Setujui")
            )
        ),
        WorkflowTemplate(
            "upload", "Upload",
            listOf(
                WorkflowStage("Siapkan file final", requiresFileReceipt = true),
                WorkflowStage("Caption & metadata"),
                WorkflowStage("Upload"),
                WorkflowStage("Bukti tayang", requiresFileReceipt = true)
            )
        )
    )

    /**
     * Create a workflow as a chain of board tasks with stage owners and due
     * dates. First stage starts RUNNING, the rest queue.
     */
    fun createWorkflow(
        state: TeamWorkspaceState,
        templateId: String,
        groupId: String,
        titlePrefix: String,
        stageOwnerAccountIds: List<String>,
        dueAtEpochMs: Long,
        actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val template = workflowTemplates.firstOrNull { it.id == templateId }
            ?: return state
        val workflowId = UUID.randomUUID().toString()
        var next = state
        template.stages.forEachIndexed { index, stage ->
            val owner = stageOwnerAccountIds.getOrElse(index) {
                stageOwnerAccountIds.lastOrNull() ?: ""
            }
            val stageDue = if (dueAtEpochMs > 0) {
                // Spread the deadline across stages, last stage = deadline.
                val start = now
                start + (dueAtEpochMs - start) * (index + 1) / template.stages.size
            } else 0L
            next = upsertTask(
                next,
                TeamTask(
                    groupId = groupId,
                    title = "$titlePrefix — ${stage.name}",
                    description = "Workflow ${template.name}, tahap ${index + 1}/${template.stages.size}: ${stage.name}",
                    ownerAccountId = owner,
                    dueAtEpochMs = stageDue,
                    status = if (index == 0) TeamTaskStatus.RUNNING
                    else TeamTaskStatus.QUEUE,
                    createdBy = actor,
                    workflowId = workflowId,
                    workflowName = template.name,
                    stageIndex = index,
                    stageName = stage.name,
                    requiresFileReceipt = stage.requiresFileReceipt
                ),
                actor, now
            )
        }
        return next
    }

    /** Gate check before a stage may advance. Returns null when allowed. */
    fun stageGateBlocker(state: TeamWorkspaceState, task: TeamTask): String? {
        if (!task.requiresFileReceipt) return null
        val file = state.files.firstOrNull { it.id == task.evidenceFileId }
            ?: return "Tahap ini butuh file bersama sebagai bukti. Lampirkan file versi aktif dulu."
        val active = file.active
            ?: return "File bukti belum punya versi aktif."
        val receiptOk = state.receipts.any {
            it.fileId == file.id && it.version == active.version && it.openable
        }
        return if (receiptOk) null
        else "File ${file.name} v${active.version} belum punya receipt bisa dibuka. " +
            "Penerima harus membuka file aktif dulu."
    }

    /**
     * Advance a workflow stage: current task completes (gate + lock checked),
     * next stage starts with its owner. Returns state + optional error.
     */
    fun advanceStage(
        state: TeamWorkspaceState,
        taskId: String,
        actorAccountId: String,
        actorLabel: String,
        now: Long = System.currentTimeMillis()
    ): Pair<TeamWorkspaceState, String?> {
        val task = state.tasks.firstOrNull { it.id == taskId }
            ?: return state to "Tugas tidak ditemukan."
        if (!canEdit(state, taskSurface(taskId), actorAccountId, now)) {
            val lock = activeLock(state, taskSurface(taskId), now)
            return state to "Tahap dikunci editor oleh ${lock?.holderLabel}. " +
                "Baca saja sampai kunci dilepas."
        }
        stageGateBlocker(state, task)?.let { return state to it }
        var next = changeTaskStatus(
            state, taskId, TeamTaskStatus.DONE, actorLabel, now = now
        )
        next = releaseLock(next, taskSurface(taskId), actorAccountId)
        val nextStage = next.tasks
            .filter { it.workflowId == task.workflowId && it.workflowId.isNotBlank() }
            .filter { it.stageIndex == task.stageIndex + 1 }
            .firstOrNull()
        if (nextStage != null) {
            next = upsertTask(
                next,
                nextStage.copy(
                    status = TeamTaskStatus.RUNNING,
                    handoffToAccountId = ""
                ),
                actorLabel, now
            )
            next = notify(
                next, TeamNotifKind.TASK_CHANGED,
                "Handoff workflow ${task.workflowName}: ${nextStage.stageName}",
                "Tahap berikutnya mulai, pemilik tahap ini yang melanjutkan.",
                dedupeKey = "handoff:${nextStage.id}", now = now
            )
        }
        return next to null
    }

    /** Hand a task to another Muse; history + notification, lock released. */
    /**
     * 1.9.13: handoff is pending until the recipient accepts.
     * Owner stays responsible, editor lock stays with the owner,
     * and the full packet (old owner, recipient, task/stage,
     * reason, active file, evidence, completion condition) is
     * recorded in history + audit. No silent takeover.
     */
    fun handoffTask(
        state: TeamWorkspaceState,
        taskId: String,
        toAccountId: String,
        toLabel: String,
        actorLabel: String,
        now: Long = System.currentTimeMillis(),
        reason: String = "",
        completionCondition: String = ""
    ): TeamWorkspaceState {
        val task = state.tasks.firstOrNull { it.id == taskId } ?: return state
        if (toAccountId.isBlank() || toAccountId == task.ownerAccountId) {
            return state
        }
        val activeFile = state.files.firstOrNull {
            it.id == task.evidenceFileId
        }
        val packet = HandoffPolicy.packet(
            task = task,
            fromLabel = actorLabel,
            toLabel = toLabel,
            reason = reason,
            activeFileLabel = activeFile?.let {
                "${it.name} v${it.activeVersion}"
            } ?: "",
            completionCondition = completionCondition
        )
        var next = upsertTask(
            state,
            task.copy(
                handoffToAccountId = toAccountId,
                // Pending handoff = next stage waiting, even if
                // previous stage finished. Blocker stays visible.
                status = if (task.status == TeamTaskStatus.BLOCKER) {
                    task.status
                } else {
                    TeamTaskStatus.PENDING
                },
                history = task.history + TeamHistoryEntry(
                    now, actorLabel, "Handoff menunggu penerimaan",
                    packet
                )
            ),
            actorLabel, now
        )
        next = next.copy(
            audit = next.audit + TeamHistoryEntry(
                now, actorLabel, "Handoff menunggu penerimaan", packet
            )
        )
        next = notify(
            next, TeamNotifKind.TASK_CHANGED,
            "Handoff menunggu penerimaan: ${task.title}",
            "$actorLabel → $toLabel. Pemilik lama tetap " +
                "bertanggung jawab sampai $toLabel menerima.",
            dedupeKey = "handoff-pending:$taskId:$toAccountId:$now",
            now = now, groupId = task.groupId, taskId = task.id
        )
        return next
    }

    /**
     * Recipient accepts a pending handoff: owner, editor lock, and
     * queue ownership move atomically, with a receipt in history
     * and audit. Only the named recipient can accept.
     */
    fun acceptHandoff(
        state: TeamWorkspaceState,
        taskId: String,
        accountId: String,
        accountLabel: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val task = state.tasks.firstOrNull { it.id == taskId } ?: return state
        if (task.handoffToAccountId != accountId) return state
        var next = upsertTask(
            state,
            task.copy(
                ownerAccountId = accountId,
                handoffToAccountId = "",
                status = if (task.status == TeamTaskStatus.DONE) {
                    task.status
                } else {
                    TeamTaskStatus.RUNNING
                },
                history = task.history + TeamHistoryEntry(
                    now, accountLabel, "Receipt handoff diterima",
                    "$accountLabel menerima tugas ${task.title} " +
                        "dan menjadi pemilik tahap sekarang."
                )
            ),
            accountLabel, now
        )
        next = syncTaskLockToOwner(
            next, taskId, accountId, accountLabel, now
        )
        next = next.copy(
            audit = next.audit + TeamHistoryEntry(
                now, accountLabel, "Receipt handoff diterima",
                "${task.title} → $accountLabel"
            )
        )
        return notify(
            next, TeamNotifKind.TASK_CHANGED,
            "Handoff diterima: ${task.title}",
            "$accountLabel sekarang pemilik tahap.",
            dedupeKey = "handoff-accepted:$taskId:$accountId:$now",
            now = now, groupId = task.groupId, taskId = task.id
        )
    }

    /**
     * Each Muse edits only its own stage/task (or what it is granted);
     * everything else is read-only. Human owner may edit all. Editor lock,
     * sharing permission, active decisions, and audit still apply.
     */
    fun canEditTask(
        state: TeamWorkspaceState,
        task: TeamTask,
        accountId: String,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (accountId == TEAM_OWNER_ID) return true
        val mine = task.ownerAccountId == accountId ||
            task.handoffToAccountId == accountId
        if (!mine) return false
        if (!canView(state, TeamDataCategory.TASKS, accountId)) return false
        return canEdit(state, taskSurface(task.id), accountId, now)
    }

    /** Edit a task as a specific Muse; returns state + optional refusal. */
    fun editTaskAsAccount(
        state: TeamWorkspaceState,
        edited: TeamTask,
        accountId: String,
        accountLabel: String,
        now: Long = System.currentTimeMillis()
    ): Pair<TeamWorkspaceState, String?> {
        val existing = state.tasks.firstOrNull { it.id == edited.id }
        if (existing != null && !canEditTask(state, existing, accountId, now)) {
            val lock = activeLock(state, taskSurface(existing.id), now)
            return state to when {
                lock != null && lock.holderAccountId != accountId ->
                    "Tugas dikunci editor oleh ${lock.holderLabel}; read-only untukmu."
                existing.ownerAccountId != accountId &&
                    existing.handoffToAccountId != accountId ->
                    "Ini bukan tahap/tugasmu. Bagian lain read-only; " +
                        "minta handoff atau usulkan keputusan baru."
                else -> "Izin berbagi tugas belum dibuka untuk akun ini."
            }
        }
        if (existing == null && accountId != TEAM_OWNER_ID &&
            edited.ownerAccountId != accountId
        ) {
            return state to "Muse hanya membuat tugas untuk tahapnya sendiri."
        }
        // Completing a gated stage still needs file + receipt evidence.
        if (edited.status == TeamTaskStatus.DONE &&
            existing?.status != TeamTaskStatus.DONE
        ) {
            stageGateBlocker(state, edited)?.let { return state to it }
        }
        return upsertTask(state, edited, accountLabel, now) to null
    }

    /** Big workflow changes enter as a new decision superseding the old. */
    fun proposeWorkflowChange(
        state: TeamWorkspaceState,
        groupId: String,
        title: String,
        body: String,
        supersedesDecisionId: String,
        actorLabel: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState = addDecision(
        state,
        TeamDecision(
            groupId = groupId,
            title = title,
            body = body,
            supersedesId = supersedesDecisionId,
            createdBy = actorLabel
        ),
        now
    )


    // ---- role cards + journal per Muse ----

    fun upsertRoleCard(
        state: TeamWorkspaceState,
        card: TeamRoleCard,
        actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val existing = state.roleCards.firstOrNull {
            it.accountId == card.accountId &&
                (it.groupId == card.groupId || it.groupId.isBlank() || card.groupId.isBlank())
        }
        val saved = card.copy(
            updatedAtEpochMs = now,
            journal = (existing?.journal ?: card.journal) + TeamHistoryEntry(
                now, actor, "Kartu peran diperbarui",
                "${card.name} — ${card.role}: ${card.statusText}"
            )
        )
        return state.copy(
            roleCards = if (existing == null) state.roleCards + saved
            else state.roleCards.map { if (it === existing) saved else it }
        )
    }

    /**
     * A Muse writes its own journal update on the board (not only chat).
     * Updates contradicting an active decision are flagged as conflicts.
     */
    fun addJournalUpdate(
        state: TeamWorkspaceState,
        accountId: String,
        accountLabel: String,
        role: String,
        statusText: String,
        update: String,
        now: Long = System.currentTimeMillis(),
        groupId: String = "",
        wakeStatus: String = ""
    ): TeamWorkspaceState {
        val existing = state.roleCards.firstOrNull {
            it.accountId == accountId &&
                (groupId.isBlank() || it.groupId == groupId || it.groupId.isBlank())
        }
        var next = upsertRoleCard(
            state,
            TeamRoleCard(
                accountId = accountId,
                name = accountLabel,
                role = role.ifBlank { existing?.role ?: "" },
                statusText = statusText.ifBlank { existing?.statusText ?: "" },
                lastUpdate = update,
                journal = existing?.journal ?: emptyList(),
                groupId = groupId.ifBlank { existing?.groupId ?: "" },
                wakeStatus = wakeStatus.ifBlank { existing?.wakeStatus ?: "" },
                heartbeatAtEpochMs = now
            ),
            accountLabel, now
        )
        val conflicts = chatBoardConflicts(next, update)
        conflicts.forEach { conflict ->
            next = notify(
                next, TeamNotifKind.BLOCKER,
                "Update $accountLabel bertentangan dengan keputusan aktif",
                conflict,
                dedupeKey = "journal-conflict:${conflict.hashCode()}",
                now = now
            )
        }
        return next
    }

    data class BoardUpdate(
        val role: String = "",
        val statusText: String = "",
        val result: String = "",
        val blocker: String = "",
        val handoff: String = "",
        val taskTitle: String = "",
        val workaround: String = "",
        val forwarded: String = "",
        val opener: String = "",
        val decision: String = "",
        val file: String = "",
        val reason: String = "",
        val completionCondition: String = ""
    )

    /**
     * Parse a Muse reply board update, e.g.:
     * UPDATE PAPAN: peran=Editor & Narasi; status=Review; hasil=...;
     * blocker=-; handoff=Muse 2
     */
    fun parseBoardUpdate(reply: String): BoardUpdate? {
        val line = reply.lineSequence()
            .firstOrNull { it.trim().startsWith("UPDATE PAPAN", ignoreCase = true) }
            ?: return null
        val body = line.substringAfter(':', line).trim()
        if (body.isBlank()) return null
        val fields = body.split(';').mapNotNull { part ->
            val key = part.substringBefore('=', "").trim().lowercase()
            val value = part.substringAfter('=', "").trim()
            if (key.isBlank() || value.isBlank() || value == "-") null
            else key to value
        }.toMap()
        if (fields.isEmpty()) {
            return BoardUpdate(result = body)
        }
        return BoardUpdate(
            role = fields["peran"] ?: "",
            statusText = fields["status"] ?: "",
            result = fields["hasil"] ?: fields["update"] ?: "",
            blocker = fields["blocker"] ?: "",
            handoff = fields["handoff"] ?: "",
            taskTitle = fields["tugas"] ?: "",
            workaround = fields["workaround"] ?: fields["alternatif"] ?: "",
            forwarded = fields["diteruskan"] ?: fields["info"] ?: "",
            opener = fields["pembuka"] ?: fields["menunggu"] ?: "",
            decision = fields["keputusan"] ?: "",
            file = fields["file"] ?: fields["bukti"] ?: "",
            reason = fields["alasan"] ?: "",
            completionCondition = fields["syarat"] ?:
                fields["syarat-selesai"] ?: ""
        )
    }

    fun recordApprovalUse(
        state: TeamWorkspaceState,
        approvalId: String,
        actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState = state.copy(
        approvals = state.approvals.map {
            if (it.id == approvalId) {
                it.copy(useTimestamps = (it.useTimestamps + now).takeLast(200))
            } else it
        },
        audit = state.audit + TeamHistoryEntry(
            now, actor, "Persetujuan rutin dipakai", approvalId
        )
    )
}

/** JSON codec. Schema-versioned so future sync/migration stays safe. */
object TeamWorkspaceCodec {

    /** Lenient decode outcome: valid entries kept, corrupt ones counted. */
    data class DecodeResult(val state: TeamWorkspaceState, val skippedEntries: Int)

    @Volatile
    private var lastSkippedEntries: Int = 0

    /**
     * 1.9.14: only JSON objects survive; a corrupt/non-object entry is
     * skipped and counted instead of quarantining the whole board.
     */
    private fun objects(array: JSONArray?): List<JSONObject> {
        if (array == null) return emptyList()
        val out = ArrayList<JSONObject>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i)
            if (item == null) lastSkippedEntries++ else out += item
        }
        return out
    }

    fun encode(state: TeamWorkspaceState): String {
        val root = JSONObject()
        root.put("schemaVersion", state.schemaVersion)
        root.put("migratedLegacyGroupId", state.migratedLegacyGroupId)
        root.put("processedMessageKeys", JSONArray(state.processedMessageKeys))
        root.put("boardUpdates", JSONArray().apply {
            state.boardUpdates.forEach { u ->
                put(JSONObject().apply {
                    put("id", u.id); put("groupId", u.groupId)
                    put("messageKey", u.messageKey)
                    put("senderAccountId", u.senderAccountId)
                    put("senderLabel", u.senderLabel); put("at", u.atEpochMs)
                    put("kind", u.kind); put("summary", u.summary)
                    put("confidence", u.confidence); put("applied", u.applied)
                })
            }
        })
        root.put("pendingConfirmations", JSONArray().apply {
            state.pendingConfirmations.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id); put("groupId", c.groupId)
                    put("kind", c.kind); put("title", c.title)
                    put("detail", c.detail); put("reason", c.reason)
                    put("confidence", c.confidence)
                    put("sourceMessageKey", c.sourceMessageKey)
                    put("sourceLabel", c.sourceLabel)
                    put("senderLabel", c.senderLabel)
                    put("createdAt", c.createdAtEpochMs)
                    put("taskId", c.taskId); put("taskTitle", c.taskTitle)
                    put("ownerAccountId", c.ownerAccountId)
                    put("statusName", c.statusName)
                    put("decisionTitle", c.decisionTitle)
                    put("decisionBody", c.decisionBody)
                    put("supersedesId", c.supersedesId)
                    put("role", c.role); put("roleAccountId", c.roleAccountId)
                    put("handoffToAccountId", c.handoffToAccountId)
                    put("dueAt", c.dueAtEpochMs)
                    put("evidenceText", c.evidenceText)
                })
            }
        })
        root.put("tasks", JSONArray().apply {
            state.tasks.forEach { task ->
                put(JSONObject().apply {
                    put("id", task.id); put("groupId", task.groupId)
                    put("title", task.title); put("description", task.description)
                    put("ownerAccountId", task.ownerAccountId)
                    put("dueAt", task.dueAtEpochMs); put("status", task.status.name)
                    put("evidenceText", task.evidenceText)
                    put("evidenceFileId", task.evidenceFileId)
                    put("createdBy", task.createdBy)
                    put("createdAt", task.createdAtEpochMs)
                    put("updatedAt", task.updatedAtEpochMs)
                    put("history", historyJson(task.history))
                    put("workflowId", task.workflowId)
                    put("workflowName", task.workflowName)
                    put("stageIndex", task.stageIndex)
                    put("stageName", task.stageName)
                    put("requiresFileReceipt", task.requiresFileReceipt)
                    put("handoffToAccountId", task.handoffToAccountId)
                    put("sourceMessageKey", task.sourceMessageKey)
                    put("sourceLabel", task.sourceLabel)
                    put("sourceConfidence", task.sourceConfidence)
                    put("autoExtracted", task.autoExtracted)
                    put("blockerReason", task.blockerReason)
                    put("blockerOpenerLabel", task.blockerOpenerLabel)
                    put("blockerSince", task.blockerSinceEpochMs)
                    put("workaroundText", task.workaroundText)
                    put("forwardedInfoText", task.forwardedInfoText)
                    put("escalationDue", task.escalationDueEpochMs)
                    put("escalated", task.escalated)
                })
            }
        })
        root.put("locks", JSONArray().apply {
            state.locks.forEach { lock ->
                put(JSONObject().apply {
                    put("surfaceKey", lock.surfaceKey)
                    put("holderAccountId", lock.holderAccountId)
                    put("holderLabel", lock.holderLabel)
                    put("acquiredAt", lock.acquiredAtEpochMs)
                    put("heartbeatAt", lock.heartbeatAtEpochMs)
                    put("expiresAt", lock.expiresAtEpochMs)
                })
            }
        })
        root.put("files", JSONArray().apply {
            state.files.forEach { file ->
                put(JSONObject().apply {
                    put("id", file.id); put("groupId", file.groupId)
                    put("name", file.name); put("mimeType", file.mimeType)
                    put("activeVersion", file.activeVersion)
                    put("createdBy", file.createdBy)
                    put("createdAt", file.createdAtEpochMs)
                    put("updatedAt", file.updatedAtEpochMs)
                    put("sourceMessageKey", file.sourceMessageKey)
                    put("sourceLabel", file.sourceLabel)
                    put("sourceConfidence", file.sourceConfidence)
                    put("autoExtracted", file.autoExtracted)
                    put("versions", JSONArray().apply {
                        file.versions.forEach { v ->
                            put(JSONObject().apply {
                                put("version", v.version); put("sha256", v.sha256)
                                put("sizeBytes", v.sizeBytes)
                                put("storage", v.storage.name)
                                put("localPath", v.localPath)
                                put("driveUri", v.driveUri)
                                put("uploadedBy", v.uploadedBy)
                                put("uploadedAt", v.uploadedAtEpochMs)
                                put("superseded", v.superseded)
                                put("note", v.note)
                            })
                        }
                    })
                })
            }
        })
        root.put("receipts", JSONArray().apply {
            state.receipts.forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id); put("fileId", r.fileId)
                    put("fileName", r.fileName); put("version", r.version)
                    put("sha256", r.sha256); put("sizeBytes", r.sizeBytes)
                    put("senderLabel", r.senderLabel)
                    put("recipientAccountId", r.recipientAccountId)
                    put("recipientLabel", r.recipientLabel)
                    put("at", r.atEpochMs); put("openable", r.openable)
                    put("detail", r.detail)
                })
            }
        })
        root.put("decisions", JSONArray().apply {
            state.decisions.forEach { d ->
                put(JSONObject().apply {
                    put("id", d.id); put("groupId", d.groupId)
                    put("title", d.title); put("body", d.body)
                    put("status", d.status.name)
                    put("supersedesId", d.supersedesId)
                    put("supersededById", d.supersededById)
                    put("createdBy", d.createdBy)
                    put("createdAt", d.createdAtEpochMs)
                    put("sourceMessageKey", d.sourceMessageKey)
                    put("sourceLabel", d.sourceLabel)
                    put("sourceConfidence", d.sourceConfidence)
                    put("autoExtracted", d.autoExtracted)
                })
            }
        })
        root.put("permissions", JSONArray().apply {
            state.permissions.forEach { p ->
                put(JSONObject().apply {
                    put("category", p.category.name)
                    put("memberAccountId", p.memberAccountId)
                    put("allowed", p.allowed)
                    put("updatedBy", p.updatedBy)
                    put("updatedAt", p.updatedAtEpochMs)
                })
            }
        })
        root.put("approvals", JSONArray().apply {
            state.approvals.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id); put("title", a.title)
                    put("taskKind", a.taskKind); put("groupId", a.groupId)
                    put("accountId", a.accountId)
                    put("connectorId", a.connectorId)
                    put("maxUsesPerDay", a.maxUsesPerDay)
                    put("expiresAt", a.expiresAtEpochMs)
                    put("grantedBy", a.grantedBy)
                    put("grantedAt", a.grantedAtEpochMs)
                    put("revoked", a.revoked)
                    put("useTimestamps", JSONArray(a.useTimestamps))
                })
            }
        })
        root.put("notifications", JSONArray().apply {
            state.notifications.forEach { n ->
                put(JSONObject().apply {
                    put("id", n.id); put("kind", n.kind.name)
                    put("title", n.title); put("body", n.body)
                    put("at", n.atEpochMs); put("read", n.read)
                    put("dedupeKey", n.dedupeKey)
                    put("groupId", n.groupId); put("taskId", n.taskId)
                })
            }
        })
        root.put("connectors", JSONArray().apply {
            state.connectors.forEach { put(ConnectorCodec.encodeConnector(it)) }
        })
        root.put("connectorReceipts", JSONArray().apply {
            state.connectorReceipts.forEach { put(ConnectorCodec.encodeReceipt(it)) }
        })
        root.put("connectorPermissions", JSONArray().apply {
            state.connectorPermissions.forEach { put(ConnectorCodec.encodePermission(it)) }
        })
        root.put("roleCards", JSONArray().apply {
            state.roleCards.forEach { card ->
                put(JSONObject().apply {
                    put("accountId", card.accountId)
                    put("name", card.name)
                    put("role", card.role)
                    put("statusText", card.statusText)
                    put("lastUpdate", card.lastUpdate)
                    put("updatedAt", card.updatedAtEpochMs)
                    put("journal", historyJson(card.journal))
                    put("groupId", card.groupId)
                    put("wakeStatus", card.wakeStatus)
                    put("heartbeatAt", card.heartbeatAtEpochMs)
                })
            }
        })
        root.put("outbox", JSONArray().apply { state.outbox.forEach { e -> put(JSONObject().apply {
            put("messageId",e.messageId); put("groupId",e.groupId); put("rootMessageId",e.rootMessageId)
            put("senderAccountId",e.senderAccountId); put("senderLabel",e.senderLabel)
            put("recipientAccountId",e.recipientAccountId); put("recipientLabel",e.recipientLabel)
            put("text",e.text); put("status",e.status.name); put("attempts",e.attempts)
            put("createdAt",e.createdAtEpochMs); put("updatedAt",e.updatedAtEpochMs)
            put("nextRetryAt",e.nextRetryAtEpochMs); put("lastError",e.lastError); put("relayDepth",e.relayDepth)
        }) } })
        root.put("messageReceipts", JSONArray().apply { state.messageReceipts.forEach { r -> put(JSONObject().apply {
            put("id",r.id); put("messageId",r.messageId); put("groupId",r.groupId)
            put("senderLabel",r.senderLabel); put("recipientAccountId",r.recipientAccountId)
            put("recipientLabel",r.recipientLabel); put("at",r.atEpochMs); put("detail",r.detail)
        }) } })
        root.put("wakeEvents", JSONArray().apply { state.wakeEvents.forEach { w -> put(JSONObject().apply {
            put("groupId",w.groupId); put("senderAccountId",w.senderAccountId)
            put("targetAccountId",w.targetAccountId); put("at",w.atEpochMs)
        }) } })
        root.put("heldWakes", JSONArray().apply { state.heldWakes.forEach { h -> put(JSONObject().apply {
            put("id",h.id); put("groupId",h.groupId); put("senderAccountId",h.senderAccountId)
            put("senderLabel",h.senderLabel); put("targetAccountId",h.targetAccountId)
            put("targetLabel",h.targetLabel); put("messageId",h.messageId); put("text",h.text)
            put("rootMessageId",h.rootMessageId); put("relayDepth",h.relayDepth)
            put("reason",h.reason); put("heldAt",h.heldAtEpochMs); put("releaseAt",h.releaseAtEpochMs)
        }) } })
        root.put("digestEntries", JSONArray().apply { state.digestEntries.forEach { d -> put(JSONObject().apply {
            put("id",d.id); put("groupId",d.groupId); put("kind",d.kind); put("title",d.title)
            put("body",d.body); put("at",d.atEpochMs); put("dedupeKey",d.dedupeKey)
        }) } })
        root.put("lastDigestAt", state.lastDigestAtEpochMs)
        root.put("importedSkills", JSONArray().apply {
            state.importedSkills.forEach { put(SkillCodec.encode(it)) }
        })
        root.put("networkLinks", JSONArray().apply {
            state.networkLinks.forEach { put(NetworkCodec.encode(it)) }
        })
        root.put("networkOptInGroups", JSONArray(state.networkOptInGroups))
        root.put("audit", historyJson(state.audit))
        return root.toString()
    }

    private fun historyJson(entries: List<TeamHistoryEntry>): JSONArray =
        JSONArray().apply {
            entries.forEach { e ->
                put(JSONObject().apply {
                    put("at", e.atEpochMs); put("actor", e.actor)
                    put("action", e.action); put("detail", e.detail)
                })
            }
        }

    private fun parseHistory(array: JSONArray?): List<TeamHistoryEntry> {
        if (array == null) return emptyList()
        return objects(array).map { o ->
            TeamHistoryEntry(
                o.optLong("at"), o.optString("actor"),
                o.optString("action"), o.optString("detail")
            )
        }
    }

    fun decode(raw: String): TeamWorkspaceState = decodeLenient(raw).state

    fun decodeLenient(raw: String): DecodeResult {
        lastSkippedEntries = 0
        val root = JSONObject(raw)
        // Migration hook: unknown older schemas decode leniently field by field.
        val tasks = root.optJSONArray("tasks")?.let { array ->
            objects(array).map { o ->
                TeamTask(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    groupId = o.optString("groupId"),
                    title = o.optString("title"),
                    description = o.optString("description"),
                    ownerAccountId = o.optString("ownerAccountId"),
                    dueAtEpochMs = o.optLong("dueAt"),
                    status = TeamTaskStatus.fromName(o.optString("status")),
                    evidenceText = o.optString("evidenceText"),
                    evidenceFileId = o.optString("evidenceFileId"),
                    createdBy = o.optString("createdBy", TEAM_OWNER_LABEL),
                    createdAtEpochMs = o.optLong("createdAt"),
                    updatedAtEpochMs = o.optLong("updatedAt"),
                    history = parseHistory(o.optJSONArray("history")),
                    workflowId = o.optString("workflowId"),
                    workflowName = o.optString("workflowName"),
                    stageIndex = o.optInt("stageIndex"),
                    stageName = o.optString("stageName"),
                    requiresFileReceipt = o.optBoolean("requiresFileReceipt"),
                    handoffToAccountId = o.optString("handoffToAccountId"),
                    sourceMessageKey = o.optString("sourceMessageKey"),
                    sourceLabel = o.optString("sourceLabel"),
                    sourceConfidence = o.optInt("sourceConfidence"),
                    autoExtracted = o.optBoolean("autoExtracted"),
                    blockerReason = o.optString("blockerReason"),
                    blockerOpenerLabel = o.optString("blockerOpenerLabel"),
                    blockerSinceEpochMs = o.optLong("blockerSince"),
                    workaroundText = o.optString("workaroundText"),
                    forwardedInfoText = o.optString("forwardedInfoText"),
                    escalationDueEpochMs = o.optLong("escalationDue"),
                    escalated = o.optBoolean("escalated")
                )
            }
        } ?: emptyList()
        val locks = root.optJSONArray("locks")?.let { array ->
            objects(array).map { o ->
                EditorLock(
                    o.optString("surfaceKey"), o.optString("holderAccountId"),
                    o.optString("holderLabel"), o.optLong("acquiredAt"),
                    o.optLong("heartbeatAt"), o.optLong("expiresAt")
                )
            }
        } ?: emptyList()
        val files = root.optJSONArray("files")?.let { array ->
            objects(array).map { o ->
                val versions = o.optJSONArray("versions")?.let { va ->
                    objects(va).mapIndexed { j, v ->
                        TeamFileVersion(
                            version = v.optInt("version", j + 1),
                            sha256 = v.optString("sha256"),
                            sizeBytes = v.optLong("sizeBytes"),
                            storage = runCatching {
                                TeamFileStorage.valueOf(v.optString("storage"))
                            }.getOrDefault(TeamFileStorage.LOCAL),
                            localPath = v.optString("localPath"),
                            driveUri = v.optString("driveUri"),
                            uploadedBy = v.optString("uploadedBy", TEAM_OWNER_LABEL),
                            uploadedAtEpochMs = v.optLong("uploadedAt"),
                            superseded = v.optBoolean("superseded"),
                            note = v.optString("note")
                        )
                    }
                } ?: emptyList()
                TeamFile(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    groupId = o.optString("groupId"),
                    name = o.optString("name"),
                    mimeType = o.optString("mimeType", "application/octet-stream"),
                    activeVersion = o.optInt("activeVersion", 1),
                    versions = versions,
                    createdBy = o.optString("createdBy", TEAM_OWNER_LABEL),
                    createdAtEpochMs = o.optLong("createdAt"),
                    updatedAtEpochMs = o.optLong("updatedAt"),
                    sourceMessageKey = o.optString("sourceMessageKey"),
                    sourceLabel = o.optString("sourceLabel"),
                    sourceConfidence = o.optInt("sourceConfidence"),
                    autoExtracted = o.optBoolean("autoExtracted")
                )
            }
        } ?: emptyList()
        val receipts = root.optJSONArray("receipts")?.let { array ->
            objects(array).map { o ->
                FileReceipt(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    fileId = o.optString("fileId"),
                    fileName = o.optString("fileName"),
                    version = o.optInt("version"),
                    sha256 = o.optString("sha256"),
                    sizeBytes = o.optLong("sizeBytes"),
                    senderLabel = o.optString("senderLabel"),
                    recipientAccountId = o.optString("recipientAccountId"),
                    recipientLabel = o.optString("recipientLabel"),
                    atEpochMs = o.optLong("at"),
                    openable = o.optBoolean("openable"),
                    detail = o.optString("detail")
                )
            }
        } ?: emptyList()
        val decisions = root.optJSONArray("decisions")?.let { array ->
            objects(array).map { o ->
                TeamDecision(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    groupId = o.optString("groupId"),
                    title = o.optString("title"),
                    body = o.optString("body"),
                    status = runCatching {
                        TeamDecisionStatus.valueOf(o.optString("status"))
                    }.getOrDefault(TeamDecisionStatus.ACTIVE),
                    supersedesId = o.optString("supersedesId"),
                    supersededById = o.optString("supersededById"),
                    createdBy = o.optString("createdBy", TEAM_OWNER_LABEL),
                    createdAtEpochMs = o.optLong("createdAt"),
                    sourceMessageKey = o.optString("sourceMessageKey"),
                    sourceLabel = o.optString("sourceLabel"),
                    sourceConfidence = o.optInt("sourceConfidence"),
                    autoExtracted = o.optBoolean("autoExtracted")
                )
            }
        } ?: emptyList()
        val permissions = root.optJSONArray("permissions")?.let { array ->
            objects(array).map { o ->
                SharePermission(
                    category = runCatching {
                        TeamDataCategory.valueOf(o.optString("category"))
                    }.getOrDefault(TeamDataCategory.ANALYTICS),
                    memberAccountId = o.optString("memberAccountId"),
                    allowed = o.optBoolean("allowed"),
                    updatedBy = o.optString("updatedBy", TEAM_OWNER_LABEL),
                    updatedAtEpochMs = o.optLong("updatedAt")
                )
            }
        } ?: emptyList()
        val approvals = root.optJSONArray("approvals")?.let { array ->
            objects(array).map { o ->
                val uses = o.optJSONArray("useTimestamps")?.let { ua ->
                    List(ua.length()) { j -> ua.optLong(j) }
                } ?: emptyList()
                RoutineApproval(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    title = o.optString("title"),
                    taskKind = o.optString("taskKind"),
                    groupId = o.optString("groupId"),
                    accountId = o.optString("accountId", TEAM_ALL_MEMBERS),
                    connectorId = o.optString("connectorId"),
                    maxUsesPerDay = o.optInt("maxUsesPerDay"),
                    expiresAtEpochMs = o.optLong("expiresAt"),
                    grantedBy = o.optString("grantedBy", TEAM_OWNER_LABEL),
                    grantedAtEpochMs = o.optLong("grantedAt"),
                    revoked = o.optBoolean("revoked"),
                    useTimestamps = uses
                )
            }
        } ?: emptyList()
        val notifications = root.optJSONArray("notifications")?.let { array ->
            objects(array).map { o ->
                TeamNotification(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    kind = runCatching {
                        TeamNotifKind.valueOf(o.optString("kind"))
                    }.getOrDefault(TeamNotifKind.TASK_CHANGED),
                    title = o.optString("title"),
                    body = o.optString("body"),
                    atEpochMs = o.optLong("at"),
                    read = o.optBoolean("read"),
                    dedupeKey = o.optString("dedupeKey"),
                    groupId = o.optString("groupId"),
                    taskId = o.optString("taskId")
                )
            }
        } ?: emptyList()
        val decodedState = TeamWorkspaceState(
            schemaVersion = TeamWorkspaceState.CURRENT_SCHEMA,
            tasks = tasks, locks = locks, files = files, receipts = receipts,
            decisions = decisions, permissions = permissions,
            approvals = approvals, notifications = notifications,
            connectors = root.optJSONArray("connectors")?.let { array ->
                objects(array).mapNotNull { runCatching { ConnectorCodec.decodeConnector(it) }.getOrElse { lastSkippedEntries++; null } }.filterNot { ConnectorLogic.isRemovedDriveConnector(it) }
            } ?: emptyList(),
            connectorReceipts = root.optJSONArray("connectorReceipts")?.let { array ->
                objects(array).mapNotNull { runCatching { ConnectorCodec.decodeReceipt(it) }.getOrElse { lastSkippedEntries++; null } }
            } ?: emptyList(),
            connectorPermissions = root.optJSONArray("connectorPermissions")?.let { array ->
                objects(array).mapNotNull { runCatching { ConnectorCodec.decodePermission(it) }.getOrElse { lastSkippedEntries++; null } }
            } ?: emptyList(),
            roleCards = root.optJSONArray("roleCards")?.let { array ->
                objects(array).map { o ->
                    TeamRoleCard(
                        accountId = o.optString("accountId"),
                        name = o.optString("name"),
                        role = o.optString("role"),
                        statusText = o.optString("statusText"),
                        lastUpdate = o.optString("lastUpdate"),
                        updatedAtEpochMs = o.optLong("updatedAt"),
                        journal = parseHistory(o.optJSONArray("journal")),
                        groupId = o.optString("groupId"),
                        wakeStatus = o.optString("wakeStatus"),
                        heartbeatAtEpochMs = o.optLong("heartbeatAt")
                    )
                }
            } ?: emptyList(),
            audit = parseHistory(root.optJSONArray("audit")),
            // Legacy driveFolderUri/driveFolderName keys are ignored on
            // purpose: the Google Drive connector was removed in 1.9.1.
            boardUpdates = root.optJSONArray("boardUpdates")?.let { array ->
                objects(array).map { o ->
                    BoardSourceUpdate(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                        groupId = o.optString("groupId"),
                        messageKey = o.optString("messageKey"),
                        senderAccountId = o.optString("senderAccountId"),
                        senderLabel = o.optString("senderLabel"),
                        atEpochMs = o.optLong("at"),
                        kind = o.optString("kind"),
                        summary = o.optString("summary"),
                        confidence = o.optInt("confidence"),
                        applied = o.optBoolean("applied", true)
                    )
                }
            } ?: emptyList(),
            pendingConfirmations = root.optJSONArray("pendingConfirmations")?.let { array ->
                objects(array).map { o ->
                    PendingBoardConfirmation(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                        groupId = o.optString("groupId"),
                        kind = o.optString("kind"),
                        title = o.optString("title"),
                        detail = o.optString("detail"),
                        reason = o.optString("reason"),
                        confidence = o.optInt("confidence"),
                        sourceMessageKey = o.optString("sourceMessageKey"),
                        sourceLabel = o.optString("sourceLabel"),
                        senderLabel = o.optString("senderLabel"),
                        createdAtEpochMs = o.optLong("createdAt"),
                        taskId = o.optString("taskId"),
                        taskTitle = o.optString("taskTitle"),
                        ownerAccountId = o.optString("ownerAccountId"),
                        statusName = o.optString("statusName"),
                        decisionTitle = o.optString("decisionTitle"),
                        decisionBody = o.optString("decisionBody"),
                        supersedesId = o.optString("supersedesId"),
                        role = o.optString("role"),
                        roleAccountId = o.optString("roleAccountId"),
                        handoffToAccountId = o.optString("handoffToAccountId"),
                        dueAtEpochMs = o.optLong("dueAt"),
                        evidenceText = o.optString("evidenceText")
                    )
                }
            } ?: emptyList(),
            processedMessageKeys = root.optJSONArray("processedMessageKeys")?.let { array ->
                List(array.length()) { i -> array.optString(i) }
                    .filter { it.isNotBlank() }
            } ?: emptyList(),
            migratedLegacyGroupId = root.optString("migratedLegacyGroupId"),
            outbox = root.optJSONArray("outbox")?.let { array -> objects(array).map { o ->
                OutboxEntry(o.optString("messageId").ifBlank{UUID.randomUUID().toString()},o.optString("groupId"),o.optLong("rootMessageId"),
                o.optString("senderAccountId"),o.optString("senderLabel"),o.optString("recipientAccountId"),o.optString("recipientLabel"),
                o.optString("text"),OutboxStatus.fromName(o.optString("status")),o.optInt("attempts"),o.optLong("createdAt"),
                o.optLong("updatedAt"),o.optLong("nextRetryAt"),o.optString("lastError"),o.optInt("relayDepth")) } } ?: emptyList(),
            messageReceipts = root.optJSONArray("messageReceipts")?.let { array -> objects(array).map { o ->
                MessageReceipt(o.optString("id").ifBlank{UUID.randomUUID().toString()},o.optString("messageId"),o.optString("groupId"),
                o.optString("senderLabel"),o.optString("recipientAccountId"),o.optString("recipientLabel"),o.optLong("at"),o.optString("detail")) } } ?: emptyList(),
            wakeEvents = root.optJSONArray("wakeEvents")?.let { array -> objects(array).map { o ->
                WakeEvent(o.optString("groupId"),o.optString("senderAccountId"),o.optString("targetAccountId"),o.optLong("at")) } } ?: emptyList(),
            heldWakes = root.optJSONArray("heldWakes")?.let { array -> objects(array).map { o ->
                HeldWake(o.optString("id").ifBlank{UUID.randomUUID().toString()},o.optString("groupId"),o.optString("senderAccountId"),
                o.optString("senderLabel"),o.optString("targetAccountId"),o.optString("targetLabel"),o.optString("messageId"),
                o.optString("text"),o.optLong("rootMessageId"),o.optInt("relayDepth"),o.optString("reason"),o.optLong("heldAt"),o.optLong("releaseAt")) } } ?: emptyList(),
            digestEntries = root.optJSONArray("digestEntries")?.let { array -> objects(array).map { o ->
                DigestEntry(o.optString("id").ifBlank{UUID.randomUUID().toString()},o.optString("groupId"),o.optString("kind"),
                o.optString("title"),o.optString("body"),o.optLong("at"),o.optString("dedupeKey")) } } ?: emptyList(),
            lastDigestAtEpochMs = root.optLong("lastDigestAt"),
            importedSkills = root.optJSONArray("importedSkills")?.let { array ->
                objects(array).mapNotNull { runCatching { SkillCodec.decode(it) }.getOrElse { lastSkippedEntries++; null } }
            } ?: emptyList(),
            networkLinks = root.optJSONArray("networkLinks")?.let { array ->
                objects(array).mapNotNull { runCatching { NetworkCodec.decode(it) }.getOrElse { lastSkippedEntries++; null } }
            } ?: emptyList(),
            networkOptInGroups = root.optJSONArray("networkOptInGroups")
                ?.let { array ->
                    List(array.length()) { array.optString(it) }
                        .filter { it.isNotBlank() }
                } ?: emptyList()
        )
        return DecodeResult(decodedState, lastSkippedEntries)
    }
}
