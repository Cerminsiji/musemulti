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
data class SpaceConfig(
    val roomName: String = "",
    val displayName: String = "Anda",
    val roomDisplayName: String = DEFAULT_ROOM_DISPLAY_NAME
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

const val DEFAULT_ROOM_DISPLAY_NAME = "Meja Grup Muse"
const val MAX_ROOM_DISPLAY_NAME_LENGTH = 40

internal fun sanitizeRoomDisplayName(raw: String?): String =
    (raw ?: "").trim().replace(Regex("\\s+"), " ")
        .take(MAX_ROOM_DISPLAY_NAME_LENGTH)
        .ifEmpty { DEFAULT_ROOM_DISPLAY_NAME }

internal class LocalSpaceStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()
    private val lock = Any()

    fun loadConfig(): SpaceConfig {
        var roomName = (prefs.getString(KEY_ROOM_NAME, "") ?: "").trim()
        val displayName = (prefs.getString(KEY_DISPLAY_NAME, "Anda") ?: "Anda")
            .trim().ifEmpty { "Anda" }
        val roomDisplayName = sanitizeRoomDisplayName(
            prefs.getString(KEY_ROOM_DISPLAY_NAME, DEFAULT_ROOM_DISPLAY_NAME)
        )
        if (roomName.isEmpty()) {
            roomName = generatePrivateRoomId()
            return saveConfig(
                SpaceConfig(
                    roomName = roomName,
                    displayName = displayName,
                    roomDisplayName = roomDisplayName
                )
            )
        }
        return SpaceConfig(
            roomName = roomName,
            displayName = displayName,
            roomDisplayName = roomDisplayName
        )
    }

    fun saveConfig(config: SpaceConfig): SpaceConfig {
        val clean = SpaceConfig(
            roomName = config.normalizedRoom,
            displayName = config.displayName.trim().ifEmpty { "Anda" },
            roomDisplayName = sanitizeRoomDisplayName(config.roomDisplayName)
        )
        prefs.edit()
            .putString(KEY_ROOM_NAME, clean.roomName)
            .putString(KEY_DISPLAY_NAME, clean.displayName)
            .putString(KEY_ROOM_DISPLAY_NAME, clean.roomDisplayName)
            .apply()
        return clean
    }

    fun createFreshPrivateConfig(
        currentDisplayName: String,
        currentRoomDisplayName: String = DEFAULT_ROOM_DISPLAY_NAME
    ): SpaceConfig {
        return saveConfig(
            SpaceConfig(
                roomName = generatePrivateRoomId(),
                displayName = currentDisplayName.ifBlank { "Anda" },
                roomDisplayName = sanitizeRoomDisplayName(currentRoomDisplayName)
            )
        )
    }

    /** Rename only the visible room title; the internal room id and history stay put. */
    fun renameRoomDisplayName(current: SpaceConfig, newName: String): Result<SpaceConfig> {
        val cleanName = newName.trim().replace(Regex("\\s+"), " ")
        return when {
            cleanName.isEmpty() -> Result.failure(
                IllegalArgumentException("Nama room tidak boleh kosong")
            )
            cleanName.length > MAX_ROOM_DISPLAY_NAME_LENGTH -> Result.failure(
                IllegalArgumentException(
                    "Nama room maksimal $MAX_ROOM_DISPLAY_NAME_LENGTH karakter"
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

    fun exportBackupJson(config: SpaceConfig): JSONObject = synchronized(lock) {
        JSONObject().apply {
            put("displayName", config.displayName)
            put("roomDisplayName", config.safeRoomDisplayName)
            val array = JSONArray()
            readMessages(config.normalizedRoom).forEach { message ->
                array.put(JSONObject().apply {
                    put("id", message.id)
                    put("sender", message.sender)
                    put("role", message.role)
                    put("text", message.text)
                    put("mentions", JSONArray(message.mentions))
                    put("createdAt", message.createdAt)
                })
            }
            put("messages", array)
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

    suspend fun importBackupJson(config: SpaceConfig, backup: JSONObject): Result<Int> {
        return runCatching {
            synchronized(lock) {
                val importedName = sanitizeRoomDisplayName(
                    backup.optString("roomDisplayName", config.safeRoomDisplayName)
                )
                val saved = saveConfig(
                    config.copy(
                        displayName = backup.optString("displayName", config.displayName)
                            .trim().ifEmpty { config.displayName },
                        roomDisplayName = importedName
                    )
                )
                val existing = readMessages(saved.normalizedRoom)
                val seen = existing.map {
                    listOf(it.sender, it.role, it.text, it.createdAt.toString()).joinToString("|")
                }.toMutableSet()
                var nextId = (existing.maxOfOrNull { it.id } ?: 0L) + 1L
                val merged = existing.toMutableList()
                val array = backup.optJSONArray("messages") ?: JSONArray()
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
                                val mention = mentionsArray.optString(j, "").trim().take(80)
                                if (mention.isNotEmpty()) add(mention)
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
                writeMessages(saved.normalizedRoom, merged.takeLast(MAX_MESSAGES))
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
            appendLine("Kamu anggota grup diskusi lokal bernama ${config.safeRoomDisplayName} (Muse Space lokal).")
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
        private const val MAX_MESSAGES = 500
    }
}
