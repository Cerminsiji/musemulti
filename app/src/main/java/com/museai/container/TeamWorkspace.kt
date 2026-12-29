package com.museai.container

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Muse Multi Team Workspace — model + pure logic.
 *
 * Local-first: state lives on this device for the Muse accounts inside
 * Warkop Muse. The shared folder is the owner's Google Drive folder picked
 * through the Storage Access Framework ("Satu Meja" connector): one table,
 * everything in the middle, no hidden versions in separate drawers.
 * No third-party backend, no Google password, no stored credentials.
 */

const val TEAM_OWNER_ID = "owner"
const val TEAM_OWNER_LABEL = "Anda (pemilik)"
const val TEAM_ALL_MEMBERS = "*"
const val TEAM_LOCK_TTL_MS = 5 * 60 * 1000L
const val TEAM_MAX_FILE_BYTES = 100L * 1024 * 1024

enum class TeamTaskStatus(val label: String) {
    QUEUE("Antre"),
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
    val handoffToAccountId: String = ""
)

/** Role card + journal per Muse on the Satu Meja board. */
data class TeamRoleCard(
    val accountId: String,
    val name: String,
    val role: String = "",
    val statusText: String = "",
    val lastUpdate: String = "",
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val journal: List<TeamHistoryEntry> = emptyList()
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

enum class TeamFileStorage { LOCAL, DRIVE }

data class TeamFileVersion(
    val version: Int,
    val sha256: String,
    val sizeBytes: Long,
    val storage: TeamFileStorage,
    /** App-private content-addressed copy (also the offline cache). */
    val localPath: String = "",
    /** SAF document URI inside the Satu Meja Drive folder. */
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
    val updatedAtEpochMs: Long = System.currentTimeMillis()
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
    val createdAtEpochMs: Long = System.currentTimeMillis()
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
    CONNECTOR_CHANGED("Konektor terhubung/terputus")
}

data class TeamNotification(
    val id: String = UUID.randomUUID().toString(),
    val kind: TeamNotifKind,
    val title: String,
    val body: String = "",
    val atEpochMs: Long = System.currentTimeMillis(),
    val read: Boolean = false,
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
    /** Satu Meja: SAF tree URI of the shared Google Drive folder. */
    val driveFolderUri: String = "",
    val driveFolderName: String = ""
) {
    companion object { const val CURRENT_SCHEMA = 1 }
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
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        if (dedupeKey.isNotBlank()) {
            val duplicate = state.notifications.any {
                it.dedupeKey == dedupeKey && !it.read &&
                    now - it.atEpochMs < 10 * 60 * 1000L
            }
            if (duplicate) return state
        }
        val notif = TeamNotification(
            kind = kind, title = title, body = body,
            atEpochMs = now, dedupeKey = dedupeKey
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
            history = (existing?.history ?: task.history) + entry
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
            next = notify(
                next, TeamNotifKind.BLOCKER,
                "Blocker: ${task.title}", saved.description,
                dedupeKey = "blocker:${task.id}", now = now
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
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val existing = fileId?.let { id -> state.files.firstOrNull { it.id == id } }
        return if (existing == null) {
            val file = TeamFile(
                groupId = groupId, name = name, mimeType = mimeType,
                activeVersion = 1,
                versions = listOf(version.copy(version = 1, superseded = false)),
                createdBy = actor, createdAtEpochMs = now, updatedAtEpochMs = now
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


    // ---- Satu Meja board: single source of truth for group prompts ----

    /**
     * Relevant active-board summary for one account, respecting sharing
     * permissions. Chat is discussion; this board is the truth.
     */
    fun boardSummary(
        state: TeamWorkspaceState,
        groupId: String,
        accountId: String,
        accountLabels: Map<String, String> = emptyMap(),
        maxItems: Int = 12
    ): String {
        fun label(id: String): String = when {
            id == TEAM_OWNER_ID -> TEAM_OWNER_LABEL
            id.isBlank() -> "belum ada pemilik"
            else -> accountLabels[id] ?: id
        }
        val lines = mutableListOf<String>()
        lines += "PAPAN SATU MEJA (sumber kebenaran kerja tim). " +
            "Chat hanya diskusi/pemicu; tugas, pemilik, status, file versi aktif, " +
            "keputusan terakhir, dan bukti selesai dibaca dari papan ini. " +
            "Bila chat bertentangan dengan papan/keputusan aktif, papan menang " +
            "dan konfliknya ditandai untuk pemilik."

        if (canView(state, TeamDataCategory.DECISIONS, accountId)) {
            val decisions = activeDecisions(state)
                .filter { it.groupId.isBlank() || it.groupId == groupId }
                .take(maxItems)
            if (decisions.isNotEmpty()) {
                lines += "Keputusan berlaku:"
                decisions.forEach { lines += "- ${it.title}: ${it.body.take(200)}" }
            }
        }
        if (canView(state, TeamDataCategory.TASKS, accountId)) {
            val tasks = state.tasks
                .filter { it.groupId.isBlank() || it.groupId == groupId }
                .sortedWith(
                    compareBy<TeamTask> { it.status == TeamTaskStatus.DONE }
                        .thenByDescending { it.updatedAtEpochMs }
                )
                .take(maxItems)
            if (tasks.isNotEmpty()) {
                lines += "Tugas di papan:"
                tasks.forEach { task ->
                    val lock = activeLock(state, taskSurface(task.id))
                    lines += "- [${task.status.label}] ${task.title} " +
                        "(pemilik: ${label(task.ownerAccountId)}" +
                        (if (task.dueAtEpochMs > 0) ", tenggat: ${task.dueAtEpochMs}" else "") +
                        (if (lock != null) ", dikunci editor: ${lock.holderLabel}" else "") +
                        (if (task.evidenceText.isNotBlank())
                            ", bukti: ${task.evidenceText.take(120)}" else "") + ")"
                }
            }
        }
        if (canView(state, TeamDataCategory.FILES, accountId)) {
            val files = state.files
                .filter { it.groupId.isBlank() || it.groupId == groupId }
                .take(maxItems)
            if (files.isNotEmpty()) {
                lines += "File bersama (versi aktif tunggal):"
                files.forEach { file ->
                    lines += "- ${file.name} v${file.activeVersion} " +
                        "(${file.active?.storage?.name ?: "?"}, " +
                        "oleh ${file.active?.uploadedBy ?: "-"})"
                }
            }
        }
        val myTasks = state.tasks.filter {
            it.ownerAccountId == accountId || it.handoffToAccountId == accountId
        }.filter { it.status != TeamTaskStatus.DONE }
        if (myTasks.isNotEmpty()) {
            lines += "Tahap/tugas milikmu (boleh kamu edit, tunduk kunci editor):"
            myTasks.take(maxItems).forEach { task ->
                val gate = stageGateBlocker(state, task)
                lines += "- ${task.title} [${task.status.label}]" +
                    (if (task.stageName.isNotBlank()) " tahap ${task.stageName}" else "") +
                    (if (gate != null) "; bukti yang harus diserahkan: $gate"
                     else "; bukti selesai: isi bukti/file di papan") +
                    ". Bagian Muse lain read-only; perubahan workflow besar " +
                    "usulkan sebagai keputusan baru yang menggantikan lama."
            }
        }
        if (state.roleCards.isNotEmpty()) {
            lines += "Kartu peran tim:"
            state.roleCards.take(maxItems).forEach { card ->
                lines += "- ${card.name} (${card.role.ifBlank { "peran belum diisi" }}): " +
                    "${card.statusText} — update terakhir: ${card.lastUpdate.take(160)}"
            }
        }
        lines += "Setelah bekerja, perbarui kartu peranmu di papan dengan satu baris: " +
            "UPDATE PAPAN: peran=<peranmu>; status=<status>; hasil=<hasil + file/receipt>; " +
            "blocker=<blocker atau ->; handoff=<Muse berikutnya atau ->. " +
            "Update di papan, bukan hanya chat."
        val connectors = ConnectorLogic.registry(state)
            .filter { ConnectorLogic.canUseConnector(state, it.id, accountId) }
            .take(maxItems)
        if (connectors.isNotEmpty()) {
            lines += "Rak Konektor yang boleh kamu pakai:"
            connectors.forEach {
                lines += "- ${it.name} (${it.provider}): ${it.status.label}"
            }
        }
        if (lines.size == 1) {
            lines += "Papan kosong atau izin berbagi untuk akun ini belum dibuka pemilik."
        }
        return lines.joinToString("\n").take(6000)
    }

    /**
     * Heuristic chat-vs-board conflict flags for the owner. The board wins;
     * conflicts are surfaced, never silently applied from chat.
     */
    fun chatBoardConflicts(
        state: TeamWorkspaceState,
        text: String
    ): List<String> {
        val normalized = text.lowercase()
        val conflicts = mutableListOf<String>()
        state.decisions
            .filter { it.status != TeamDecisionStatus.ACTIVE }
            .forEach { decision ->
                val title = decision.title.lowercase().trim()
                if (title.length >= 8 && normalized.contains(title)) {
                    conflicts += "Chat menyebut keputusan “${decision.title}” yang " +
                        "sudah ${decision.status.label.lowercase()}; keputusan aktif di papan menang."
                }
            }
        val claimsDone = listOf("sudah selesai", "telah selesai", "done", "beres")
            .any { normalized.contains(it) }
        if (claimsDone) {
            state.tasks
                .filter { it.status != TeamTaskStatus.DONE }
                .forEach { task ->
                    val title = task.title.lowercase().trim()
                    if (title.length >= 8 && normalized.contains(title)) {
                        conflicts += "Chat mengklaim tugas “${task.title}” selesai, " +
                            "tetapi papan menunjukkan status ${task.status.label}."
                    }
                }
        }
        val versionClaim = Regex("""\bv(\d+)\b""").find(normalized)
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (versionClaim != null) {
            state.files.forEach { file ->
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
    fun handoffTask(
        state: TeamWorkspaceState,
        taskId: String,
        toAccountId: String,
        toLabel: String,
        actorLabel: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val task = state.tasks.firstOrNull { it.id == taskId } ?: return state
        var next = upsertTask(
            state,
            task.copy(
                ownerAccountId = toAccountId,
                handoffToAccountId = toAccountId,
                status = if (task.status == TeamTaskStatus.DONE) task.status
                else TeamTaskStatus.RUNNING
            ),
            actorLabel, now
        )
        next = next.copy(
            locks = next.locks.filterNot { it.surfaceKey == taskSurface(taskId) },
            audit = next.audit + TeamHistoryEntry(
                now, actorLabel, "Handoff tugas",
                "${task.title} → $toLabel"
            )
        )
        next = notify(
            next, TeamNotifKind.TASK_CHANGED,
            "Handoff: ${task.title}", "Dilanjutkan oleh $toLabel",
            dedupeKey = "handoff-task:$taskId:$toAccountId:$now", now = now
        )
        return next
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
        val existing = state.roleCards.firstOrNull { it.accountId == card.accountId }
        val saved = card.copy(
            updatedAtEpochMs = now,
            journal = (existing?.journal ?: card.journal) + TeamHistoryEntry(
                now, actor, "Kartu peran diperbarui",
                "${card.name} — ${card.role}: ${card.statusText}"
            )
        )
        return state.copy(
            roleCards = if (existing == null) state.roleCards + saved
            else state.roleCards.map { if (it.accountId == card.accountId) saved else it }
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
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val existing = state.roleCards.firstOrNull { it.accountId == accountId }
        var next = upsertRoleCard(
            state,
            TeamRoleCard(
                accountId = accountId,
                name = accountLabel,
                role = role.ifBlank { existing?.role ?: "" },
                statusText = statusText.ifBlank { existing?.statusText ?: "" },
                lastUpdate = update,
                journal = existing?.journal ?: emptyList()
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
        val handoff: String = ""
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
            handoff = fields["handoff"] ?: ""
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

    fun encode(state: TeamWorkspaceState): String {
        val root = JSONObject()
        root.put("schemaVersion", state.schemaVersion)
        root.put("driveFolderUri", state.driveFolderUri)
        root.put("driveFolderName", state.driveFolderName)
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
                })
            }
        })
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
        return List(array.length()) { i ->
            val o = array.getJSONObject(i)
            TeamHistoryEntry(
                o.optLong("at"), o.optString("actor"),
                o.optString("action"), o.optString("detail")
            )
        }
    }

    fun decode(raw: String): TeamWorkspaceState {
        val root = JSONObject(raw)
        // Migration hook: unknown older schemas decode leniently field by field.
        val tasks = root.optJSONArray("tasks")?.let { array ->
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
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
                    handoffToAccountId = o.optString("handoffToAccountId")
                )
            }
        } ?: emptyList()
        val locks = root.optJSONArray("locks")?.let { array ->
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
                EditorLock(
                    o.optString("surfaceKey"), o.optString("holderAccountId"),
                    o.optString("holderLabel"), o.optLong("acquiredAt"),
                    o.optLong("heartbeatAt"), o.optLong("expiresAt")
                )
            }
        } ?: emptyList()
        val files = root.optJSONArray("files")?.let { array ->
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
                val versions = o.optJSONArray("versions")?.let { va ->
                    List(va.length()) { j ->
                        val v = va.getJSONObject(j)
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
                    updatedAtEpochMs = o.optLong("updatedAt")
                )
            }
        } ?: emptyList()
        val receipts = root.optJSONArray("receipts")?.let { array ->
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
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
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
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
                    createdAtEpochMs = o.optLong("createdAt")
                )
            }
        } ?: emptyList()
        val permissions = root.optJSONArray("permissions")?.let { array ->
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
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
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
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
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
                TeamNotification(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    kind = runCatching {
                        TeamNotifKind.valueOf(o.optString("kind"))
                    }.getOrDefault(TeamNotifKind.TASK_CHANGED),
                    title = o.optString("title"),
                    body = o.optString("body"),
                    atEpochMs = o.optLong("at"),
                    read = o.optBoolean("read"),
                    dedupeKey = o.optString("dedupeKey")
                )
            }
        } ?: emptyList()
        return TeamWorkspaceState(
            schemaVersion = TeamWorkspaceState.CURRENT_SCHEMA,
            tasks = tasks, locks = locks, files = files, receipts = receipts,
            decisions = decisions, permissions = permissions,
            approvals = approvals, notifications = notifications,
            connectors = root.optJSONArray("connectors")?.let { array ->
                List(array.length()) { i ->
                    ConnectorCodec.decodeConnector(array.getJSONObject(i))
                }
            } ?: emptyList(),
            connectorReceipts = root.optJSONArray("connectorReceipts")?.let { array ->
                List(array.length()) { i ->
                    ConnectorCodec.decodeReceipt(array.getJSONObject(i))
                }
            } ?: emptyList(),
            connectorPermissions = root.optJSONArray("connectorPermissions")?.let { array ->
                List(array.length()) { i ->
                    ConnectorCodec.decodePermission(array.getJSONObject(i))
                }
            } ?: emptyList(),
            roleCards = root.optJSONArray("roleCards")?.let { array ->
                List(array.length()) { i ->
                    val o = array.getJSONObject(i)
                    TeamRoleCard(
                        accountId = o.optString("accountId"),
                        name = o.optString("name"),
                        role = o.optString("role"),
                        statusText = o.optString("statusText"),
                        lastUpdate = o.optString("lastUpdate"),
                        updatedAtEpochMs = o.optLong("updatedAt"),
                        journal = parseHistory(o.optJSONArray("journal"))
                    )
                }
            } ?: emptyList(),
            audit = parseHistory(root.optJSONArray("audit")),
            driveFolderUri = root.optString("driveFolderUri"),
            driveFolderName = root.optString("driveFolderName")
        )
    }
}
