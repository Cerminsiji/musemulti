package com.museai.container

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Rak Konektor — the connector shelf on the Satu Meja table.
 *
 * Every team member sees the same registry: which connectors exist, who owns
 * them, their permission, status, and last receipt. Built-in connectors run
 * through Android intents with no stored credentials. Satu Meja files are
 * app-local; the Google Drive connector was removed in 1.9.1 and never
 * appears in this registry. Third-party entries
 * are an honest catalog: "perlu hubungkan" / "hanya buka aplikasi/web" until
 * the provider's own OAuth/API flow is completed by the owner. A catalog card
 * is never claimed as a live API connection, and unknown connectors can
 * never run arbitrary code.
 */

enum class ConnectorStatus(val label: String) {
    CONNECTED("Terhubung"),
    NEEDS_CONNECT("Perlu hubungkan"),
    OPEN_ONLY("Hanya buka aplikasi/web"),
    UNAVAILABLE("Belum tersedia")
}

enum class ConnectorKind(val label: String) {
    BUILTIN("Bawaan"),
    THIRD_PARTY("Pihak ketiga"),
    IMPORTED("Manifest impor")
}

data class TeamConnector(
    val id: String,
    val name: String,
    val provider: String,
    val kind: ConnectorKind = ConnectorKind.THIRD_PARTY,
    val category: String = "Lainnya",
    val version: String = "1",
    val capabilities: List<String> = emptyList(),
    /** Team data categories this connector may touch when shared. */
    val dataCategories: List<TeamDataCategory> = emptyList(),
    val ownerLabel: String = TEAM_OWNER_LABEL,
    val status: ConnectorStatus = ConnectorStatus.NEEDS_CONNECT,
    /** Official https URL (connect page / web app). Never a credential. */
    val officialUrl: String = "",
    val connectMethod: String = "",
    val limitations: String = "",
    val lastCheckedEpochMs: Long = 0L,
    val lastReceiptSummary: String = "",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

data class ConnectorReceipt(
    val id: String = UUID.randomUUID().toString(),
    val connectorId: String,
    val connectorName: String,
    val taskId: String = "",
    val taskTitle: String = "",
    val accountId: String = TEAM_OWNER_ID,
    val accountLabel: String = TEAM_OWNER_LABEL,
    val atEpochMs: Long = System.currentTimeMillis(),
    val inputSummary: String = "",
    val outputSummary: String = "",
    val success: Boolean,
    val evidenceLink: String = ""
)

data class ConnectorSharePermission(
    val connectorId: String,
    val memberAccountId: String,
    val allowed: Boolean,
    val updatedBy: String = TEAM_OWNER_LABEL,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

object ConnectorCatalog {

    /** Built-ins that truly run via Android intents/SAF, no credentials. */
    fun builtins(): List<TeamConnector> = listOf(
        TeamConnector(
            id = "satu-meja-lokal", name = "Papan Kerja", provider = "Penyimpanan lokal aplikasi",
            kind = ConnectorKind.BUILTIN, category = "File",
            capabilities = listOf(
                "Papan otomatis per grup", "File bersama lokal",
                "Versi aktif tunggal", "Receipt lokal"
            ),
            dataCategories = listOf(TeamDataCategory.FILES, TeamDataCategory.TASKS),
            status = ConnectorStatus.CONNECTED,
            connectMethod = "Otomatis dari chat Ruang Ngopi grup aktif",
            limitations = "Hanya di perangkat ini, lintas akun dalam aplikasi"
        ),
        TeamConnector(
            id = "file-perangkat", name = "File Perangkat", provider = "Android SAF",
            kind = ConnectorKind.BUILTIN, category = "File",
            capabilities = listOf("Pilih file", "Simpan file"),
            dataCategories = listOf(TeamDataCategory.FILES),
            status = ConnectorStatus.CONNECTED,
            connectMethod = "Pemilih file Android",
            limitations = "Hanya file yang dipilih pemilik"
        ),
        TeamConnector(
            id = "kalender-android", name = "Kalender Android", provider = "Android",
            kind = ConnectorKind.BUILTIN, category = "Produktivitas",
            capabilities = listOf("Buat acara", "Buka kalender"),
            dataCategories = listOf(TeamDataCategory.TASKS),
            status = ConnectorStatus.CONNECTED,
            connectMethod = "Intent kalender Android",
            limitations = "Menulis acara lewat aplikasi kalender; baca penuh perlu izin kalender"
        ),
        TeamConnector(
            id = "email-intent", name = "Email", provider = "Android",
            kind = ConnectorKind.BUILTIN, category = "Komunikasi",
            capabilities = listOf("Kirim email", "Lampiran"),
            dataCategories = listOf(TeamDataCategory.FILES),
            status = ConnectorStatus.CONNECTED,
            connectMethod = "Intent email Android",
            limitations = "Pemilik menekan kirim di aplikasi email"
        ),
        TeamConnector(
            id = "browser-web", name = "Browser / Web", provider = "Android",
            kind = ConnectorKind.BUILTIN, category = "Web",
            capabilities = listOf("Buka URL aman https"),
            status = ConnectorStatus.CONNECTED,
            connectMethod = "Intent browser, hanya https",
            limitations = "Tidak mengakses akun web otomatis"
        ),
        TeamConnector(
            id = "github-release", name = "GitHub Release", provider = "GitHub",
            kind = ConnectorKind.BUILTIN, category = "Pengembangan",
            capabilities = listOf("Cek release Warkop Muse", "Auto-update"),
            status = ConnectorStatus.CONNECTED,
            officialUrl = "https://github.com/Cerminsiji/musemulti/releases",
            connectMethod = "API publik GitHub Release",
            limitations = "Hanya membaca release publik repo Warkop Muse"
        ),
        TeamConnector(
            id = "share-sheet", name = "Share Sheet Android", provider = "Android",
            kind = ConnectorKind.BUILTIN, category = "File",
            capabilities = listOf("Kirim file/teks", "Terima file"),
            dataCategories = listOf(TeamDataCategory.FILES),
            status = ConnectorStatus.CONNECTED,
            connectMethod = "Intent berbagi Android",
            limitations = "Pemilik memilih aplikasi tujuan"
        ),
        TeamConnector(
            id = "notifikasi-android", name = "Notifikasi Android", provider = "Android",
            kind = ConnectorKind.BUILTIN, category = "Sistem",
            capabilities = listOf("Notifikasi terfilter", "Privat di lockscreen"),
            status = ConnectorStatus.CONNECTED,
            connectMethod = "Izin notifikasi Android",
            limitations = "Hanya tugas/file/blocker/keputusan/konektor"
        ),
        TeamConnector(
            id = "clipboard", name = "Clipboard Terstruktur", provider = "Android",
            kind = ConnectorKind.BUILTIN, category = "Produktivitas",
            capabilities = listOf("Salin ringkasan tugas/keputusan"),
            dataCategories = listOf(TeamDataCategory.TASKS, TeamDataCategory.DECISIONS),
            status = ConnectorStatus.CONNECTED,
            connectMethod = "Clipboard Android atas aksi pemilik",
            limitations = "Tidak membaca clipboard diam-diam"
        ),
        TeamConnector(
            id = "kamera-galeri-mikrofon", name = "Kamera / Galeri / Mikrofon",
            provider = "Android", kind = ConnectorKind.BUILTIN, category = "Media",
            capabilities = listOf("Foto", "Pilih gambar", "Voice note"),
            dataCategories = listOf(TeamDataCategory.FILES),
            status = ConnectorStatus.CONNECTED,
            connectMethod = "Izin aplikasi + pemilih media Android",
            limitations = "Sesuai izin kamera/mikrofon yang diberikan pemilik"
        )
    )

    /**
     * Third-party catalog like the real Muse connectors. Honest status:
     * full API access needs each provider's official OAuth/API, completed by
     * the owner outside chat. No password/token is ever asked or stored here.
     */
    fun thirdParty(): List<TeamConnector> = listOf(
        thirdParty("gmail", "Gmail", "Google", "Komunikasi",
            listOf("Baca email", "Kirim email"), "https://mail.google.com"),
        thirdParty("google-calendar", "Google Calendar", "Google", "Produktivitas",
            listOf("Acara", "Pengingat"), "https://calendar.google.com"),
        thirdParty("google-docs", "Google Docs", "Google", "Dokumen",
            listOf("Dokumen bersama"), "https://docs.google.com"),
        thirdParty("google-sheets", "Google Sheets", "Google", "Dokumen",
            listOf("Spreadsheet"), "https://sheets.google.com"),
        thirdParty("github", "GitHub", "GitHub", "Pengembangan",
            listOf("Repo", "Issue", "Pull request"), "https://github.com"),
        thirdParty("canva", "Canva", "Canva", "Desain",
            listOf("Desain", "Ekspor"), "https://www.canva.com"),
        thirdParty("spotify", "Spotify", "Spotify", "Media",
            listOf("Playlist", "Putar lagu"), "https://open.spotify.com"),
        thirdParty("facebook", "Facebook", "Meta", "Sosial",
            listOf("Postingan", "Halaman"), "https://www.facebook.com"),
        thirdParty("instagram", "Instagram", "Meta", "Sosial",
            listOf("Postingan", "Reels"), "https://www.instagram.com"),
        thirdParty("threads", "Threads", "Meta", "Sosial",
            listOf("Postingan"), "https://www.threads.net"),
        thirdParty("whatsapp", "WhatsApp", "Meta", "Komunikasi",
            listOf("Pesan"), "https://www.whatsapp.com"),
        thirdParty("notion", "Notion", "Notion", "Dokumen",
            listOf("Halaman", "Database"), "https://www.notion.so"),
        thirdParty("slack", "Slack", "Slack", "Komunikasi",
            listOf("Channel", "Pesan"), "https://slack.com"),
        thirdParty("telegram", "Telegram", "Telegram", "Komunikasi",
            listOf("Pesan", "Channel"), "https://telegram.org"),
        thirdParty("youtube", "YouTube", "Google", "Media",
            listOf("Video", "Analitik channel"), "https://www.youtube.com")
    )

    private fun thirdParty(
        id: String, name: String, provider: String, category: String,
        capabilities: List<String>, url: String
    ) = TeamConnector(
        id = id, name = name, provider = provider,
        kind = ConnectorKind.THIRD_PARTY, category = category,
        capabilities = capabilities,
        dataCategories = listOf(TeamDataCategory.ANALYTICS),
        status = ConnectorStatus.NEEDS_CONNECT,
        officialUrl = url,
        connectMethod = "OAuth/API resmi $provider oleh pemilik, di luar chat",
        limitations = "Katalog + buka web resmi; akses API penuh perlu OAuth $provider"
    )

    fun seed(): List<TeamConnector> = builtins() + thirdParty()
}

object ConnectorLogic {

    fun connectorSurface(connectorId: String): String = "connector:$connectorId"

    /** Google Drive connectors were removed in 1.9.1; never show them. */
    fun isRemovedDriveConnectorId(connectorId: String): Boolean =
        connectorId.equals("satu-meja-drive", ignoreCase = true) ||
            connectorId.equals("google-drive-api", ignoreCase = true) ||
            connectorId.equals("google-drive", ignoreCase = true)

    fun isRemovedDriveConnector(connector: TeamConnector): Boolean =
        isRemovedDriveConnectorId(connector.id) ||
            connector.provider.equals("Google Drive", ignoreCase = true) ||
            connector.name.equals("Google Drive API", ignoreCase = true) ||
            connector.officialUrl.contains("drive.google.com", ignoreCase = true)

    /** Registry with catalog defaults; saved entries win over seed. */
    fun registry(state: TeamWorkspaceState): List<TeamConnector> {
        val saved = state.connectors
            .filterNot { isRemovedDriveConnector(it) }
            .associateBy { it.id }
        val seeded = ConnectorCatalog.seed()
            .filterNot { isRemovedDriveConnector(it) }
            .map { saved[it.id] ?: it }
        val imported = state.connectors.filter { connector ->
            !isRemovedDriveConnector(connector) &&
                ConnectorCatalog.seed().none { it.id == connector.id }
        }
        return seeded + imported
    }

    fun upsertConnector(
        state: TeamWorkspaceState,
        connector: TeamConnector,
        actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        if (isRemovedDriveConnector(connector)) return state
        val previous = registry(state).firstOrNull { it.id == connector.id }
        val saved = connector.copy(updatedAtEpochMs = now)
        var next = state.copy(
            connectors = state.connectors.filterNot { it.id == connector.id } + saved,
            audit = state.audit + TeamHistoryEntry(
                now, actor, "Registry konektor diubah",
                "${connector.name}: ${previous?.status?.label ?: "baru"} → ${connector.status.label}"
            )
        )
        if (previous != null && previous.status != connector.status &&
            (connector.status == ConnectorStatus.CONNECTED ||
                previous.status == ConnectorStatus.CONNECTED)
        ) {
            next = TeamLogic.notify(
                next, TeamNotifKind.CONNECTOR_CHANGED,
                "Konektor ${connector.name}: ${connector.status.label}",
                "Oleh $actor",
                dedupeKey = "connector:${connector.id}:${connector.status.name}",
                now = now
            )
        }
        return next
    }

    fun recordConnectorReceipt(
        state: TeamWorkspaceState,
        receipt: ConnectorReceipt
    ): TeamWorkspaceState {
        var next = state.copy(
            connectorReceipts = (listOf(receipt) + state.connectorReceipts).take(300)
        )
        val connector = registry(next).firstOrNull { it.id == receipt.connectorId }
        if (connector != null) {
            next = next.copy(
                connectors = next.connectors.filterNot { it.id == connector.id } +
                    connector.copy(
                        lastCheckedEpochMs = receipt.atEpochMs,
                        lastReceiptSummary =
                            (if (receipt.success) "Berhasil: " else "Gagal: ") +
                                receipt.outputSummary.ifBlank { receipt.inputSummary },
                        updatedAtEpochMs = receipt.atEpochMs
                    )
            )
        }
        return next
    }

    fun setConnectorPermission(
        state: TeamWorkspaceState,
        permission: ConnectorSharePermission
    ): TeamWorkspaceState = state.copy(
        connectorPermissions = state.connectorPermissions.filterNot {
            it.connectorId == permission.connectorId &&
                it.memberAccountId == permission.memberAccountId
        } + permission,
        audit = state.audit + TeamHistoryEntry(
            permission.updatedAtEpochMs, permission.updatedBy,
            "Izin konektor diubah",
            "${permission.connectorId} untuk ${permission.memberAccountId}: " +
                if (permission.allowed) "boleh" else "tidak boleh"
        )
    )

    /** Default private: owner always, explicit member, then all-members. */
    fun canUseConnector(
        state: TeamWorkspaceState,
        connectorId: String,
        accountId: String
    ): Boolean {
        if (accountId == TEAM_OWNER_ID) return true
        val explicit = state.connectorPermissions.firstOrNull {
            it.connectorId == connectorId && it.memberAccountId == accountId
        }
        if (explicit != null) return explicit.allowed
        val all = state.connectorPermissions.firstOrNull {
            it.connectorId == connectorId && it.memberAccountId == TEAM_ALL_MEMBERS
        }
        return all?.allowed ?: false
    }

    /**
     * Validate an imported connector manifest. Unknown connectors are data
     * only: https official URL required, no code, no credential fields.
     */
    fun parseManifest(raw: String): Result<List<TeamConnector>> = runCatching {
        val root = JSONObject(raw)
        val array = root.optJSONArray("connectors")
            ?: throw IllegalArgumentException("Manifest harus punya array \"connectors\"")
        require(array.length() in 1..100) { "Jumlah konektor tidak wajar" }
        List(array.length()) { i ->
            val o = array.getJSONObject(i)
            val id = o.optString("id").trim()
            val name = o.optString("name").trim()
            val url = o.optString("officialUrl").trim()
            require(id.matches(Regex("[a-z0-9][a-z0-9-]{1,60}"))) {
                "id konektor tidak valid: $id"
            }
            require(name.isNotBlank()) { "Nama konektor kosong" }
            require(url.startsWith("https://")) {
                "officialUrl harus https: $name"
            }
            val forbidden = listOf("password", "token", "secret", "apiKey", "credential")
            require(forbidden.none { o.has(it) }) {
                "Manifest tidak boleh berisi kredensial: $name"
            }
            require(
                !isRemovedDriveConnectorId(id) &&
                    !name.contains("Google Drive", ignoreCase = true) &&
                    !url.contains("drive.google.com", ignoreCase = true)
            ) { "Konektor Google Drive sudah dihapus dari Warkop Muse: $name" }
            TeamConnector(
                id = id,
                name = name,
                provider = o.optString("provider", "Pihak ketiga"),
                kind = ConnectorKind.IMPORTED,
                category = o.optString("category", "Lainnya"),
                version = o.optString("version", "1"),
                capabilities = o.optJSONArray("capabilities")?.let { ca ->
                    List(ca.length()) { j -> ca.optString(j) }.filter { it.isNotBlank() }
                } ?: emptyList(),
                dataCategories = o.optJSONArray("dataCategories")?.let { da ->
                    List(da.length()) { j ->
                        runCatching { TeamDataCategory.valueOf(da.optString(j)) }.getOrNull()
                    }.filterNotNull()
                } ?: emptyList(),
                ownerLabel = o.optString("owner", TEAM_OWNER_LABEL),
                status = ConnectorStatus.NEEDS_CONNECT,
                officialUrl = url,
                connectMethod = o.optString(
                    "connectMethod", "OAuth/API resmi penyedia oleh pemilik"
                ),
                limitations = o.optString(
                    "limitations", "Manifest impor; belum terhubung sampai OAuth selesai"
                )
            )
        }
    }

    fun exportManifest(connectors: List<TeamConnector>): String {
        val root = JSONObject()
        root.put("format", "warkop-rak-konektor")
        root.put("version", 1)
        root.put("connectors", JSONArray().apply {
            connectors.filterNot { isRemovedDriveConnector(it) }.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id); put("name", c.name)
                    put("provider", c.provider); put("category", c.category)
                    put("version", c.version)
                    put("capabilities", JSONArray(c.capabilities))
                    put("dataCategories", JSONArray(c.dataCategories.map { it.name }))
                    put("owner", c.ownerLabel)
                    put("status", c.status.name)
                    put("officialUrl", c.officialUrl)
                    put("connectMethod", c.connectMethod)
                    put("limitations", c.limitations)
                })
            }
        })
        return root.toString(2)
    }
}

