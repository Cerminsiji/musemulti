package com.museai.container

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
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

enum class DriveFolderStatus(val label: String) {
    NOT_PICKED("Folder Satu Meja belum dipilih"),
    READY("Satu Meja terhubung"),
    PERMISSION_LOST("Izin folder Drive dicabut, pilih folder lagi"),
    UNREACHABLE("Folder Drive tidak terjangkau (offline?)")
}

/**
 * Persistence + Satu Meja (Google Drive via Storage Access Framework).
 *
 * The owner picks an already-shared Drive folder once; Warkop Muse keeps a
 * persistable URI permission. No Google password, no OAuth token, no
 * third-party backend. Files live once in that folder, the manifest
 * (warkop-team-manifest.json) carries locked versions + receipts, and a
 * content-addressed local cache keeps opened files available offline.
 */
class TeamWorkspaceStore(private val context: Context) {

    private val lock = Any()
    private val baseDir = File(context.filesDir, "team-workspace")
    private val stateFile = File(baseDir, "workspace.json")
    private val filesDir = File(baseDir, "files")

    var state by mutableStateOf(loadInitial())
        private set

    var statusMessage by mutableStateOf<String?>(null)
        private set

    init {
        // Satu Meja board is shared by the team by default; analytics stay
        // private until the owner opens them in the Izin tab.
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
    }

    /** Board summary injected into group prompts (source of truth). */
    fun boardSummaryFor(
        groupId: String,
        accountId: String,
        accountLabels: Map<String, String>
    ): String = TeamLogic.boardSummary(state, groupId, accountId, accountLabels)

    /** Flag chat that contradicts the board; the board/decision wins. */
    fun flagChatConflicts(text: String) {
        val conflicts = TeamLogic.chatBoardConflicts(state, text)
        if (conflicts.isEmpty()) return
        mutate { current ->
            var next = current
            conflicts.forEach { conflict ->
                next = TeamLogic.notify(
                    next, TeamNotifKind.BLOCKER,
                    "Konflik chat vs papan Satu Meja", conflict,
                    dedupeKey = "conflict:${conflict.hashCode()}"
                )
            }
            next.copy(
                audit = next.audit + conflicts.map {
                    TeamHistoryEntry(
                        System.currentTimeMillis(), "Satu Meja",
                        "Konflik chat vs papan ditandai", it
                    )
                }
            )
        }
        statusMessage = "Ada konflik chat vs papan Satu Meja. Papan/keputusan aktif menang; " +
            "cek notifikasi Tim."
    }

    private fun loadInitial(): TeamWorkspaceState {
        return try {
            if (!stateFile.exists()) return TeamWorkspaceState()
            TeamWorkspaceCodec.decode(stateFile.readText())
        } catch (error: Exception) {
            // Corrupt state is quarantined, never silently overwritten.
            runCatching {
                val stamp = System.currentTimeMillis()
                stateFile.renameTo(File(baseDir, "workspace.corrupt-$stamp.json"))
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
            val beforeIds = state.notifications.map { it.id }.toSet()
            val next = transform(state)
            state = next
            runCatching { persistLocked(next) }
                .onFailure { statusMessage = "Gagal menyimpan workspace: ${it.message}" }
            next.notifications
                .filter { it.id !in beforeIds && !it.read }
                .forEach { showAndroidNotification(it) }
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
        statusMessage = "Tugas dibuat di Team Workspace: $title"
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

    /** Apply a Muse reply's UPDATE PAPAN line to its role card journal. */
    fun applyAgentBoardUpdate(accountId: String, accountLabel: String, reply: String) {
        val update = TeamLogic.parseBoardUpdate(reply) ?: return
        val text = listOf(
            update.result,
            if (update.blocker.isNotBlank()) "Blocker: ${update.blocker}" else "",
            if (update.handoff.isNotBlank()) "Handoff: ${update.handoff}" else ""
        ).filter { it.isNotBlank() }.joinToString(" • ")
        mutate {
            TeamLogic.addJournalUpdate(
                it, accountId, accountLabel,
                role = update.role,
                statusText = update.statusText,
                update = text.ifBlank { reply.take(200) }
            )
        }
        if (update.blocker.isNotBlank()) {
            mutate {
                TeamLogic.notify(
                    it, TeamNotifKind.BLOCKER,
                    "Blocker dari $accountLabel", update.blocker,
                    dedupeKey = "agent-blocker:$accountId:${update.blocker.hashCode()}"
                )
            }
        }
    }

    // ---- Satu Meja: Drive folder (SAF) ----

    fun driveStatus(): DriveFolderStatus {
        val uriText = state.driveFolderUri
        if (uriText.isBlank()) return DriveFolderStatus.NOT_PICKED
        val uri = runCatching { Uri.parse(uriText) }.getOrNull()
            ?: return DriveFolderStatus.PERMISSION_LOST
        val persisted = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        if (!persisted) return DriveFolderStatus.PERMISSION_LOST
        val reachable = runCatching {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, docId)
            context.contentResolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null, null, null
            )?.use { true } ?: false
        }.getOrDefault(false)
        return if (reachable) DriveFolderStatus.READY
        else DriveFolderStatus.UNREACHABLE
    }

    fun setDriveFolder(treeUri: Uri): String {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val taken = runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
            true
        }.getOrDefault(false)
        if (!taken) {
            return "Izin folder tidak bisa disimpan. Pilih folder Google Drive lewat pemilih folder."
        }
        val name = queryDisplayName(treeUri) ?: "Folder Drive"
        mutate { it.copy(driveFolderUri = treeUri.toString(), driveFolderName = name) }
        val syncResult = syncDrive()
        return "Satu Meja terhubung ke folder \"$name\". $syncResult"
    }

