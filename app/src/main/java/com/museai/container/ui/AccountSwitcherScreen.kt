package com.museai.container.ui

import android.graphics.BitmapFactory

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import com.museai.container.AppUpdateInfo
import com.museai.container.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.Locale
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private fun cardGradientColors(accentId: String): Pair<Color, Color> = when (AccentPreset.fromId(accentId)) {
    AccentPreset.CYAN -> Color(0xFF14532D) to Color(0xFF4C956C)      // Deep green warkop sign
    AccentPreset.ORANGE -> Color(0xFF7C3F16) to Color(0xFFD97706)    // Coffee and caramel
    AccentPreset.TEAL -> Color(0xFF1B5E20) to Color(0xFF66BB6A)      // Banana-leaf green
    AccentPreset.LAVENDER -> Color(0xFF5D4037) to Color(0xFFA1887F)  // Wood and clay
    AccentPreset.PINK -> Color(0xFF8E3B2F) to Color(0xFFD97757)      // Brick and terracotta
    AccentPreset.YELLOW -> Color(0xFF3E2723) to Color(0xFF8D6E63)    // Dark roast
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountSwitcherScreen(
    accounts: List<MuseAccount>,
    groupRoomContent: @Composable () -> Unit,
    teamContent: @Composable () -> Unit = {},
    roomDisplayName: String = "Ruang Ngopi",
    selectedHomeTab: HomeTab,
    selectedFilter: AccountFilter,
    telemetry: HomeTelemetry,
    warmAccountIds: Set<String>,
    cookieAccountIds: Set<String>,
    onHomeTabSelected: (HomeTab) -> Unit,
    onFilterSelected: (AccountFilter) -> Unit,
    onRefreshTelemetry: () -> Unit,
    onOpenAccount: (MuseAccount) -> Unit,
    onAddAccountClick: () -> Unit,
    onRenameAccount: (MuseAccount, String) -> Unit,
    onPickAvatarPhoto: (MuseAccount) -> Unit,
    onUpdateAvatarStyle: (MuseAccount, String, String, Boolean) -> Unit,
    onResetSession: (MuseAccount) -> Unit,
    onDeleteAccount: (MuseAccount) -> Unit,
    onCloseWarmTab: (MuseAccount) -> Unit,
    onCloseAllWarmTabs: () -> Unit,
    onSyncAccountQuota: (MuseAccount) -> Unit,
    installedVersion: String = "1.3.3",
    availableUpdate: AppUpdateInfo? = null,
    showUpdateDialog: Boolean = false,
    isCheckingUpdate: Boolean = false,
    updateStatusMessage: String? = null,
    isDownloadingUpdate: Boolean = false,
    downloadProgress: Int = 0,
    downloadError: String? = null,
    hasDownloadedApk: Boolean = false,
    cardSoundEnabled: Boolean = true,
    backgroundMonitorEnabled: Boolean = true,
    onCheckUpdateClick: () -> Unit = {},
    onOpenUpdateDialog: () -> Unit = {},
    onDismissUpdateDialog: () -> Unit = {},
    onStartUpdateDownload: () -> Unit = {},
    onToggleCardSound: (Boolean) -> Unit = {},
    onToggleBackgroundMonitor: (Boolean) -> Unit = {},
    onTogglePinAccount: (MuseAccount) -> Unit = {},
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    autoUpdateEnabled: Boolean = true,
    onToggleAutoUpdate: (Boolean) -> Unit = {},
    maxWarmWebViews: Int = 3,
    onMaxWarmWebViewsChange: (Int) -> Unit = {},
    sleepDelaySeconds: Int = 45,
    onSleepDelayChange: (Int) -> Unit = {},
    onClearWebViewCache: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    onExportChat: () -> Unit = {},
    diagnosticsText: String = "",
    onCopyDiagnostics: () -> Unit = {},
    // 1.8.0 health dashboard + backup hooks
    rendererDeadAccountIds: Set<String> = emptySet(),
    memberWakeStatuses: Map<String, String> = emptyMap(),
    groupMemberIds: Set<String> = emptySet(),
    activeDispatchAccountIds: Set<String> = emptySet(),
    onWakeGroup: () -> Unit = {},
    onWakeAccount: (MuseAccount) -> Unit = {},
    backupEncryptionEnabled: Boolean = false,
    backupIncludeSessionCookies: Boolean = false,
    onToggleBackupIncludeSessionCookies: (Boolean) -> Unit = {},
    onToggleBackupEncryption: (Boolean) -> Unit = {},
    backupPassphrase: String = "",
    onBackupPassphraseChange: (String) -> Unit = {},
    backupSchedule: BackupSchedule = BackupSchedule.OFF,
    onBackupScheduleChange: (BackupSchedule) -> Unit = {},
    lastBackupText: String = "",
    nextBackupText: String = "",
    restorePreview: BackupRestorePreview? = null,
    onConfirmRestore: () -> Unit = {},
    onCancelRestore: () -> Unit = {},
    restoreNeedsPassphrase: Boolean = false,
    restorePassphrase: String = "",
    onRestorePassphraseChange: (String) -> Unit = {},
    onSubmitRestorePassphrase: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var inspectingAccountId by remember { mutableStateOf<String?>(null) }
    var renamingAccount by remember { mutableStateOf<MuseAccount?>(null) }
    var avatarEditingAccountId by remember { mutableStateOf<String?>(null) }
    var resettingAccount by remember { mutableStateOf<MuseAccount?>(null) }
    var deletingAccount by remember { mutableStateOf<MuseAccount?>(null) }

    val inspectingAccount = remember(accounts, inspectingAccountId) {
        accounts.firstOrNull { it.id == inspectingAccountId }
    }
    val avatarEditingAccount = remember(accounts, avatarEditingAccountId) {
        accounts.firstOrNull { it.id == avatarEditingAccountId }
    }

    MonitorCanvasBackground(modifier = modifier) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            Crossfade(
                targetState = selectedHomeTab,
                animationSpec = tween(durationMillis = 150),
                label = "home_tab_crossfade"
            ) { tab ->
                when (tab) {
                    HomeTab.ACCOUNTS -> AccountsPage(
                        accounts = accounts,
                        selectedFilter = selectedFilter,
                        telemetry = telemetry,
                        warmAccountIds = warmAccountIds,
                        availableUpdate = availableUpdate,
                        onOpenUpdateDialog = onOpenUpdateDialog,
                        onCheckUpdateClick = onCheckUpdateClick,
                        onFilterSelected = onFilterSelected,
                        onRefreshTelemetry = onRefreshTelemetry,
                        groupMemberIds = groupMemberIds,
                        memberWakeStatuses = memberWakeStatuses,
                        onInspectAccount = { inspectingAccountId = it.id },
                        onOpenAccount = onOpenAccount,
                        onAddAccountClick = onAddAccountClick,
                        onEditAvatar = { avatarEditingAccountId = it.id },
                        onTogglePinAccount = onTogglePinAccount
                    )

                    HomeTab.MONITOR -> MonitorPage(
                        accounts = accounts,
                        telemetry = telemetry,
                        warmAccountIds = warmAccountIds,
                        cookieAccountIds = cookieAccountIds,
                        onRefreshTelemetry = onRefreshTelemetry,
                        onAddAccountClick = onAddAccountClick,
                        onOpenAccount = onOpenAccount,
                        onSyncAccountQuota = onSyncAccountQuota,
                        onCloseWarmTab = onCloseWarmTab,
                        onCloseAllWarmTabs = onCloseAllWarmTabs,
                        onResetSession = { resettingAccount = it },
                        rendererDeadAccountIds = rendererDeadAccountIds,
                        memberWakeStatuses = memberWakeStatuses,
                        groupMemberIds = groupMemberIds,
                        activeDispatchAccountIds = activeDispatchAccountIds,
                        maxWarmWebViews = maxWarmWebViews,
                        onWakeGroup = onWakeGroup,
                        onWakeAccount = onWakeAccount
                    )

                    HomeTab.GROUP_ROOM -> groupRoomContent()

                    HomeTab.TEAM -> teamContent()

                    HomeTab.SETTINGS -> SettingsPage(
                        installedVersion = installedVersion,
                        availableUpdate = availableUpdate,
                        isCheckingUpdate = isCheckingUpdate,
                        updateStatusMessage = updateStatusMessage,
                        cardSoundEnabled = cardSoundEnabled,
                        backgroundMonitorEnabled = backgroundMonitorEnabled,
                        warmCount = warmAccountIds.size,
                        profileStorageBytes = telemetry.profileStorageBytes,
                        onCheckUpdateClick = onCheckUpdateClick,
                        onOpenUpdateDialog = onOpenUpdateDialog,
                        onToggleCardSound = onToggleCardSound,
                        onToggleBackgroundMonitor = onToggleBackgroundMonitor,
                        onCloseAllWarmTabs = onCloseAllWarmTabs,
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                        autoUpdateEnabled = autoUpdateEnabled,
                        onToggleAutoUpdate = onToggleAutoUpdate,
                        maxWarmWebViews = maxWarmWebViews,
                        onMaxWarmWebViewsChange = onMaxWarmWebViewsChange,
                        sleepDelaySeconds = sleepDelaySeconds,
                        onSleepDelayChange = onSleepDelayChange,
                        onClearWebViewCache = onClearWebViewCache,
                        onExportBackup = onExportBackup,
                        onImportBackup = onImportBackup,
                        onExportChat = onExportChat,
                        diagnosticsText = diagnosticsText,
                        onCopyDiagnostics = onCopyDiagnostics,
                        deviceRamPercent = telemetry.deviceRamPercent,
                        backupEncryptionEnabled = backupEncryptionEnabled,
                        backupIncludeSessionCookies =
                            backupIncludeSessionCookies,
                        onToggleBackupIncludeSessionCookies =
                            onToggleBackupIncludeSessionCookies,
                        onToggleBackupEncryption = onToggleBackupEncryption,
                        backupPassphrase = backupPassphrase,
                        onBackupPassphraseChange = onBackupPassphraseChange,
                        backupSchedule = backupSchedule,
                        onBackupScheduleChange = onBackupScheduleChange,
                        lastBackupText = lastBackupText,
                        nextBackupText = nextBackupText,
                        restorePreview = restorePreview,
                        onConfirmRestore = onConfirmRestore,
                        onCancelRestore = onCancelRestore,
                        restoreNeedsPassphrase = restoreNeedsPassphrase,
                        restorePassphrase = restorePassphrase,
                        onRestorePassphraseChange = onRestorePassphraseChange,
                        onSubmitRestorePassphrase = onSubmitRestorePassphrase
                    )
                }
            }

            val totalUnread = remember(accounts) { accounts.sumOf { it.unreadCount } }
            val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            // Android 11 + adjustResize: WindowInsets.ime bisa 0 walau
            // keyboard terbuka; tinggi window yang menyusut jadi sinyalnya.
            val keyboardLikelyOpen = imeVisible || maxHeight < 560.dp
            if (!keyboardLikelyOpen) EditorialBottomNavBar(
                roomDisplayName = roomDisplayName,
                selectedTab = selectedHomeTab,
                totalUnread = totalUnread,
                hasUpdateAvailable = availableUpdate != null,
                onTabSelected = onHomeTabSelected,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    inspectingAccount?.let { target ->
        AccountTokenPopupDialog(
            account = target,
            isWarmInRam = target.id in warmAccountIds,
            hasSavedCookie = target.id in cookieAccountIds,
            onDismiss = { inspectingAccountId = null },
            onEnterAccount = {
                inspectingAccountId = null
                onOpenAccount(target)
            },
            onEditAvatar = {
                inspectingAccountId = null
                avatarEditingAccountId = target.id
            },
            onRename = {
                inspectingAccountId = null
                renamingAccount = target
            },
            onReset = {
                inspectingAccountId = null
                resettingAccount = target
            },
            onDelete = {
                inspectingAccountId = null
                deletingAccount = target
            },
            onTogglePin = { onTogglePinAccount(target) }
        )
    }

    avatarEditingAccount?.let { target ->
        ChangeAvatarSheet(
            account = target,
            onDismiss = { avatarEditingAccountId = null },
            onPickFromGallery = { onPickAvatarPhoto(target) },
            onSaveStyle = { accentId, iconId, clearPhoto ->
                onUpdateAvatarStyle(target, accentId, iconId, clearPhoto)
                avatarEditingAccountId = null
            }
        )
    }

    renamingAccount?.let { target ->
        RenameAccountDialog(
            account = target,
            onDismiss = { renamingAccount = null },
            onConfirm = { newLabel ->
                onRenameAccount(target, newLabel)
                renamingAccount = null
            }
        )
    }

    resettingAccount?.let { target ->
        ConfirmActionDialog(
            title = "Reset Sesi Akun?",
            message = "Cookie dan data lokal untuk \"${target.label}\" akan dibersihkan. Anda perlu login ulang ke muse.ai pada profil ini.",
            confirmLabel = "Reset Sesi",
            isDestructive = true,
            onDismiss = { resettingAccount = null },
            onConfirm = {
                onResetSession(target)
                resettingAccount = null
            }
        )
    }

    deletingAccount?.let { target ->
        ConfirmActionDialog(
            title = "Hapus Profil Akun?",
            message = "Profil \"${target.label}\" beserta seluruh data sesinya akan dihapus permanen dari perangkat ini.",
            confirmLabel = "Hapus",
            isDestructive = true,
            onDismiss = { deletingAccount = null },
            onConfirm = {
                onDeleteAccount(target)
                deletingAccount = null
            }
        )
    }

    if (showUpdateDialog && availableUpdate != null) {
        AppUpdateDialog(
            installedVersion = installedVersion,
            updateInfo = availableUpdate,
            isDownloading = isDownloadingUpdate,
            downloadProgress = downloadProgress,
            downloadError = downloadError,
            hasDownloadedApk = hasDownloadedApk,
            onDismiss = onDismissUpdateDialog,
            onDownloadOrInstall = onStartUpdateDownload
        )
    }
}

@Composable
private fun AccountsPage(
    accounts: List<MuseAccount>,
    selectedFilter: AccountFilter,
    telemetry: HomeTelemetry,
    warmAccountIds: Set<String>,
    availableUpdate: AppUpdateInfo?,
    onOpenUpdateDialog: () -> Unit,
    onCheckUpdateClick: () -> Unit,
    onFilterSelected: (AccountFilter) -> Unit,
    onRefreshTelemetry: () -> Unit,
    groupMemberIds: Set<String> = emptySet(),
    memberWakeStatuses: Map<String, String> = emptyMap(),
    onInspectAccount: (MuseAccount) -> Unit,
    onOpenAccount: (MuseAccount) -> Unit,
    onAddAccountClick: () -> Unit,
    onEditAvatar: (MuseAccount) -> Unit,
    onTogglePinAccount: (MuseAccount) -> Unit
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    // Pencarian fleksibel: tertutup jadi pill kecil, terbuka saat diklik
    // agar daftar akun lebih lega (Material 3 search app bar pattern).
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(searchExpanded) {
        if (searchExpanded) runCatching { searchFocus.requestFocus() }
    }
    var accountSortName by rememberSaveable { mutableStateOf(AccountSort.PINNED_FIRST.name) }
    val accountSort = AccountSort.entries.firstOrNull { it.name == accountSortName }
        ?: AccountSort.PINNED_FIRST
    // Jam lokal hidup (1.9.5): bangun sekali per menit, bukan per detik.
    var clockText by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val now = java.util.Calendar.getInstance()
            clockText = "%02d:%02d".format(
                now.get(java.util.Calendar.HOUR_OF_DAY),
                now.get(java.util.Calendar.MINUTE)
            )
            delay((60 - now.get(java.util.Calendar.SECOND)) * 1000L + 50L)
        }
    }
    val activeCount = remember(accounts, groupMemberIds) {
        accounts.count { it.id in groupMemberIds }
    }
    val newCount = remember(accounts, groupMemberIds) {
        accounts.count { it.id !in groupMemberIds }
    }
    val filteredAccounts = remember(
        accounts, selectedFilter, searchQuery, accountSort, groupMemberIds
    ) {
        val query = searchQuery.trim().lowercase(Locale.ROOT)
        val base = when (selectedFilter) {
            AccountFilter.ALL -> accounts
            // Aktif grup = anggota grup Ruang Ngopi aktif saja.
            AccountFilter.ACTIVE -> accounts.filter { it.id in groupMemberIds }
            // Tidur = di luar grup aktif, wajib tidur.
            AccountFilter.NEW -> accounts.filter { it.id !in groupMemberIds }
            AccountFilter.PINNED -> accounts.filter { it.isPinned }
        }.filter { account ->
            query.isBlank() ||
                account.label.lowercase(Locale.ROOT).contains(query) ||
                account.detectedName?.lowercase(Locale.ROOT)?.contains(query) == true ||
                account.vmName?.lowercase(Locale.ROOT)?.contains(query) == true
        }
        val sorted = when (accountSort) {
            AccountSort.PINNED_FIRST -> base.sortedWith(
                compareByDescending<MuseAccount> { it.isPinned }
                    .thenBy { it.sortOrder }
                    .thenByDescending { it.lastOpenedEpochMs }
                    .thenBy { it.label.lowercase(Locale.ROOT) }
            )
            AccountSort.RECENT -> base.sortedByDescending { it.lastOpenedEpochMs }
            AccountSort.NAME -> base.sortedBy { it.label.lowercase(Locale.ROOT) }
            AccountSort.MOST_USED -> base.sortedByDescending { it.openCount }
        }
        // Akun ber-notifikasi selalu naik ke atas (stabil): badge tab
        // tidak boleh misterius sementara akun sumbernya tenggelam.
        AccountBadges.unreadFirst(sorted)
    }
    val unreadAccounts = remember(accounts) { AccountBadges.unreadAccounts(accounts) }
    val totalUnreadCount = remember(accounts) { AccountBadges.totalUnread(accounts) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Clean airy header with large transparent 3-mascot PNG trio
        item(key = "cards_header", contentType = "header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        WarkopLogoImage(
                            contentDescription = "Maskot Warkop Muse",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .height(34.dp)
                                .width(68.dp)
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Warkop Muse",
                                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 19.sp),
                                color = MuseColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val statusLine = when {
                                telemetry.isProbing -> "Memeriksa muse.ai..."
                                telemetry.museOnline == true -> "Online ${telemetry.museLatencyMs ?: 0} ms"
                                telemetry.museOnline == false -> "muse.ai offline"
                                else -> "${accounts.size} akun"
                            }
                            Text(
                                text = if (clockText.isBlank()) statusLine else "$clockText • $statusLine",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (telemetry.museOnline == false) MuseColors.StatusDanger else MuseColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val hasUpdate = availableUpdate != null
                        Surface(
                            onClick = {
                                if (hasUpdate) onOpenUpdateDialog() else onCheckUpdateClick()
                            },
                            shape = CircleShape,
                            color = if (hasUpdate) MuseColors.AccentSoft else MuseColors.SurfaceWhite,
                            border = BorderStroke(
                                1.dp,
                                if (hasUpdate) MuseColors.AccentBorder else MuseColors.BorderSubtle
                            )
                        ) {
                            Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (hasUpdate) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                                    contentDescription = if (hasUpdate) {
                                        "Update v${availableUpdate?.latestVersion} tersedia"
                                    } else {
                                        "Cek pembaruan aplikasi"
                                    },
                                    tint = if (hasUpdate) MuseColors.Accent else MuseColors.TextSecondary,
                                    modifier = Modifier.size(19.dp)
                                )
                                if (hasUpdate) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = (-7).dp, y = 7.dp)
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MuseColors.StatusDanger)
                                    )
                                }
                            }
                        }
                        Surface(
                            onClick = onRefreshTelemetry,
                            shape = CircleShape,
                            color = MuseColors.SurfaceWhite,
                            border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                        ) {
                            Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Segarkan telemetri",
                                    tint = MuseColors.TextPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Surface(
                            onClick = onAddAccountClick,
                            shape = CircleShape,
                            color = MuseColors.Accent
                        ) {
                            Row(
                                modifier = Modifier.padding(
                                    horizontal = 13.dp, vertical = 9.dp
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp)
                                )
                                Text(
                                    "Akun",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // Compact filter bar
        item(key = "filter_bar", contentType = "filter") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AccountFilter.entries.forEach { filter ->
                    val selected = filter == selectedFilter
                    val count = when (filter) {
                        AccountFilter.ALL -> accounts.size
                        AccountFilter.ACTIVE -> activeCount
                        AccountFilter.NEW -> newCount
                        AccountFilter.PINNED -> accounts.count { it.isPinned }
                    }
                    Surface(
                        onClick = { onFilterSelected(filter) },
                        shape = CircleShape,
                        color = if (selected) MuseColors.TextPrimary else MuseColors.SurfaceWhite,
                        border = if (selected) null else BorderStroke(1.dp, MuseColors.BorderSubtle),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier.height(36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${filter.label} ($count)",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) Color.White else MuseColors.TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        if (unreadAccounts.isNotEmpty()) {
            item(key = "unread_banner", contentType = "unread_banner") {
                Surface(
                    onClick = { onOpenAccount(unreadAccounts.first()) },
                    shape = RoundedCornerShape(14.dp),
                    color = MuseColors.StatusDangerBg,
                    border = BorderStroke(1.dp, MuseColors.StatusDanger),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = MuseColors.StatusDanger,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "$totalUnreadCount notifikasi: " +
                                unreadAccounts.joinToString(", ") {
                                    "${it.label} (${AccountBadges.badgeLabel(it.unreadCount)})"
                                },
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = MuseColors.StatusDangerText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "Buka",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = MuseColors.StatusDangerText
                        )
                    }
                }
            }
        }

        item(key = "account_search_sort", contentType = "search_sort") {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!searchExpanded && searchQuery.isBlank()) {
                    Surface(
                        onClick = { searchExpanded = true },
                        shape = CircleShape,
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                    ) {
                        Row(
                            modifier = Modifier.height(34.dp)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = "Cari akun", tint = MuseColors.TextMuted, modifier = Modifier.size(17.dp))
                            Text("Cari akun", color = MuseColors.TextMuted, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                } else {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it.take(80) },
                    singleLine = true,
                    placeholder = { Text("Cari akun") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = MuseColors.TextMuted)
                    },
                    trailingIcon = {
                        TextButton(onClick = {
                            searchQuery = ""
                            searchExpanded = false
                        }) { Text("Tutup") }
                    },
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MuseColors.SurfaceWhite,
                        unfocusedContainerColor = MuseColors.SurfaceWhite,
                        focusedBorderColor = MuseColors.AccentBorder,
                        unfocusedBorderColor = MuseColors.BorderSubtle,
                        focusedTextColor = MuseColors.TextPrimary,
                        unfocusedTextColor = MuseColors.TextPrimary
                    ),
                    modifier = Modifier.weight(1.2f).focusRequester(searchFocus)
                )
                }
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Sort, contentDescription = "Urutkan akun", tint = MuseColors.TextMuted, modifier = Modifier.size(16.dp))
                    AccountSort.entries.forEach { sort ->
                        val selected = sort == accountSort
                        Surface(
                            onClick = { accountSortName = sort.name },
                            shape = CircleShape,
                            color = if (selected) MuseColors.Accent else MuseColors.SurfaceWhite,
                            border = if (selected) null else BorderStroke(1.dp, MuseColors.BorderSubtle)
                        ) {
                            Text(
                                text = sort.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) Color.White else MuseColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        if (filteredAccounts.isEmpty()) {
            item(key = "empty_state", contentType = "empty_state") {
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    EmptyAccountsCard(
                        isFiltered = selectedFilter != AccountFilter.ALL || searchQuery.isNotBlank(),
                        onAddClick = onAddAccountClick
                    )
                }
            }
        } else {
            item(key = "list_label", contentType = "section_label") {
                Text(
                    text = "AKUN (${filteredAccounts.size})",
                    style = MaterialTheme.typography.labelMedium.copy(
                        letterSpacing = 0.6.sp
                    ),
                    color = MuseColors.TextMuted,
                    modifier = Modifier.padding(horizontal = 22.dp)
                )
            }
            items(
                items = filteredAccounts,
                key = { it.id },
                contentType = { "account_row" }
            ) { account ->
                CompactAccountRow(
                    account = account,
                    isGroupMember = account.id in groupMemberIds,
                    isWarmInRam = account.id in warmAccountIds,
                    wakeStatus = memberWakeStatuses[account.id] ?: "",
                    onRowClick = { onInspectAccount(account) },
                    onEnterClick = { onOpenAccount(account) },
                    onTogglePin = { onTogglePinAccount(account) },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }
}


@Composable
private fun CompactAccountRow(
    account: MuseAccount,
    isGroupMember: Boolean,
    isWarmInRam: Boolean,
    wakeStatus: String,
    onRowClick: () -> Unit,
    onEnterClick: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val humanWake = wakeStatus
        .replace("wake lease tugas grup aktif", "sedang tugas grup")
        .replace("wake lease tugas aktif", "sedang tugas")
        .replace("Memulihkan", "Menyiapkan")
    val statusText = when {
        account.unreadCount > 0 ->
            "${account.unreadCount} pesan baru • " + when {
                !isGroupMember -> "tidur wajib"
                humanWake.isNotBlank() -> humanWake.lowercase(Locale.ROOT)
                isWarmInRam -> "siap"
                else -> "antre bangun"
            }
        !isGroupMember -> "Tidur wajib"
        humanWake.isNotBlank() -> humanWake
        isWarmInRam -> "Siap"
        else -> "Antre bangun"
    }
    val weekly = account.usageQuota?.weeklyUsedPercent?.let { used ->
        "Weekly sisa ${(100 - used).coerceIn(0, 100)}%"
    }
    val reset = account.usageQuota?.weeklyResetText
        ?.takeIf { it.isNotBlank() }
        ?.let { raw ->
            // Teks reset Shopee panjang; ambil tanggalnya saja bila ada.
            val date = Regex("""(\d{1,2}\s+(Jan|Feb|Mar|Apr|Mei|Jun|Jul|Agu|Sep|Okt|Nov|Des)[a-z]*(\s+\d{4})?)""").find(raw)?.value
            if (date != null) "reset $date" else null
        }
    EditorialCard(
        onClick = onRowClick,
        shape = RoundedCornerShape(16.dp),
        containerColor = if (account.unreadCount > 0) {
            MuseColors.StatusDangerBg
        } else {
            MuseColors.SurfaceWhite
        },
        borderColor = if (account.unreadCount > 0) {
            MuseColors.StatusDanger
        } else {
            MuseColors.BorderSubtle
        },
        borderWidth = if (account.unreadCount > 0) 1.5.dp else 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box {
                AccountAvatar(
                    account = account, size = 40.dp,
                    showLiveDot = isGroupMember && isWarmInRam
                )
                if (account.unreadCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 6.dp, y = (-6).dp)
                            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                            .clip(CircleShape)
                            .background(MuseColors.StatusDanger)
                            .border(2.dp, MuseColors.SurfaceWhite, CircleShape)
                            .padding(horizontal = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = AccountBadges.badgeLabel(account.unreadCount),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    account.label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 14.sp, fontWeight = FontWeight.Bold
                    ),
                    color = account.identityColor,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    statusText,
                    fontSize = 11.sp,
                    color = when {
                        account.unreadCount > 0 -> MuseColors.StatusDangerText
                        isGroupMember -> MuseColors.StatusLiveText
                        else -> MuseColors.TextMuted
                    },
                    fontWeight = if (account.unreadCount > 0) {
                        FontWeight.Bold
                    } else {
                        FontWeight.Normal
                    },
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                val quotaLine = listOfNotNull(weekly, reset).joinToString(" • ")
                if (quotaLine.isNotBlank()) {
                    Text(
                        quotaLine, fontSize = 10.sp,
                        color = MuseColors.TextMuted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    account.usageQuota?.weeklyUsedPercent?.let { used ->
                        val remaining = (100 - used).coerceIn(0, 100)
                        LinearProgressIndicator(
                            progress = { remaining / 100f },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                            color = if (remaining <= 20) MuseColors.StatusDanger else MuseColors.Accent,
                            trackColor = MuseColors.SurfaceMuted
                        )
                    }
                }
            }
            Icon(
                imageVector = Icons.Rounded.PushPin,
                contentDescription = if (account.isPinned) {
                    "Lepas pin ${account.label}"
                } else {
                    "Pin ${account.label}"
                },
                tint = if (account.isPinned) {
                    MuseColors.Accent
                } else {
                    MuseColors.TextMuted
                },
                modifier = Modifier
                    .size(20.dp)
                    .clickable(onClick = onTogglePin)
                    .padding(2.dp)
            )
            Surface(
                onClick = onEnterClick,
                shape = CircleShape,
                color = MuseColors.Accent
            ) {
                Text(
                    "Masuk", color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SwipeableAccountCardDeck(
    accounts: List<MuseAccount>,
    frontIndex: Int,
    warmAccountIds: Set<String>,
    onSwipeNext: () -> Unit,
    onSwipePrev: () -> Unit,
    onSelectIndex: (Int) -> Unit,
    onInspectFront: (MuseAccount) -> Unit,
    onEnterAccount: (MuseAccount) -> Unit,
    onEditAvatar: (MuseAccount) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val dragX = remember { Animatable(0f) }
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 58.dp.toPx() }
    val throwDistancePx = with(density) { 360.dp.toPx() }
    val sideShiftPx = with(density) { 96.dp.toPx() }

    val frontAccount = accounts[frontIndex]
    val (frontStartColor, frontEndColor) = cardGradientColors(frontAccount.accentId)
    val prevIndex = if (accounts.size > 1) (frontIndex - 1 + accounts.size) % accounts.size else -1
    val nextIndex = if (accounts.size > 2) {
        (frontIndex + 1) % accounts.size
    } else if (accounts.size == 2) {
        (frontIndex + 1) % accounts.size
    } else {
        -1
    }

    val dragProgress = (abs(dragX.value) / swipeThresholdPx).coerceIn(0f, 1f)
    val draggingLeft = dragX.value < 0f

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(338.dp),
            contentAlignment = Alignment.Center
        ) {
            // Subtle colored glow under the active center card
            Box(
                modifier = Modifier
                    .width(210.dp)
                    .height(54.dp)
                    .align(Alignment.BottomCenter)
                    .offset(y = (-8).dp)
                    .blur(26.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                frontStartColor.copy(alpha = 0.36f),
                                frontEndColor.copy(alpha = 0.36f)
                            )
                        )
                    )
            )

            // Left tilted peeking card (previous account, shown when 3+ accounts)
            if (accounts.size >= 3 && prevIndex >= 0) {
                val leftAccount = accounts[prevIndex]
                val focusBoost = if (!draggingLeft) dragProgress else 0f
                Box(
                    modifier = Modifier
                        .width(232.dp)
                        .height(302.dp)
                        .graphicsLayer {
                            translationX = -sideShiftPx + (sideShiftPx * 0.28f * focusBoost)
                            translationY = (14f - 6f * focusBoost) * density.density
                            rotationZ = -8f + (3.5f * focusBoost)
                            val s = 0.87f + (0.06f * focusBoost)
                            scaleX = s
                            scaleY = s
                            alpha = 0.92f + (0.08f * focusBoost)
                        }
                ) {
                    WalletAccountCard(
                        account = leftAccount,
                        isFront = false,
                        isWarmInRam = leftAccount.id in warmAccountIds,
                        onCardClick = { onSelectIndex(prevIndex) },
                        onEnterClick = { onSelectIndex(prevIndex) },
                        onAvatarClick = { onSelectIndex(prevIndex) }
                    )
                }
            }

            // Right tilted peeking card (next account, shown when 2+ accounts)
            if (nextIndex >= 0) {
                val rightAccount = accounts[nextIndex]
                val focusBoost = if (draggingLeft) dragProgress else 0f
                Box(
                    modifier = Modifier
                        .width(232.dp)
                        .height(302.dp)
                        .graphicsLayer {
                            translationX = sideShiftPx - (sideShiftPx * 0.28f * focusBoost)
                            translationY = (16f - 6f * focusBoost) * density.density
                            rotationZ = 8f - (3.5f * focusBoost)
                            val s = 0.87f + (0.06f * focusBoost)
                            scaleX = s
                            scaleY = s
                            alpha = 0.92f + (0.08f * focusBoost)
                        }
                ) {
                    WalletAccountCard(
                        account = rightAccount,
                        isFront = false,
                        isWarmInRam = rightAccount.id in warmAccountIds,
                        onCardClick = { onSelectIndex(nextIndex) },
                        onEnterClick = { onSelectIndex(nextIndex) },
                        onAvatarClick = { onSelectIndex(nextIndex) }
                    )
                }
            }

            // Center active foreground card with horizontal left/right swipe
            Box(
                modifier = Modifier
                    .width(252.dp)
                    .height(322.dp)
                    .offset { IntOffset(dragX.value.roundToInt(), 0) }
                    .graphicsLayer {
                        val tilt = (dragX.value / swipeThresholdPx).coerceIn(-1.6f, 1.6f) * 6.5f
                        rotationZ = tilt
                        val s = 1f - (0.035f * dragProgress)
                        scaleX = s
                        scaleY = s
                        alpha = (1f - (abs(dragX.value) / (throwDistancePx * 1.45f))).coerceIn(0.35f, 1f)
                    }
                    .then(
                        if (accounts.size > 1) {
                            Modifier.pointerInput(frontIndex, accounts.size) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        scope.launch {
                                            val current = dragX.value
                                            when {
                                                current < -swipeThresholdPx -> {
                                                    dragX.animateTo(-throwDistancePx, tween(175))
                                                    onSwipeNext()
                                                    dragX.snapTo(0f)
                                                }
                                                current > swipeThresholdPx -> {
                                                    dragX.animateTo(throwDistancePx, tween(175))
                                                    onSwipePrev()
                                                    dragX.snapTo(0f)
                                                }
                                                else -> {
                                                    dragX.animateTo(
                                                        0f,
                                                        spring(
                                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                                            stiffness = Spring.StiffnessMedium
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch {
                                            dragX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                                        }
                                    }
                                ) { change, dragAmount ->
                                    change.consume()
                                    scope.launch {
                                        val clamped = (dragX.value + dragAmount).coerceIn(-throwDistancePx, throwDistancePx)
                                        dragX.snapTo(clamped)
                                    }
                                }
                            }
                        } else {
                            Modifier
                        }
                    )
            ) {
                WalletAccountCard(
                    account = frontAccount,
                    isFront = true,
                    isWarmInRam = frontAccount.id in warmAccountIds,
                    onCardClick = { onInspectFront(frontAccount) },
                    onEnterClick = { onEnterAccount(frontAccount) },
                    onAvatarClick = { onEditAvatar(frontAccount) }
                )
            }
        }

        // Deck controls & position indicator
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                accounts.forEachIndexed { idx, _ ->
                    val active = idx == frontIndex
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .width(if (active) 20.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (active) MuseColors.Accent else MuseColors.SurfaceMuted)
                            .clickable { onSelectIndex(idx) }
                    )
                }
            }

            if (accounts.size > 1) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${frontIndex + 1} / ${accounts.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MuseColors.TextMuted
                    )
                    Surface(
                        onClick = onSwipePrev,
                        shape = CircleShape,
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                    ) {
                        Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = "Kartu sebelumnya",
                                tint = MuseColors.TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = onSwipeNext,
                        shape = CircleShape,
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                    ) {
                        Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Kartu berikutnya",
                                tint = MuseColors.TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun topRightNotchedShape(
    cornerRadiusPx: Float,
    notchSizePx: Float,
    outerFilletPx: Float,
    innerRadiusPx: Float
): GenericShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    val r = cornerRadiusPx.coerceAtMost(minOf(w, h) * 0.25f)
    val n = notchSizePx.coerceAtMost(minOf(w, h) * 0.45f)
    val f = outerFilletPx.coerceAtMost(n * 0.45f)
    val nr = innerRadiusPx.coerceAtMost(n * 0.55f)

    moveTo(0f, r)
    quadraticTo(0f, 0f, r, 0f)
    lineTo(w - n - f, 0f)
    quadraticTo(w - n, 0f, w - n, f)
    lineTo(w - n, n - nr)
    quadraticTo(w - n, n, w - n + nr, n)
    lineTo(w - f, n)
    quadraticTo(w, n, w, n + f)
    lineTo(w, h - r)
    quadraticTo(w, h, w - r, h)
    lineTo(r, h)
    quadraticTo(0f, h, 0f, h - r)
    close()
}

@Composable
private fun WalletAccountCard(
    account: MuseAccount,
    isFront: Boolean,
    isWarmInRam: Boolean,
    onCardClick: () -> Unit,
    onEnterClick: () -> Unit,
    onAvatarClick: () -> Unit
) {
    val density = LocalDensity.current
    val (gradStart, gradEnd) = cardGradientColors(account.accentId)
    val notchShape = remember(density) {
        with(density) {
            topRightNotchedShape(
                cornerRadiusPx = 20.dp.toPx(),
                notchSizePx = 56.dp.toPx(),
                outerFilletPx = 13.dp.toPx(),
                innerRadiusPx = 22.dp.toPx()
            )
        }
    }

    val quota = account.usageQuota
    val weeklyRemainPct = quota?.weeklyUsedPercent?.let { (100 - it).coerceIn(0, 100) }
    val badgeText = when {
        account.unreadCount > 0 -> "${account.unreadCount} pesan baru"
        account.sessionExpired -> "Login ulang"
        isWarmInRam -> "RAM Aktif"
        account.status == AccountStatus.ACTIVE -> "Siap"
        else -> "Standby"
    }
    val rightSubtitle = when {
        !account.detectedName.isNullOrBlank() -> account.detectedName
        quota?.weeklyResetText?.isNotBlank() == true -> "Reset ${quota.weeklyResetText}"
        else -> account.lastOpenedText
    }

    Surface(
        onClick = onCardClick,
        shape = RoundedCornerShape(28.dp),
        color = Color.White,
        border = BorderStroke(1.dp, MuseColors.BorderSubtle),
        shadowElevation = if (isFront) 14.dp else 4.dp,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top gradient card panel with top-right concave notch cradling circular profile photo
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(notchShape)
                        .background(Brush.linearGradient(listOf(gradStart, gradEnd)))
                ) {
                    // Subtle ambient highlight & initials watermark (no cover photo)
                    Box(
                        modifier = Modifier
                            .size(130.dp)
                            .align(Alignment.BottomStart)
                            .offset(x = (-28).dp, y = 26.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                    )
                    Text(
                        text = account.initials,
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontSize = 84.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (-3).sp
                        ),
                        color = Color.White.copy(alpha = 0.16f),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .offset(x = (-10).dp, y = (-6).dp)
                    )

                    // Top-left frosted status pill (matches "Top rated" pill in reference)
                    Surface(
                        shape = CircleShape,
                        color = if (account.unreadCount > 0 || account.sessionExpired) {
                            MuseColors.StatusDanger
                        } else {
                            Color.Black.copy(alpha = 0.28f)
                        },
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (account.unreadCount > 0) {
                                Icon(
                                    imageVector = Icons.Rounded.MarkChatUnread,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }

                    // Bottom token/quota glass bar inside gradient panel
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.Black.copy(alpha = 0.24f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(10.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (weeklyRemainPct != null) "Weekly tersisa $weeklyRemainPct%" else "Ketuk kartu cek kuota",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                quota?.additionalLeftText?.takeIf { it.isNotBlank() }?.let { extra ->
                                    Text(
                                        text = extra,
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 9.sp),
                                        color = Color.White.copy(alpha = 0.85f),
                                        maxLines = 1
                                    )
                                }
                            }
                            if (weeklyRemainPct != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.24f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(weeklyRemainPct / 100f)
                                            .fillMaxHeight()
                                            .clip(CircleShape)
                                            .background(Color.White)
                                    )
                                }
                            }
                        }
                    }
                }

                // Top-right corner circular profile avatar sitting cleanly inside the white notch
                Surface(
                    onClick = onAvatarClick,
                    shape = CircleShape,
                    color = Color(0xFF17191E),
                    border = BorderStroke(2.dp, Color.White),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AccountAvatar(
                            account = account,
                            size = 44.dp,
                            showLiveDot = isWarmInRam
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Bottom white card caption row (Title left, subtitle right - matching reference)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = account.label,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MuseColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = rightSubtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = MuseColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Full-width dark pill CTA button (matching "Book Now" pill in reference)
            Surface(
                onClick = onEnterClick,
                shape = CircleShape,
                color = Color(0xFF1A1B1F),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Masuk Akun",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Icon(
                        imageVector = Icons.Rounded.NorthEast,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountDetailsPanel(
    account: MuseAccount,
    isWarmInRam: Boolean,
    onEnterAccount: () -> Unit,
    onEditAvatar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val weeklyRemaining = account.usageQuota?.weeklyUsedPercent?.let { used ->
        "Sisa ${(100 - used).coerceIn(0, 100)}%"
    } ?: "Belum sync"
    val additionalUsedPercent = account.usageQuota?.additionalUsedPercent
    val extraQuota = account.usageQuota?.additionalLeftText?.takeIf { it.isNotBlank() }
        ?: additionalUsedPercent?.let { "Sisa ${(100 - it).coerceIn(0, 100)}%" }
        ?: "—"
    val activity = when {
        account.unreadCount > 0 -> "${account.unreadCount} pesan baru"
        account.pendingApprovalsCount > 0 -> "${account.pendingApprovalsCount} perlu ditinjau"
        else -> "${account.openCount}x dibuka"
    }
    val status = when {
        account.sessionExpired -> "Sesi berakhir · masuk ulang diperlukan"
        isWarmInRam -> "Sesi aktif di latar belakang"
        account.status == AccountStatus.ACTIVE -> "Siap dibuka di Muse.ai"
        else -> "Standby · belum aktif"
    }

    EditorialCard(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        containerColor = MuseColors.SurfaceWhite,
        borderColor = MuseColors.BorderSubtle,
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AccountAvatar(
                    account = account,
                    size = 48.dp,
                    showLiveDot = isWarmInRam,
                    modifier = Modifier.clickable(onClick = onEditAvatar)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = account.label,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MuseColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = account.detectedName?.takeIf { it.isNotBlank() } ?: account.lastOpenedText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MuseColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (account.sessionExpired) MuseColors.StatusDangerText else MuseColors.StatusLiveText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    onClick = onEnterAccount,
                    shape = CircleShape,
                    color = MuseColors.Accent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Masuk",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                        Icon(
                            imageVector = Icons.Rounded.NorthEast,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = MuseColors.BorderSubtle)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AccountDetailCell("Weekly", weeklyRemaining, Modifier.weight(1f))
                AccountDetailCell("Additional", extraQuota, Modifier.weight(1f))
                AccountDetailCell("Aktivitas", activity, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun AccountDetailCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MuseColors.SurfaceSoft)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MuseColors.TextMuted,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = MuseColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
@Composable
private fun CompactMiniAccountTile(
    account: MuseAccount,
    isFrontCard: Boolean,
    isWarmInRam: Boolean,
    onTileClick: () -> Unit,
    onEnterClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (gradStart, _) = cardGradientColors(account.accentId)
    val caption = account.usageQuota?.weeklyUsedPercent?.let { used ->
        "Sisa ${(100 - used).coerceIn(0, 100)}%"
    } ?: if (isWarmInRam) "RAM Aktif" else "${account.openCount}x"

    EditorialCard(
        onClick = onTileClick,
        shape = RoundedCornerShape(16.dp),
        containerColor = MuseColors.SurfaceWhite,
        borderColor = if (isFrontCard) gradStart else MuseColors.BorderSubtle,
        borderWidth = if (isFrontCard) 1.5.dp else 1.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Box {
                    AccountAvatar(account = account, size = 34.dp, showLiveDot = isWarmInRam)
                    if (account.unreadCount > 0) {
                        Surface(
                            shape = CircleShape,
                            color = MuseColors.StatusDanger,
                            border = BorderStroke(1.dp, Color.White),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 6.dp, y = (-4).dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MarkChatUnread,
                                    contentDescription = "Pesan baru",
                                    tint = Color.White,
                                    modifier = Modifier.size(10.dp)
                                )
                                Text(
                                    text = "${account.unreadCount}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 9.sp),
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (account.isPinned) {
                        Icon(
                            imageVector = Icons.Rounded.PushPin,
                            contentDescription = "Akun dipin",
                            tint = MuseColors.Accent,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                Surface(
                    onClick = onEnterClick,
                    shape = CircleShape,
                    color = if (isFrontCard) gradStart else MuseColors.SurfaceSoft,
                    modifier = Modifier.size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.NorthEast,
                            contentDescription = "Masuk ${account.label}",
                            tint = if (isFrontCard) Color.White else MuseColors.TextPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = account.label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MuseColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = caption,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = if (isWarmInRam) MuseColors.StatusLiveText else MuseColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountTokenPopupDialog(
    account: MuseAccount,
    isWarmInRam: Boolean,
    hasSavedCookie: Boolean,
    onDismiss: () -> Unit,
    onEnterAccount: () -> Unit,
    onEditAvatar: () -> Unit,
    onRename: () -> Unit,
    onReset: () -> Unit,
    onDelete: () -> Unit,
    onTogglePin: () -> Unit = {}
) {
    val quota = account.usageQuota

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MuseColors.SurfaceWhite,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AccountAvatar(
                    account = account,
                    size = 48.dp,
                    showLiveDot = isWarmInRam,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onEditAvatar)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.label,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MuseColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = account.detectedName?.takeIf { it.isNotBlank() }
                            ?: "${account.openCount}x dibuka • ${formatCompactDuration(account.totalSessionSeconds)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MuseColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isWarmInRam) {
                        CompactPillTag("RAM Aktif", MuseColors.StatusLiveBg, MuseColors.StatusLiveText)
                    }
                    if (hasSavedCookie) {
                        CompactPillTag("Cookie Login", MuseColors.StatusInfoBg, MuseColors.StatusInfoText)
                    }
                    if (account.unreadCount > 0) {
                        CompactPillTag("${account.unreadCount} pesan", MuseColors.StatusDangerBg, MuseColors.StatusDangerText)
                    }
                    if (account.pendingApprovalsCount > 0) {
                        CompactPillTag("${account.pendingApprovalsCount} approval", MuseColors.AccentSoft, MuseColors.AccentText)
                    }
                    if (account.sessionExpired) {
                        CompactPillTag("Sesi Kedaluwarsa", MuseColors.StatusDangerBg, MuseColors.StatusDangerText)
                    } else if (!account.vmState.isNullOrBlank()) {
                        CompactPillTag("VM ${account.vmState}", MuseColors.SurfaceSoft, MuseColors.TextSecondary)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MuseColors.SurfaceSoft,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Sisa Token",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MuseColors.TextPrimary
                            )
                            if (quota != null && quota.planName.isNotEmpty()) {
                                CompactPillTag(quota.planName, MuseColors.AccentSoft, MuseColors.AccentText)
                            }
                        }

                        if (quota == null) {
                            Text(
                                text = "Kuota belum tersinkron. Masuk ke akun yang sudah login di muse.ai untuk membaca sisa token Weekly & Additional.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MuseColors.TextSecondary
                            )
                        } else {
                            quota.weeklyUsedPercent?.let { usedPct ->
                                val leftPct = (100 - usedPct).coerceIn(0, 100)
                                val barColor = when {
                                    usedPct >= 90 -> MuseColors.StatusDanger
                                    usedPct >= 70 -> Color(0xFFF2994A)
                                    else -> MuseColors.StatusLive
                                }
                                PopupQuotaBar(
                                    label = "Weekly Token",
                                    primaryValue = "Sisa $leftPct% ($usedPct% terpakai)",
                                    subCaption = if (quota.weeklyResetText.isNotEmpty()) "Reset: ${quota.weeklyResetText}" else "",
                                    usedPercent = usedPct,
                                    barColor = barColor
                                )
                            }

                            if (quota.additionalUsedPercent != null || quota.additionalLeftText.isNotEmpty()) {
                                val extraUsed = quota.additionalUsedPercent ?: 0
                                val extraLeftPct = (100 - extraUsed).coerceIn(0, 100)
                                val primaryVal = buildString {
                                    if (quota.additionalLeftText.isNotEmpty()) {
                                        append(quota.additionalLeftText)
                                        if (quota.additionalUsedPercent != null) append(" (sisa $extraLeftPct%)")
                                    } else {
                                        append("Sisa $extraLeftPct% ($extraUsed% terpakai)")
                                    }
                                }
                                PopupQuotaBar(
                                    label = if (quota.additionalPermanent) "Additional • Permanen" else "Additional Token",
                                    primaryValue = primaryVal,
                                    subCaption = "",
                                    usedPercent = extraUsed,
                                    barColor = MuseColors.StatusInfo
                                )
                            }

                            if (quota.syncedAtText.isNotEmpty()) {
                                Text(
                                    text = "Terakhir sinkron: ${quota.syncedAtText}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = MuseColors.TextMuted
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MuseColors.BorderSubtle)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PopupMiniAction(
                        icon = Icons.Rounded.PhotoCamera,
                        label = "Avatar",
                        tint = MuseColors.TextPrimary,
                        onClick = onEditAvatar
                    )
                    PopupMiniAction(
                        icon = Icons.Rounded.Edit,
                        label = "Nama",
                        tint = MuseColors.TextPrimary,
                        onClick = onRename
                    )
                    PopupMiniAction(
                        icon = Icons.Rounded.Refresh,
                        label = "Reset",
                        tint = MuseColors.AccentText,
                        onClick = onReset
                    )
                    PopupMiniAction(
                        icon = Icons.Rounded.PushPin,
                        label = if (account.isPinned) "Lepas Pin" else "Pin",
                        tint = MuseColors.AccentText,
                        onClick = onTogglePin
                    )
                    PopupMiniAction(
                        icon = Icons.Rounded.DeleteOutline,
                        label = "Hapus",
                        tint = MuseColors.StatusDanger,
                        onClick = onDelete
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onEnterAccount,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MuseColors.Accent,
                    contentColor = Color.White
                )
            ) {
                Text("Masuk Akun", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.NorthEast,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup", color = MuseColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun PopupQuotaBar(
    label: String,
    primaryValue: String,
    subCaption: String,
    usedPercent: Int,
    barColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MuseColors.TextSecondary
            )
            Text(
                text = primaryValue,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MuseColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(MuseColors.SurfaceWhite)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((usedPercent.coerceIn(0, 100) / 100f).coerceAtLeast(if (usedPercent > 0) 0.04f else 0f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(barColor)
            )
        }
        if (subCaption.isNotEmpty()) {
            Text(
                text = subCaption,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = MuseColors.TextMuted
            )
        }
    }
}

@Composable
private fun PopupMiniAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 9.sp),
            color = tint
        )
    }
}

@Composable
internal fun DotMatrixIndicator(
    filledCount: Int,
    totalSlots: Int,
    columns: Int,
    activeColor: Color = MuseColors.Accent,
    modifier: Modifier = Modifier
) {
    val rows = ((totalSlots + columns - 1) / columns).coerceAtLeast(1)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        for (r in 0 until rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (c in 0 until columns) {
                    val idx = r * columns + c
                    if (idx < totalSlots) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (idx < filledCount) activeColor else MuseColors.SurfaceMuted)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorialBottomNavBar(
    roomDisplayName: String,
    selectedTab: HomeTab,
    totalUnread: Int,
    hasUpdateAvailable: Boolean,
    onTabSelected: (HomeTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MuseColors.NavBarBg,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomNavIconItem(
                icon = Icons.Rounded.Home,
                label = "Akun",
                selected = selectedTab == HomeTab.ACCOUNTS,
                badgeCount = totalUnread,
                onClick = { onTabSelected(HomeTab.ACCOUNTS) },
                modifier = Modifier.weight(1f)
            )
            BottomNavIconItem(
                icon = Icons.Rounded.QueryStats,
                label = "Monitor",
                selected = selectedTab == HomeTab.MONITOR,
                onClick = { onTabSelected(HomeTab.MONITOR) },
                modifier = Modifier.weight(1f)
            )

            BottomNavIconItem(
                icon = Icons.Rounded.Forum,
                label = "Ruang Ngopi",
                selected = selectedTab == HomeTab.GROUP_ROOM,
                onClick = { onTabSelected(HomeTab.GROUP_ROOM) },
                modifier = Modifier.weight(1f)
            )
            BottomNavIconItem(
                icon = Icons.Rounded.Dashboard,
                label = "Papan",
                selected = selectedTab == HomeTab.TEAM,
                onClick = { onTabSelected(HomeTab.TEAM) },
                modifier = Modifier.weight(1f)
            )
            BottomNavIconItem(
                icon = Icons.Rounded.Settings,
                label = "Pengaturan",
                selected = selectedTab == HomeTab.SETTINGS,
                badgeCount = if (hasUpdateAvailable) 1 else 0,
                onClick = { onTabSelected(HomeTab.SETTINGS) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun BottomNavIconItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    badgeCount: Int = 0,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint = if (selected) MuseColors.NavIconActive else MuseColors.NavIconInactive
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Color.White.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Box {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
                if (badgeCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 10.dp, y = (-5).dp)
                            .height(15.dp)
                            .clip(CircleShape)
                            .background(MuseColors.StatusDanger)
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                            color = Color.White,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 9.sp),
                color = tint,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun LightPageHeader(
    title: String,
    onRefresh: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp),
            color = MuseColors.TextPrimary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = onRefresh,
                shape = CircleShape,
                color = MuseColors.SurfaceWhite,
                border = BorderStroke(1.dp, MuseColors.BorderSubtle)
            ) {
                Box(
                    modifier = Modifier.size(42.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Segarkan telemetri",
                        tint = MuseColors.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

        }
    }
}

@Composable
private fun CompactPillTag(
    text: String,
    bg: Color,
    fg: Color
) {
    Surface(
        shape = CircleShape,
        color = bg
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChangeAvatarSheet(
    account: MuseAccount,
    onDismiss: () -> Unit,
    onPickFromGallery: () -> Unit,
    onSaveStyle: (accentId: String, iconId: String, clearPhoto: Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedAccent by remember(account.id) { mutableStateOf(AccentPreset.fromId(account.accentId)) }
    var selectedIcon by remember(account.id) { mutableStateOf(AvatarIconPreset.fromId(account.avatarIconId)) }
    var clearPhoto by remember(account.id) { mutableStateOf(false) }

    val previewAccount = account.copy(
        accentId = selectedAccent.id,
        avatarIconId = selectedIcon.id,
        avatarPath = if (clearPhoto) null else account.avatarPath
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MuseColors.SurfaceWhite,
        contentColor = MuseColors.TextPrimary,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                AccountAvatar(account = previewAccount, size = 64.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Ganti Avatar & Warna Kartu",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                        color = MuseColors.TextPrimary
                    )
                    Text(
                        text = account.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MuseColors.TextSecondary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPickFromGallery,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MuseColors.Accent,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoCamera,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Pilih dari Galeri", style = MaterialTheme.typography.labelLarge)
                }

                if (!account.avatarPath.isNullOrBlank() && !clearPhoto) {
                    OutlinedButton(
                        onClick = { clearPhoto = true },
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MuseColors.BorderStrong),
                        modifier = Modifier.height(46.dp)
                    ) {
                        Text("Hapus Foto", color = MuseColors.StatusDanger)
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Ikon Bawaan",
                    style = MaterialTheme.typography.labelLarge,
                    color = MuseColors.TextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AvatarIconPreset.entries.forEach { preset ->
                        val isSelected = preset == selectedIcon && (clearPhoto || account.avatarPath.isNullOrBlank())
                        val vec = avatarPresetVector(preset)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) selectedAccent.color.copy(alpha = 0.16f) else MuseColors.SurfaceSoft)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) selectedAccent.color else MuseColors.BorderSubtle,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable(role = Role.RadioButton) {
                                    selectedIcon = preset
                                    clearPhoto = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (vec != null) {
                                Icon(
                                    imageVector = vec,
                                    contentDescription = preset.label,
                                    tint = if (isSelected) selectedAccent.color else MuseColors.TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Text(
                                    text = account.initials,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isSelected) selectedAccent.color else MuseColors.TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Tema Gradien Kartu",
                    style = MaterialTheme.typography.labelLarge,
                    color = MuseColors.TextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AccentPreset.entries.forEach { preset ->
                        val isSelected = preset == selectedAccent
                        val (gStart, gEnd) = cardGradientColors(preset.id)
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(gStart, gEnd)))
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) MuseColors.TextPrimary else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable(role = Role.RadioButton) {
                                    selectedAccent = preset
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = preset.label,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { onSaveStyle(selectedAccent.id, selectedIcon.id, clearPhoto) },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MuseColors.TextPrimary,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Simpan Perubahan", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun EmptyAccountsCard(
    isFiltered: Boolean,
    onAddClick: () -> Unit
) {
    EditorialCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MuseColors.SurfaceWhite,
        borderColor = MuseColors.BorderSubtle
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (isFiltered) "Tidak ada kartu di meja ini" else "Meja masih kosong",
                style = MaterialTheme.typography.titleMedium,
                color = MuseColors.TextPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (isFiltered) {
                    "Pilih filter Semua, atau tambah kartu akun baru untuk duduk di meja ini."
                } else {
                    "Tambahkan profil pertama, lalu login ke muse.ai. Setiap akun tetap terpisah dan aman."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MuseColors.TextSecondary,
                textAlign = TextAlign.Center
            )
            if (!isFiltered) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    onClick = onAddClick,
                    shape = CircleShape,
                    color = MuseColors.Accent
                ) {
                    Text(
                        text = "Tambah Akun Pertama",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RenameAccountDialog(
    account: MuseAccount,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(account.id) { mutableStateOf(account.label) }
    val trimmed = text.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MuseColors.SurfaceWhite,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                text = "Ubah Nama Profil",
                style = MaterialTheme.typography.titleMedium,
                color = MuseColors.TextPrimary
            )
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 32) text = it },
                singleLine = true,
                label = { Text("Nama Akun") },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MuseColors.Accent,
                    unfocusedBorderColor = MuseColors.BorderStrong,
                    focusedTextColor = MuseColors.TextPrimary,
                    unfocusedTextColor = MuseColors.TextPrimary,
                    focusedLabelColor = MuseColors.AccentText,
                    unfocusedLabelColor = MuseColors.TextSecondary,
                    cursorColor = MuseColors.Accent
                ),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty()
            ) {
                Text("Simpan", color = MuseColors.Accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = MuseColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    isDestructive: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MuseColors.SurfaceWhite,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MuseColors.TextPrimary
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MuseColors.TextSecondary
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmLabel,
                    color = if (isDestructive) MuseColors.StatusDanger else MuseColors.Accent,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = MuseColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun AppUpdateDialog(
    installedVersion: String,
    updateInfo: AppUpdateInfo,
    isDownloading: Boolean,
    downloadProgress: Int,
    downloadError: String?,
    hasDownloadedApk: Boolean,
    onDismiss: () -> Unit,
    onDownloadOrInstall: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MuseColors.SurfaceWhite,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MuseColors.AccentSoft,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = MuseColors.Accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = "Update Tersedia",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MuseColors.TextPrimary
                    )
                    Text(
                        text = "v$installedVersion -> v${updateInfo.latestVersion}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MuseColors.AccentText
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = updateInfo.releaseTitle,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MuseColors.TextPrimary
                )

                if (updateInfo.releaseNotes.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MuseColors.SurfaceSoft,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                    ) {
                        Text(
                            text = updateInfo.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MuseColors.TextSecondary,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        )
                    }
                }

                if (updateInfo.apkSizeBytes > 0L) {
                    Text(
                        text = "Ukuran file: ${formatBytes(updateInfo.apkSizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MuseColors.TextMuted
                    )
                }

                if (isDownloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Mengunduh APK...",
                                style = MaterialTheme.typography.labelMedium,
                                color = MuseColors.TextSecondary
                            )
                            Text(
                                text = "$downloadProgress%",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MuseColors.AccentText
                            )
                        }
                        LinearProgressIndicator(
                            progress = { downloadProgress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = MuseColors.Accent,
                            trackColor = MuseColors.SurfaceSoft
                        )
                    }
                }

                if (!downloadError.isNullOrBlank()) {
                    Text(
                        text = downloadError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MuseColors.StatusDanger
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDownloadOrInstall,
                enabled = !isDownloading,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MuseColors.Accent,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = when {
                        isDownloading -> "Mengunduh..."
                        hasDownloadedApk -> "Pasang Sekarang"
                        else -> "Unduh & Pasang"
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDownloading
            ) {
                Text("Nanti", color = MuseColors.TextSecondary)
            }
        }
    )
}

internal fun formatCompactDuration(totalSeconds: Long): String {
    if (totalSeconds <= 0L) return "0m"
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        hours > 0L -> "${hours}j ${minutes}m"
        minutes > 0L -> "${minutes}m"
        else -> "${seconds}d"
    }
}

internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        else -> String.format(Locale.US, "%.0f KB", kb)
    }
}