object ConnectorCodec {
    fun encodeConnector(c: TeamConnector): JSONObject = JSONObject().apply {
        put("id", c.id); put("name", c.name); put("provider", c.provider)
        put("kind", c.kind.name); put("category", c.category)
        put("version", c.version)
        put("capabilities", JSONArray(c.capabilities))
        put("dataCategories", JSONArray(c.dataCategories.map { it.name }))
        put("ownerLabel", c.ownerLabel); put("status", c.status.name)
        put("officialUrl", c.officialUrl)
        put("connectMethod", c.connectMethod)
        put("limitations", c.limitations)
        put("lastChecked", c.lastCheckedEpochMs)
        put("lastReceiptSummary", c.lastReceiptSummary)
        put("updatedAt", c.updatedAtEpochMs)
    }

    fun decodeConnector(o: JSONObject): TeamConnector = TeamConnector(
        id = o.optString("id"),
        name = o.optString("name"),
        provider = o.optString("provider"),
        kind = runCatching { ConnectorKind.valueOf(o.optString("kind")) }
            .getOrDefault(ConnectorKind.THIRD_PARTY),
        category = o.optString("category", "Lainnya"),
        version = o.optString("version", "1"),
        capabilities = o.optJSONArray("capabilities")?.let { ca ->
            List(ca.length()) { j -> ca.optString(j) }
        } ?: emptyList(),
        dataCategories = o.optJSONArray("dataCategories")?.let { da ->
            List(da.length()) { j ->
                runCatching { TeamDataCategory.valueOf(da.optString(j)) }.getOrNull()
            }.filterNotNull()
        } ?: emptyList(),
        ownerLabel = o.optString("ownerLabel", TEAM_OWNER_LABEL),
        status = runCatching { ConnectorStatus.valueOf(o.optString("status")) }
            .getOrDefault(ConnectorStatus.NEEDS_CONNECT),
        officialUrl = o.optString("officialUrl"),
        connectMethod = o.optString("connectMethod"),
        limitations = o.optString("limitations"),
        lastCheckedEpochMs = o.optLong("lastChecked"),
        lastReceiptSummary = o.optString("lastReceiptSummary"),
        updatedAtEpochMs = o.optLong("updatedAt")
    )

