package com.museai.container

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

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
    val createdAt: Long = System.currentTimeMillis()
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
    val iconId: String = "coffee"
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

    fun loadGroups(): List<WarkopGroup> = synchronized(lock) { readGroupsLocked() }

    fun activeGroupId(): String = prefs.getString(KEY_ACTIVE_GROUP_ID, "") ?: ""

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
        iconId = group.iconId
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
                        add(
                            WarkopGroup(
                                id = item.optString("id", "").trim().ifEmpty { "group-$room" },
                                name = sanitizeRoomDisplayName(item.optString("name", "")),
                                roomName = room,
                                memberAccountIds = members,
                                accentId = item.optString("accentId", "emerald").ifBlank { "emerald" },
                                iconId = item.optString("iconId", "coffee").ifBlank { "coffee" },
                                createdAt = item.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                    }
                }.distinctBy { it.id }
            }.getOrDefault(emptyList())
        } else emptyList()
        if (parsed.isNotEmpty()) return parsed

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
        val updated = base.copy(
            name = sanitizeRoomDisplayName(config.roomDisplayName),
            roomName = config.normalizedRoom,
            memberAccountIds = config.memberAccountIds.distinct(),
            accentId = config.accentId.ifBlank { base.accentId },
            iconId = config.iconId.ifBlank { base.iconId }
        )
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
        iconId: String = "coffee"
    ): Result<WarkopGroup> = runCatching {
        val cleanName = name.trim().replace(Regex("\\s+"), " ")
        require(cleanName.isNotEmpty()) { "Nama grup tidak boleh kosong" }
        require(cleanName.length <= MAX_ROOM_DISPLAY_NAME_LENGTH) {
            "Nama grup maksimal $MAX_ROOM_DISPLAY_NAME_LENGTH karakter"
        }
        synchronized(lock) {
            val room = generatePrivateRoomId()
            val group = WarkopGroup(
                id = "group-$room",
                name = cleanName,
                roomName = room,
                memberAccountIds = memberAccountIds.distinct(),
                accentId = accentId.ifBlank { "emerald" },
                iconId = iconId.ifBlank { "coffee" }
            )
            writeGroupsLocked(readGroupsLocked() + group, group.id)
            group
        }
    }

    fun updateGroup(
        groupId: String,
        name: String,
        memberAccountIds: List<String>,
        accentId: String,
        iconId: String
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
            val updated = groups[index].copy(
                name = cleanName,
                memberAccountIds = memberAccountIds.distinct(),
                accentId = accentId.ifBlank { groups[index].accentId },
                iconId = iconId.ifBlank { groups[index].iconId }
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

    /** Fill a migrated legacy group once with the accounts that already exist. */
    fun ensureLegacyGroupMembers(accountIds: List<String>): List<WarkopGroup> =
        synchronized(lock) {
            val groups = readGroupsLocked()
            if (accountIds.isEmpty() || groups.any { it.memberAccountIds.isNotEmpty() }) {
                return@synchronized groups
            }
            val updated = groups.mapIndexed { index, group ->
                if (index == 0) group.copy(memberAccountIds = accountIds.distinct()) else group
            }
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

    suspend fun fetchMessages(config: SpaceConfig, afterId: Long = 0L): Result<List<SpaceMessage>> {
        return runCatching {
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
    ): Result<SpaceMessage> {
        return runCatching {
            synchronized(lock) {
                val room = config.normalizedRoom
                val existing = readMessages(room)
                val message = SpaceMessage(
                    id = (existing.maxOfOrNull { it.id } ?: 0L) + 1L,
                    sender = sender.ifBlank { "Anda" },
                    role = if (role == "agent") "agent" else "user",
                    text = text,
                    mentions = mentions,
                    createdAt = System.currentTimeMillis()
                )
                writeMessages(room, (existing + message).takeLast(MAX_MESSAGES))
                message
            }
        }
    }

    suspend fun deleteMessage(config: SpaceConfig, messageId: Long): Result<Unit> {
        return runCatching {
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

    suspend fun importBackupJson(config: SpaceConfig, backup: JSONObject): Result<Int> {
        return runCatching {
            synchronized(lock) {
                prefs.edit().putString(
                    KEY_DISPLAY_NAME,
                    backup.optString("displayName", config.displayName)
                        .trim().ifEmpty { config.displayName }
                ).apply()
                val groups = readGroupsLocked().toMutableList()
                var added = 0
                val groupsArray = backup.optJSONArray("groups")
                if (groupsArray != null && groupsArray.length() > 0) {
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
                                for (j in 0 until membersArray.length()) {
                                    membersArray.optString(j, "").trim()
                                        .takeIf { it.isNotEmpty() }?.let(::add)
                                }
                            }
                        }.distinct()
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
                                ).ifBlank { groups[existingIndex].iconId }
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
                                createdAt = item.optLong("createdAt", System.currentTimeMillis())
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

    suspend fun clearRoom(config: SpaceConfig): Result<Unit> {
        return runCatching {
            synchronized(lock) {
                roomFile(config.normalizedRoom).delete()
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
            appendLine("- Namamu di grup: ${member.account.label}")
            appendLine("- Handle mention kamu: @${member.mention}")
            appendLine("- Room lokal: ${config.normalizedRoom}")
            appendLine()
            appendLine("Grup ini tersimpan lokal di perangkat pengguna dan tidak memakai server ruang bersama. Pesan grup akan diteruskan ke chat ini oleh aplikasi Warkop Muse saat kamu di-tag. Balas pesan yang diteruskan itu dengan ringkas dan jelas; sebut @handle anggota lain bila perlu estafet.")
        }
    }

    private fun roomFile(room: String): File {
        val dir = File(appContext.filesDir, "muse-space").apply { mkdirs() }
        return File(dir, "$room.json")
    }

    private fun readMessages(room: String): List<SpaceMessage> {
        val file = roomFile(room)
        if (!file.exists()) return emptyList()
        val raw = runCatching { file.readText() }.getOrDefault("")
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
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

    private fun writeMessages(room: String, messages: List<SpaceMessage>) {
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
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(target)) {
            target.writeText(arr.toString())
            tmp.delete()
        }
    }

    companion object {
        private const val PREFS_NAME = "muse_local_space"
        private const val KEY_ROOM_NAME = "room_name"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_ROOM_DISPLAY_NAME = "room_display_name"
        private const val KEY_GROUPS_JSON = "warkop_groups_json"
        private const val KEY_ACTIVE_GROUP_ID = "active_group_id"
        private const val MAX_MESSAGES = 500
    }
}
