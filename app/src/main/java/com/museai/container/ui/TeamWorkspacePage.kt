package com.museai.container.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.museai.container.ConnectorLogic
import com.museai.container.ConnectorSharePermission
import com.museai.container.ConnectorStatus
import com.museai.container.RoutineApproval
import com.museai.container.SharePermission
import com.museai.container.TEAM_ALL_MEMBERS
import com.museai.container.TEAM_OWNER_ID
import com.museai.container.TEAM_OWNER_LABEL
import com.museai.container.TeamConnector
import com.museai.container.TeamDataCategory
import com.museai.container.TeamDecision
import com.museai.container.TeamDecisionStatus
import com.museai.container.TeamFile
import com.museai.container.TeamLogic
import com.museai.container.TeamTask
import com.museai.container.TeamRoleCard
import com.museai.container.TeamTaskStatus
import com.museai.container.TeamWorkspaceStore
import com.museai.container.HeldWake
import com.museai.container.OutboxStatus
import com.museai.container.MuseNetworkLogic
import com.museai.container.NetworkLinkStatus
import com.museai.container.SkillCatalog
import com.museai.container.Warkop196Logic
import com.museai.container.WarkopGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class TeamTab(val label: String) {
    BOARD("Papan Kerja"), SETTINGS("Pengaturan Tim")
}

private enum class TeamSettingsTab(val label: String) {
    CONNECTORS("Rak Konektor"), SKILLS("Rak Skill"), PERMISSIONS("Izin"),
    FILES("File"), DECISIONS("Keputusan"),
    NOTIFICATIONS("Notifikasi")
}

private fun fmtDate(epochMs: Long): String =
    if (epochMs <= 0L) "-" else SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault())
        .format(Date(epochMs))

private fun fmtSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
}