    private fun queryDisplayName(treeUri: Uri): String? = runCatching {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        context.contentResolver.query(
            docUri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private data class DriveChild(
        val documentId: String,
        val name: String,
        val mimeType: String,
        val sizeBytes: Long
    )

    private fun listDriveChildren(treeUri: Uri): List<DriveChild> {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri =
            DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val result = mutableListOf<DriveChild>()
        context.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            ),
            null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                result += DriveChild(
                    documentId = cursor.getString(0) ?: "",
                    name = cursor.getString(1) ?: "",
                    mimeType = cursor.getString(2) ?: "",
                    sizeBytes = if (cursor.isNull(3)) -1L else cursor.getLong(3)
                )
            }
        }
        return result
    }

    private fun driveTreeUri(): Uri? =
        state.driveFolderUri.takeIf { it.isNotBlank() }
            ?.let { runCatching { Uri.parse(it) }.getOrNull() }

    private fun manifestJson(): String = TeamWorkspaceCodec.encode(
        state.copy(
            locks = emptyList(),
            notifications = emptyList(),
            driveFolderUri = "",
            driveFolderName = state.driveFolderName
        )
    )

    /** Write/refresh the manifest inside the Satu Meja folder. Blocking IO. */
    fun writeDriveManifest(): Boolean {
        val treeUri = driveTreeUri() ?: return false
        return runCatching {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentUri =
                DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val existing = listDriveChildren(treeUri)
                .firstOrNull { it.name == MANIFEST_NAME }
            val manifestUri = if (existing != null) {
                DocumentsContract.buildDocumentUriUsingTree(treeUri, existing.documentId)
            } else {
                DocumentsContract.createDocument(
                    context.contentResolver, parentUri, "application/json", MANIFEST_NAME
                ) ?: return false
            }
            context.contentResolver.openOutputStream(manifestUri, "wt")?.use { out ->
                out.write(manifestJson().toByteArray(Charsets.UTF_8))
            } ?: return false
            true
        }.getOrDefault(false)
    }

    /**
     * Pull the manifest from Satu Meja and merge. Newer task wins, file
     * versions union with a single active version, superseded decisions win.
     * Blocking IO; call off the main thread.
     */
    fun syncDrive(): String {
        val treeUri = driveTreeUri()
            ?: return "Folder Satu Meja belum dipilih."
        return try {
            val manifest = listDriveChildren(treeUri)
                .firstOrNull { it.name == MANIFEST_NAME }
            if (manifest == null) {
                val written = writeDriveManifest()
                return if (written) {
                    "Manifest Satu Meja dibuat di folder Drive."
                } else {
                    "Manifest belum ada dan gagal dibuat. Cek izin folder Drive."
                }
            }
            val manifestUri =
                DocumentsContract.buildDocumentUriUsingTree(treeUri, manifest.documentId)
            val raw = context.contentResolver.openInputStream(manifestUri)
                ?.bufferedReader()?.readText()
                ?: return "Manifest Satu Meja tidak bisa dibaca."
            val remote = TeamWorkspaceCodec.decode(raw)
            var conflicts = 0
            mutate { local -> mergeRemote(local, remote) { conflicts++ } }
            writeDriveManifest()
            if (conflicts > 0) {
                "Sinkron Satu Meja selesai dengan $conflicts konflik versi; " +
                    "versi lokal dipertahankan, cek notifikasi blocker."
            } else {
                "Sinkron Satu Meja selesai. Tugas, file, keputusan, dan receipt terbaru sudah digabung."
            }
        } catch (error: SecurityException) {
            "Izin folder Drive dicabut. Pilih folder Satu Meja lagi."
        } catch (error: Exception) {
            "Sinkron Satu Meja gagal: ${error.message ?: "folder tidak terjangkau"}"
        }
    }

    private fun mergeRemote(
        local: TeamWorkspaceState,
        remote: TeamWorkspaceState,
        onConflict: () -> Unit
    ): TeamWorkspaceState {
        var next = local
        // Tasks: newer updatedAt wins, history union by timestamp+action.
        val tasksById = local.tasks.associateBy { it.id }.toMutableMap()
        remote.tasks.forEach { remoteTask ->
            val localTask = tasksById[remoteTask.id]
            if (localTask == null) {
                tasksById[remoteTask.id] = remoteTask
            } else if (remoteTask.updatedAtEpochMs > localTask.updatedAtEpochMs) {
                val history = (localTask.history + remoteTask.history)
                    .distinctBy { "${it.atEpochMs}|${it.actor}|${it.action}" }
                    .sortedBy { it.atEpochMs }
                tasksById[remoteTask.id] = remoteTask.copy(history = history)
            }
        }
        next = next.copy(tasks = tasksById.values.sortedByDescending { it.updatedAtEpochMs })

        // Files: union versions; same version with different hash = conflict.
        val filesById = local.files.associateBy { it.id }.toMutableMap()
        remote.files.forEach { remoteFile ->
            val localFile = filesById[remoteFile.id]
            if (localFile == null) {
                filesById[remoteFile.id] = normalizeActiveVersion(remoteFile)
            } else {
                val versions = localFile.versions.toMutableList()
                remoteFile.versions.forEach { remoteVersion ->
                    val same = versions.firstOrNull { it.version == remoteVersion.version }
                    when {
                        same == null -> versions += remoteVersion
                        same.sha256 != remoteVersion.sha256 -> {
                            onConflict()
                            next = TeamLogic.notify(
                                next, TeamNotifKind.BLOCKER,
                                "Konflik versi file: ${localFile.name}",
                                "Versi ${remoteVersion.version} di Drive berbeda hash " +
                                    "dengan versi lokal. Versi lokal dipertahankan.",
                                dedupeKey = "conflict:${localFile.id}:${remoteVersion.version}"
                            )
                        }
                        same.driveUri.isBlank() && remoteVersion.driveUri.isNotBlank() -> {
                            val index = versions.indexOf(same)
                            versions[index] = same.copy(driveUri = remoteVersion.driveUri)
                        }
                    }
                }
                filesById[remoteFile.id] = normalizeActiveVersion(
                    localFile.copy(versions = versions.sortedBy { it.version })
                )
            }
        }
        next = next.copy(files = filesById.values.sortedByDescending { it.updatedAtEpochMs })

        // Receipts: union by id.
        val receiptsById = (local.receipts + remote.receipts)
            .associateBy { it.id }.values
            .sortedByDescending { it.atEpochMs }
        next = next.copy(receipts = receiptsById)

        // Decisions: union; superseded/cancelled beats active.
        val decisionsById = local.decisions.associateBy { it.id }.toMutableMap()
        remote.decisions.forEach { remoteDecision ->
            val localDecision = decisionsById[remoteDecision.id]
            if (localDecision == null ||
                (localDecision.status == TeamDecisionStatus.ACTIVE &&
                    remoteDecision.status != TeamDecisionStatus.ACTIVE)
            ) {
                decisionsById[remoteDecision.id] = remoteDecision
            }
        }
        next = next.copy(
            decisions = decisionsById.values.sortedByDescending { it.createdAtEpochMs }
        )

        // Permissions + approvals: union, newer permission wins.
        val permissions = (local.permissions + remote.permissions)
            .groupBy { it.category to it.memberAccountId }
            .values.map { group -> group.maxByOrNull { it.updatedAtEpochMs }!! }
        val approvals = (local.approvals + remote.approvals)
            .groupBy { it.id }.values.map { group ->
                group.firstOrNull { it.revoked } ?: group.first()
            }
        next = next.copy(permissions = permissions, approvals = approvals)

        // Rak Konektor registry: newer entry wins, receipts union,
        // connector permissions newer wins. Everyone sees the same shelf.
        val connectors = (local.connectors + remote.connectors)
            .groupBy { it.id }.values
            .map { group -> group.maxByOrNull { it.updatedAtEpochMs }!! }
        val connectorReceipts = (local.connectorReceipts + remote.connectorReceipts)
            .associateBy { it.id }.values
            .sortedByDescending { it.atEpochMs }
        val connectorPermissions =
            (local.connectorPermissions + remote.connectorPermissions)
                .groupBy { it.connectorId to it.memberAccountId }
                .values.map { group -> group.maxByOrNull { it.updatedAtEpochMs }!! }
        val roleCards = (local.roleCards + remote.roleCards)
            .groupBy { it.accountId }.values
            .map { group -> group.maxByOrNull { it.updatedAtEpochMs }!! }
        next = next.copy(
            roleCards = roleCards,
            connectors = connectors,
            connectorReceipts = connectorReceipts,
            connectorPermissions = connectorPermissions
        )
        return next
    }

    private fun normalizeActiveVersion(file: TeamFile): TeamFile {
        if (file.versions.isEmpty()) return file
        val active = file.versions.maxByOrNull { it.version }!!
        return file.copy(
            activeVersion = active.version,
            versions = file.versions.map {
                it.copy(superseded = it.version != active.version)
            }
        )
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
     * Add a shared file (or a new version of [existingFileId]).
     * With Satu Meja connected the single copy goes to the Drive folder;
     * otherwise it stays in the app-private content-addressed store.
     * Blocking IO; call off the main thread. Returns a user message.
     */
    fun addSharedFile(
        sourceUri: Uri,
        groupId: String,
        actorLabel: String,
        existingFileId: String? = null
    ): String {
        val (rawName, declaredSize) = querySourceMeta(sourceUri)
        val existing = existingFileId?.let { id ->
            state.files.firstOrNull { it.id == id }
        }
        val name = existing?.name ?: rawName
        if (TeamLogic.isDangerousFileName(name)) {
            return "File ditolak: ekstensi berbahaya tidak boleh dibagikan di Satu Meja."
        }
        if (declaredSize > TEAM_MAX_FILE_BYTES) {
            return "File ditolak: ukuran melebihi batas ${TEAM_MAX_FILE_BYTES / 1024 / 1024} MB."
        }
        val mime = context.contentResolver.getType(sourceUri)
            ?: existing?.mimeType ?: "application/octet-stream"
        val nextVersion = (existing?.versions?.maxOfOrNull { it.version } ?: 0) + 1

        // Always keep a content-addressed local copy (offline cache).
        filesDir.mkdirs()
        val temp = File(filesDir, "upload-${System.currentTimeMillis()}.tmp")
        val (hash, size) = try {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                hashAndCopy(input, temp)
            } ?: return "File sumber tidak bisa dibuka."
        } catch (error: Exception) {
            temp.delete()
            return "Gagal membaca file: ${error.message}"
        }
        val cached = File(filesDir, hash)
        if (cached.exists()) temp.delete() else temp.renameTo(cached)

        var storage = TeamFileStorage.LOCAL
        var driveUriText = ""
        var driveNote = ""
        val treeUri = driveTreeUri()
        if (treeUri != null && driveStatus() == DriveFolderStatus.READY) {
            val uploaded = runCatching {
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val parentUri =
                    DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
                val driveName = versionedDriveName(name, nextVersion, treeUri)
                val docUri = DocumentsContract.createDocument(
                    context.contentResolver, parentUri, mime, driveName
                ) ?: error("Dokumen Drive gagal dibuat")
                context.contentResolver.openOutputStream(docUri)?.use { out ->
                    cached.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Stream Drive gagal dibuka")
                docUri.toString()
            }
            if (uploaded.isSuccess) {
                storage = TeamFileStorage.DRIVE
                driveUriText = uploaded.getOrThrow()
            } else {
                driveNote = " Upload Drive gagal (${uploaded.exceptionOrNull()?.message}); " +
                    "file disimpan lokal dulu."
            }
        }

        val version = TeamFileVersion(
            version = nextVersion,
            sha256 = hash,
            sizeBytes = size,
            storage = storage,
            localPath = cached.absolutePath,
            driveUri = driveUriText,
            uploadedBy = actorLabel
        )
        mutate {
            TeamLogic.addFileVersion(
                it, existing?.id, groupId, name, mime, version, actorLabel
            )
        }
        if (storage == TeamFileStorage.DRIVE) writeDriveManifest()
        return if (storage == TeamFileStorage.DRIVE) {
            "File \"$name\" versi $nextVersion tersimpan sekali di Satu Meja (Google Drive bersama tim)."
        } else {
            "File \"$name\" versi $nextVersion tersimpan lokal.$driveNote"
        }
    }

    private fun versionedDriveName(name: String, version: Int, treeUri: Uri): String {
        val existingNames = runCatching {
            listDriveChildren(treeUri).map { it.name }.toSet()
        }.getOrDefault(emptySet())
        if (version == 1 && name !in existingNames) return name
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        val candidate = if (ext.isBlank()) "$base (v$version)" else "$base (v$version).$ext"
        return if (candidate in existingNames) {
            if (ext.isBlank()) "$base (v$version-${System.currentTimeMillis()})"
            else "$base (v$version-${System.currentTimeMillis()}).$ext"
        } else candidate
    }

    /**
     * Verify + open the active version, record the receipt for the recipient.
     * Blocking IO (hash); call off the main thread. Returns a user message.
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

        // Prefer the verified local cache; fall back to the Drive document.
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
                detail = "Dibuka dari cache lokal terverifikasi hash"
            } else {
                detail = "Cache lokal hash tidak cocok"
            }
        }
        if (openUri == null && active.driveUri.isNotBlank()) {
            val driveUri = runCatching { Uri.parse(active.driveUri) }.getOrNull()
            if (driveUri != null) {
                // Verify by hashing the Drive stream, then refresh the cache.
                filesDir.mkdirs()
                val temp = File(filesDir, "download-${System.currentTimeMillis()}.tmp")
                val verified = runCatching {
                    context.contentResolver.openInputStream(driveUri)?.use { input ->
                        hashAndCopy(input, temp)
                    }
                }.getOrNull()
                if (verified != null && verified.first == active.sha256) {
                    val target = File(filesDir, active.sha256)
                    if (target.exists()) temp.delete() else temp.renameTo(target)
                    openUri = driveUri
                    detail = "Dibuka dari Satu Meja (Drive), hash cocok, cache diperbarui"
                } else {
                    temp.delete()
                    detail = if (verified == null) {
                        "File di Drive hilang atau izin dicabut"
                    } else {
                        "Isi file di Drive berubah: hash tidak cocok dengan versi terkunci"
                    }
                }
            }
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
        if (state.driveFolderUri.isNotBlank()) writeDriveManifest()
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
        if (state.driveFolderUri.isNotBlank()) {
            Thread { writeDriveManifest() }.start()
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
                "Bagikan dari Satu Meja"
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
            val notification = NotificationCompat.Builder(context, CHANNEL_TEAM)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(notif.title)
                .setContentText(notif.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(notif.body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context)
                .notify(notif.id.hashCode(), notification)
        }
    }

    companion object {
        const val MANIFEST_NAME = "warkop-team-manifest.json"
        private const val CHANNEL_TEAM = "team_workspace"
    }
}
