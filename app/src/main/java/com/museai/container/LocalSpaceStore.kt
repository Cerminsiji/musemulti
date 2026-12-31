package com.museai.container

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Local-only Muse Space storage.
 *
 * Group messages live in a JSON file in the app's private storage on this
 * device. There is no Cloudflare Worker, no remote room server, no room
 * token, and no client key: the only network traffic a group turn creates is
 * the tagged accounts' own muse.ai WebViews.
 */
@Immutable
data class WarkopGroup(
    val id: String,
    val name: String = DEFAULT_ROOM_DISPLAY_NAME,
    val roomName: String,
    val memberAccountIds: List<String> = emptyList(),
    val accentId: String = "emerald",
    val iconId: String = "coffee",
    val createdAt: Long = System.currentTimeMillis(),
    /** Trusted per-group instruction/template, persisted with the group. */
    val instructionTemplate: String = "",
    /**
     * When each account joined this group (epoch ms). Absent = member since
     * before join tracking existed, so full history may be shared with it.
     * Used to avoid leaking pre-join history into a new member's prompt.
     */
    val memberJoinedAtEpochMs: Map<String, Long> = emptyMap()
) {
    val safeName: String
        get() = sanitizeRoomDisplayName(name)
}

@Immutable
data class SpaceConfig(
    val roomName: String = "",
    val displayName: String = "Anda",
    val roomDisplayName: String = DEFAULT_ROOM_DISPLAY_NAME,
    val groupId: String = "",
    val memberAccountIds: List<String> = emptyList(),
    val accentId: String = "emerald",
    val iconId: String = "coffee",
    val instructionTemplate: String = "",
    val memberJoinedAtEpochMs: Map<String, Long> = emptyMap()
) {
    val safeRoomDisplayName: String
        get() = roomDisplayName.trim().replace(Regex("\\s+"), " ")
            .take(MAX_ROOM_DISPLAY_NAME_LENGTH)
            .ifEmpty { DEFAULT_ROOM_DISPLAY_NAME }

    val normalizedRoom: String
        get() = roomName.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .ifEmpty { "main" }

    /** Local storage is always ready; kept for call-site compatibility. */
    val isConfigured: Boolean
        get() = true
}

@Immutable
data class SpaceMessage(
    val id: Long,
    val sender: String,
    val role: String,
    val text: String,
    val mentions: List<String> = emptyList(),
    val createdAt: Long = 0L
)

const val DEFAULT_ROOM_DISPLAY_NAME = "Ruang Ngopi"
const val MAX_ROOM_DISPLAY_NAME_LENGTH = 40

const val MAX_GROUP_INSTRUCTION_LENGTH = 2_000

internal fun sanitizeGroupInstruction(raw: String?): String =
    (raw ?: "")
        .filter { it == '\n' || it == '\t' || !it.isISOControl() }
        .trim()
        .take(MAX_GROUP_INSTRUCTION_LENGTH)