@Composable
fun TeamWorkspacePage(
    store: TeamWorkspaceStore,
    accounts: List<MuseAccount>,
    groups: List<WarkopGroup>,
    activeGroupId: String,
    activeGroupName: String = "Ruang Ngopi",
    groupMemberIds: Set<String> = emptySet(),
    warmAccountIds: Set<String> = emptySet(),
    recoveryStatuses: Map<String, String> = emptyMap(),
    onReleaseHeld: (List<HeldWake>) -> Unit = {},
    onRestoreGroups: (org.json.JSONArray, Boolean) -> Unit = { _, _ -> },
    onRestoreAccountMeta: (org.json.JSONArray) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val memberAccounts = accounts.filter {
        groupMemberIds.isEmpty() || it.id in groupMemberIds
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = store.state
    var tab by remember { mutableStateOf(TeamTab.BOARD) }
    var settingsTab by remember { mutableStateOf(TeamSettingsTab.CONNECTORS) }
    // No acting-as selector: the board fills itself from group chat and
    // the owner only confirms/corrects ambiguous updates.
    val actingAccountId = TEAM_OWNER_ID
    val actingLabel = TEAM_OWNER_LABEL
    val accountLabels = remember(accounts) { accounts.associate { it.id to it.label } }
    val unread = state.notifications.count { !it.read }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        store.setStatus(message)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MuseColors.CanvasBg)
            .statusBarsPadding()
            .padding(horizontal = 14.dp)
    ) {
        val pendingCount = state.pendingConfirmations
            .count { it.groupId == activeGroupId }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Papan Kerja • $activeGroupName",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 19.sp, fontWeight = FontWeight.Bold
                    ),
                    color = MuseColors.TextPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    "Otomatis dari Ruang Ngopi" +
                        if (pendingCount > 0) {
                            " • $pendingCount perlu konfirmasi"
                        } else {
                            ""
                        },
                    fontSize = 11.sp, color = MuseColors.TextSecondary
                )
            }
            Chip("Diagram", tab == TeamTab.BOARD) { tab = TeamTab.BOARD }
            Spacer(Modifier.size(6.dp))
            Chip("Pengaturan Tim", tab == TeamTab.SETTINGS) {
                tab = TeamTab.SETTINGS
            }
        }
        Spacer(Modifier.height(8.dp))

        store.statusMessage?.let { message ->
            Spacer(Modifier.height(6.dp))
            Text(message, fontSize = 11.sp, color = MuseColors.AccentText)
        }
        Spacer(Modifier.height(8.dp))

        Box(Modifier.weight(1f)) {
            when (tab) {
                TeamTab.BOARD -> TasksTab(
                    store, memberAccounts, accountLabels, activeGroupId,
                    actingAccountId, actingLabel, ::toast,
                    warmAccountIds, recoveryStatuses,
                    onReleaseHeld, groups, accounts,
                    onRestoreGroups, onRestoreAccountMeta
                )
                TeamTab.SETTINGS -> Column {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TeamSettingsTab.entries.forEach { item ->
                            val label = if (
                                item == TeamSettingsTab.NOTIFICATIONS &&
                                unread > 0
                            ) {
                                "${item.label} ($unread)"
                            } else {
                                item.label
                            }
                            Chip(label, settingsTab == item) {
                                settingsTab = item
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.weight(1f)) {
                        when (settingsTab) {
                            TeamSettingsTab.CONNECTORS -> ConnectorsTab(
                                store, memberAccounts, actingAccountId,
                                actingLabel, ::toast
                            )
                            TeamSettingsTab.SKILLS -> SkillsTab(store, ::toast)
                            TeamSettingsTab.PERMISSIONS -> PermissionsTab(
                                store, memberAccounts, actingLabel, ::toast
                            )
                            TeamSettingsTab.FILES -> FilesTab(
                                store, activeGroupId, actingAccountId,
                                actingLabel, ::toast
                            )
                            TeamSettingsTab.DECISIONS -> DecisionsTab(
                                store, activeGroupId, actingLabel, ::toast
                            )
                            TeamSettingsTab.NOTIFICATIONS ->
                                NotificationsTab(store)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(70.dp))
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MuseColors.Accent else MuseColors.SurfaceSoft,
        border = BorderStroke(
            1.dp, if (selected) MuseColors.Accent else MuseColors.BorderSubtle
        )
    ) {
        Box(
            Modifier.height(34.dp).padding(horizontal = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = if (selected) Color.White else MuseColors.TextPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SmallButton(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MuseColors.AccentSoft,
        border = BorderStroke(1.dp, MuseColors.AccentBorder)
    ) {
        Box(
            Modifier.height(34.dp).padding(horizontal = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = MuseColors.AccentText, maxLines = 1
            )
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MuseColors.SurfaceWhite,
        border = BorderStroke(1.dp, MuseColors.BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) { content() }
    }
}

@Composable
private fun StatusPill(text: String, danger: Boolean = false, ok: Boolean = false) {
    Surface(
        shape = CircleShape,
        color = when {
            danger -> MuseColors.StatusDangerBg
            ok -> MuseColors.StatusLiveBg
            else -> MuseColors.StatusInfoBg
        }
    ) {
        Text(
            text, fontSize = 10.sp, fontWeight = FontWeight.Bold,
            color = when {
                danger -> MuseColors.StatusDangerText
                ok -> MuseColors.StatusLiveText
                else -> MuseColors.StatusInfoText
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1
        )
    }
}


@Composable
private fun ConfirmationQueueSection(
    store: TeamWorkspaceStore,
    activeGroupId: String,
    actingLabel: String,
    toast: (String) -> Unit
) {
    val pending = store.state.pendingConfirmations
        .filter { it.groupId == activeGroupId }
    if (pending.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Antrean konfirmasi (${pending.size})",
            fontWeight = FontWeight.Bold, fontSize = 15.sp,
            color = MuseColors.TextPrimary
        )
        pending.forEach { item ->
            Card {
                Text(
                    item.title, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    color = MuseColors.TextPrimary
                )
                if (item.detail.isNotBlank()) {
                    Text(item.detail, fontSize = 11.sp,
                        color = MuseColors.TextSecondary)
                }
                Text(
                    "Alasan: ${item.reason}",
                    fontSize = 11.sp, color = MuseColors.StatusDangerText
                )
                Text(
                    "Sumber: ${item.sourceLabel} • ${fmtDate(item.createdAtEpochMs)}" +
                        " • keyakinan ${item.confidence}%",
                    fontSize = 10.sp, color = MuseColors.TextMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallButton("Terima") {
                        store.acceptConfirmation(item.id, actingLabel)
                        toast("Update diterima masuk papan.")
                    }
                    SmallButton("Tolak") {
                        store.rejectConfirmation(item.id, actingLabel)
                        toast("Update ditolak; papan tidak berubah.")
                    }
                }
            }
        }
    }
}

@Composable
private fun Warkop196Section(
    store: TeamWorkspaceStore,
    activeGroupId: String,
    memberAccounts: List<MuseAccount>,
    accountLabels: Map<String, String>,
    toast: (String) -> Unit,
    onReleaseHeld: (List<HeldWake>) -> Unit,
    groups: List<WarkopGroup>,
    allAccounts: List<MuseAccount>,
    onRestoreGroups: (org.json.JSONArray, Boolean) -> Unit,
    onRestoreAccountMeta: (org.json.JSONArray) -> Unit
) {
    val state = store.state
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var passphrase by remember { mutableStateOf("") }
    var takeoverReason by remember { mutableStateOf("") }
    var pendingPayload by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var pendingPreview by remember {
        mutableStateOf<Warkop196Logic.BackupPreview?>(null)
    }
    val outbox = state.outbox.filter { it.groupId == activeGroupId }
    val held = state.heldWakes.filter { it.groupId == activeGroupId }
    val receipts = state.messageReceipts
        .filter { it.groupId == activeGroupId }.takeLast(3).reversed()
    val stale = state.tasks.filter {
        it.groupId == activeGroupId && Warkop196Logic.canTakeover(state, it)
    }
    val summary = store.dailySummary(activeGroupId)

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val groupsJson = org.json.JSONArray().apply {
                        groups.forEach { group ->
                            put(org.json.JSONObject().apply {
                                put("id", group.id); put("name", group.name)
                                put("roomName", group.roomName)
                                put(
                                    "memberAccountIds",
                                    org.json.JSONArray(group.memberAccountIds)
                                )
                                put("accentId", group.accentId)
                                put("iconId", group.iconId)
                                put("createdAt", group.createdAt)
                                put("instructionTemplate", group.instructionTemplate)
                            })
                        }
                    }
                    val accountsJson = org.json.JSONArray().apply {
                        allAccounts.forEach { account ->
                            put(org.json.JSONObject().apply {
                                put("id", account.id)
                                put("label", account.label)
                                put("accentId", account.accentId)
                                put("avatarIconId", account.avatarIconId)
                                put("isPinned", account.isPinned)
                                put("sortOrder", account.sortOrder)
                                put("status", account.status.name)
                                put("targetUrl", account.targetUrl)
                                put("lastOpenedText", account.lastOpenedText)
                                put(
                                    "sessionExpired",
                                    account.sessionExpired
                                )
                                account.usageQuota?.let { quota ->
                                    put(
                                        "usageQuota",
                                        org.json.JSONObject().apply {
                                            put("planName", quota.planName)
                                            quota.weeklyUsedPercent?.let {
                                                put("weeklyUsedPercent", it)
                                            }
                                            put(
                                                "weeklyResetText",
                                                quota.weeklyResetText
                                            )
                                            put(
                                                "syncedAtEpochMs",
                                                quota.syncedAtEpochMs
                                            )
                                            put(
                                                "syncedAtText",
                                                quota.syncedAtText
                                            )
                                        }
                                    )
                                }
                            })
                        }
                    }
                    val envelope = store.exportBoardBackup(
                        passphrase.toCharArray(), groupsJson, accountsJson
                    )
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(envelope.toString(2).toByteArray(Charsets.UTF_8))
                    } ?: error("Tidak bisa menulis file backup")
                }
            }
            toast(
                result.fold(
                    { "Backup Papan Kerja terenkripsi tersimpan. " +
                        "Tanpa passphrase backup tidak bisa dibuka." },
                    { "Backup gagal: ${it.message}" }
                )
            )
        }
    }
    // 1.9.9: local PDF daily report, no cookie/credentials inside.
    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val lines = mutableListOf<String>()
                    lines += "Laporan Harian Papan Kerja"
                    lines += "Ringkasan: selesai ${summary.done}, " +
                        "blocker ${summary.blockers}, " +
                        "keputusan ${summary.decisions}, " +
                        "handoff ${summary.handoffs}"
                    lines += ""
                    state.tasks.filter { it.groupId == activeGroupId }
                        .forEach { task ->
                            lines += "- [${task.status}] ${task.title}" +
                                if (task.stageName.isNotBlank()) {
                                    " (${task.stageName})"
                                } else {
                                    ""
                                }
                            if (task.evidenceText.isNotBlank()) {
                                lines += "  Bukti: ${task.evidenceText}"
                            }
                        }
                    val document = android.graphics.pdf.PdfDocument()
                    val paint = android.graphics.Paint().apply {
                        textSize = 12f
                    }
                    var pageNumber = 1
                    var index = 0
                    while (index < lines.size || pageNumber == 1) {
                        val page = document.startPage(
                            android.graphics.pdf.PdfDocument.PageInfo
                                .Builder(595, 842, pageNumber).create()
                        )
                        var y = 48f
                        while (index < lines.size && y < 800f) {
                            page.canvas.drawText(
                                lines[index].take(95), 40f, y, paint
                            )
                            y += 18f
                            index++
                        }
                        document.finishPage(page)
                        pageNumber++
                        if (index >= lines.size) break
                    }
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        document.writeTo(out)
                    } ?: error("Tidak bisa menulis PDF")
                    document.close()
                }
            }
            toast(
                result.fold(
                    { "PDF laporan Papan Kerja tersimpan." },
                    { "Ekspor PDF gagal: ${it.message}" }
                )
            )
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.readText()
                        ?: error("File backup tidak terbaca")
                    store.previewBoardBackup(
                        org.json.JSONObject(raw), passphrase.toCharArray()
                    )
                }
            }
            result.fold(
                { (payload, preview) ->
                    pendingPayload = payload
                    pendingPreview = preview
                },
                { toast("Impor gagal: ${it.message}") }
            )
        }
    }

    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Outbox, anggaran bangun & backup",
                    fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    color = MuseColors.TextPrimary
                )
                Text(
                    summary.text, fontSize = 11.sp,
                    color = MuseColors.TextSecondary
                )
            }
            SmallButton(if (expanded) "Tutup" else "Buka") {
                expanded = !expanded
            }
        }
        if (held.isNotEmpty()) {
            Text(
                "⏸ ${held.size} bangun tertahan anggaran",
                fontSize = 11.sp, color = MuseColors.StatusDangerText
            )
        }
        if (!expanded) return@Card
        Spacer(Modifier.height(6.dp))
        Text(
            "Outbox: " + OutboxStatus.entries.joinToString(" • ") { status ->
                "${status.label} ${outbox.count { it.status == status }}"
            },
            fontSize = 11.sp, color = MuseColors.TextPrimary
        )
        receipts.forEach { receipt ->
            Text(
                "✓ Receipt: ${receipt.recipientLabel} menerima pesan " +
                    receipt.messageId.take(8),
                fontSize = 11.sp, color = MuseColors.TextSecondary
            )
        }
        held.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "⏸ ${item.senderLabel} → ${item.targetLabel}: ${item.reason}",
                    fontSize = 11.sp, color = MuseColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                SmallButton("Lepas") { onReleaseHeld(listOf(item)) }
            }
        }
        if (held.size > 1) {
            SmallButton("Lepas semua tertahan") { onReleaseHeld(held) }
        }
        if (stale.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Pemilik diam lama — ambil alih wajib alasan",
                fontWeight = FontWeight.Bold, fontSize = 12.sp,
                color = MuseColors.TextPrimary
            )
            OutlinedTextField(
                value = takeoverReason,
                onValueChange = { takeoverReason = it },
                label = { Text("Alasan ambil alih") },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            stale.forEach { task ->
                Text(
                    "• ${task.title} (pemilik " +
                        (accountLabels[task.ownerAccountId]
                            ?: task.ownerAccountId) + ")",
                    fontSize = 11.sp, color = MuseColors.TextPrimary
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    memberAccounts
                        .filter { it.id != task.ownerAccountId }
                        .forEach { account ->
                            Chip(account.label, false) {
                                toast(
                                    store.takeoverTask(
                                        task.id, account.id, account.label,
                                        takeoverReason, TEAM_OWNER_LABEL
                                    )
                                )
                            }
                        }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Backup terenkripsi papan + grup + metadata akun " +
                "(nama, pin, urutan, weekly). Cookie sesi login ada " +
                "di Pengaturan → Backup Lokal. Passphrase hilang = " +
                "backup tidak bisa dibuka.",
            fontSize = 11.sp, color = MuseColors.TextSecondary
        )
        OutlinedTextField(
            value = passphrase,
            onValueChange = { passphrase = it },
            label = { Text("Passphrase backup (min. 8 karakter)") },
            modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("Ekspor backup") {
                if (passphrase.length < 8) {
                    toast("Passphrase backup minimal 8 karakter")
                } else {
                    exportLauncher.launch("warkop-papan-kerja-backup.json")
                }
            }
            SmallButton("Ekspor PDF laporan") {
                pdfLauncher.launch("laporan-papan-kerja.pdf")
            }
            SmallButton("Impor backup") {
                if (passphrase.length < 8) {
                    toast("Isi passphrase backup dulu (min. 8 karakter)")
                } else {
                    importLauncher.launch(arrayOf("application/json", "*/*"))
                }
            }
        }
    }

    val preview = pendingPreview
    val payload = pendingPayload
    if (preview != null && payload != null) {
        AlertDialog(
            onDismissRequest = {
                pendingPreview = null; pendingPayload = null
            },
            title = { Text("Pratinjau backup") },
            text = {
                Text(
                    "Diekspor ${fmtDate(preview.exportedAtEpochMs)}\n" +
                        "${preview.tasks} tugas • ${preview.decisions} keputusan • " +
                        "${preview.files} file • ${preview.receipts} receipt\n" +
                        "${preview.groups} grup • ${preview.accounts} akun\n\n" +
                        "Gabung: tambah yang belum ada, tanpa duplikat. " +
                        "Ganti: papan dan grup diganti isi backup."
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        store.applyBoardBackup(payload, replace = false)
                        onRestoreGroups(
                            payload.optJSONArray("groups")
                                ?: org.json.JSONArray(), false
                        )
                        onRestoreAccountMeta(
                            payload.optJSONArray("accounts")
                                ?: org.json.JSONArray()
                        )
                        pendingPreview = null; pendingPayload = null
                        toast("Backup digabung tanpa duplikat")
                    }) { Text("Gabung") }
                    TextButton(onClick = {
                        store.applyBoardBackup(payload, replace = true)
                        onRestoreGroups(
                            payload.optJSONArray("groups")
                                ?: org.json.JSONArray(), true
                        )
                        onRestoreAccountMeta(
                            payload.optJSONArray("accounts")
                                ?: org.json.JSONArray()
                        )
                        pendingPreview = null; pendingPayload = null
                        toast("Backup dipulihkan (ganti)")
                    }) { Text("Ganti") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingPreview = null; pendingPayload = null
                }) { Text("Batal") }
            }
        )
    }
}