    fun encodeReceipt(r: ConnectorReceipt): JSONObject = JSONObject().apply {
        put("id", r.id); put("connectorId", r.connectorId)
        put("connectorName", r.connectorName)
        put("taskId", r.taskId); put("taskTitle", r.taskTitle)
        put("accountId", r.accountId); put("accountLabel", r.accountLabel)
        put("at", r.atEpochMs)
        put("inputSummary", r.inputSummary)
        put("outputSummary", r.outputSummary)
        put("success", r.success); put("evidenceLink", r.evidenceLink)
    }

    fun decodeReceipt(o: JSONObject): ConnectorReceipt = ConnectorReceipt(
        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
        connectorId = o.optString("connectorId"),
        connectorName = o.optString("connectorName"),
        taskId = o.optString("taskId"),
        taskTitle = o.optString("taskTitle"),
        accountId = o.optString("accountId", TEAM_OWNER_ID),
        accountLabel = o.optString("accountLabel", TEAM_OWNER_LABEL),
        atEpochMs = o.optLong("at"),
        inputSummary = o.optString("inputSummary"),
        outputSummary = o.optString("outputSummary"),
        success = o.optBoolean("success"),
        evidenceLink = o.optString("evidenceLink")
    )

    fun encodePermission(p: ConnectorSharePermission): JSONObject = JSONObject().apply {
        put("connectorId", p.connectorId)
        put("memberAccountId", p.memberAccountId)
        put("allowed", p.allowed)
        put("updatedBy", p.updatedBy)
        put("updatedAt", p.updatedAtEpochMs)
    }

    fun decodePermission(o: JSONObject): ConnectorSharePermission =
        ConnectorSharePermission(
            connectorId = o.optString("connectorId"),
            memberAccountId = o.optString("memberAccountId"),
            allowed = o.optBoolean("allowed"),
            updatedBy = o.optString("updatedBy", TEAM_OWNER_LABEL),
            updatedAtEpochMs = o.optLong("updatedAt")
        )
}