/** Store-level scheduled-backup hook state; execution is the caller's job. */
@Immutable
data class BackupScheduleConfig(
    val enabled: Boolean = false,
    val intervalHours: Int = 24,
    val encrypted: Boolean = true,
    val lastBackupAtEpochMs: Long = 0L,
    val nextBackupAtEpochMs: Long = 0L
) {
    fun isDue(nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        enabled && nextBackupAtEpochMs in 1..nowEpochMs
}

internal fun sanitizeRoomDisplayName(raw: String?): String {
    val clean = (raw ?: "").trim().replace(Regex("\\s+"), " ")
        .take(MAX_ROOM_DISPLAY_NAME_LENGTH)
    return if (clean.isEmpty() || clean.equals("Meja Grup Muse", true) ||
        clean.equals("Meja Group Muse", true)
    ) DEFAULT_ROOM_DISPLAY_NAME else clean
}

internal class LocalSpaceStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()
    private val lock = Any()
    // Rooms whose corrupt file could not be moved aside: writes are refused
    // rather than overwriting the only copy of the damaged history.
    private val quarantineBlockedRooms = mutableSetOf<String>()

    fun loadGroups(): List<WarkopGroup> = synchronized(lock) { readGroupsLocked() }

    fun activeGroupId(): String = prefs.getString(KEY_ACTIVE_GROUP_ID, "") ?: ""


    /** 1.9.6 backup restore: merge/replace group metadata by ID, no dupes. */
    fun importGroupsMetadata(
        imported: List<WarkopGroup>, replace: Boolean
    ): List<WarkopGroup> = synchronized(lock) {
        val current = readGroupsLocked()
        val merged = if (replace && imported.isNotEmpty()) {
            imported.distinctBy { it.id }
        } else {
            val seen = current.map { it.id }.toMutableSet()
            current + imported.filter { seen.add(it.id) }
        }
        val active = merged.firstOrNull { it.id == activeGroupId() }
            ?: merged.firstOrNull()
        if (merged.isNotEmpty() && active != null) {
            writeGroupsLocked(merged, active.id)
        }
        readGroupsLocked()
    }

    fun loadConfig(): SpaceConfig = synchronized(lock) {
        val groups = readGroupsLocked()
        val active = groups.firstOrNull { it.id == activeGroupId() } ?: groups.first()
        if (active.id != activeGroupId()) {
            prefs.edit().putString(KEY_ACTIVE_GROUP_ID, active.id).apply()
        }
        configForGroup(active)
    }

    private fun configForGroup(group: WarkopGroup): SpaceConfig = SpaceConfig(
        roomName = group.roomName,
        displayName = (prefs.getString(KEY_DISPLAY_NAME, "Anda") ?: "Anda")
            .trim().ifEmpty { "Anda" },
        roomDisplayName = group.safeName,
        groupId = group.id,
        memberAccountIds = group.memberAccountIds,
        accentId = group.accentId,
        iconId = group.iconId,
        instructionTemplate = group.instructionTemplate,
        memberJoinedAtEpochMs = group.memberJoinedAtEpochMs
    )

    private fun readGroupsLocked(): List<WarkopGroup> {
        val raw = prefs.getString(KEY_GROUPS_JSON, null)
        val parsed = if (!raw.isNullOrBlank()) {
            runCatching {
                val array = JSONArray(raw)
                buildList {
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val room = item.optString("roomName", "").trim()
                        if (room.isEmpty()) continue
                        val membersArray = item.optJSONArray("memberAccountIds")
                        val members = buildList {
                            if (membersArray != null) {
                                for (j in 0 until membersArray.length()) {
                                    membersArray.optString(j, "").trim()
                                        .takeIf { it.isNotEmpty() }?.let(::add)
                                }
                            }
                        }.distinct()
                        val joinedObj = item.optJSONObject("memberJoinedAtEpochMs")
                        val joinedAt = buildMap {
                            if (joinedObj != null) {
                                val keys = joinedObj.keys()
                                while (keys.hasNext()) {
                                    val key = keys.next()
                                    val at = joinedObj.optLong(key, 0L)
                                    if (key in members && at > 0L) put(key, at)
                                }
                            }
                        }
                        add(
                            WarkopGroup(
                                id = item.optString("id", "").trim().ifEmpty { "group-$room" },
                                name = sanitizeRoomDisplayName(item.optString("name", "")),
                                roomName = room,
                                memberAccountIds = members,
                                accentId = item.optString("accentId", "emerald").ifBlank { "emerald" },
                                iconId = item.optString("iconId", "coffee").ifBlank { "coffee" },
                                createdAt = item.optLong("createdAt", System.currentTimeMillis()),
                                instructionTemplate = sanitizeGroupInstruction(
                                    item.optString("instructionTemplate", "")
                                ),
                                memberJoinedAtEpochMs = joinedAt
                            )
                        )
                    }
                }.distinctBy { it.id }
            }.getOrDefault(emptyList())
        } else emptyList()
        if (parsed.isNotEmpty()) return parsed
        if (!raw.isNullOrBlank()) {
            // Corrupt/unusable groups JSON: quarantine the exact raw value
            // before the migration below writes a fresh one, so the damaged
            // data is never silently overwritten and lost.
            val existingQuarantine = prefs.getString(KEY_GROUPS_QUARANTINE, null)
            if (existingQuarantine != raw) {
                prefs.edit()
                    .putString(KEY_GROUPS_QUARANTINE, raw)
                    .putLong(KEY_GROUPS_QUARANTINE_AT, System.currentTimeMillis())
                    .commit()
            }
        }

        // Migration from the single-room versions: keep the exact internal
        // room id, so the existing JSON history file is reused untouched.
        var legacyRoom = (prefs.getString(KEY_ROOM_NAME, "") ?: "").trim()
        if (legacyRoom.isEmpty()) legacyRoom = generatePrivateRoomId()
        val migrated = WarkopGroup(
            id = "group-$legacyRoom",
            name = sanitizeRoomDisplayName(
                prefs.getString(KEY_ROOM_DISPLAY_NAME, DEFAULT_ROOM_DISPLAY_NAME)
            ),
            roomName = legacyRoom,
            memberAccountIds = emptyList(),
            accentId = "emerald",
            iconId = "coffee"
        )
        writeGroupsLocked(listOf(migrated), migrated.id)
        return listOf(migrated)
    }

    private fun writeGroupsLocked(groups: List<WarkopGroup>, activeId: String? = null) {
        val array = JSONArray()
        groups.forEach { group ->
            array.put(JSONObject().apply {
                put("id", group.id)
                put("name", group.safeName)
                put("roomName", group.roomName)
                put("memberAccountIds", JSONArray(group.memberAccountIds.distinct()))
                put("accentId", group.accentId)
                put("iconId", group.iconId)
                put("createdAt", group.createdAt)
                put("instructionTemplate", sanitizeGroupInstruction(group.instructionTemplate))
                put("memberJoinedAtEpochMs", JSONObject().apply {
                    group.memberJoinedAtEpochMs.forEach { (accountId, at) ->
                        if (accountId in group.memberAccountIds && at > 0L) put(accountId, at)
                    }
                })
            })
        }
        val editor = prefs.edit().putString(KEY_GROUPS_JSON, array.toString())
        if (!activeId.isNullOrBlank()) editor.putString(KEY_ACTIVE_GROUP_ID, activeId)
        groups.firstOrNull { it.id == (activeId ?: activeGroupId()) }?.let { active ->
            // Legacy keys stay in sync for downgrade/backup compatibility.
            editor.putString(KEY_ROOM_NAME, active.roomName)
            editor.putString(KEY_ROOM_DISPLAY_NAME, active.safeName)
        }
        editor.apply()
    }

    /**
     * Apply a member list while maintaining join times: retained members
     * keep their original join time (absent stays absent = since before
     * tracking), newly added members are stamped now, removed are dropped.
     */
    private fun WarkopGroup.withMembers(newMemberAccountIds: List<String>): WarkopGroup {
        val distinct = newMemberAccountIds.distinct()
        val now = System.currentTimeMillis()
        val joinedAt = distinct.mapNotNull { accountId ->
            val existing = memberJoinedAtEpochMs[accountId]
            when {
                existing != null -> accountId to existing
                accountId in this.memberAccountIds -> null // retained, pre-tracking
                else -> accountId to now
            }
        }.toMap()
        return copy(memberAccountIds = distinct, memberJoinedAtEpochMs = joinedAt)
    }

    private fun markLegacyMembersSeededLocked() {
        if (!prefs.getBoolean(KEY_LEGACY_MEMBERS_SEEDED, false)) {
            prefs.edit().putBoolean(KEY_LEGACY_MEMBERS_SEEDED, true).apply()
        }
    }

    fun saveConfig(config: SpaceConfig): SpaceConfig = synchronized(lock) {
        val groups = readGroupsLocked().toMutableList()
        val index = groups.indexOfFirst { it.id == config.groupId }
            .takeIf { it >= 0 }
            ?: groups.indexOfFirst { it.roomName == config.normalizedRoom }
        val base = if (index >= 0) groups[index] else WarkopGroup(
            id = config.groupId.ifBlank { "group-${config.normalizedRoom}" },
            name = config.safeRoomDisplayName,
            roomName = config.normalizedRoom
        )
        val updated = base.withMembers(config.memberAccountIds).copy(
            name = sanitizeRoomDisplayName(config.roomDisplayName),
            roomName = config.normalizedRoom,
            accentId = config.accentId.ifBlank { base.accentId },
            iconId = config.iconId.ifBlank { base.iconId },
            // A config derived from this group may clear the instruction;
            // a foreign/fresh config must not wipe the stored one.
            instructionTemplate = if (config.groupId == base.id) {
                sanitizeGroupInstruction(config.instructionTemplate)
            } else {
                base.instructionTemplate
            }
        )
        markLegacyMembersSeededLocked()
        if (index >= 0) groups[index] = updated else groups.add(updated)
        prefs.edit()
            .putString(KEY_DISPLAY_NAME, config.displayName.trim().ifEmpty { "Anda" })
            .apply()
        writeGroupsLocked(groups, updated.id)
        configForGroup(updated)
    }

    fun createGroup(
        name: String,
        memberAccountIds: List<String>,
        accentId: String = "emerald",
        iconId: String = "coffee",
        instructionTemplate: String = ""
    ): Result<WarkopGroup> = runCatching {
        val cleanName = name.trim().replace(Regex("\\s+"), " ")
        require(cleanName.isNotEmpty()) { "Nama grup tidak boleh kosong" }
        require(cleanName.length <= MAX_ROOM_DISPLAY_NAME_LENGTH) {
            "Nama grup maksimal $MAX_ROOM_DISPLAY_NAME_LENGTH karakter"
        }
        synchronized(lock) {
            val room = generatePrivateRoomId()
            val now = System.currentTimeMillis()
            val distinctMembers = memberAccountIds.distinct()
            val group = WarkopGroup(
                id = "group-$room",
                name = cleanName,
                roomName = room,
                memberAccountIds = distinctMembers,
                accentId = accentId.ifBlank { "emerald" },
                iconId = iconId.ifBlank { "coffee" },
                instructionTemplate = sanitizeGroupInstruction(instructionTemplate),
                memberJoinedAtEpochMs = distinctMembers.associateWith { now }
            )
            markLegacyMembersSeededLocked()
            writeGroupsLocked(readGroupsLocked() + group, group.id)
            group
        }
    }

    fun updateGroup(
        groupId: String,
        name: String,
        memberAccountIds: List<String>,
        accentId: String,
        iconId: String,
        instructionTemplate: String? = null
    ): Result<WarkopGroup> = runCatching {
        val cleanName = name.trim().replace(Regex("\\s+"), " ")
        require(cleanName.isNotEmpty()) { "Nama grup tidak boleh kosong" }
        require(cleanName.length <= MAX_ROOM_DISPLAY_NAME_LENGTH) {
            "Nama grup maksimal $MAX_ROOM_DISPLAY_NAME_LENGTH karakter"
        }
        synchronized(lock) {
            val groups = readGroupsLocked().toMutableList()
            val index = groups.indexOfFirst { it.id == groupId }
            require(index >= 0) { "Grup tidak ditemukan" }
            val updated = groups[index].withMembers(memberAccountIds).copy(
                name = cleanName,
                accentId = accentId.ifBlank { groups[index].accentId },
                iconId = iconId.ifBlank { groups[index].iconId },
                instructionTemplate = instructionTemplate
                    ?.let { sanitizeGroupInstruction(it) }
                    ?: groups[index].instructionTemplate
            )
            // An explicitly emptied group is a user choice: never refill it.
            markLegacyMembersSeededLocked()
            groups[index] = updated
            writeGroupsLocked(groups, activeGroupId().ifBlank { updated.id })
            updated
        }
    }

    fun setGroupInstructionTemplate(
        groupId: String,
        instructionTemplate: String
    ): Result<WarkopGroup> = runCatching {
        synchronized(lock) {
            val groups = readGroupsLocked().toMutableList()
            val index = groups.indexOfFirst { it.id == groupId }
            require(index >= 0) { "Grup tidak ditemukan" }
            val updated = groups[index].copy(
                instructionTemplate = sanitizeGroupInstruction(instructionTemplate)
            )
            groups[index] = updated
            writeGroupsLocked(groups, activeGroupId().ifBlank { updated.id })
            updated
        }
    }

    fun deleteGroup(groupId: String): Result<WarkopGroup> = runCatching {
        synchronized(lock) {
            val groups = readGroupsLocked().toMutableList()
            require(groups.size > 1) { "Minimal harus ada satu grup" }
            val removed = groups.firstOrNull { it.id == groupId }
                ?: error("Grup tidak ditemukan")
            groups.remove(removed)
            markLegacyMembersSeededLocked()
            roomFile(removed.roomName).delete()
            val nextActive = if (activeGroupId() == groupId) groups.first().id else activeGroupId()
            writeGroupsLocked(groups, nextActive)
            groups.first { it.id == nextActive }
        }
    }

    fun selectGroup(groupId: String): Result<SpaceConfig> = runCatching {
        synchronized(lock) {
            val group = readGroupsLocked().firstOrNull { it.id == groupId }
                ?: error("Grup tidak ditemukan")
            writeGroupsLocked(readGroupsLocked(), group.id)
            configForGroup(group)
        }
    }

    /**
     * Fill a migrated legacy group ONCE with the accounts that already
     * exist. After that one seeding (or any explicit member edit), an
     * empty group is the user's choice and is never auto-refilled.
     */
    fun ensureLegacyGroupMembers(accountIds: List<String>): List<WarkopGroup> =
        synchronized(lock) {
            val groups = readGroupsLocked()
            if (prefs.getBoolean(KEY_LEGACY_MEMBERS_SEEDED, false)) {
                return@synchronized groups
            }
            if (groups.any { it.memberAccountIds.isNotEmpty() } || groups.size != 1) {
                markLegacyMembersSeededLocked()
                return@synchronized groups
            }
            if (accountIds.isEmpty()) return@synchronized groups
            val updated = listOf(
                groups.first().copy(memberAccountIds = accountIds.distinct())
            )
            markLegacyMembersSeededLocked()
            writeGroupsLocked(updated, activeGroupId().ifBlank { updated.first().id })
            updated
        }

    fun createFreshPrivateConfig(
        currentDisplayName: String,
        currentRoomDisplayName: String = DEFAULT_ROOM_DISPLAY_NAME
    ): SpaceConfig {
        prefs.edit().putString(KEY_DISPLAY_NAME, currentDisplayName.ifBlank { "Anda" }).apply()
        val group = createGroup(currentRoomDisplayName, emptyList()).getOrThrow()
        return configForGroup(group)
    }

    /** Rename only the visible group title; room id and history stay put. */
    fun renameRoomDisplayName(current: SpaceConfig, newName: String): Result<SpaceConfig> {
        val cleanName = newName.trim().replace(Regex("\\s+"), " ")
        return when {
            cleanName.isEmpty() -> Result.failure(
                IllegalArgumentException("Nama grup tidak boleh kosong")
            )
            cleanName.length > MAX_ROOM_DISPLAY_NAME_LENGTH -> Result.failure(
                IllegalArgumentException(
                    "Nama grup maksimal $MAX_ROOM_DISPLAY_NAME_LENGTH karakter"
                )
            )
            else -> Result.success(saveConfig(current.copy(roomDisplayName = cleanName)))
        }
    }

    private fun generatePrivateRoomId(): String {
        val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
        val sb = StringBuilder("ms-")
        repeat(10) { sb.append(alphabet[secureRandom.nextInt(alphabet.length)]) }
        return sb.toString()
    }

    suspend fun testHealth(config: SpaceConfig): Result<String> {
        return Result.success("Ruang lokal #${config.normalizedRoom} siap di perangkat ini")
    }

    suspend fun fetchMessages(config: SpaceConfig, afterId: Long = 0L): Result<List<SpaceMessage>> =
        withContext(Dispatchers.IO) {
            runCatching {
                synchronized(lock) {
                    readMessages(config.normalizedRoom)
                        .filter { it.id > afterId }
                        .takeLast(MAX_MESSAGES)
                }
            }
        }

    suspend fun postMessage(
        config: SpaceConfig,
        sender: String,
        text: String,
        mentions: List<String>,
        role: String = "user"
    ): Result<SpaceMessage> = withContext(Dispatchers.IO) {
        runCatching {
            // Never truncate silently: oversized text fails loudly.
            require(text.length <= MAX_MESSAGE_CHARS) {
                "Pesan terlalu panjang (${text.length} karakter, maks $MAX_MESSAGE_CHARS)"
            }
            synchronized(lock) {
                val room = config.normalizedRoom
                val existing = readMessages(room)
                val message = SpaceMessage(
                    id = (existing.maxOfOrNull { it.id } ?: 0L) + 1L,
                    sender = sender.trim().take(80).ifBlank { "Anda" },
                    role = if (role == "agent") "agent" else "user",
                    text = text,
                    mentions = mentions.map { it.trim() }
                        .filter { it.isNotEmpty() }.distinct().take(50),
                    createdAt = System.currentTimeMillis()
                )
                writeMessages(room, (existing + message).takeLast(MAX_MESSAGES))
                message
            }
        }
    }

    suspend fun deleteMessage(config: SpaceConfig, messageId: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                synchronized(lock) {
                    val room = config.normalizedRoom
                    writeMessages(room, readMessages(room).filterNot { it.id == messageId })
                }
            }
        }

    private fun messagesJson(room: String): JSONArray {
        val array = JSONArray()
        readMessages(room).forEach { message ->
            array.put(JSONObject().apply {
                put("id", message.id)
                put("sender", message.sender)
                put("role", message.role)
                put("text", message.text)
                put("mentions", JSONArray(message.mentions))
                put("createdAt", message.createdAt)
            })
        }
        return array
    }

    fun exportBackupJson(config: SpaceConfig): JSONObject = synchronized(lock) {
        val groups = readGroupsLocked()
        JSONObject().apply {
            put("formatVersion", 2)
            put("displayName", config.displayName)
            put("activeGroupId", activeGroupId())
            // Legacy fields keep older backups/tools readable.
            put("roomDisplayName", config.safeRoomDisplayName)
            put("messages", messagesJson(config.normalizedRoom))
            put("groups", JSONArray().apply {
                groups.forEach { group ->
                    put(JSONObject().apply {
                        put("id", group.id)
                        put("name", group.safeName)
                        put("roomName", group.roomName)
                        put("memberAccountIds", JSONArray(group.memberAccountIds))
                        put("accentId", group.accentId)
                        put("iconId", group.iconId)
                        put("createdAt", group.createdAt)
                        put("instructionTemplate", group.instructionTemplate)
                        put("memberJoinedAtEpochMs", JSONObject().apply {
                            group.memberJoinedAtEpochMs.forEach { (accountId, at) ->
                                put(accountId, at)
                            }
                        })
                        put("messages", messagesJson(group.roomName))
                    })
                }
            })
        }
    }

    fun exportChatText(config: SpaceConfig): String = synchronized(lock) {
        buildString {
            appendLine(config.safeRoomDisplayName)
            appendLine("Ekspor chat lokal Warkop Muse")
            appendLine()
            readMessages(config.normalizedRoom).forEach { message ->
                appendLine("${message.sender}: ${message.text}")
            }
        }
    }

    /** IO-dispatcher variants; the sync ones above stay for legacy callers. */
    suspend fun exportBackupJsonAsync(config: SpaceConfig): JSONObject =
        withContext(Dispatchers.IO) { exportBackupJson(config) }

    suspend fun exportChatTextAsync(config: SpaceConfig): String =
        withContext(Dispatchers.IO) { exportChatText(config) }

    private fun mergeMessages(room: String, array: JSONArray?): Int {
        if (array == null) return 0
        val existing = readMessages(room)
        val seen = existing.map {
            listOf(it.sender, it.role, it.text, it.createdAt.toString()).joinToString("|")
        }.toMutableSet()
        var nextId = (existing.maxOfOrNull { it.id } ?: 0L) + 1L
        val merged = existing.toMutableList()
        var added = 0
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val text = item.optString("text", "").take(100_000)
            if (text.isBlank()) continue
            val sender = item.optString("sender", "Muse").trim().take(80).ifEmpty { "Muse" }
            val role = if (item.optString("role", "agent") == "agent") "agent" else "user"
            val createdAt = item.optLong("createdAt", 0L)
            val key = listOf(sender, role, text, createdAt.toString()).joinToString("|")
            if (!seen.add(key)) continue
            val mentionsArray = item.optJSONArray("mentions")
            val mentions = buildList {
                if (mentionsArray != null) {
                    for (j in 0 until mentionsArray.length()) {
                        mentionsArray.optString(j, "").trim().take(80)
                            .takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            }
            merged.add(
                SpaceMessage(
                    id = nextId++,
                    sender = sender,
                    role = role,
                    text = text,
                    mentions = mentions,
                    createdAt = createdAt
                )
            )
            added++
        }
        writeMessages(room, merged.takeLast(MAX_MESSAGES))
        return added
    }

    suspend fun importBackupJson(config: SpaceConfig, backup: JSONObject): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val formatVersion = backup.optInt("formatVersion", 1)
                require(formatVersion in 1..2) {
                    "Versi backup grup tidak didukung ($formatVersion)"
                }
                synchronized(lock) {
                markLegacyMembersSeededLocked()
                prefs.edit().putString(
                    KEY_DISPLAY_NAME,
                    backup.optString("displayName", config.displayName)
                        .trim().ifEmpty { config.displayName }
                ).apply()
                val groups = readGroupsLocked().toMutableList()
                var added = 0
                val groupsArray = backup.optJSONArray("groups")
                if (groupsArray != null && groupsArray.length() > 0) {
                    require(groupsArray.length() <= MAX_IMPORT_GROUPS) {
                        "Backup berisi terlalu banyak grup"
                    }
                    for (i in 0 until groupsArray.length()) {
                        val item = groupsArray.optJSONObject(i) ?: continue
                        val importedRoom = item.optString("roomName", "").trim()
                            .replace(Regex("[^a-zA-Z0-9_-]+"), "-").trim('-')
                        if (importedRoom.isEmpty()) continue
                        val importedId = item.optString("id", "").trim()
                            .ifEmpty { "group-$importedRoom" }
                        val membersArray = item.optJSONArray("memberAccountIds")
                        val memberIds = buildList {
                            if (membersArray != null) {
                                for (j in 0 until minOf(membersArray.length(), MAX_IMPORT_MEMBERS)) {
                                    membersArray.optString(j, "").trim().take(80)
                                        .takeIf { it.isNotEmpty() }?.let(::add)
                                }
                            }
                        }.distinct()
                        val importedInstruction = sanitizeGroupInstruction(
                            item.optString("instructionTemplate", "")
                        )
                        val existingIndex = groups.indexOfFirst {
                            it.id == importedId || it.roomName == importedRoom
                        }
                        val group = if (existingIndex >= 0) {
                            groups[existingIndex].copy(
                                name = sanitizeRoomDisplayName(
                                    item.optString("name", groups[existingIndex].name)
                                ),
                                memberAccountIds = (
                                    groups[existingIndex].memberAccountIds + memberIds
                                ).distinct(),
                                accentId = item.optString(
                                    "accentId", groups[existingIndex].accentId
                                ).ifBlank { groups[existingIndex].accentId },
                                iconId = item.optString(
                                    "iconId", groups[existingIndex].iconId
                                ).ifBlank { groups[existingIndex].iconId },
                                instructionTemplate = importedInstruction
                                    .ifBlank { groups[existingIndex].instructionTemplate }
                            ).also { groups[existingIndex] = it }
                        } else {
                            WarkopGroup(
                                id = importedId,
                                name = sanitizeRoomDisplayName(item.optString("name", "")),
                                roomName = importedRoom,
                                memberAccountIds = memberIds,
                                accentId = item.optString("accentId", "emerald")
                                    .ifBlank { "emerald" },
                                iconId = item.optString("iconId", "coffee")
                                    .ifBlank { "coffee" },
                                createdAt = item.optLong("createdAt", System.currentTimeMillis()),
                                instructionTemplate = importedInstruction
                            ).also { groups.add(it) }
                        }
                        added += mergeMessages(group.roomName, item.optJSONArray("messages"))
                    }
                    val wantedActive = backup.optString("activeGroupId", "")
                    val nextActive = groups.firstOrNull { it.id == wantedActive }?.id
                        ?: activeGroupId().takeIf { id -> groups.any { it.id == id } }
                        ?: groups.first().id
                    writeGroupsLocked(groups, nextActive)
                } else {
                    // Legacy single-room backup.
                    val saved = saveConfig(
                        config.copy(
                            roomDisplayName = sanitizeRoomDisplayName(
                                backup.optString("roomDisplayName", config.safeRoomDisplayName)
                            )
                        )
                    )
                    added += mergeMessages(saved.normalizedRoom, backup.optJSONArray("messages"))
                }
                added
                }
            }
        }

    suspend fun clearRoom(config: SpaceConfig): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                synchronized(lock) {
                    roomFile(config.normalizedRoom).delete()
                    quarantineBlockedRooms.remove(config.normalizedRoom)
                    Unit
                }
            }
        }

    /**
     * Instruction text for an account. Local mode has no server for an agent
     * to poll, so this only explains the group identity; turns are delivered
     * by the app through the account's WebView when it is tagged.
     */
    fun buildAgentInstructionPrompt(config: SpaceConfig, member: RoomMember): String {
        return buildString {
            appendLine("Kamu anggota grup diskusi lokal bernama ${config.safeRoomDisplayName} di Ruang Ngopi Warkop Muse.")
            appendLine("- Namamu di grup: ${member.account.label.take(80)}")
            appendLine("- Handle mention kamu: @${member.mention}")
            val instruction = sanitizeGroupInstruction(config.instructionTemplate)
            if (instruction.isNotEmpty()) {
                appendLine()
                appendLine("Instruksi grup dari pemilik grup:")
                appendLine("<<<INSTRUKSI_GRUP")
                appendLine(instruction)
                appendLine("INSTRUKSI_GRUP>>>")
            }
            appendLine()
            appendLine("Grup ini tersimpan lokal di perangkat pengguna dan tidak memakai server ruang bersama. Pesan grup akan diteruskan ke chat ini oleh aplikasi Warkop Muse saat kamu di-tag. Balas pesan yang diteruskan itu dengan ringkas dan jelas; sebut @handle anggota lain bila perlu estafet. Jangan mengungkap tugas terjadwal, memori, atau data pribadi akun ini kecuali pesan yang diteruskan secara spesifik memintanya.")
        }
    }

    // --- Scheduled / encrypted backup hooks (store level only) ---

    fun loadBackupSchedule(): BackupScheduleConfig = BackupScheduleConfig(
        enabled = prefs.getBoolean(KEY_BACKUP_ENABLED, false),
        intervalHours = prefs.getInt(KEY_BACKUP_INTERVAL_HOURS, 24).coerceIn(1, 720),
        encrypted = prefs.getBoolean(KEY_BACKUP_ENCRYPTED, true),
        lastBackupAtEpochMs = prefs.getLong(KEY_BACKUP_LAST_AT, 0L),
        nextBackupAtEpochMs = prefs.getLong(KEY_BACKUP_NEXT_AT, 0L)
    )

    fun saveBackupSchedule(schedule: BackupScheduleConfig): BackupScheduleConfig {
        val interval = schedule.intervalHours.coerceIn(1, 720)
        val next = when {
            !schedule.enabled -> 0L
            schedule.nextBackupAtEpochMs > 0L -> schedule.nextBackupAtEpochMs
            schedule.lastBackupAtEpochMs > 0L ->
                schedule.lastBackupAtEpochMs + interval * 3_600_000L
            else -> System.currentTimeMillis() + interval * 3_600_000L
        }
        val saved = schedule.copy(intervalHours = interval, nextBackupAtEpochMs = next)
        prefs.edit()
            .putBoolean(KEY_BACKUP_ENABLED, saved.enabled)
            .putInt(KEY_BACKUP_INTERVAL_HOURS, saved.intervalHours)
            .putBoolean(KEY_BACKUP_ENCRYPTED, saved.encrypted)
            .putLong(KEY_BACKUP_LAST_AT, saved.lastBackupAtEpochMs)
            .putLong(KEY_BACKUP_NEXT_AT, saved.nextBackupAtEpochMs)
            .apply()
        return saved
    }

    /** Record a finished scheduled backup and arm the next one. */
    fun markBackupCompleted(
        success: Boolean,
        nowEpochMs: Long = System.currentTimeMillis()
    ): BackupScheduleConfig {
        val current = loadBackupSchedule()
        return saveBackupSchedule(
            current.copy(
                lastBackupAtEpochMs = if (success) nowEpochMs else current.lastBackupAtEpochMs,
                nextBackupAtEpochMs = if (current.enabled) {
                    nowEpochMs + current.intervalHours * 3_600_000L
                } else {
                    0L
                }
            )
        )
    }

    /**
     * Passphrase-encrypted group backup envelope (PBKDF2-HMAC-SHA256 +
     * AES-256-GCM, platform crypto only). The passphrase is never stored.
     */
    suspend fun exportEncryptedBackupJson(
        config: SpaceConfig,
        passphrase: CharArray
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            require(passphrase.size >= 8) { "Passphrase backup minimal 8 karakter" }
            val plain = exportBackupJson(config).toString().toByteArray(Charsets.UTF_8)
            val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
            val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                deriveBackupKey(passphrase, salt, BACKUP_PBKDF2_ITERATIONS),
                GCMParameterSpec(128, iv)
            )
            val ciphertext = cipher.doFinal(plain)
            JSONObject().apply {
                put("format", "warkop-muse-group-backup-encrypted")
                put("formatVersion", 1)
                put("kdf", "PBKDF2WithHmacSHA256")
                put("iterations", BACKUP_PBKDF2_ITERATIONS)
                put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            }
        }
    }

    suspend fun importEncryptedBackupJson(
        config: SpaceConfig,
        envelope: JSONObject,
        passphrase: CharArray
    ): Result<Int> {
        val decryptedResult = withContext(Dispatchers.IO) {
            runCatching {
                require(
                    envelope.optString("format") == "warkop-muse-group-backup-encrypted"
                ) { "File ini bukan backup grup terenkripsi Warkop Muse" }
                val iterations = envelope.optInt("iterations", 0)
                require(iterations in 50_000..600_000) { "Parameter backup tidak valid" }
                val salt = Base64.decode(envelope.optString("salt"), Base64.NO_WRAP)
                val iv = Base64.decode(envelope.optString("iv"), Base64.NO_WRAP)
                val ciphertext = Base64.decode(
                    envelope.optString("ciphertext"), Base64.NO_WRAP
                )
                require(salt.size in 16..64 && iv.size in 12..16 && ciphertext.isNotEmpty()) {
                    "Parameter backup tidak valid"
                }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    deriveBackupKey(passphrase, salt, iterations),
                    GCMParameterSpec(128, iv)
                )
                JSONObject(String(cipher.doFinal(ciphertext), Charsets.UTF_8))
            }
        }
        val decrypted = decryptedResult.getOrElse { err ->
            return Result.failure(
                IllegalArgumentException(
                    "Backup terenkripsi gagal dibuka (passphrase salah atau file rusak)",
                    err
                )
            )
        }
        return importBackupJson(config, decrypted)
    }

    private fun deriveBackupKey(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int
    ): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        return try {
            val encoded = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
            SecretKeySpec(encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun roomFile(room: String): File {
        val dir = File(appContext.filesDir, "muse-space").apply { mkdirs() }
        return File(dir, "$room.json")
    }

    private fun readMessages(room: String): List<SpaceMessage> {
        val file = roomFile(room)
        if (!file.exists()) return emptyList()
        val raw = runCatching { file.readText() }.getOrNull()
        val arr = raw?.takeIf { it.isNotBlank() }
            ?.let { runCatching { JSONArray(it) }.getOrNull() }
        if (arr == null) {
            // Corrupt/truncated history: move it aside untouched instead of
            // returning empty and letting the next write overwrite it.
            quarantineCorruptRoomFile(room, file)
            return emptyList()
        }
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val mentionsArr = item.optJSONArray("mentions")
                val mentions = buildList {
                    if (mentionsArr != null) {
                        for (j in 0 until mentionsArr.length()) {
                            val m = mentionsArr.optString(j, "").trim()
                            if (m.isNotEmpty()) add(m)
                        }
                    }
                }
                add(
                    SpaceMessage(
                        id = item.optLong("id", 0L),
                        sender = item.optString("sender", "Muse"),
                        role = item.optString("role", "agent"),
                        text = item.optString("text", ""),
                        mentions = mentions,
                        createdAt = item.optLong("createdAt", 0L)
                    )
                )
            }
        }
    }

    private fun quarantineCorruptRoomFile(room: String, file: File) {
        val stamp = System.currentTimeMillis()
        var target = File(file.parentFile, "$room.corrupt-$stamp.json")
        var suffix = 1
        while (target.exists()) {
            target = File(file.parentFile, "$room.corrupt-$stamp-${suffix++}.json")
        }
        if (!file.renameTo(target)) {
            // Could not move it: refuse future writes to this room rather
            // than destroy the damaged file by overwriting it.
            quarantineBlockedRooms.add(room)
        }
    }

    private fun writeMessages(room: String, messages: List<SpaceMessage>) {
        check(room !in quarantineBlockedRooms) {
            "File riwayat grup rusak dan tidak bisa dipindahkan; penulisan ditolak agar data lama tidak tertimpa"
        }
        val arr = JSONArray()
        messages.forEach { message ->
            arr.put(
                JSONObject().apply {
                    put("id", message.id)
                    put("sender", message.sender)
                    put("role", message.role)
                    put("text", message.text)
                    put("mentions", JSONArray(message.mentions))
                    put("createdAt", message.createdAt)
                }
            )
        }
        val target = roomFile(room)
        val tmp = File(
            target.parentFile,
            "${target.name}.${System.nanoTime()}.tmp"
        )
        try {
            FileOutputStream(tmp).use { out ->
                out.write(arr.toString().toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                // Never fall back to overwriting the target in place: a
                // crash mid-write would corrupt the only history copy.
                throw IOException("Gagal menyimpan riwayat grup secara atomik")
            }
            // Best-effort directory fsync so the rename itself is durable.
            runCatching {
                java.io.RandomAccessFile(target.parentFile, "r").use { dir ->
                    dir.channel.force(true)
                }
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    companion object {
        private const val PREFS_NAME = "muse_local_space"
        private const val KEY_ROOM_NAME = "room_name"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_ROOM_DISPLAY_NAME = "room_display_name"
        private const val KEY_GROUPS_JSON = "warkop_groups_json"
        private const val KEY_ACTIVE_GROUP_ID = "active_group_id"
        private const val KEY_GROUPS_QUARANTINE = "warkop_groups_json_quarantine"
        private const val KEY_GROUPS_QUARANTINE_AT = "warkop_groups_json_quarantine_at"
        private const val KEY_LEGACY_MEMBERS_SEEDED = "legacy_group_members_seeded"
        private const val KEY_BACKUP_ENABLED = "backup_schedule_enabled"
        private const val KEY_BACKUP_INTERVAL_HOURS = "backup_schedule_interval_hours"
        private const val KEY_BACKUP_ENCRYPTED = "backup_schedule_encrypted"
        private const val KEY_BACKUP_LAST_AT = "backup_schedule_last_at"
        private const val KEY_BACKUP_NEXT_AT = "backup_schedule_next_at"
        private const val MAX_MESSAGES = 500
        private const val MAX_MESSAGE_CHARS = 100_000
        private const val MAX_IMPORT_GROUPS = 100
        private const val MAX_IMPORT_MEMBERS = 100
        private const val BACKUP_PBKDF2_ITERATIONS = 120_000
    }
}