@Composable
private fun MuseNetworkSection(
    store: TeamWorkspaceStore,
    activeGroupId: String,
    memberAccounts: List<MuseAccount>,
    accountLabels: Map<String, String>,
    toast: (String) -> Unit
) {
    val state = store.state
    val clipboard = LocalClipboardManager.current
    val optIn = activeGroupId in state.networkOptInGroups
    val links = state.networkLinks.filter { it.groupId == activeGroupId }
    val blockers = state.tasks.filter {
        it.groupId == activeGroupId &&
            it.status == TeamTaskStatus.BLOCKER
    }
    var receiptText by remember { mutableStateOf("") }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Muse Network antar anggota grup",
                    fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    color = MuseColors.TextPrimary
                )
                Text(
                    "Antisipasi blocker: diskusi antar Muse grup aktif. " +
                        "Aplikasi tidak bisa membuat koneksi otomatis; " +
                        "persetujuan tetap di pemilik akun. Status di " +
                        "sini jujur, terhubung hanya bila dikonfirmasi manual.",
                    fontSize = 11.sp, color = MuseColors.TextSecondary
                )
            }
            Switch(
                checked = optIn,
                onCheckedChange = { enabled ->
                    store.mutate { current ->
                        var next = MuseNetworkLogic.setOptIn(
                            current, activeGroupId, enabled
                        )
                        if (enabled) {
                            next = MuseNetworkLogic.ensurePairCards(
                                next, activeGroupId,
                                memberAccounts.map { it.id to it.label }
                            )
                        }
                        next
                    }
                    toast(
                        if (enabled) {
                            "Muse Network grup ini opt-in; kartu pasangan disiapkan"
                        } else {
                            "Muse Network grup ini dimatikan"
                        }
                    )
                }
            )
        }
        Text(
            MuseNetworkLogic.CONNECTION_CHECKLIST,
            fontSize = 10.sp, color = MuseColors.TextMuted
        )
        if (!optIn) return@Card
        if (links.isEmpty()) {
            SmallButton("Siapkan kartu pasangan") {
                store.mutate {
                    MuseNetworkLogic.ensurePairCards(
                        it, activeGroupId,
                        memberAccounts.map { a -> a.id to a.label }
                    )
                }
            }
        }
        links.forEach { link ->
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${link.accountALabel} ↔ ${link.accountBLabel}",
                    fontWeight = FontWeight.Bold, fontSize = 12.sp,
                    color = MuseColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(
                    link.status.label,
                    ok = link.status ==
                        NetworkLinkStatus.CONNECTED_CONFIRMED
                )
            }
            if (link.lastReceiptText.isNotBlank()) {
                Text(
                    "Receipt diskusi: ${link.lastReceiptText}",
                    fontSize = 11.sp, color = MuseColors.TextSecondary
                )
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SmallButton("Siapkan undangan") {
                    clipboard.setText(
                        AnnotatedString(
                            MuseNetworkLogic.invitationText(link, "grup ini")
                        )
                    )
                    store.mutate {
                        MuseNetworkLogic.setLinkStatus(
                            it, link.id,
                            NetworkLinkStatus.INVITE_PREPARED
                        )
                    }
                    toast("Teks undangan tersalin; kirim lewat Muse Network")
                }
                SmallButton("Menunggu persetujuan") {
                    store.mutate {
                        MuseNetworkLogic.setLinkStatus(
                            it, link.id,
                            NetworkLinkStatus.WAITING_APPROVAL
                        )
                    }
                }
                SmallButton("Tarik (withdrawal)") {
                    store.mutate {
                        MuseNetworkLogic.setLinkStatus(
                            it, link.id, NetworkLinkStatus.WITHDRAWN
                        )
                    }
                    toast("Koneksi ditandai ditarik; paket lama tidak dipakai lagi")
                }
                SmallButton("Konfirmasi terhubung") {
                    store.mutate {
                        MuseNetworkLogic.setLinkStatus(
                            it, link.id,
                            NetworkLinkStatus.CONNECTED_CONFIRMED
                        )
                    }
                    toast("Ditandai terhubung berdasarkan konfirmasi manual")
                }
            }
            blockers.forEach { task ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "⛔ ${task.title}",
                        fontSize = 11.sp, color = MuseColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    SmallButton("Paket diskusi blocker") {
                        clipboard.setText(
                            AnnotatedString(
                                MuseNetworkLogic.blockerPacket(
                                    store.state, task, accountLabels
                                )
                            )
                        )
                        toast(
                            "Paket diskusi blocker tersalin untuk " +
                                "Muse Network"
                        )
                    }
                }
            }
        }
        if (links.isNotEmpty() && blockers.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = receiptText,
                onValueChange = { receiptText = it },
                label = {
                    Text("Hasil diskusi / keputusan dari Muse Network")
                },
                modifier = Modifier.fillMaxWidth(), singleLine = false
            )
            SmallButton("Catat receipt + jadikan keputusan aktif") {
                val link = links.first()
                val task = blockers.first()
                if (receiptText.isBlank()) {
                    toast("Isi hasil diskusi dulu")
                } else {
                    store.mutate {
                        MuseNetworkLogic.recordDiscussionReceipt(
                            it, link.id, task, receiptText,
                            decisionTitle = receiptText.lineSequence()
                                .firstOrNull()?.take(90) ?: ""
                        )
                    }
                    receiptText = ""
                    toast("Receipt tercatat; keputusan aktif diperbarui")
                }
            }
        }
    }
}


@Composable
private fun SourceUpdatesSection(
    store: TeamWorkspaceStore,
    activeGroupId: String
) {
    val updates = store.state.boardUpdates
        .filter { it.groupId == activeGroupId }
        .take(8)
    if (updates.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Update otomatis terakhir dari Ruang Ngopi",
            fontWeight = FontWeight.Bold, fontSize = 14.sp,
            color = MuseColors.TextPrimary
        )
        updates.forEach { update ->
            Text(
                "${fmtDate(update.atEpochMs)} • ${update.senderLabel}: " +
                    "${update.summary} (${update.confidence}%" +
                    if (update.applied) ")" else ", menunggu konfirmasi)",
                fontSize = 10.sp, color = MuseColors.TextMuted
            )
        }
    }
}

@Composable
private fun RoleCardsSection(
    store: TeamWorkspaceStore,
    accounts: List<MuseAccount>,
    actingAccountId: String,
    actingLabel: String,
    toast: (String) -> Unit,
    activeGroupId: String = "",
    warmAccountIds: Set<String> = emptySet(),
    recoveryStatuses: Map<String, String> = emptyMap()
) {
    val state = store.state
    var expandedAccountId by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Kartu peran tim",
            fontWeight = FontWeight.Bold, fontSize = 15.sp,
            color = MuseColors.TextPrimary
        )
        accounts.forEach { account ->
            val card = state.roleCards.firstOrNull {
                it.accountId == account.id && it.groupId == activeGroupId
            }
            val myTasks = state.tasks.filter {
                it.groupId == activeGroupId &&
                    (it.ownerAccountId == account.id ||
                        it.handoffToAccountId == account.id)
            }
            val activeTasks = myTasks.filter { it.status != TeamTaskStatus.DONE }
            val blockers = myTasks.filter { it.status == TeamTaskStatus.BLOCKER }
            val evidenceFiles = myTasks.mapNotNull { task ->
                state.files.firstOrNull { it.id == task.evidenceFileId }
            }.distinctBy { it.id }
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            account.label, fontWeight = FontWeight.Bold,
                            fontSize = 14.sp, color = account.identityColor
                        )
                        Text(
                            card?.role?.ifBlank { "Peran belum diisi" }
                                ?: "Peran belum diisi",
                            fontSize = 12.sp, color = MuseColors.AccentText
                        )
                    }
                    StatusPill(
                        card?.statusText?.ifBlank { "Belum update" }
                            ?: "Belum update",
                        danger = blockers.isNotEmpty()
                    )
                }
                Text(
                    recoveryStatuses[account.id]
                        ?: card?.wakeStatus?.takeIf { it.isNotBlank() }
                        ?: if (account.id in warmAccountIds) {
                            "Aktif • anggota grup aktif"
                        } else {
                            "Antre bangun • anggota grup aktif"
                        },
                    fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = MuseColors.AccentText
                )
                if ((card?.heartbeatAtEpochMs ?: 0L) > 0L) {
                    Text(
                        "Heartbeat papan: ${fmtDate(card!!.heartbeatAtEpochMs)}",
                        fontSize = 10.sp, color = MuseColors.TextMuted
                    )
                }
                if (activeTasks.isNotEmpty()) {
                    activeTasks.take(4).forEach { task ->
                        Text(
                            "• [${task.status.label}] ${task.title}" +
                                " • tenggat ${fmtDate(task.dueAtEpochMs)}",
                            fontSize = 11.sp, color = MuseColors.TextPrimary
                        )
                    }
                } else {
                    Text("Tidak ada tugas aktif.", fontSize = 11.sp,
                        color = MuseColors.TextMuted)
                }
                if (evidenceFiles.isNotEmpty()) {
                    Text(
                        "File/bukti: " + evidenceFiles.joinToString {
                            "${it.name} v${it.activeVersion}"
                        },
                        fontSize = 11.sp, color = MuseColors.StatusLiveText
                    )
                }
                if (blockers.isNotEmpty()) {
                    Text(
                        "Blocker: " + blockers.joinToString { it.title },
                        fontSize = 11.sp, color = MuseColors.StatusDangerText
                    )
                }
                if (!card?.lastUpdate.isNullOrBlank()) {
                    Text(
                        "Update terakhir (${fmtDate(card!!.updatedAtEpochMs)}): " +
                            card.lastUpdate,
                        fontSize = 11.sp, color = MuseColors.TextSecondary
                    )
                }
                // History hidden behind a tap; no manual edit/journal path.
                if (!card?.journal.isNullOrEmpty()) {
                    Text(
                        if (expandedAccountId == account.id) {
                            "Sembunyikan riwayat"
                        } else {
                            "Riwayat"
                        },
                        fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        color = MuseColors.AccentText,
                        modifier = Modifier.clickable {
                            expandedAccountId =
                                if (expandedAccountId == account.id) null
                                else account.id
                        }
                    )
                    if (expandedAccountId == account.id) {
                        card?.journal?.takeLast(8)?.reversed()
                            ?.forEach { entry ->
                                Text(
                                    "${fmtDate(entry.atEpochMs)} • " +
                                        "${entry.actor}: ${entry.detail}",
                                    fontSize = 10.sp,
                                    color = MuseColors.TextMuted
                                )
                            }
                    }
                }
            }
        }
    }

}


@Composable
private fun BoardSummarySections(
    store: TeamWorkspaceStore,
    activeGroupId: String
) {
    val state = store.state
    val decisions = TeamLogic.boardDecisions(state, activeGroupId)
        .filter { it.status == TeamDecisionStatus.ACTIVE }.take(3)
    val files = TeamLogic.boardFiles(state, activeGroupId).take(5)
    val notifications = state.notifications
        .filter { it.groupId.isBlank() || it.groupId == activeGroupId }
        .take(5)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (decisions.isNotEmpty()) {
            Text(
                "Keputusan terakhir", fontWeight = FontWeight.Bold,
                fontSize = 15.sp, color = MuseColors.TextPrimary
            )
            decisions.forEach { decision ->
                Card {
                    Text(
                        decision.title, fontWeight = FontWeight.Bold,
                        fontSize = 13.sp, color = MuseColors.TextPrimary
                    )
                    if (decision.body.isNotBlank()) {
                        Text(
                            decision.body, fontSize = 11.sp,
                            color = MuseColors.TextSecondary, maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        if (files.isNotEmpty()) {
            Text(
                "File / bukti", fontWeight = FontWeight.Bold,
                fontSize = 15.sp, color = MuseColors.TextPrimary
            )
            files.forEach { file ->
                Text(
                    "• ${file.name} v${file.activeVersion} • lokal",
                    fontSize = 11.sp, color = MuseColors.TextPrimary
                )
            }
        }
        if (notifications.isNotEmpty()) {
            Text(
                "Notifikasi penting", fontWeight = FontWeight.Bold,
                fontSize = 15.sp, color = MuseColors.TextPrimary
            )
            notifications.forEach { notif ->
                Text(
                    "• ${notif.title}" +
                        if (notif.body.isNotBlank()) ": ${notif.body}" else "",
                    fontSize = 11.sp,
                    color = if (notif.read) {
                        MuseColors.TextMuted
                    } else {
                        MuseColors.TextPrimary
                    },
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// ---------------- Tugas / workflow ----------------

@Composable
private fun TasksTab(
    store: TeamWorkspaceStore,
    accounts: List<MuseAccount>,
    accountLabels: Map<String, String>,
    activeGroupId: String,
    actingAccountId: String,
    actingLabel: String,
    toast: (String) -> Unit,
    warmAccountIds: Set<String> = emptySet(),
    recoveryStatuses: Map<String, String> = emptyMap(),
    onReleaseHeld: (List<HeldWake>) -> Unit = {},
    groups: List<WarkopGroup> = emptyList(),
    allAccounts: List<MuseAccount> = emptyList(),
    onRestoreGroups: (org.json.JSONArray, Boolean) -> Unit = { _, _ -> },
    onRestoreAccountMeta: (org.json.JSONArray) -> Unit = {}
) {
    val state = store.state
    var editing by remember { mutableStateOf<TeamTask?>(null) }
    var historyTaskId by remember { mutableStateOf<String?>(null) }

    val tasks = state.tasks.filter { it.groupId == activeGroupId }

    val unreadNotifs = state.notifications.filter {
        !it.read && (it.groupId.isBlank() || it.groupId == activeGroupId)
    }
    val blockerTasks = tasks.filter { it.status == TeamTaskStatus.BLOCKER }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (unreadNotifs.isNotEmpty() || blockerTasks.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (blockerTasks.isNotEmpty()) {
                        MuseColors.StatusDangerBg
                    } else {
                        MuseColors.StatusInfoBg
                    },
                    border = BorderStroke(
                        1.dp,
                        if (blockerTasks.isNotEmpty()) {
                            MuseColors.StatusDanger
                        } else {
                            MuseColors.AccentBorder
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Perlu perhatian",
                                fontWeight = FontWeight.Bold, fontSize = 13.sp,
                                color = MuseColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (blockerTasks.isNotEmpty()) {
                                StatusPill("${blockerTasks.size} blocker", danger = true)
                            }
                            if (unreadNotifs.isNotEmpty()) {
                                Spacer(Modifier.size(5.dp))
                                StatusPill("${unreadNotifs.size} notifikasi")
                            }
                        }
                        blockerTasks.take(3).forEach { task ->
                            Text(
                                "⛔ ${task.title} • pemilik " +
                                    (accountLabels[task.ownerAccountId]
                                        ?: task.ownerAccountId.ifBlank { "-" }),
                                fontSize = 11.sp,
                                color = MuseColors.StatusDangerText,
                                maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                        }
                        unreadNotifs.take(3).forEach { notif ->
                            Text(
                                "🔔 ${notif.title}" +
                                    if (notif.body.isNotBlank()) {
                                        ": ${notif.body}"
                                    } else {
                                        ""
                                    },
                                fontSize = 11.sp, color = MuseColors.TextPrimary,
                                maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (unreadNotifs.isNotEmpty()) {
                            SmallButton("Tandai notifikasi dibaca") {
                                store.mutate {
                                    TeamLogic.markNotificationsRead(it)
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            ConfirmationQueueSection(store, activeGroupId, actingLabel, toast)
        }
        item {
            Warkop196Section(
                store, activeGroupId, accounts, accountLabels, toast,
                onReleaseHeld, groups, allAccounts,
                onRestoreGroups, onRestoreAccountMeta
            )
        }
        item {
            MuseNetworkSection(
                store, activeGroupId, accounts, accountLabels, toast
            )
        }
        item {
            RoleCardsSection(
                store, accounts, actingAccountId, actingLabel, toast,
                activeGroupId, warmAccountIds, recoveryStatuses
            )
        }
        item {
            SourceUpdatesSection(store, activeGroupId)
        }
        item {
            Text(
                "Diagram workflow",
                fontWeight = FontWeight.Bold, fontSize = 15.sp,
                color = MuseColors.TextPrimary
            )
            Text(
                "Antre → Pending → Dikerjakan → Review → Selesai. " +
                    "Blocker jalur peringatan yang tetap mengalir: " +
                    "pemilik wajib mengerjakan workaround, meneruskan " +
                    "info, lalu handoff — bukan jalan buntu.",
                fontSize = 11.sp, color = MuseColors.TextSecondary
            )
        }
            if (tasks.isEmpty()) {
                item {
                    Text(
                        "Belum ada tugas. Akan terisi otomatis dari chat grup.",
                        fontSize = 12.sp, color = MuseColors.TextSecondary
                    )
                }
            }
            // Diagram vertikal: rel tahap di kiri, kartu tugas di
            // tahapnya. Terbaca di layar kecil tanpa kolom sempit.
            listOf(
                TeamTaskStatus.QUEUE, TeamTaskStatus.PENDING,
                TeamTaskStatus.RUNNING, TeamTaskStatus.REVIEW,
                TeamTaskStatus.BLOCKER, TeamTaskStatus.DONE
            ).forEach { stage ->
                val stageTasks = tasks.filter { it.status == stage }
                item(key = "stage_${stage.name}") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = when (stage) {
                                TeamTaskStatus.BLOCKER ->
                                    MuseColors.StatusDanger
                                TeamTaskStatus.DONE ->
                                    MuseColors.StatusLive
                                TeamTaskStatus.RUNNING -> MuseColors.Accent
                                else -> MuseColors.SurfaceSoft
                            },
                            border = BorderStroke(
                                1.dp, MuseColors.BorderSubtle
                            )
                        ) {
                            Box(
                                Modifier.size(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    when (stage) {
                                        TeamTaskStatus.QUEUE -> "○"
                                        TeamTaskStatus.PENDING -> "◌"
                                        TeamTaskStatus.RUNNING -> "●"
                                        TeamTaskStatus.REVIEW -> "◐"
                                        TeamTaskStatus.BLOCKER -> "!"
                                        TeamTaskStatus.DONE -> "✓"
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (
                                        stage == TeamTaskStatus.QUEUE
                                    ) {
                                        MuseColors.TextSecondary
                                    } else {
                                        Color.White
                                    }
                                )
                            }
                        }
                        Text(
                            stage.label, fontWeight = FontWeight.Bold,
                            fontSize = 13.sp, color = MuseColors.TextPrimary
                        )
                        StatusPill(
                            "${stageTasks.size} tugas",
                            danger = stage == TeamTaskStatus.BLOCKER &&
                                stageTasks.isNotEmpty(),
                            ok = stage == TeamTaskStatus.DONE &&
                                stageTasks.isNotEmpty()
                        )
                        if (stage != TeamTaskStatus.DONE) {
                            Text(
                                if (stage == TeamTaskStatus.BLOCKER) {
                                    "↪ workaround → info diteruskan → handoff"
                                } else {
                                    "↓"
                                },
                                fontSize = 11.sp,
                                color = MuseColors.TextMuted
                            )
                        }
                    }
                }
                if (stageTasks.isEmpty()) {
                    item(key = "stage_empty_${stage.name}") {
                        Text(
                            "— kosong —", fontSize = 11.sp,
                            color = MuseColors.TextMuted,
                            modifier = Modifier.padding(start = 31.dp)
                        )
                    }
                }
            items(stageTasks, key = { it.id }) { task ->
                val lock = TeamLogic.activeLock(state, TeamLogic.taskSurface(task.id))
                val mine = task.ownerAccountId == actingAccountId ||
                    task.handoffToAccountId == actingAccountId
                val canEdit = TeamLogic.canEditTask(state, task, actingAccountId)
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            task.title, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            color = MuseColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        StatusPill(
                            task.status.label,
                            danger = task.status == TeamTaskStatus.BLOCKER,
                            ok = task.status == TeamTaskStatus.DONE
                        )
                    }
                    if (task.workflowName.isNotBlank()) {
                        Text(
                            "Workflow ${task.workflowName} • tahap ${task.stageIndex + 1}: " +
                                task.stageName,
                            fontSize = 11.sp, color = MuseColors.AccentText
                        )
                    }
                    Text(
                        "Pemilik: ${accountLabels[task.ownerAccountId] ?: task.ownerAccountId.ifBlank { "-" }}" +
                            " • Tenggat: ${fmtDate(task.dueAtEpochMs)}" +
                            "",
                        fontSize = 11.sp, color = MuseColors.TextSecondary
                    )
                    if (task.status == TeamTaskStatus.BLOCKER) {
                        Text(
                            "⛔ Penghambat: " +
                                task.blockerReason.ifBlank {
                                    task.evidenceText.ifBlank { "-" }
                                } +
                                "\nPembuka: " +
                                task.blockerOpenerLabel.ifBlank { "Fatih (pemilik)" } +
                                " • sejak ${fmtDate(task.blockerSinceEpochMs)}" +
                                "\nTetap dikerjakan/workaround: " +
                                task.workaroundText.ifBlank {
                                    "belum dicatat — pemilik wajib isi"
                                } +
                                "\nInfo diteruskan: " +
                                task.forwardedInfoText.ifBlank {
                                    "belum — wajib diteruskan"
                                } +
                                "\nEskalasi: ${fmtDate(task.escalationDueEpochMs)}" +
                                if (task.escalated) " • SUDAH DIESKALASI" else "",
                            fontSize = 11.sp,
                            color = MuseColors.StatusDangerText
                        )
                    }
                    if (task.description.isNotBlank()) {
                        Text(
                            task.description, fontSize = 12.sp,
                            color = MuseColors.TextPrimary, maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (task.autoExtracted) {
                        Text(
                            "Otomatis dari ${task.sourceLabel} • " +
                                "keyakinan ${task.sourceConfidence}%",
                            fontSize = 10.sp, color = MuseColors.TextMuted
                        )
                    }
                    if (task.evidenceText.isNotBlank() || task.evidenceFileId.isNotBlank()) {
                        val evidenceFile = state.files
                            .firstOrNull { it.id == task.evidenceFileId }
                        Text(
                            "Bukti selesai: ${task.evidenceText}" +
                                (evidenceFile?.let {
                                    " [${it.name} v${it.activeVersion}]"
                                } ?: ""),
                            fontSize = 11.sp, color = MuseColors.StatusLiveText
                        )
                    }
                    if (lock != null) {
                        Text(
                            "Dikunci editor: ${lock.holderLabel} sejak " +
                                fmtDate(lock.acquiredAtEpochMs),
                            fontSize = 11.sp, color = MuseColors.StatusDangerText
                        )
                    }
                    TeamLogic.stageGateBlocker(state, task)?.let { gate ->
                        Text(gate, fontSize = 11.sp, color = MuseColors.StatusInfoText)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallButton("Koreksi") { editing = task }
                        SmallButton("Riwayat") {
                            historyTaskId =
                                if (historyTaskId == task.id) null else task.id
                        }
                    }
                    if (historyTaskId == task.id) {
                        task.history.takeLast(12).forEach { entry ->
                            Text(
                                "${fmtDate(entry.atEpochMs)} • ${entry.actor}: " +
                                    "${entry.action} ${entry.detail}",
                                fontSize = 10.sp, color = MuseColors.TextMuted
                            )
                        }
                    }
                }
            }
            }
        item { BoardSummarySections(store, activeGroupId) }
        }
    if (editing != null) {
        TaskDialog(
            initial = editing,
            accounts = accounts,
            files = state.files.filter { it.groupId == activeGroupId },
            onDismiss = { editing = null },
            onSave = { task ->
                val withGroup = task.copy(
                    groupId = task.groupId.ifBlank { activeGroupId }
                )
                val (next, error) = TeamLogic.editTaskAsAccount(
                    store.state, withGroup, actingAccountId, actingLabel
                )
                if (error != null) toast(error)
                else {
                    store.mutate { next }
                    toast("Tugas tersimpan di Papan Kerja.")
                }
                editing = null
            }
        )
    }
}

@Composable
private fun TaskDialog(
    initial: TeamTask?,
    accounts: List<MuseAccount>,
    files: List<TeamFile>,
    onDismiss: () -> Unit,
    onSave: (TeamTask) -> Unit
) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var description by remember { mutableStateOf(initial?.description ?: "") }
    var ownerId by remember { mutableStateOf(initial?.ownerAccountId ?: "") }
    var dueText by remember {
        mutableStateOf(
            initial?.dueAtEpochMs?.takeIf { it > 0 }?.let {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(it))
            } ?: ""
        )
    }
    var status by remember { mutableStateOf(initial?.status ?: TeamTaskStatus.QUEUE) }
    var evidence by remember { mutableStateOf(initial?.evidenceText ?: "") }
    var evidenceFileId by remember { mutableStateOf(initial?.evidenceFileId ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Tugas baru" else "Edit tugas") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    OutlinedTextField(title, { title = it }, label = { Text("Judul") },
                        modifier = Modifier.fillMaxWidth())
                }
                item {
                    OutlinedTextField(description, { description = it },
                        label = { Text("Deskripsi / catatan") },
                        modifier = Modifier.fillMaxWidth())
                }
                item {
                    Text("Pemilik tahap", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Chip("Belum ada", ownerId.isBlank()) { ownerId = "" }
                        accounts.forEach { account ->
                            Chip(account.label, ownerId == account.id) {
                                ownerId = account.id
                            }
                        }
                    }
                }
                item {
                    OutlinedTextField(dueText, { dueText = it },
                        label = { Text("Tenggat (yyyy-MM-dd, kosong = tidak ada)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item {
                    Text("Status", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TeamTaskStatus.entries.forEach { item ->
                            Chip(item.label, status == item) { status = item }
                        }
                    }
                }
                item {
                    OutlinedTextField(evidence, { evidence = it },
                        label = { Text("Bukti selesai (teks/link)") },
                        modifier = Modifier.fillMaxWidth())
                }
                if (files.isNotEmpty()) {
                    item {
                        Text("File bukti (versi aktif)", fontSize = 12.sp,
                            fontWeight = FontWeight.Bold)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Chip("Tidak ada", evidenceFileId.isBlank()) {
                                evidenceFileId = ""
                            }
                            files.forEach { file ->
                                Chip(
                                    "${file.name} v${file.activeVersion}",
                                    evidenceFileId == file.id
                                ) { evidenceFileId = file.id }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val due = runCatching {
                    if (dueText.isBlank()) 0L
                    else SimpleDateFormat("yyyy-MM-dd", Locale.US)
                        .parse(dueText.trim())?.time ?: 0L
                }.getOrDefault(0L)
                onSave(
                    (initial ?: TeamTask(title = title)).copy(
                        title = title.ifBlank { "Tugas tanpa judul" },
                        description = description,
                        ownerAccountId = ownerId,
                        dueAtEpochMs = due,
                        status = status,
                        evidenceText = evidence,
                        evidenceFileId = evidenceFileId
                    )
                )
            }) { Text("Simpan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}

@Composable
private fun WorkflowDialog(
    accounts: List<MuseAccount>,
    onDismiss: () -> Unit,
    onCreate: (String, String, List<String>, Long) -> Unit
) {
    var templateId by remember { mutableStateOf("produksi") }
    var title by remember { mutableStateOf("") }
    var dueText by remember { mutableStateOf("") }
    val template = TeamLogic.workflowTemplates.first { it.id == templateId }
    var owners by remember(templateId) {
        mutableStateOf(template.stages.map { accounts.firstOrNull()?.id ?: "" })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Workflow baru") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TeamLogic.workflowTemplates.forEach { item ->
                            Chip(item.name, templateId == item.id) {
                                templateId = item.id
                            }
                        }
                    }
                }
                item {
                    OutlinedTextField(title, { title = it },
                        label = { Text("Nama pekerjaan") },
                        modifier = Modifier.fillMaxWidth())
                }
                item {
                    OutlinedTextField(dueText, { dueText = it },
                        label = { Text("Tenggat akhir (yyyy-MM-dd)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                items(template.stages.size) { index ->
                    val stage = template.stages[index]
                    Column {
                        Text(
                            "Tahap ${index + 1}: ${stage.name}" +
                                if (stage.requiresFileReceipt)
                                    " (butuh file + receipt)" else "",
                            fontSize = 12.sp, fontWeight = FontWeight.Bold
                        )
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            accounts.forEach { account ->
                                Chip(
                                    account.label,
                                    owners.getOrNull(index) == account.id
                                ) {
                                    owners = owners.toMutableList().also {
                                        while (it.size <= index) it.add("")
                                        it[index] = account.id
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val due = runCatching {
                    if (dueText.isBlank()) 0L
                    else SimpleDateFormat("yyyy-MM-dd", Locale.US)
                        .parse(dueText.trim())?.time ?: 0L
                }.getOrDefault(0L)
                onCreate(
                    templateId,
                    title.ifBlank { template.name },
                    owners,
                    due
                )
            }) { Text("Buat workflow") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}

// ---------------- File bersama ----------------

@Composable
private fun FilesTab(
    store: TeamWorkspaceStore,
    activeGroupId: String,
    actingAccountId: String,
    actingLabel: String,
    toast: (String) -> Unit
) {
    val state = store.state
    val scope = rememberCoroutineScope()
    var pendingVersionFileId by remember { mutableStateOf<String?>(null) }
    var receiptsFileId by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val existingId = pendingVersionFileId
            pendingVersionFileId = null
            scope.launch {
                val message = withContext(Dispatchers.IO) {
                    store.addSharedFile(uri, activeGroupId, actingLabel, existingId)
                }
                toast(message)
            }
        }
    }

    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("+ File bersama") {
                pendingVersionFileId = null
                filePicker.launch(arrayOf("*/*"))
            }
        }
        Text(
            "Lampiran chat grup ini terdaftar otomatis ke file bersama " +
                "lokal. Satu salinan lokal, versi aktif tunggal, receipt " +
                "lokal. Versi lama ditandai digantikan.",
            fontSize = 11.sp, color = MuseColors.TextSecondary
        )
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val groupFiles = state.files.filter { it.groupId == activeGroupId }
            if (groupFiles.isEmpty()) {
                item {
                    Text(
                        "Belum ada file bersama lokal di grup ini. " +
                            "Lampiran chat akan terdaftar otomatis.",
                        fontSize = 12.sp, color = MuseColors.TextSecondary
                    )
                }
            }
            items(groupFiles, key = { it.id }) { file ->
                val active = file.active
                val fileReceipts = state.receipts.filter { it.fileId == file.id }
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            file.name, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            color = MuseColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        StatusPill("v${file.activeVersion} aktif", ok = true)
                    }
                    Text(
                        (if (active?.storage?.name == "DRIVE") {
                            "Sumber lama Drive tidak aktif"
                        } else {
                            "File bersama lokal"
                        }) + " • ${fmtSize(active?.sizeBytes ?: 0)}" +
                            " • oleh ${active?.uploadedBy ?: "-"}" +
                            " • ${fmtDate(active?.uploadedAtEpochMs ?: 0)}",
                        fontSize = 11.sp, color = MuseColors.TextSecondary
                    )
                    Text(
                        "Hash: ${active?.sha256?.take(16) ?: "-"}… • " +
                            "receipt: ${fileReceipts.count { it.openable }} bisa dibuka",
                        fontSize = 10.sp, color = MuseColors.TextMuted
                    )
                    if (file.autoExtracted) {
                        Text(
                            "Otomatis dari ${file.sourceLabel} • " +
                                "keyakinan ${file.sourceConfidence}%",
                            fontSize = 10.sp, color = MuseColors.TextMuted
                        )
                    }
                    file.versions.sortedByDescending { it.version }.forEach { version ->
                        Text(
                            "v${version.version} ${if (version.superseded) "(digantikan)" else "(aktif)"}" +
                                " • " + (if (version.storage.name == "DRIVE") "sumber lama tidak aktif" else "lokal") + " • ${fmtSize(version.sizeBytes)}" +
                                " • ${version.uploadedBy}",
                            fontSize = 10.sp, color = MuseColors.TextMuted
                        )
                    }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SmallButton("Buka + receipt") {
                            scope.launch {
                                val message = withContext(Dispatchers.IO) {
                                    store.openSharedFile(
                                        file, actingAccountId, actingLabel
                                    )
                                }
                                toast(message)
                            }
                        }
                        SmallButton("Versi baru") {
                            pendingVersionFileId = file.id
                            filePicker.launch(arrayOf("*/*"))
                        }
                        SmallButton("Receipt") {
                            receiptsFileId =
                                if (receiptsFileId == file.id) null else file.id
                        }
                    }
                    if (receiptsFileId == file.id) {
                        if (fileReceipts.isEmpty()) {
                            Text("Belum ada receipt.", fontSize = 11.sp,
                                color = MuseColors.TextMuted)
                        }
                        fileReceipts.forEach { receipt ->
                            Text(
                                "${receipt.fileName} v${receipt.version} • " +
                                    "${fmtSize(receipt.sizeBytes)} • " +
                                    "dari ${receipt.senderLabel} ke ${receipt.recipientLabel} • " +
                                    "${fmtDate(receipt.atEpochMs)} • " +
                                    if (receipt.openable) "bisa dibuka"
                                    else "gagal: ${receipt.detail}",
                                fontSize = 10.sp,
                                color = if (receipt.openable)
                                    MuseColors.StatusLiveText
                                else MuseColors.StatusDangerText
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Rak Konektor ----------------

@Composable
private fun ConnectorsTab(
    store: TeamWorkspaceStore,
    accounts: List<MuseAccount>,
    actingAccountId: String,
    actingLabel: String,
    toast: (String) -> Unit
) {
    val state = store.state
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var search by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Semua") }
    var importDialog by remember { mutableStateOf(false) }
    var receiptsConnectorId by remember { mutableStateOf<String?>(null) }

    val registry = ConnectorLogic.registry(state)
    val categories = listOf("Semua") + registry.map { it.category }.distinct()
    val visible = registry.filter { connector ->
        (category == "Semua" || connector.category == category) &&
            (search.isBlank() || connector.name.contains(search, true) ||
                connector.provider.contains(search, true))
    }

    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            "Rak Konektor di Papan Kerja: semua anggota sama-sama tahu konektor " +
                "apa yang tersedia, pemiliknya, izinnya, statusnya, dan hasil " +
                "terakhirnya. Katalog pihak ketiga belum berarti akses API: " +
                "perlu OAuth resmi penyedia oleh pemilik.",
            fontSize = 11.sp, color = MuseColors.TextSecondary
        )
        OutlinedTextField(
            search, { search = it }, label = { Text("Cari konektor") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            categories.forEach { item ->
                Chip(item, category == item) { category = item }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("Impor manifest") { importDialog = true }
            SmallButton("Ekspor manifest") {
                clipboard.setText(
                    AnnotatedString(ConnectorLogic.exportManifest(registry))
                )
                toast("Manifest Rak Konektor disalin ke clipboard.")
            }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(visible, key = { it.id }) { connector ->
                val lock = TeamLogic.activeLock(
                    state, ConnectorLogic.connectorSurface(connector.id)
                )
                val allowedAll = ConnectorLogic.canUseConnector(
                    state, connector.id, TEAM_ALL_MEMBERS
                )
                val receipts = state.connectorReceipts
                    .filter { it.connectorId == connector.id }
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                connector.name, fontWeight = FontWeight.Bold,
                                fontSize = 14.sp, color = MuseColors.TextPrimary
                            )
                            Text(
                                "${connector.provider} • ${connector.category} • " +
                                    connector.kind.label,
                                fontSize = 11.sp, color = MuseColors.TextSecondary
                            )
                        }
                        StatusPill(
                            connector.status.label,
                            ok = connector.status == ConnectorStatus.CONNECTED,
                            danger = connector.status == ConnectorStatus.UNAVAILABLE
                        )
                    }
                    if (connector.capabilities.isNotEmpty()) {
                        Text(
                            connector.capabilities.joinToString(" • "),
                            fontSize = 11.sp, color = MuseColors.TextPrimary
                        )
                    }
                    Text(
                        "Pemilik: ${connector.ownerLabel} • Cara hubung: " +
                            connector.connectMethod,
                        fontSize = 10.sp, color = MuseColors.TextMuted
                    )
                    if (connector.limitations.isNotBlank()) {
                        Text(
                            connector.limitations, fontSize = 10.sp,
                            color = MuseColors.TextMuted
                        )
                    }
                    if (connector.lastReceiptSummary.isNotBlank()) {
                        Text(
                            "Terakhir: ${connector.lastReceiptSummary} " +
                                "(${fmtDate(connector.lastCheckedEpochMs)})",
                            fontSize = 10.sp, color = MuseColors.AccentText
                        )
                    }
                    if (lock != null) {
                        Text(
                            "Permukaan dikunci editor: ${lock.holderLabel}",
                            fontSize = 11.sp, color = MuseColors.StatusDangerText
                        )
                    }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SmallButton("Buka") {
                            if (connector.id == "github-release") {
                                scope.launch {
                                    toast(
                                        store.checkGitHubReleaseConnector(
                                            actingAccountId, actingLabel
                                        )
                                    )
                                }
                            } else {
                                toast(
                                    store.openConnector(
                                        connector, actingAccountId, actingLabel
                                    )
                                )
                            }
                        }
                        if (connector.status != ConnectorStatus.CONNECTED &&
                            actingAccountId == TEAM_OWNER_ID
                        ) {
                            SmallButton("Tandai terhubung") {
                                store.mutate {
                                    ConnectorLogic.upsertConnector(
                                        it,
                                        connector.copy(
                                            status = ConnectorStatus.CONNECTED
                                        ),
                                        actingLabel
                                    )
                                }
                                toast(
                                    "${connector.name} ditandai terhubung. " +
                                        "Pastikan OAuth resmi penyedia sudah selesai."
                                )
                            }
                        }
                        if (connector.status == ConnectorStatus.CONNECTED &&
                            actingAccountId == TEAM_OWNER_ID &&
                            connector.kind != com.museai.container.ConnectorKind.BUILTIN
                        ) {
                            SmallButton("Putuskan") {
                                store.mutate {
                                    ConnectorLogic.upsertConnector(
                                        it,
                                        connector.copy(
                                            status = ConnectorStatus.NEEDS_CONNECT
                                        ),
                                        actingLabel
                                    )
                                }
                            }
                        }
                        SmallButton("Kunci permukaan") {
                            when (val result = TeamLogic.acquireLock(
                                store.state,
                                ConnectorLogic.connectorSurface(connector.id),
                                actingAccountId, actingLabel
                            )) {
                                is com.museai.container.LockResult.Acquired ->
                                    store.mutate { result.state }
                                is com.museai.container.LockResult.Conflict ->
                                    toast("Dikunci oleh ${result.holder.holderLabel}")
                            }
                        }
                        SmallButton("Receipt (${receipts.size})") {
                            receiptsConnectorId =
                                if (receiptsConnectorId == connector.id) null
                                else connector.id
                        }
                    }
                    if (actingAccountId == TEAM_OWNER_ID) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Semua anggota boleh memakai",
                                fontSize = 11.sp, color = MuseColors.TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = allowedAll,
                                onCheckedChange = { allowed ->
                                    store.mutate {
                                        ConnectorLogic.setConnectorPermission(
                                            it,
                                            ConnectorSharePermission(
                                                connector.id, TEAM_ALL_MEMBERS,
                                                allowed, actingLabel
                                            )
                                        )
                                    }
                                }
                            )
                        }
                    }
                    if (receiptsConnectorId == connector.id) {
                        receipts.take(10).forEach { receipt ->
                            Text(
                                "${fmtDate(receipt.atEpochMs)} • ${receipt.accountLabel} • " +
                                    "${receipt.inputSummary} → ${receipt.outputSummary} • " +
                                    if (receipt.success) "berhasil" else "gagal",
                                fontSize = 10.sp, color = MuseColors.TextMuted
                            )
                        }
                    }
                }
            }
        }
    }

    if (importDialog) {
        var manifestText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { importDialog = false },
            title = { Text("Impor manifest konektor") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Tempel manifest JSON. Divalidasi: URL resmi https, " +
                            "tanpa kredensial, konektor tidak dikenal tidak " +
                            "menjalankan kode apa pun.",
                        fontSize = 11.sp
                    )
                    OutlinedTextField(
                        manifestText, { manifestText = it },
                        label = { Text("Manifest JSON") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val result = ConnectorLogic.parseManifest(manifestText)
                    result.onSuccess { connectors ->
                        store.mutate { current ->
                            var next = current
                            connectors.forEach { connector ->
                                next = ConnectorLogic.upsertConnector(
                                    next, connector, actingLabel
                                )
                            }
                            next
                        }
                        toast("${connectors.size} konektor masuk Rak Konektor.")
                    }.onFailure { error ->
                        toast("Manifest ditolak: ${error.message}")
                    }
                    importDialog = false
                }) { Text("Impor") }
            },
            dismissButton = {
                TextButton(onClick = { importDialog = false }) { Text("Batal") }
            }
        )
    }
}

// ---------------- Keputusan ----------------

@Composable
private fun DecisionsTab(
    store: TeamWorkspaceStore,
    activeGroupId: String,
    actingLabel: String,
    toast: (String) -> Unit
) {
    val state = store.state
    var creating by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    val active = TeamLogic.activeDecisions(state)
        .filter { it.groupId == activeGroupId }
    val history = state.decisions.filter {
        it.groupId == activeGroupId && it.status != TeamDecisionStatus.ACTIVE
    }

    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("+ Keputusan") { creating = true }
            Chip("Riwayat digantikan/dibatalkan", showHistory) {
                showHistory = !showHistory
            }
        }
        Text(
            "Keputusan/pivot dari chat grup ini tercatat otomatis. " +
                "Keputusan terbaru menggantikan yang lama setelah " +
                "terkonfirmasi atau keyakinan tinggi.",
            fontSize = 11.sp, color = MuseColors.TextSecondary
        )
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(active, key = { it.id }) { decision ->
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            decision.title, fontWeight = FontWeight.Bold,
                            fontSize = 14.sp, color = MuseColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(decision.status.label, ok = true)
                    }
                    if (decision.body.isNotBlank()) {
                        Text(decision.body, fontSize = 12.sp,
                            color = MuseColors.TextPrimary)
                    }
                    Text(
                        "Oleh ${decision.createdBy} • ${fmtDate(decision.createdAtEpochMs)}" +
                            if (decision.autoExtracted) {
                                " • otomatis dari ${decision.sourceLabel}" +
                                    " (${decision.sourceConfidence}%)"
                            } else {
                                ""
                            },
                        fontSize = 10.sp, color = MuseColors.TextMuted
                    )
                    SmallButton("Batalkan keputusan") {
                        store.mutate {
                            TeamLogic.cancelDecision(it, decision.id, actingLabel)
                        }
                    }
                }
            }
            if (showHistory) {
                items(history, key = { it.id }) { decision ->
                    Card {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                decision.title, fontWeight = FontWeight.Bold,
                                fontSize = 13.sp, color = MuseColors.TextMuted,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(decision.status.label, danger = true)
                        }
                        if (decision.body.isNotBlank()) {
                            Text(decision.body, fontSize = 11.sp,
                                color = MuseColors.TextMuted)
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        var title by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        var supersedesId by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("Keputusan baru") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        OutlinedTextField(title, { title = it },
                            label = { Text("Judul keputusan / usulan workflow") },
                            modifier = Modifier.fillMaxWidth())
                    }
                    item {
                        OutlinedTextField(body, { body = it },
                            label = { Text("Isi instruksi") },
                            modifier = Modifier.fillMaxWidth())
                    }
                    item {
                        Text("Menggantikan keputusan lama (opsional)",
                            fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Chip("Tidak ada", supersedesId.isBlank()) {
                                supersedesId = ""
                            }
                            active.forEach { decision ->
                                Chip(
                                    decision.title.take(28),
                                    supersedesId == decision.id
                                ) { supersedesId = decision.id }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    store.mutate {
                        TeamLogic.proposeWorkflowChange(
                            it, activeGroupId,
                            title.ifBlank { "Keputusan tanpa judul" },
                            body, supersedesId, actingLabel
                        )
                    }
                    creating = false
                    toast("Keputusan baru berlaku di Papan Kerja.")
                }) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { creating = false }) { Text("Batal") }
            }
        )
    }
}

// ---------------- Izin + persetujuan rutin ----------------

@Composable
private fun PermissionsTab(
    store: TeamWorkspaceStore,
    accounts: List<MuseAccount>,
    actingLabel: String,
    toast: (String) -> Unit
) {
    val state = store.state
    var approvalDialog by remember { mutableStateOf(false) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(
                "Izin berbagi data tim. Papan tugas/file/keputusan dibagikan ke " +
                    "semua anggota secara bawaan; data analitik privat sampai " +
                    "pemilik membukanya. Perubahan tercatat di audit.",
                fontSize = 11.sp, color = MuseColors.TextSecondary
            )
        }
        items(TeamDataCategory.entries, key = { it.name }) { category ->
            Card {
                Text(category.label, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    color = MuseColors.TextPrimary)
                PermissionRow(
                    label = "Semua anggota",
                    checked = TeamLogic.canView(state, category, TEAM_ALL_MEMBERS) ||
                        state.permissions.any {
                            it.category == category &&
                                it.memberAccountId == TEAM_ALL_MEMBERS && it.allowed
                        }
                ) { allowed ->
                    store.mutate {
                        TeamLogic.setPermission(
                            it, SharePermission(
                                category, TEAM_ALL_MEMBERS, allowed, actingLabel
                            )
                        )
                    }
                }
                accounts.forEach { account ->
                    PermissionRow(
                        label = account.label,
                        checked = TeamLogic.canView(state, category, account.id)
                    ) { allowed ->
                        store.mutate {
                            TeamLogic.setPermission(
                                it, SharePermission(
                                    category, account.id, allowed, actingLabel
                                )
                            )
                        }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(4.dp))
            Text(
                "Persetujuan sekali untuk tugas rutin",
                fontWeight = FontWeight.Bold, fontSize = 15.sp,
                color = MuseColors.TextPrimary
            )
            Text(
                "Tugas rutin yang cocok scope tidak meminta izin berulang. " +
                    "Di luar scope tetap minta. Bisa dicabut kapan saja.",
                fontSize = 11.sp, color = MuseColors.TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            SmallButton("+ Persetujuan rutin") { approvalDialog = true }
        }
        items(state.approvals, key = { it.id }) { approval ->
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        approval.title, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                        color = MuseColors.TextPrimary, modifier = Modifier.weight(1f)
                    )
                    StatusPill(
                        if (approval.revoked) "Dicabut" else "Berlaku",
                        danger = approval.revoked, ok = !approval.revoked
                    )
                }
                Text(
                    "Jenis: ${approval.taskKind}" +
                        (if (approval.connectorId.isNotBlank())
                            " • konektor: ${approval.connectorId}" else "") +
                        " • akun: ${approval.accountId}" +
                        (if (approval.maxUsesPerDay > 0)
                            " • maks ${approval.maxUsesPerDay}x/hari" else "") +
                        (if (approval.expiresAtEpochMs > 0)
                            " • sampai ${fmtDate(approval.expiresAtEpochMs)}" else "") +
                        " • dipakai ${approval.useTimestamps.size}x",
                    fontSize = 11.sp, color = MuseColors.TextSecondary
                )
                if (!approval.revoked) {
                    SmallButton("Cabut persetujuan") {
                        store.mutate {
                            TeamLogic.revokeApproval(it, approval.id, actingLabel)
                        }
                        toast("Persetujuan rutin dicabut.")
                    }
                }
            }
        }
    }

    if (approvalDialog) {
        var title by remember { mutableStateOf("") }
        var kind by remember { mutableStateOf("") }
        var connectorId by remember { mutableStateOf("") }
        var accountId by remember { mutableStateOf(TEAM_ALL_MEMBERS) }
        var maxPerDay by remember { mutableStateOf("0") }
        var expiryDays by remember { mutableStateOf("30") }
        val registry = ConnectorLogic.registry(state)
        AlertDialog(
            onDismissRequest = { approvalDialog = false },
            title = { Text("Persetujuan rutin") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        OutlinedTextField(title, { title = it },
                            label = { Text("Judul") }, modifier = Modifier.fillMaxWidth())
                    }
                    item {
                        OutlinedTextField(kind, { kind = it },
                            label = { Text("Jenis tugas (mis. riset-kompetitor)") },
                            modifier = Modifier.fillMaxWidth())
                    }
                    item {
                        Text("Konektor dalam scope", fontSize = 12.sp,
                            fontWeight = FontWeight.Bold)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Chip("Semua", connectorId.isBlank()) { connectorId = "" }
                            registry.forEach { connector ->
                                Chip(connector.name, connectorId == connector.id) {
                                    connectorId = connector.id
                                }
                            }
                        }
                    }
                    item {
                        Text("Akun", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Chip("Semua", accountId == TEAM_ALL_MEMBERS) {
                                accountId = TEAM_ALL_MEMBERS
                            }
                            accounts.forEach { account ->
                                Chip(account.label, accountId == account.id) {
                                    accountId = account.id
                                }
                            }
                        }
                    }
                    item {
                        OutlinedTextField(maxPerDay, { maxPerDay = it },
                            label = { Text("Maks per hari (0 = tanpa batas)") },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    item {
                        OutlinedTextField(expiryDays, { expiryDays = it },
                            label = { Text("Berlaku berapa hari (0 = selamanya)") },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val days = expiryDays.toLongOrNull() ?: 0L
                    store.mutate {
                        TeamLogic.grantApproval(
                            it,
                            RoutineApproval(
                                title = title.ifBlank { kind },
                                taskKind = kind.ifBlank { "rutin" },
                                accountId = accountId,
                                connectorId = connectorId,
                                maxUsesPerDay = maxPerDay.toIntOrNull() ?: 0,
                                expiresAtEpochMs = if (days > 0)
                                    System.currentTimeMillis() + days * 24 * 3600 * 1000
                                else 0L,
                                grantedBy = actingLabel
                            )
                        )
                    }
                    approvalDialog = false
                    toast("Persetujuan rutin tersimpan.")
                }) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { approvalDialog = false }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun PermissionRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, color = MuseColors.TextSecondary,
            modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ---------------- Notifikasi ----------------

@Composable
private fun SkillsTab(store: TeamWorkspaceStore, toast: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Semua") }
    val skills = SkillCatalog.registry(store.state)
    val categories = listOf("Semua") + skills.map { it.category }.distinct()
    val shown = skills.filter { skill ->
        (category == "Semua" || skill.category == category) &&
            (query.isBlank() ||
                skill.name.contains(query, ignoreCase = true) ||
                skill.provider.contains(query, ignoreCase = true) ||
                skill.usefulness.contains(query, ignoreCase = true))
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.readText()
                        ?: error("Manifest tidak terbaca")
                    store.mutate { SkillCatalog.importManifest(it, raw) }
                }
            }
            toast(
                result.fold(
                    { "Manifest skill terimpor (status belum terverifikasi)" },
                    { "Impor manifest gagal: ${it.message}" }
                )
            )
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(
                            SkillCatalog.exportManifest(store.state)
                                .toByteArray(Charsets.UTF_8)
                        )
                    } ?: error("Tidak bisa menulis manifest")
                }
            }
            toast(
                result.fold(
                    { "Manifest skill tersimpan" },
                    { "Ekspor manifest gagal: ${it.message}" }
                )
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Katalog skill Muse terverifikasi dari GitHub dan penyedia " +
                "lain. Kartu di sini bukan berarti skill terpasang; " +
                "pemasangan dilakukan di Muse, bukan otomatis di HP.",
            fontSize = 11.sp, color = MuseColors.TextSecondary
        )
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("Cari skill") },
            modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            categories.forEach { item ->
                Chip(item, category == item) { category = item }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("Impor manifest") {
                importLauncher.launch(arrayOf("application/json", "*/*"))
            }
            SmallButton("Ekspor manifest") {
                exportLauncher.launch("warkop-skill-manifest.json")
            }
            SmallButton("Salin manifest") {
                clipboard.setText(
                    AnnotatedString(SkillCatalog.exportManifest(store.state))
                )
                toast("Manifest skill tersalin")
            }
        }
        LazyColumn(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (shown.isEmpty()) {
                item {
                    Text(
                        "Belum ada skill pada kategori/pencarian ini.",
                        fontSize = 12.sp, color = MuseColors.TextSecondary
                    )
                }
            }
            items(shown, key = { it.id }) { skill ->
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                skill.name, fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = MuseColors.TextPrimary
                            )
                            Text(
                                "${skill.provider} • ${skill.category} • " +
                                    skill.license,
                                fontSize = 11.sp,
                                color = MuseColors.TextSecondary
                            )
                        }
                        StatusPill(skill.status.label)
                    }
                    if (skill.usefulness.isNotBlank()) {
                        Text(
                            skill.usefulness, fontSize = 11.sp,
                            color = MuseColors.TextPrimary
                        )
                    }
                    if (skill.installMethod.isNotBlank()) {
                        Text(
                            "Pasang: ${skill.installMethod}",
                            fontSize = 11.sp,
                            color = MuseColors.TextSecondary
                        )
                    }
                    if (skill.dataCategories.isNotEmpty()) {
                        Text(
                            "Data tim: " + skill.dataCategories
                                .joinToString(", ") { it.label },
                            fontSize = 11.sp,
                            color = MuseColors.TextSecondary
                        )
                    }
                    if (skill.risk.isNotBlank()) {
                        Text(
                            "Risiko: ${skill.risk}", fontSize = 11.sp,
                            color = MuseColors.StatusDangerText
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallButton("Buka repo resmi") {
                            val opened = runCatching {
                                context.startActivity(
                                    android.content.Intent(
                                        android.content.Intent.ACTION_VIEW,
                                        Uri.parse(skill.repoUrl)
                                    )
                                )
                                true
                            }.getOrDefault(false)
                            if (!opened) toast("Repo tidak bisa dibuka")
                        }
                        SmallButton("Salin link") {
                            clipboard.setText(AnnotatedString(skill.repoUrl))
                            toast("Link repo tersalin")
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun NotificationsTab(store: TeamWorkspaceStore) {
    val state = store.state
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("Tandai semua dibaca") {
                store.mutate { TeamLogic.markNotificationsRead(it) }
            }
        }
        Text(
            "Hanya tugas berubah, file diterima, blocker, keputusan baru, " +
                "konfirmasi papan, dan konektor terhubung/terputus. " +
                "Bukan setiap pesan chat.",
            fontSize = 11.sp, color = MuseColors.TextSecondary
        )
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.notifications.isEmpty()) {
                item {
                    Text("Belum ada notifikasi tim.", fontSize = 12.sp,
                        color = MuseColors.TextSecondary)
                }
            }
            items(state.notifications, key = { it.id }) { notif ->
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            notif.title,
                            fontWeight = if (notif.read) FontWeight.Normal
                            else FontWeight.Bold,
                            fontSize = 13.sp, color = MuseColors.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(notif.kind.label)
                    }
                    if (notif.body.isNotBlank()) {
                        Text(notif.body, fontSize = 11.sp,
                            color = MuseColors.TextSecondary)
                    }
                    Text(fmtDate(notif.atEpochMs), fontSize = 10.sp,
                        color = MuseColors.TextMuted)
                }
            }
        }
    }
}
