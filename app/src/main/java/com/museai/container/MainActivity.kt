package com.museai.container

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.museai.container.ui.AccountFilter
import com.museai.container.ui.AccountStatus
import com.museai.container.ui.BackupRestorePreview
import com.museai.container.ui.BackupSchedule
import com.museai.container.ui.SmartRamMode
import com.museai.container.ui.AccountSwitcherScreen
import com.museai.container.ui.AddAccountSheet
import com.museai.container.ui.CardSoundEffects
import com.museai.container.ui.DailyActivityPoint
import com.museai.container.ui.GroupRoomPage
import com.museai.container.ui.TeamWorkspacePage
import com.museai.container.ui.HomeTab
import com.museai.container.ui.HomeTelemetry
import com.museai.container.ui.MuseAccount
import com.museai.container.ui.MuseUsageQuota
import com.museai.container.ui.MuseColors
import com.museai.container.ui.MuseVaultTheme
import com.museai.container.ui.ThemeMode
import com.museai.container.ui.WarkopCoffeeLoading
import com.museai.container.ui.WebViewWorkspaceScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec


class MainActivity : ComponentActivity() {
    private companion object {
        const val TAG = "WarkopMuseStartup"
        const val SPLASH_MAX_DURATION_MS = 1_200L
        const val SPLASH_HARD_TIMEOUT_MS = 1_500L
    }

    private lateinit var accountRepository: AccountRepository
    private lateinit var telemetryCollector: TelemetryCollector
    private lateinit var backgroundWebViewHost: FrameLayout
    private lateinit var groupRoom: GroupRoom
    private lateinit var teamStore: TeamWorkspaceStore
    private val webViewManager = MuseWebViewManager()

    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingAvatarAccountId: String? = null

    private val avatarPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val targetId = pendingAvatarAccountId
        pendingAvatarAccountId = null
        if (targetId == null || uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                accountRepository.saveAvatarImage(targetId, uri)
            }
            if (savedPath != null) {
                updateAccountField(targetId) { it.copy(avatarPath = savedPath) }
                Toast.makeText(this@MainActivity, "Avatar diperbarui", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this@MainActivity, "Gagal memuat gambar", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private var pendingWebPermissionRequest: PermissionRequest? = null
    private val webPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val request = pendingWebPermissionRequest
        pendingWebPermissionRequest = null
        if (request == null) return@registerForActivityResult
        val allowed = request.resources.filter { resource ->
            when (resource) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                    grants[Manifest.permission.CAMERA] == true
                PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                    grants[Manifest.permission.RECORD_AUDIO] == true
                else -> false
            }
        }.toTypedArray()
        if (allowed.isEmpty()) {
            request.deny()
            Toast.makeText(this, "Izin kamera/mikrofon ditolak", Toast.LENGTH_SHORT).show()
        } else {
            request.grant(allowed)
        }
    }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val payload = runCatching { buildBackupExportText() }
            payload.onSuccess { text ->
                writeTextToUri(uri, text, "Backup Warkop Muse tersimpan") {
                    lastBackupEpochMs = System.currentTimeMillis()
                    getSharedPreferences("muse_app_prefs", MODE_PRIVATE).edit()
                        .putLong("last_backup_epoch_ms", lastBackupEpochMs)
                        .apply()
                }
            }.onFailure {
                Toast.makeText(
                    this,
                    FailureClassifier.appFailureText(
                        "backup", it.localizedMessage
                    ),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private val exportChatLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) writeTextToUri(uri, groupRoom.exportChatText(), "Chat grup tersimpan")
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importBackup(uri)
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        if (callback == null) return@registerForActivityResult

        val data = result.data
        val uris = parseFileChooserResult(result.resultCode, data)
        callback.onReceiveValue(uris)
    }

    private var accounts by mutableStateOf<List<MuseAccount>>(emptyList())
    private var selectedHomeTab by mutableStateOf(HomeTab.ACCOUNTS)
    private var selectedFilter by mutableStateOf(AccountFilter.ALL)
    private var activeAccountId by mutableStateOf<String?>(null)
    private var showAddSheet by mutableStateOf(false)
    private var telemetry by mutableStateOf(HomeTelemetry())
    private var dailyActivity by mutableStateOf<List<DailyActivityPoint>>(emptyList())
    private var cookieAccountIds by mutableStateOf<Set<String>>(emptySet())
    private var warmAccountIds by mutableStateOf<Set<String>>(emptySet())
    private var webViewRenderEpoch by mutableIntStateOf(0)
    private var sessionStartElapsedMs: Long = 0L
    private var lastHomeBackPressedMs: Long = 0L
    private var lastUpdateCheckElapsedMs: Long = 0L
    private lateinit var spaceWebViewBridge: SpaceWebViewBridge
    private lateinit var voiceCallManager: VoiceCallManager
    private val sleepJobs = mutableMapOf<String, Job>()
    private var groupWakeJob: Job? = null
    private var wakeLeaseJob: Job? = null
    private val wakeAttempts = mutableMapOf<String, Int>()
    private var recoveryStatuses by mutableStateOf<Map<String, String>>(emptyMap())

    private var installedVersion by mutableStateOf("1.3.3")
    private var availableUpdate by mutableStateOf<AppUpdateInfo?>(null)
    private var showUpdateDialog by mutableStateOf(false)
    private var isCheckingUpdate by mutableStateOf(false)
    private var updateStatusMessage by mutableStateOf<String?>(null)
    private var isDownloadingUpdate by mutableStateOf(false)
    private var downloadProgress by mutableIntStateOf(0)
    private var downloadError by mutableStateOf<String?>(null)
    private var downloadedApkFile by mutableStateOf<File?>(null)
    private var cardSoundEnabled by mutableStateOf(true)
    private var backgroundMonitorEnabled by mutableStateOf(true)
    private var themeMode by mutableStateOf(ThemeMode.SYSTEM)
    private var autoUpdateEnabled by mutableStateOf(true)
    private var maxWarmWebViews by mutableIntStateOf(3)
    private var sleepDelaySeconds by mutableIntStateOf(45)
    private var isAppForeground = false

    // 1.8.0 health + backup UI state. Passphrases live only in memory and
    // are never persisted, logged, or included in diagnostics.
    private var rendererDeadAccountIds by mutableStateOf<Set<String>>(emptySet())
    private var backupEncryptionEnabled by mutableStateOf(false)
    /** 1.9.12 explicit per-export opt-in; never persisted. */
    private var backupIncludeSessionCookies by mutableStateOf(false)
    private var backupPassphrase by mutableStateOf("")
    private var backupSchedule by mutableStateOf(BackupSchedule.OFF)
    private var lastBackupEpochMs by mutableStateOf(0L)
    private var restorePreview by mutableStateOf<BackupRestorePreview?>(null)
    private var restoreNeedsPassphrase by mutableStateOf(false)
    private var restorePassphrase by mutableStateOf("")
    private var pendingRestoreRoot: JSONObject? = null
    private var pendingRestoreEncrypted: Boolean = false
    private var pendingEncryptedBackupText: String? = null

    // Splash state lives on the Activity, not inside composition. A plain
    // `mutableStateOf` created in setContent without remember is recreated
    // on every recomposition, which can resurrect the splash forever when
    // telemetry/update/account state keeps changing behind it.
    private var showWarkopSplash by mutableStateOf(true)
    private var splashDismissJob: Job? = null
    private val splashTimeoutHandler = Handler(Looper.getMainLooper())
    private var startupWarningMessage: String? = null
    private val startupIssues = mutableListOf<StartupIssue>()
    private var startupRecoveryText by mutableStateOf<String?>(null)
    private var startupCriticalFailure by mutableStateOf(false)
    private var startupCrashLog: StartupCrashLog? = null
    private var startupRecoveryAckStore: StartupRecoveryAckStore? = null
    private var acknowledgedStartupIssueKeys: Set<String> = emptySet()

    private fun <T> safeStage(stage: String, fallback: () -> T, block: () -> T): T {
        val before = startupIssues.size
        val result = safeStartupStage(stage, startupIssues, startupCrashLog, fallback, block)
        if (startupIssues.size != before) publishStartupRecovery()
        return result
    }

    private fun recordStartupIssue(stage: String, error: Throwable) {
        if (error is VirtualMachineError || error is ThreadDeath) throw error
        val issue = StartupIssue(
            stage = stage,
            message = "${error.javaClass.simpleName}: " +
                SafeStartupPolicy.redact(error.message)
        )
        startupIssues += issue
        startupCrashLog?.record(issue)
        publishStartupRecovery()
    }

    private fun publishStartupRecovery() {
        if (startupIssues.isEmpty()) {
            startupRecoveryText = null
            return
        }
        // v2.0.0: an acknowledged issue stays closed across tab
        // switches, resume, deferred startup, and app reopen. Only a
        // new/changed issue (or a critical failure screen) is shown.
        val visibleIssues = if (startupCriticalFailure) {
            startupIssues.distinctBy { it.stage + it.message }
        } else {
            StartupRecoveryAckPolicy.unacknowledged(
                startupIssues, installedVersion,
                acknowledgedStartupIssueKeys
            )
        }
        if (visibleIssues.isEmpty()) {
            startupRecoveryText = null
            return
        }
        val lines = visibleIssues
            .distinctBy { SafeStartupPolicy.humanMessage(it.stage) }
            .map { "• ${SafeStartupPolicy.humanMessage(it.stage)}" }
        startupRecoveryText = (lines + listOf(
            "Data akun, papan, dan sesi tidak dihapus. Log pemulihan bisa disalin untuk diperiksa."
        )).joinToString("\n")
    }

    private fun dismissStartupRecovery() {
        acknowledgedStartupIssueKeys =
            StartupRecoveryAckPolicy.acknowledge(
                startupIssues, installedVersion,
                acknowledgedStartupIssueKeys
            )
        startupRecoveryAckStore?.save(acknowledgedStartupIssueKeys)
        startupRecoveryText = null
    }

    private fun copyStartupRecoveryLog() {
        val log = buildString {
            appendLine("Log pemulihan Warkop Muse $installedVersion")
            appendLine("Tahap bermasalah: " +
                startupIssues.joinToString { it.stage }.ifBlank { "tidak tercatat" })
            startupIssues.forEach { appendLine(SafeStartupPolicy.issueLine(it)) }
            val saved = startupCrashLog?.read().orEmpty()
            if (saved.isNotBlank()) {
                appendLine("--- log tersimpan ---")
                appendLine(SafeStartupPolicy.redact(saved).take(4000))
            }
        }
        runCatching {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Log pemulihan Warkop Muse", log))
            Toast.makeText(this, "Log pemulihan disalin", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val startupStartedAt = SystemClock.elapsedRealtime()
        runCatching { installSplashScreen() }
        super.onCreate(savedInstanceState)
        installedVersion = runCatching {
            GitHubUpdateManager.getInstalledVersionName(this)
        }.getOrDefault(installedVersion)
        startupCrashLog = runCatching { StartupCrashLog(this) }.getOrNull()
        startupRecoveryAckStore = runCatching {
            StartupRecoveryAckStore(this)
        }.getOrNull()
        acknowledgedStartupIssueKeys =
            startupRecoveryAckStore?.load() ?: emptySet()
        // Record (redacted) then delegate: future force-closes leave a
        // copyable local log instead of vanishing without a trace.
        runCatching {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                startupCrashLog?.recordThrowable("crash", error)
                previous?.uncaughtException(thread, error)
            }
        }
        safeStage("splash", {}) { scheduleSplashDismissal(startupStartedAt) }
        safeStage("layar", {}) { enableHighRefreshRate() }
        safeStage("layar", {}) { configureSystemBars(isHome = true) }

        safeStage("akun", { startupCriticalFailure = true }) {
            accountRepository = AccountRepository(this)
        }
        safeStage("telemetri", { startupCriticalFailure = true }) {
            telemetryCollector = TelemetryCollector(this)
        }
        safeStage("webview", { startupCriticalFailure = true }) {
        backgroundWebViewHost = object : FrameLayout(this) {
            override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean = false
        }.apply {
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        }
        safeStage("webview", { startupCriticalFailure = true }) {
            spaceWebViewBridge = SpaceWebViewBridge(
                ::prepareAccountWebViewForSpace,
                isProfileIsolationSupported = {
                    runCatching { webViewManager.isProfileIsolationSupported }
                        .getOrDefault(false)
                }
            )
        }
        webViewManager.onPermissionRequestCanceledCallback = {
            pendingWebPermissionRequest = null
        }
        // TTS itself is lazy now; construction failure only disables voice.
        safeStage("tts", {}) { voiceCallManager = VoiceCallManager(this) }
        safeStage("papan", { startupCriticalFailure = true }) {
            teamStore = TeamWorkspaceStore(this)
            if (teamStore.skippedCorruptEntries > 0) {
                startupIssues += StartupIssue(
                    "papan",
                    "${teamStore.skippedCorruptEntries} entri papan korup " +
                        "dilewati dan salinan aslinya dikarantina"
                )
            }
        }
        webViewManager.onRecoveryStatus = { accountId, status ->
            recoveryStatuses = if (status.isBlank()) {
                recoveryStatuses - accountId
            } else {
                recoveryStatuses + (accountId to status)
            }
            if (status.isNotBlank() && ::groupRoom.isInitialized &&
                ::teamStore.isInitialized &&
                groupRoom.members.any { it.account.id == accountId }
            ) {
                groupRoom.setMemberWakeStatus(accountId, status)
                teamStore.heartbeatAgent(
                    groupRoom.config.groupId, accountId,
                    accounts.firstOrNull { it.id == accountId }?.label ?: accountId,
                    status
                )
            }
            warmAccountIds = webViewManager.warmAccountIds
        }
        safeStage("grup", { startupCriticalFailure = true }) {
        groupRoom = GroupRoom(
            scope = lifecycleScope,
            spaceClient = LocalSpaceStore(this),
            webBridge = spaceWebViewBridge,
            onAccountTurnFinished = { accountId ->
                webViewManager.resetUnreadBaseline(accountId)
            },
            onAccountIdle = { accountId -> scheduleAccountSleep(accountId) },
            onAgentReply = { member, replyText, groupId, messageId ->
                // Auto-fill this group's board from the Muse reply (natural
                // language + UPDATE PAPAN), idempotent per message.
                runCatching {
                    teamStore.ingestChatMessage(
                        BoardAutoFill.IngestInput(
                            groupId = groupId,
                            messageKey = "$groupId:agent:" +
                                if (messageId > 0L) messageId.toString()
                                else replyText.hashCode().toString(),
                            senderAccountId = member.account.id,
                            senderLabel = member.account.label,
                            isOwner = false,
                            text = replyText,
                            members = groupRoom.members.map {
                                BoardAutoFill.MemberRef(
                                    it.account.id, it.account.label, it.mention
                                )
                            }
                        )
                    )
                    refreshWebViewProtection()
                }
                if (member.account.id in groupRoom.callMemberIds) {
                    if (::voiceCallManager.isInitialized) runCatching { voiceCallManager.speak(member.account.id, replyText) }
                }
                val viewingGroup = isAppForeground &&
                    activeAccountId == null &&
                    selectedHomeTab == HomeTab.GROUP_ROOM
                if (!viewingGroup) {
                    MuseNotificationHelper.showGroupReply(
                        context = this,
                        roomName = groupRoom.config.safeRoomDisplayName,
                        accountLabel = member.account.label,
                        preview = replyText
                    )
                }
            },
            onUserMessagePosted = { message, groupId, attachments ->
                // Owner chat auto-fills the board; attachments register as
                // local shared files with receipt + evidence link.
                lifecycleScope.launch {
                    val messageKey = "$groupId:user:${message.id}"
                    val registered = withContext(Dispatchers.IO) {
                        attachments.map { attachment ->
                            teamStore.registerChatAttachment(
                                attachment.uri, groupId, TEAM_OWNER_ID,
                                message.sender, messageKey
                            )
                        }
                    }
                    runCatching {
                        teamStore.ingestChatMessage(
                            BoardAutoFill.IngestInput(
                                groupId = groupId,
                                messageKey = messageKey,
                                senderAccountId = TEAM_OWNER_ID,
                                senderLabel = message.sender,
                                isOwner = true,
                                text = message.text,
                                atEpochMs = if (message.createdAt > 0L) {
                                    message.createdAt
                                } else {
                                    System.currentTimeMillis()
                                },
                                members = groupRoom.members.map {
                                    BoardAutoFill.MemberRef(
                                        it.account.id, it.account.label, it.mention
                                    )
                                },
                                attachmentFileIds = registered
                                    .mapNotNull { it.second },
                                attachmentNames = attachments.map { it.fileName }
                            )
                        )
                        refreshWebViewProtection()
                        wakeLeaseAgentsStaged()
                    }
                }
            },
            onCallEnded = { if (::voiceCallManager.isInitialized) runCatching { voiceCallManager.stop() } },
            onGroupSelected = { members -> wakeGroupMembers(members) },
            boardSummaryProvider = { accountId, groupId ->
                teamStore.boardSummaryFor(
                    groupId, accountId,
                    accounts.associate { it.id to it.label }
                )
            },
            onOutboxEnqueue = { entries -> teamStore.enqueueOutbox(entries) },
            onOutboxSending = { messageId, recipientId ->
                teamStore.markOutboxSending(messageId, recipientId)
            },
            onOutboxDelivered = { messageId, recipientId, label ->
                teamStore.markOutboxDelivered(messageId, recipientId, label)
            },
            onOutboxFailed = { messageId, recipientId, error, permanent ->
                teamStore.markOutboxFailed(
                    messageId, recipientId, error, permanent
                )
            },
            dueOutboxProvider = { groupId, memberIds ->
                teamStore.dueOutbox(groupId, memberIds)
            },
            wakeGate = { groupId, senderId, senderLabel, targetId,
                targetLabel, messageId, text, rootId, depth, memberIds ->
                teamStore.gateWake(
                    groupId, senderId, senderLabel, targetId, targetLabel,
                    messageId, text, rootId, depth, memberIds
                )
            },
            releasableHeldProvider = { groupId, memberIds ->
                teamStore.releasableHeld(groupId, memberIds)
            },
            onHeldReleased = { heldIds -> teamStore.releaseHeld(heldIds) },
            onDispatchWatchdogRecover = { accountId ->
                // One bounded poke; never resends the prompt.
                runCatching { webViewManager.nudgeWarmWebViews(setOf(accountId)) }
            }
        )
        }
        // Startup must never wait for network, WebView, or an online account.
        // Local data is loaded defensively: damaged/legacy preferences fall
        // back to safe defaults and the main UI still opens.
        accounts = if (::accountRepository.isInitialized) {
            runCatching { accountRepository.loadAccounts() }
            .onFailure {
                Log.w(TAG, "Account data could not be loaded; opening with an empty list", it)
                startupWarningMessage = "Data akun lama tidak terbaca. UI tetap dibuka; coba impor backup bila perlu."
            }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        dailyActivity = if (::accountRepository.isInitialized) {
            runCatching { accountRepository.loadRecentDailyActivity() }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        installedVersion = runCatching {
            GitHubUpdateManager.getInstalledVersionName(this)
        }.getOrDefault(installedVersion)
        runCatching {
            val appPrefs = getSharedPreferences("muse_app_prefs", MODE_PRIVATE)
            cardSoundEnabled = appPrefs.getBoolean("card_sound_enabled", true)
            backgroundMonitorEnabled = appPrefs.getBoolean("bg_monitor_enabled", true)
            themeMode = ThemeMode.entries.firstOrNull {
                it.name == appPrefs.getString("theme_mode", ThemeMode.SYSTEM.name)
            } ?: ThemeMode.SYSTEM
            autoUpdateEnabled = appPrefs.getBoolean("auto_update_enabled", true)
            maxWarmWebViews = appPrefs.getInt("max_warm_webviews", 3).coerceIn(1, 4)
            sleepDelaySeconds = appPrefs.getInt("sleep_delay_seconds", 45)
                .takeIf { it in setOf(15, 45, 120, 300) } ?: 45
            backupEncryptionEnabled =
                appPrefs.getBoolean("backup_encryption_enabled", false)
            backupSchedule = BackupSchedule.fromName(
                appPrefs.getString("backup_schedule", BackupSchedule.OFF.name)
            )
            lastBackupEpochMs = appPrefs.getLong("last_backup_epoch_ms", 0L)
        }.onFailure {
            Log.w(TAG, "App preferences could not be loaded; using defaults", it)
            startupWarningMessage = "Pengaturan lama tidak terbaca. Warkop Muse dibuka dengan pengaturan aman."
        }
        webViewManager.maxWarmWebViews = maxWarmWebViews
        CardSoundEffects.enabled = cardSoundEnabled
        runCatching { MuseNotificationHelper.ensureChannels(this) }
            .onFailure { Log.w(TAG, "Notification channels could not be created", it) }
        safeStage("notifikasi", {}) { handleNotificationIntent(intent) }
        publishStartupRecovery()

        if (!runCatching { webViewManager.isMultiProfileSupported }
                .getOrDefault(false)
        ) {
            Toast.makeText(
                this,
                "PERINGATAN: WebView tidak mendukung isolasi multi-profile. Mode multi-akun dan Ruang Ngopi dibatasi agar sesi tidak tercampur; gunakan satu akun saja atau perbarui Android System WebView.",
                Toast.LENGTH_LONG
            ).show()
        }

        setContent {
            MuseVaultTheme(themeMode = themeMode) {
              if (startupCriticalFailure) {
                Column(
                    modifier = Modifier.fillMaxSize()
                        .background(Color(0xFFFFF6E8)).padding(28.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("Warkop Muse dibuka dalam mode pemulihan",
                        fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(startupRecoveryText ?: SafeStartupPolicy.humanMessage("startup"))
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Jangan hapus data aplikasi. Akun, papan, dan sesi " +
                        "tidak dihapus oleh mode pemulihan ini.")
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(onClick = { copyStartupRecoveryLog() }) {
                        Text("Salin log pemulihan")
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(onClick = { recreate() }) { Text("Coba buka lagi") }
                }
              } else {
                val activeAccount = accounts.firstOrNull { it.id == activeAccountId }

                LaunchedEffect(activeAccountId, selectedHomeTab) {
                    safeStage("layar", {}) {
                        configureSystemBars(isHome = activeAccountId == null, homeTab = selectedHomeTab)
                    }
                    if (activeAccountId == null) {
                        val isTelemetryTab = selectedHomeTab == HomeTab.MONITOR
                        refreshTelemetry(probeNetwork = telemetry.museOnline == null, checkCookies = true)
                        if (selectedHomeTab == HomeTab.GROUP_ROOM) {
                            // Opening a group wakes its members in
                            // rotation (max 3 ready, serial actions).
                            safeStage("grup", {}) { refreshGroupRoom() }
                            safeStage("wake", {}) { groupRoom.wakeActiveGroup() }
                        } else if (
                            groupRoom.activeDispatchAccountIds.isEmpty() &&
                            groupRoom.callMemberIds.isEmpty()
                        ) {
                            // 1.9.12: the account list (and other tabs)
                            // must not wake everyone. Cancel pending
                            // group wakes; already-warm accounts follow
                            // the normal sleep rules.
                            groupWakeJob?.cancel()
                            groupWakeJob = null
                        }
                        if (isTelemetryTab) {
                            while (activeAccountId == null && selectedHomeTab == HomeTab.MONITOR) {
                                delay(5000L)
                                refreshTelemetry(probeNetwork = false, checkCookies = false)
                            }
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    // Full-size 1%-alpha host behind opaque Home UI keeps Chromium compositing & SSE streams awake at full speed
                    AndroidView(
                        factory = { backgroundWebViewHost },
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(0.01f)
                    )

                    if (activeAccount == null) {
                    BackHandler {
                        when {
                            showAddSheet -> showAddSheet = false
                            selectedHomeTab == HomeTab.GROUP_ROOM && groupRoom.replyingTo != null -> {
                                groupRoom.clearReplyTarget()
                            }
                            selectedHomeTab == HomeTab.GROUP_ROOM && groupRoom.activeMentionQuery() != null -> {
                                groupRoom.dismissMentionQuery()
                            }
                            selectedHomeTab != HomeTab.ACCOUNTS -> {
                                selectedHomeTab = HomeTab.ACCOUNTS
                            }
                            groupRoom.activeDispatchAccountIds.isNotEmpty() -> {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Berjalan di latar agar balasan Muse tetap masuk",
                                    Toast.LENGTH_SHORT
                                ).show()
                                moveTaskToBack(true)
                            }
                            else -> {
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastHomeBackPressedMs <= 2000L) {
                                    moveTaskToBack(true)
                                } else {
                                    lastHomeBackPressedMs = now
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Tekan kembali sekali lagi untuk keluar",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    }

                    AccountSwitcherScreen(
                        accounts = accounts,
                        roomDisplayName = groupRoom.config.safeRoomDisplayName,
                        groupRoomContent = {
                            GroupRoomPage(
                                room = groupRoom,
                                warmAccountIds = warmAccountIds,
                                onOpenAccount = ::openAccount,
                                onWakeAccount = ::warmGroupRoomAgent,
                                onWakeGroup = {
                                    refreshGroupRoom()
                                    groupRoom.wakeActiveGroup()
                                },
                                onOpenTeamWorkspace = {
                                    selectedHomeTab = HomeTab.TEAM
                                },
                                onCreateTeamTask = { text ->
                                    teamStore.createTaskFromMessage(
                                        text, groupRoom.config.groupId, "Anda"
                                    )
                                    selectedHomeTab = HomeTab.TEAM
                                },
                                onCreateTeamDecision = { text ->
                                    teamStore.createDecisionFromMessage(
                                        text, groupRoom.config.groupId, "Anda"
                                    )
                                    selectedHomeTab = HomeTab.TEAM
                                },
                                onCreateTeamBlocker = { text ->
                                    teamStore.createBlockerFromMessage(
                                        text, groupRoom.config.groupId, "Anda"
                                    )
                                    selectedHomeTab = HomeTab.TEAM
                                }
                            )
                        },
                        teamContent = {
                            TeamWorkspacePage(
                                store = teamStore,
                                accounts = accounts,
                                groups = groupRoom.groups,
                                activeGroupId = groupRoom.config.groupId,
                                activeGroupName =
                                    groupRoom.config.safeRoomDisplayName,
                                groupMemberIds = groupRoom.members
                                    .map { it.account.id }.toSet(),
                                warmAccountIds = warmAccountIds,
                                recoveryStatuses = recoveryStatuses,
                                onReleaseHeld = { held ->
                                    groupRoom.releaseHeldWakes(held)
                                },
                                onRestoreGroups = { groupsJson, replace ->
                                    groupRoom.restoreGroupsMetadata(
                                        groupsJson, replace
                                    )
                                    refreshGroupRoom()
                                },
                                onRestoreAccountMeta = ::restoreAccountMeta
                            )
                        },
                        selectedHomeTab = selectedHomeTab,
                        selectedFilter = selectedFilter,
                        telemetry = telemetry,
                        warmAccountIds = warmAccountIds,
                        cookieAccountIds = cookieAccountIds,
                        onHomeTabSelected = { selectedHomeTab = it },
                        onFilterSelected = { selectedFilter = it },
                        onRefreshTelemetry = { refreshTelemetry(probeNetwork = true, checkCookies = true) },
                        onOpenAccount = { target -> openAccount(target) },
                        onAddAccountClick = { showAddSheet = true },
                        onRenameAccount = { target, newLabel -> renameAccount(target, newLabel) },
                        onPickAvatarPhoto = { target ->
                            pendingAvatarAccountId = target.id
                            avatarPickerLauncher.launch("image/*")
                        },
                        onUpdateAvatarStyle = { target, accentId, iconId, clearPhoto ->
                            if (clearPhoto) {
                                accountRepository.deleteAvatarImage(target.avatarPath)
                            }
                            updateAccountField(target.id) {
                                it.copy(
                                    accentId = accentId,
                                    avatarIconId = iconId,
                                    avatarPath = if (clearPhoto) null else it.avatarPath
                                )
                            }
                        },
                        onResetSession = { target -> resetAccountSession(target) },
                        onDeleteAccount = { target -> deleteAccount(target) },
                        onCloseWarmTab = { target -> closeWarmTab(target) },
                        onCloseAllWarmTabs = { closeAllWarmTabs() },
                        onSyncAccountQuota = { target ->
                            val synced = webViewManager.syncAccountUsageById(target.id)
                            if (!synced) {
                                openAccount(target)
                            }
                        },
                        installedVersion = installedVersion,
                        availableUpdate = availableUpdate,
                        showUpdateDialog = showUpdateDialog,
                        isCheckingUpdate = isCheckingUpdate,
                        updateStatusMessage = updateStatusMessage,
                        isDownloadingUpdate = isDownloadingUpdate,
                        downloadProgress = downloadProgress,
                        downloadError = downloadError,
                        hasDownloadedApk = downloadedApkFile?.exists() == true,
                        cardSoundEnabled = cardSoundEnabled,
                        backgroundMonitorEnabled = backgroundMonitorEnabled,
                        onCheckUpdateClick = { checkForAppUpdate(manual = true) },
                        onOpenUpdateDialog = { showUpdateDialog = true },
                        onDismissUpdateDialog = {
                            if (!isDownloadingUpdate) showUpdateDialog = false
                        },
                        onStartUpdateDownload = { startOrInstallUpdate() },
                        onToggleCardSound = { enabled ->
                            cardSoundEnabled = enabled
                            CardSoundEffects.enabled = enabled
                            getSharedPreferences("muse_app_prefs", MODE_PRIVATE)
                                .edit().putBoolean("card_sound_enabled", enabled).apply()
                        },
                        onToggleBackgroundMonitor = { enabled ->
                            backgroundMonitorEnabled = enabled
                            getSharedPreferences("muse_app_prefs", MODE_PRIVATE)
                                .edit().putBoolean("bg_monitor_enabled", enabled).apply()
                            if (!enabled) {
                                webViewManager.pauseOtherWebViews(exceptId = activeAccountId)
                            } else {
                                webViewManager.resumeAllWarmWebViews()
                            }
                        },
                        onTogglePinAccount = { target ->
                            updateAccountField(target.id) { it.copy(isPinned = !it.isPinned) }
                        },
                        themeMode = themeMode,
                        onThemeModeChange = { mode ->
                            themeMode = mode
                            getSharedPreferences("muse_app_prefs", MODE_PRIVATE)
                                .edit().putString("theme_mode", mode.name).apply()
                            configureSystemBars(isHome = activeAccountId == null, homeTab = selectedHomeTab)
                        },
                        autoUpdateEnabled = autoUpdateEnabled,
                        onToggleAutoUpdate = { enabled ->
                            autoUpdateEnabled = enabled
                            getSharedPreferences("muse_app_prefs", MODE_PRIVATE)
                                .edit().putBoolean("auto_update_enabled", enabled).apply()
                            if (enabled) checkForAppUpdate(manual = false)
                        },
                        maxWarmWebViews = maxWarmWebViews,
                        onMaxWarmWebViewsChange = { value ->
                            maxWarmWebViews = value.coerceIn(1, 4)
                            webViewManager.maxWarmWebViews = maxWarmWebViews
                            warmAccountIds = webViewManager.warmAccountIds
                            getSharedPreferences("muse_app_prefs", MODE_PRIVATE)
                                .edit().putInt("max_warm_webviews", maxWarmWebViews).apply()
                        },
                        sleepDelaySeconds = sleepDelaySeconds,
                        onSleepDelayChange = { value ->
                            sleepDelaySeconds = value
                            getSharedPreferences("muse_app_prefs", MODE_PRIVATE)
                                .edit().putInt("sleep_delay_seconds", value).apply()
                        },
                        onClearWebViewCache = { clearWebViewCache() },
                        onExportBackup = {
                            val sessionRefusal =
                                AccountSessionBackup.exportRefusalReason(
                                    backupIncludeSessionCookies,
                                    backupEncryptionEnabled,
                                    backupPassphrase.length
                                )
                            if (sessionRefusal != null) {
                                Toast.makeText(
                                    this@MainActivity, sessionRefusal,
                                    Toast.LENGTH_LONG
                                ).show()
                            } else if (backupEncryptionEnabled && backupPassphrase.length < 8) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Isi passphrase backup minimal 8 karakter dulu di Pengaturan.",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                exportBackupLauncher.launch(
                                    if (backupEncryptionEnabled) {
                                        "warkop-muse-backup-terenkripsi.json"
                                    } else {
                                        "warkop-muse-backup.json"
                                    }
                                )
                            }
                        },
                        onImportBackup = {
                            importBackupLauncher.launch(arrayOf("application/json", "text/plain"))
                        },
                        onExportChat = {
                            exportChatLauncher.launch("ruang-ngopi-warkop-muse.txt")
                        },
                        diagnosticsText = buildDiagnosticsText(),
                        onCopyDiagnostics = { copyDiagnostics() },
                        rendererDeadAccountIds = rendererDeadAccountIds,
                        memberWakeStatuses = memberWakeStatuses(),
                        groupMemberIds = groupRoom.members
                            .map { it.account.id }
                            .toSet(),
                        activeDispatchAccountIds = groupRoom.activeDispatchAccountIds,
                        onWakeGroup = {
                            safeStage("grup", {}) { refreshGroupRoom() }
                            safeStage("wake", {}) { groupRoom.wakeActiveGroup() }
                            Toast.makeText(
                                this@MainActivity,
                                "Membangunkan semua anggota grup aktif...",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onWakeAccount = { target ->
                            if (groupRoom.members.any { it.account.id == target.id }) {
                                warmGroupRoomAgent(target)
                            } else {
                                openAccount(target)
                            }
                        },
                        backupEncryptionEnabled = backupEncryptionEnabled,
                        backupIncludeSessionCookies =
                            backupIncludeSessionCookies,
                        onToggleBackupIncludeSessionCookies =
                            ::toggleBackupIncludeSessionCookies,
                        onToggleBackupEncryption =
                            ::toggleBackupEncryption,
                        backupPassphrase = backupPassphrase,
                        onBackupPassphraseChange = { backupPassphrase = it },
                        backupSchedule = backupSchedule,
                        onBackupScheduleChange = { schedule ->
                            backupSchedule = schedule
                            getSharedPreferences("muse_app_prefs", MODE_PRIVATE)
                                .edit()
                                .putString("backup_schedule", schedule.name)
                                .apply()
                        },
                        lastBackupText = if (lastBackupEpochMs > 0L) {
                            "Backup terakhir: ${formatBackupTime(lastBackupEpochMs)}"
                        } else {
                            "Belum ada backup tercatat dari aplikasi ini."
                        },
                        nextBackupText = nextBackupReminderText(),
                        restorePreview = restorePreview,
                        onConfirmRestore = { confirmPendingRestore() },
                        onCancelRestore = { cancelPendingRestore() },
                        restoreNeedsPassphrase = restoreNeedsPassphrase,
                        restorePassphrase = restorePassphrase,
                        onRestorePassphraseChange = { restorePassphrase = it },
                        onSubmitRestorePassphrase = { submitRestorePassphrase() }
                    )

                    if (showAddSheet) {
                        AddAccountSheet(
                            suggestedLabel = accountRepository.nextSuggestedLabel(accounts),
                            onDismiss = { showAddSheet = false },
                            onCreateAndOpen = { label, accentId, iconId ->
                                showAddSheet = false
                                createAndOpenAccount(label, accentId, iconId)
                            }
                        )
                    }
                } else {
                    WebViewWorkspaceScreen(
                        activeAccount = activeAccount,
                        allAccounts = accounts,
                        renderEpoch = webViewRenderEpoch,
                        webViewFactory = { context, account, onProgressChanged, onPageError ->
                            webViewManager.setAccountEventCallbacks(
                                accountId = account.id,
                                onIdentityDetected = { name ->
                                    updateAccountField(account.id) { it.copy(detectedName = name) }
                                },
                                onSessionStatus = { vmState, vmName, expired ->
                                    updateAccountField(account.id) {
                                        it.copy(
                                            vmState = vmState ?: it.vmState,
                                            vmName = vmName ?: it.vmName,
                                            sessionExpired = expired
                                        )
                                    }
                                },
                                onIncomingMessage = { _ ->
                                    val isForegroundAccount = activeAccountId == account.id
                                    if (!isForegroundAccount && !groupRoom.shouldSuppressUnread(account.id)) {
                                        // Show in-app message icon badge only (no OS status-bar notification)
                                        updateAccountField(account.id) { it.copy(unreadCount = it.unreadCount + 1) }
                                    }
                                },
                                onApprovalsUpdated = { count ->
                                    updateAccountField(account.id) { it.copy(pendingApprovalsCount = count) }
                                },
                                onScheduledTasksUpdated = { tasks ->
                                    updateAccountField(account.id) { it.copy(scheduledTasks = tasks) }
                                }
                            )
                            webViewManager.getOrCreateWebView(
                                context = context,
                                account = account,
                                onProgressChanged = onProgressChanged,
                                onUsageCaptured = { captured, isManual ->
                                    handleUsageCaptured(account.id, captured, showToast = isManual)
                                },
                                onUsageSyncFailed = {
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Pastikan akun sudah login di muse.ai untuk sync kuota.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onRendererGone = {
                                    rendererDeadAccountIds =
                                        rendererDeadAccountIds + account.id
                                    warmAccountIds = webViewManager.warmAccountIds
                                    // 1.9.8: recreate only within the
                                    // automatic budget. When recovery
                                    // gave up, wait for manual retry
                                    // instead of looping recreate/die.
                                    if (activeAccountId == account.id &&
                                        !webViewManager.isRecoveryFailed(account.id)
                                    ) {
                                        webViewRenderEpoch++
                                    }
                                },
                                onShowFileChooser = ::launchFileChooser,
                                onPageError = onPageError,
                                onPermissionRequest = ::handleWebPermissionRequest
                            ).also {
                                warmAccountIds = webViewManager.warmAccountIds
                            }
                        },
                        onBackToAccounts = { returnToHome() },
                        onOpenGroupRoom = {
                            selectedHomeTab = HomeTab.GROUP_ROOM
                            returnToHome()
                        },
                        onSwitchAccount = { nextAccount -> openAccount(nextAccount) },
                        onSyncUsage = { webView ->
                            webViewManager.scanUsageNow(webView)
                        },
                        onWebAction = { testId ->
                            webViewManager.triggerWebAction(activeAccount.id, testId)
                        },
                        recoveryStatus = recoveryStatuses[activeAccount.id]
                            ?: "",
                        onManualReload = {
                            // 1.9.8: if the WebView was destroyed with
                            // its renderer there is nothing to reload;
                            // recreate the page via render epoch so the
                            // button always works.
                            if (!webViewManager.reloadAccount(activeAccount.id)) {
                                rendererDeadAccountIds =
                                    rendererDeadAccountIds - activeAccount.id
                                webViewRenderEpoch++
                            }
                        },
                        onWebViewDetached = { detachedAccountId ->
                            if (backgroundMonitorEnabled) {
                                webViewManager.attachToBackgroundHost(detachedAccountId, backgroundWebViewHost)
                            } else {
                                webViewManager.pauseOtherWebViews(exceptId = activeAccountId)
                            }
                        }
                    )
                }

                startupRecoveryText?.let { recovery ->
                    Column(
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .padding(
                                start = 16.dp, end = 16.dp, top = 16.dp,
                                // Keep the home bottom navigation and
                                // Akun tab fully visible/tappable.
                                bottom = if (activeAccount == null) {
                                    92.dp
                                } else {
                                    16.dp
                                }
                            )
                            .background(Color(0xFFFFF1D6), RoundedCornerShape(16.dp))
                            .padding(14.dp)
                    ) {
                        Text("Mode aman startup", fontWeight = FontWeight.Bold)
                        Text(recovery, fontSize = 13.sp)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { copyStartupRecoveryLog() }
                            ) {
                                Text("Salin log pemulihan")
                            }
                            Button(
                                onClick = { dismissStartupRecovery() }
                            ) {
                                Text("Tutup")
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showWarkopSplash,
                    exit = fadeOut(animationSpec = androidx.compose.animation.core.tween(180))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF075E3D))
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        com.museai.container.ui.WarkopLogoImage(
                            contentDescription = "Logo para Muse ngopi bareng di Warkop Muse",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(250.dp)
                                .clip(RoundedCornerShape(36.dp))
                        )
                        Spacer(modifier = Modifier.height(22.dp))
                        Text(
                            text = "Warkop Muse",
                            color = Color(0xFFFFF6E8),
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Ngopi bareng, kerja bareng",
                            color = Color(0xFFE8D7B9),
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        WarkopCoffeeLoading(
                            statusText = "Muse lagi ngopi, menyiapkan meja...",
                            size = 78.dp,
                            textColor = Color(0xFFFFF6E8)
                        )
                    }
                }
                }
              }
            }
        }

        // Deferred startup work runs only after the splash deadline and in
        // the background. Slow/offline network can delay the update result,
        // never the first usable screen.
        lifecycleScope.launch {
            delay(SPLASH_MAX_DURATION_MS + 400L)
            startupWarningMessage?.let { message ->
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                startupWarningMessage = null
            }
            safeStage("notifikasi", {}) { requestNotificationPermissionIfNeeded() }
            if (safeStage("backup", { false }) { backupScheduleDue() }) {
                Toast.makeText(
                    this@MainActivity,
                    "Backup ${backupSchedule.label.lowercase(Locale.ROOT)} sudah waktunya. " +
                        "Buka Pengaturan → Backup Lokal → Ekspor.",
                    Toast.LENGTH_LONG
                ).show()
            }
            if (autoUpdateEnabled) {
                safeStage("update", {}) { checkForAppUpdate(manual = false) }
            }
            publishStartupRecovery()
            Log.i(
                TAG,
                "Startup UI ready in ${SystemClock.elapsedRealtime() - startupStartedAt} ms; " +
                    "accounts=${accounts.size}, splashVisible=$showWarkopSplash"
            )
        }
    }

    private fun scheduleSplashDismissal(startupStartedAt: Long) {
        splashDismissJob?.cancel()
        splashTimeoutHandler.removeCallbacksAndMessages(null)

        // Primary path: a lifecycle coroutine independent of recomposition.
        splashDismissJob = lifecycleScope.launch {
            delay(SPLASH_MAX_DURATION_MS)
            dismissSplash(startupStartedAt, "coroutine")
        }

        // Hard fallback on the main looper. Even if composition keeps
        // recomposing or a startup coroutine is delayed, the overlay is
        // removed shortly after the splash deadline.
        splashTimeoutHandler.postDelayed(
            { dismissSplash(startupStartedAt, "handler-timeout") },
            SPLASH_HARD_TIMEOUT_MS
        )
    }

    private fun dismissSplash(startupStartedAt: Long, source: String) {
        if (!showWarkopSplash) return
        showWarkopSplash = false
        splashDismissJob?.cancel()
        splashDismissJob = null
        splashTimeoutHandler.removeCallbacksAndMessages(null)
        Log.i(
            TAG,
            "Splash dismissed by $source after " +
                "${SystemClock.elapsedRealtime() - startupStartedAt} ms"
        )
    }

    override fun onResume() {
        super.onResume()
        if (startupCriticalFailure) return
        safeStage("resume", {}) { onResumeSafe() }
        publishStartupRecovery()
    }

    private fun onResumeSafe() {
        isAppForeground = true
        webViewManager.isAppInForeground = true
        val ramBudget = webViewManager.applySmartRamLimit(this)
        // 1.9.9 eco mode: low RAM or battery below 20% lowers the warm
        // cap and slows polling; status is visible in Ruang Ngopi.
        val batteryIntent = registerReceiver(
            null,
            android.content.IntentFilter(
                android.content.Intent.ACTION_BATTERY_CHANGED
            )
        )
        val batteryPercent = batteryIntent?.let { intent ->
            val level = intent.getIntExtra(
                android.os.BatteryManager.EXTRA_LEVEL, -1
            )
            val scale = intent.getIntExtra(
                android.os.BatteryManager.EXTRA_SCALE, -1
            )
            if (level >= 0 && scale > 0) level * 100 / scale else null
        }
        val eco = EcoModePolicy.evaluate(
            batteryPercent = batteryPercent,
            ramWarningCritical = ramBudget.warning ==
                RamWarningState.CRITICAL,
            ramWarning = ramBudget.warning !=
                RamWarningState.NONE,
            requestedMaxWarm = maxWarmWebViews
        )
        webViewManager.maxWarmWebViews = eco.maxWarmWebViews
        if (!::groupRoom.isInitialized) return
        groupRoom.setEcoModeLabel(EcoModePolicy.label(eco))
        groupRoom.setQueueCapacity(
            EcoModePolicy.readyCapacity(eco),
            EcoModePolicy.shortLabel(eco)
        )
        val connectivity = getSystemService(
            android.net.ConnectivityManager::class.java
        )
        val online = connectivity?.activeNetwork?.let { network ->
            connectivity.getNetworkCapabilities(network)?.hasCapability(
                android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET
            )
        } ?: true
        groupRoom.setNetworkOnline(online)
        val currentId = activeAccountId
        safeStage("grup", {}) { refreshGroupRoom() }
        // Verify renderer/DOM before showing a page that sat idle: blank
        // pages enter controlled recovery instead of a white screen.
        safeStage("webview", {}) { webViewManager.verifyOnResume() }
        safeStage("wake", {}) { startWakeLeaseLoop() }
        if (groupRoom.activeDispatchAccountIds.isNotEmpty()) {
            webViewManager.nudgeWarmWebViews(groupRoom.activeDispatchAccountIds)
            groupRoom.refreshNow()
        }
        if (currentId != null) {
            if (sessionStartElapsedMs == 0L) {
                sessionStartElapsedMs = SystemClock.elapsedRealtime()
            }
            safeStage("webview", {}) { webViewManager.resumeActiveWebView(currentId) }
        } else {
            refreshTelemetry(probeNetwork = false, checkCookies = true)
            if (autoUpdateEnabled &&
                SystemClock.elapsedRealtime() - lastUpdateCheckElapsedMs >= 30L * 60L * 1000L
            ) {
                checkForAppUpdate(manual = false)
            }
        }
    }

    override fun onPause() {
        isAppForeground = false
        webViewManager.isAppInForeground = false
        if (::voiceCallManager.isInitialized) {
            runCatching { voiceCallManager.handleAppBackground() }
        }
        runCatching { flushActiveSessionDuration() }
        runCatching { webViewManager.flushAllCookies() }
        // Keep dispatch/call/wake-lease group WebViews running across brief
        // minimizes; everyone else (incl. outside-group) pauses/sleeps.
        runCatching {
            webViewManager.pauseAllWebViews(
                exceptIds = if (::groupRoom.isInitialized) {
                    groupRoom.activeDispatchAccountIds +
                        groupRoom.callMemberIds + webViewManager.leaseAccountIds
                } else {
                    webViewManager.leaseAccountIds
                }
            )
        }
        super.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching { webViewManager.onTrimMemory(level) }
        warmAccountIds = runCatching { webViewManager.warmAccountIds }
            .getOrDefault(emptySet())
    }

    private fun refreshWebViewProtection() {
        val memberIds = groupRoom.members.map { it.account.id }.toSet()
        val leaseIds = if (::teamStore.isInitialized) {
            teamStore.wakeLeaseAccountIds(groupRoom.config.groupId, memberIds)
        } else {
            emptySet()
        }
        webViewManager.activeGroupMemberIds = memberIds
        webViewManager.leaseAccountIds = leaseIds
        webViewManager.protectedAccountIds = memberIds
        webViewManager.pinnedAccountIds = buildSet {
            activeAccountId?.let(::add)
            addAll(groupRoom.activeDispatchAccountIds.intersect(memberIds))
            addAll(groupRoom.callMemberIds.intersect(memberIds))
            addAll(leaseIds)
        }
        // Strict sleep: warm background accounts outside the active group
        // sleep now (manually opened foreground account exempt).
        val slept = webViewManager.enforceStrictSleep()
        if (slept > 0) warmAccountIds = webViewManager.warmAccountIds
    }

    private fun restoreAccountMeta(accountsJson: org.json.JSONArray) {
        // 1.9.12: merge account metadata by ID, creating accounts that
        // are missing; never cookies/sessions from the board backup.
        accounts = accountRepository.importConfigJson(accountsJson, accounts)
        accountRepository.saveAccounts(accounts)
        refreshGroupRoom()
    }

    private fun toggleBackupIncludeSessionCookies(enabled: Boolean) {
        backupIncludeSessionCookies = enabled
        if (enabled) {
            // Session cookies only ever leave inside the encrypted envelope.
            backupEncryptionEnabled = true
            getSharedPreferences("muse_app_prefs", MODE_PRIVATE).edit()
                .putBoolean("backup_encryption_enabled", true).apply()
        }
    }

    private fun toggleBackupEncryption(enabled: Boolean) {
        backupEncryptionEnabled = enabled
        if (!enabled) {
            backupPassphrase = ""
            backupIncludeSessionCookies = false
        }
        getSharedPreferences("muse_app_prefs", MODE_PRIVATE).edit()
            .putBoolean("backup_encryption_enabled", enabled).apply()
    }

    private fun memberWakeStatuses(): Map<String, String> {
        val result = mutableMapOf<String, String>()
        result.putAll(groupRoom.memberWakeStatuses)
        result.putAll(recoveryStatuses)
        val memberIds = groupRoom.members.map { it.account.id }.toSet()
        accounts.forEach { account ->
            if (account.id !in memberIds) {
                result[account.id] = "Tidur wajib • di luar grup aktif"
            }
        }
        return result
    }

    private fun refreshGroupRoom() {
        if (!::groupRoom.isInitialized) return
        val cookies = runCatching {
            webViewManager.accountsWithCookies(accounts.map { it.id })
        }.getOrDefault(emptySet())
        cookieAccountIds = cookies
        groupRoom.syncAccounts(accounts, cookies)
        if (::teamStore.isInitialized) {
            teamStore.ensureGroupBoard(
                groupRoom.config.groupId,
                groupRoom.members.map {
                    BoardAutoFill.MemberRef(
                        it.account.id, it.account.label, it.mention
                    )
                }
            )
        }
        refreshWebViewProtection()
    }

    /**
     * Wake-lease keeper: while the app is foreground, lease holders inside
     * the active group heartbeat on the board and are woken in stages if
     * they fell asleep with an active task. Outside-group accounts are
     * never woken here; they are slept instead. Battery-light: one check
     * per 45s, staged batches, bounded attempts, blocker notification.
     */
    private fun startWakeLeaseLoop() {
        if (wakeLeaseJob?.isActive == true) return
        wakeLeaseJob = lifecycleScope.launch {
            while (isAppForeground) {
                runCatching {
                    refreshWebViewProtection()
                    val memberIds = groupRoom.members
                        .map { it.account.id }.toSet()
                    val leaseIds = webViewManager.leaseAccountIds
                    groupRoom.members.forEach { member ->
                        val label = WakePolicy.wakeLabel(
                            accountId = member.account.id,
                            activeGroupMemberIds = memberIds,
                            leaseAccountIds = leaseIds,
                            isWarm = member.account.id in
                                webViewManager.warmAccountIds,
                            isRecovering = webViewManager
                                .isRecovering(member.account.id),
                            foregroundAccountId = activeAccountId
                        )
                        teamStore.heartbeatAgent(
                            groupRoom.config.groupId, member.account.id,
                            member.account.label, label
                        )
                    }
                    wakeLeaseAgentsStaged()
                }
                delay(45_000L)
            }
        }
    }

    private fun wakeLeaseAgentsStaged() {
        // 1.9.12: no new wakes from the account list. Lease owners wake
        // in rotation when the group is opened, or while a dispatch/call
        // action is genuinely running.
        if (!GroupWakeGatePolicy.mayInitiateGroupWake(
                selectedHomeTab.name,
                groupRoom.activeDispatchAccountIds.size,
                groupRoom.callMemberIds.size
            )
        ) {
            return
        }
        val leaseIds = webViewManager.leaseAccountIds
        if (leaseIds.isEmpty()) return
        val sleeping = groupRoom.members.filter { member ->
            member.account.id in leaseIds &&
                member.hasSavedCookie &&
                member.account.id !in webViewManager.warmAccountIds &&
                member.account.id !in groupRoom.activeDispatchAccountIds
        }
        // Staged: at most three ready (Fatih), lease owners first, but
        // WebView loading is a heavy action and runs one at a time; the
        // rest stay queued and wake as each load finishes.
        val staged = sleeping.take(WakeQueuePolicy.MAX_ACTIVE)
        staged.drop(1).forEach { member ->
            groupRoom.setMemberWakeStatus(
                member.account.id, "Antre bangun • menunggu giliran"
            )
        }
        lifecycleScope.launch {
            staged.forEach { member ->
            val attempts = (wakeAttempts[member.account.id] ?: 0) + 1
            wakeAttempts[member.account.id] = attempts
            groupRoom.setMemberWakeStatus(
                member.account.id, "Menyiapkan • sedang tugas"
            )
            teamStore.heartbeatAgent(
                groupRoom.config.groupId, member.account.id,
                member.account.label,
                "Menyiapkan • sedang tugas grup"
            )
                val ready = spaceWebViewBridge.warmAccount(member)
                if (ready) {
                    wakeAttempts.remove(member.account.id)
                    rendererDeadAccountIds =
                        rendererDeadAccountIds - member.account.id
                    groupRoom.setMemberWakeStatus(member.account.id, "Siap")
                } else if (attempts >= 3) {
                    groupRoom.setMemberWakeStatus(
                        member.account.id, "Gagal bangun • cek baterai/RAM"
                    )
                    teamStore.notifyAgentWakeFailed(
                        groupRoom.config.groupId, member.account.id,
                        member.account.label
                    )
                } else {
                    groupRoom.setMemberWakeStatus(
                        member.account.id, "Antre bangun • percobaan $attempts"
                    )
                }
                warmAccountIds = webViewManager.warmAccountIds
                refreshWebViewProtection()
            }
        }
    }

    private fun cancelAccountSleep(accountId: String) {
        sleepJobs.remove(accountId)?.cancel()
    }

    private fun scheduleAccountSleep(accountId: String) {
        cancelAccountSleep(accountId)
        val memberIds = groupRoom.members.map { it.account.id }.toSet()
        // Outside the active group: sleep promptly, no lease can save it.
        // Inside the group with a lease/dispatch/call: never sleep.
        if (accountId !in memberIds && accountId != activeAccountId) {
            if (webViewManager.sleepAccount(accountId)) {
                warmAccountIds = webViewManager.warmAccountIds
            }
            return
        }
        sleepJobs[accountId] = lifecycleScope.launch {
            delay(sleepDelaySeconds.coerceIn(5, 600) * 1000L)
            sleepJobs.remove(accountId)
            refreshWebViewProtection()
            val stillNeeded = activeAccountId == accountId ||
                accountId in groupRoom.activeDispatchAccountIds ||
                accountId in groupRoom.callMemberIds ||
                accountId in webViewManager.leaseAccountIds
            if (!stillNeeded) {
                // Idle group member may sleep to save RAM; it wakes in
                // stages when tagged or when it gains a wake lease.
                // Profile cookies survive; only the live WebView is freed.
                webViewManager.destroyWebView(accountId, clearCache = false)
                if (accountId in groupRoom.members.map { it.account.id }) {
                    groupRoom.setMemberWakeStatus(
                        accountId, "Antre bangun • anggota grup aktif"
                    )
                }
                warmAccountIds = webViewManager.warmAccountIds
            }
        }
    }

    private fun wakeGroupMembers(members: List<RoomMember>) {
        if (!webViewManager.isProfileIsolationSupported) {
            members.forEach { groupRoom.setMemberWakeStatus(it.account.id, "Diblokir • isolasi profil tidak didukung") }
            Toast.makeText(this, "Ruang Ngopi diblokir: isolasi profil WebView tidak didukung, sesi akun bisa tercampur.", Toast.LENGTH_LONG).show()
            return
        }
        groupWakeJob?.cancel()
        // Group switch / strict sleep: previous-group and other outside
        // accounts sleep; only this group's members may wake.
        refreshWebViewProtection()
        if (members.isEmpty()) return
        members.forEach { cancelAccountSleep(it.account.id) }
        teamStore.ensureGroupBoard(
            groupRoom.config.groupId,
            members.map {
                BoardAutoFill.MemberRef(it.account.id, it.account.label, it.mention)
            }
        )
        groupWakeJob = lifecycleScope.launch {
            // Wake in small batches. Every member is attempted; when the
            // group is larger than the warm-WebView budget, earlier members
            // rotate out only after proving ready and stay prioritized for
            // dispatch instead of being silently skipped.
            // WebView loading is a heavy action: one at a time.
            val batchSize = 1
            // Lease/dispatch/call members wake first and are never rotated
            // out; idle members beyond the RAM warm cap queue honestly
            // instead of evicting a working agent.
            val leaseIds = webViewManager.leaseAccountIds
            val ordered = members.sortedByDescending { member ->
                (if (member.account.id in leaseIds) 4 else 0) +
                    (if (member.account.id in
                        groupRoom.activeDispatchAccountIds) 2 else 0) +
                    (if (member.account.id in groupRoom.callMemberIds) 1 else 0)
            }
            val wakeLimit = minOf(
                groupRoom.queueCapacity,
                maxOf(webViewManager.maxWarmWebViews, leaseIds.size)
            ).coerceAtLeast(1)
            val toWake = ordered.take(wakeLimit)
            ordered.drop(wakeLimit).forEach { member ->
                groupRoom.setMemberWakeStatus(
                    member.account.id,
                    "Antre bangun • anggota grup aktif (RAM)"
                )
                teamStore.heartbeatAgent(
                    groupRoom.config.groupId, member.account.id,
                    member.account.label,
                    "Antre bangun • anggota grup aktif"
                )
            }
            toWake.chunked(batchSize).forEach { batch ->
                batch.forEach { member ->
                    groupRoom.setMemberWakeStatus(
                        member.account.id,
                        if (member.hasSavedCookie) "Menyiapkan" else "Belum login"
                    )
                }
                val results = batch.map { member ->
                    async {
                        if (!member.hasSavedCookie) {
                            member to false
                        } else {
                            groupRoom.markUnreadSuppressed(member.account.id, 15_000L)
                            member to spaceWebViewBridge.warmAccount(member)
                        }
                    }
                }.awaitAll()
                results.forEach { (member, ready) ->
                    groupRoom.setMemberWakeStatus(
                        member.account.id,
                        when {
                            !member.hasSavedCookie -> "Belum login"
                            ready && member.account.id in leaseIds ->
                                "Siap • sedang tugas"
                            ready && members.size > webViewManager.maxWarmWebViews -> "Siap • bergiliran"
                            ready -> "Siap"
                            else -> "Gagal • ketuk Bangunkan"
                        }
                    )
                    if (ready) {
                        rendererDeadAccountIds =
                            rendererDeadAccountIds - member.account.id
                        webViewManager.resetUnreadBaseline(member.account.id)
                    }
                }
                warmAccountIds = webViewManager.warmAccountIds
                refreshWebViewProtection()
            }
        }
    }

    private fun warmGroupRoomAgent(account: MuseAccount) {
        if (!webViewManager.isProfileIsolationSupported) {
            groupRoom.setMemberWakeStatus(account.id, "Diblokir • isolasi profil tidak didukung")
            Toast.makeText(this, "Grup diblokir: isolasi profil WebView tidak didukung.", Toast.LENGTH_LONG).show()
            return
        }
        val member = groupRoom.members.firstOrNull { it.account.id == account.id } ?: return
        if (!member.hasSavedCookie) {
            groupRoom.setMemberWakeStatus(account.id, "Belum login")
            return
        }
        cancelAccountSleep(account.id)
        groupRoom.setMemberWakeStatus(account.id, "Menyiapkan")
        groupRoom.markUnreadSuppressed(member.account.id, 15_000L)
        lifecycleScope.launch {
            val ready = spaceWebViewBridge.warmAccount(member)
            groupRoom.setMemberWakeStatus(
                account.id,
                if (ready) "Siap" else "Gagal • ketuk Bangunkan"
            )
            if (ready) {
                rendererDeadAccountIds = rendererDeadAccountIds - member.account.id
                webViewManager.resetUnreadBaseline(member.account.id)
            }
            warmAccountIds = webViewManager.warmAccountIds
            refreshWebViewProtection()
        }
    }

    private fun prepareAccountWebViewForSpace(account: MuseAccount): android.webkit.WebView {
        cancelAccountSleep(account.id)
        refreshWebViewProtection()
        webViewManager.setAccountEventCallbacks(
            accountId = account.id,
            onIdentityDetected = { name ->
                updateAccountField(account.id) { it.copy(detectedName = name) }
            },
            onSessionStatus = { vmState, vmName, expired ->
                updateAccountField(account.id) {
                    it.copy(
                        vmState = vmState ?: it.vmState,
                        vmName = vmName ?: it.vmName,
                        sessionExpired = expired
                    )
                }
            },
            onIncomingMessage = { _ ->
                if (activeAccountId != account.id && !groupRoom.shouldSuppressUnread(account.id)) {
                    updateAccountField(account.id) { it.copy(unreadCount = it.unreadCount + 1) }
                }
            },
            onApprovalsUpdated = { count ->
                updateAccountField(account.id) { it.copy(pendingApprovalsCount = count) }
            },
            onScheduledTasksUpdated = { tasks ->
                updateAccountField(account.id) { it.copy(scheduledTasks = tasks) }
            }
        )

        val webView = webViewManager.getOrCreateWebView(
            context = this,
            account = account,
            onProgressChanged = {},
            onUsageCaptured = { captured, isManual ->
                handleUsageCaptured(account.id, captured, showToast = isManual)
            },
            onUsageSyncFailed = {},
            onRendererGone = {
                rendererDeadAccountIds = rendererDeadAccountIds + account.id
                warmAccountIds = webViewManager.warmAccountIds
                // Renderer-gone recovery only inside the active group (or
                // foreground); outside-group accounts stay asleep.
                if (groupRoom.members.any { it.account.id == account.id } &&
                    !webViewManager.isRecoveryFailed(account.id)
                ) {
                    groupRoom.setMemberWakeStatus(
                        account.id, "Halaman tertutup oleh sistem, membuka lagi…"
                    )
                    wakeLeaseAgentsStaged()
                    warmGroupRoomAgent(account)
                }
            },
            onShowFileChooser = ::launchFileChooser,
            onPermissionRequest = ::handleWebPermissionRequest,
            forBackground = activeAccountId != account.id
        )
        warmAccountIds = webViewManager.warmAccountIds

        if (activeAccountId != account.id) {
            webViewManager.attachToBackgroundHost(account.id, backgroundWebViewHost)
        }
        webView.resumeTimers()
        webView.onResume()
        if (webView.url.isNullOrBlank() || webView.url == "about:blank") {
            webView.loadUrl(webViewManager.getSavedOrDefaultUrl(this, account))
        }
        return webView
    }

    private fun refreshTelemetry(probeNetwork: Boolean, checkCookies: Boolean = true) {
        if (!::telemetryCollector.isInitialized) return
        lifecycleScope.launch {
          try {
            warmAccountIds = runCatching { webViewManager.warmAccountIds }
                .getOrDefault(emptySet())
            val detectedCookies = if (checkCookies) {
                webViewManager.accountsWithCookies(accounts.map { it.id }).also {
                    cookieAccountIds = it
                }
            } else {
                cookieAccountIds
            }
            if (::groupRoom.isInitialized) {
                runCatching { groupRoom.syncAccounts(accounts, detectedCookies) }
            }
            if (checkCookies && ::accountRepository.isInitialized) {
                dailyActivity = runCatching {
                    accountRepository.loadRecentDailyActivity()
                }.getOrDefault(dailyActivity)
            }

            val snapshot = withContext(Dispatchers.IO) {
                telemetryCollector.collectLocalSnapshot(
                    multiProfileSupported = webViewManager.isMultiProfileSupported,
                    warmWebViewCount = webViewManager.warmCount,
                    cookieProfileCount = detectedCookies.size,
                    previous = telemetry
                )
            }
            telemetry = if (probeNetwork) snapshot.copy(isProbing = true) else snapshot

            if (probeNetwork) {
                telemetry = telemetryCollector.probeMuseEndpoint(telemetry)
            }
          } catch (error: CancellationException) {
              throw error
          } catch (error: Throwable) {
              recordStartupIssue("telemetri", error)
          }
          publishStartupRecovery()
        }
    }

    @Suppress("DEPRECATION")
    private fun enableHighRefreshRate() {
        runCatching {
            val currentDisplay: Display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display ?: windowManager.defaultDisplay
            } else {
                windowManager.defaultDisplay
            } ?: return

            val currentMode = currentDisplay.mode ?: return
            val bestMode = currentDisplay.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: return

            if (bestMode.modeId != currentMode.modeId) {
                window.attributes = window.attributes.apply {
                    preferredDisplayModeId = bestMode.modeId
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun configureSystemBars(isHome: Boolean, homeTab: HomeTab = HomeTab.ACCOUNTS) {
        if (isHome) {
            val dark = MuseColors.darkMode
            window.statusBarColor = if (dark) 0xFF17100B.toInt() else 0xFFFFF6E8.toInt()
            window.navigationBarColor = if (dark) 0xFF120B07.toInt() else 0xFF2B1D12.toInt()
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = false
            }
        } else {
            val obsidian = 0xFF0B0D0F.toInt()
            window.statusBarColor = obsidian
            window.navigationBarColor = obsidian
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    private fun returnToHome() {
        val leavingId = activeAccountId
        flushActiveSessionDuration()
        webViewManager.flushAllCookies()
        if (leavingId != null) {
            updateAccountField(leavingId) { if (it.unreadCount > 0) it.copy(unreadCount = 0) else it }
            // Nyalakan deteksi pesan masuk latar agar badge notifikasi
            // muncul di card tab Akun seperti repo asli.
            webViewManager.setAccountBackgroundState(leavingId, inBackground = true)
        }
        // Keep warm WebViews running while inside the app so incoming messages trigger in-app badges
        activeAccountId = null
        refreshTelemetry(probeNetwork = true, checkCookies = true)
    }

    private fun flushActiveSessionDuration() {
        val currentId = activeAccountId ?: return
        if (sessionStartElapsedMs <= 0L) return

        val elapsedSeconds = ((SystemClock.elapsedRealtime() - sessionStartElapsedMs) / 1000L)
            .coerceAtLeast(0L)
        sessionStartElapsedMs = 0L
        if (elapsedSeconds == 0L) return

        val updated = accounts.map { item ->
            if (item.id == currentId) {
                item.copy(totalSessionSeconds = item.totalSessionSeconds + elapsedSeconds)
            } else {
                item
            }
        }
        accounts = updated
        accountRepository.saveAccounts(updated)
    }

    private fun openAccount(account: MuseAccount) {
        rendererDeadAccountIds = rendererDeadAccountIds - account.id
        cancelAccountSleep(account.id)
        if (activeAccountId != null && activeAccountId != account.id) {
            flushActiveSessionDuration()
        }

        val nowMs = System.currentTimeMillis()
        val updated = accounts.map { item ->
            if (item.id == account.id) {
                item.copy(
                    status = AccountStatus.ACTIVE,
                    lastOpenedText = accountRepository.formatOpenedTimestamp(),
                    openCount = item.openCount + 1,
                    lastOpenedEpochMs = nowMs,
                    unreadCount = 0
                )
            } else {
                item
            }
        }
        accounts = updated
        accountRepository.saveAccounts(updated)
        accountRepository.recordDailyOpen()
        dailyActivity = accountRepository.loadRecentDailyActivity()
        sessionStartElapsedMs = SystemClock.elapsedRealtime()
        val previousId = activeAccountId
        activeAccountId = account.id
        webViewManager.setAccountBackgroundState(account.id, inBackground = false)
        if (previousId != null && previousId != account.id) {
            webViewManager.setAccountBackgroundState(previousId, inBackground = true)
        }
    }

    private fun createAndOpenAccount(label: String, accentId: String, avatarIconId: String) {
        val nowMs = System.currentTimeMillis()
        val newAccount = MuseAccount(
            id = accountRepository.newProfileId(),
            label = label,
            status = AccountStatus.ACTIVE,
            accentId = accentId,
            avatarIconId = avatarIconId,
            lastOpenedText = accountRepository.formatOpenedTimestamp(),
            openCount = 1,
            lastOpenedEpochMs = nowMs
        )
        val updated = accounts + newAccount
        accounts = updated
        accountRepository.saveAccounts(updated)
        accountRepository.recordDailyOpen()
        dailyActivity = accountRepository.loadRecentDailyActivity()
        sessionStartElapsedMs = SystemClock.elapsedRealtime()
        activeAccountId = newAccount.id
    }

    private fun renameAccount(account: MuseAccount, newLabel: String) {
        val updated = accounts.map { item ->
            if (item.id == account.id) item.copy(label = newLabel) else item
        }
        accounts = updated
        accountRepository.saveAccounts(updated)
    }

    private fun resetAccountSession(account: MuseAccount) {
        groupRoom.invalidate(account.id)
        if (activeAccountId == account.id) {
            flushActiveSessionDuration()
            activeAccountId = null
        }
        webViewManager.clearSavedUrl(this, account.id)
        val profileReset = webViewManager.resetOrDeleteProfile(account.id)
        if (!profileReset) {
            Toast.makeText(this, "Sesi bersama tidak dihapus karena isolasi profil tidak didukung; akun lain tidak ikut ter-reset.", Toast.LENGTH_LONG).show()
        }
        warmAccountIds = webViewManager.warmAccountIds
        val updated = accounts.map { item ->
            if (item.id == account.id) {
                item.copy(
                    status = AccountStatus.NEW,
                    lastOpenedText = "Sesi direset",
                    usageQuota = null
                )
            } else {
                item
            }
        }
        accounts = updated
        accountRepository.saveAccounts(updated)
        refreshTelemetry(probeNetwork = false, checkCookies = true)
    }

    private fun handleUsageCaptured(
        accountId: String,
        captured: MuseUsageQuota,
        showToast: Boolean
    ) {
        val target = accounts.firstOrNull { it.id == accountId } ?: return
        val normalized = captured.copy(syncedAtText = accountRepository.formatSyncTimestamp())
        val previous = target.usageQuota
        val valuesChanged = previous == null ||
            previous.planName != normalized.planName ||
            previous.weeklyUsedPercent != normalized.weeklyUsedPercent ||
            previous.weeklyResetText != normalized.weeklyResetText ||
            previous.additionalUsedPercent != normalized.additionalUsedPercent ||
            previous.additionalLeftText != normalized.additionalLeftText ||
            previous.additionalPermanent != normalized.additionalPermanent

        val updated = accounts.map { item ->
            if (item.id == accountId) item.copy(usageQuota = normalized) else item
        }
        accounts = updated
        accountRepository.saveAccounts(updated)

        if (showToast) {
            val parts = buildList {
                normalized.weeklyUsedPercent?.let { add("Weekly $it%") }
                normalized.additionalUsedPercent?.let { add("Extra $it%") }
            }.joinToString(" • ")
            val suffix = if (parts.isNotEmpty()) ": $parts" else ""
            Toast.makeText(
                this,
                "Kuota ${target.label} tersimpan$suffix",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun deleteAccount(account: MuseAccount) {
        groupRoom.invalidate(account.id)
        if (activeAccountId == account.id) {
            sessionStartElapsedMs = 0L
            activeAccountId = null
        }
        accountRepository.deleteAvatarImage(account.avatarPath)
        webViewManager.clearSavedUrl(this, account.id)
        val profileReset = webViewManager.resetOrDeleteProfile(account.id)
        if (!profileReset) {
            Toast.makeText(this, "Sesi bersama tidak dihapus karena isolasi profil tidak didukung; akun lain tidak ikut ter-reset.", Toast.LENGTH_LONG).show()
        }
        warmAccountIds = webViewManager.warmAccountIds
        val updated = accounts.filterNot { it.id == account.id }
        accounts = updated
        accountRepository.saveAccounts(updated)
        refreshTelemetry(probeNetwork = false, checkCookies = true)
    }

    private fun closeWarmTab(account: MuseAccount) {
        webViewManager.destroyWebView(account.id, clearCache = false)
        warmAccountIds = webViewManager.warmAccountIds
        refreshTelemetry(probeNetwork = false, checkCookies = false)
    }

    private fun closeAllWarmTabs() {
        webViewManager.destroyAll()
        warmAccountIds = webViewManager.warmAccountIds
        refreshTelemetry(probeNetwork = false, checkCookies = false)
    }

    private fun launchFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: WebChromeClient.FileChooserParams
    ): Boolean {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = filePathCallback

        val intent = runCatching {
            fileChooserParams.createIntent().apply {
                if (fileChooserParams.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            }
        }.getOrElse {
            pendingFileCallback = null
            filePathCallback.onReceiveValue(null)
            return false
        }

        return runCatching {
            fileChooserLauncher.launch(intent)
            true
        }.getOrElse {
            pendingFileCallback = null
            filePathCallback.onReceiveValue(null)
            false
        }
    }

    private fun parseFileChooserResult(resultCode: Int, data: Intent?): Array<Uri>? {
        if (resultCode != Activity.RESULT_OK || data == null) return null

        val clipData = data.clipData
        if (clipData != null && clipData.itemCount > 0) {
            return Array(clipData.itemCount) { index ->
                clipData.getItemAt(index).uri
            }
        }
        return WebChromeClient.FileChooserParams.parseResult(resultCode, data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        safeStage("notifikasi", {}) { handleNotificationIntent(intent) }
        publishStartupRecovery()
    }

    private fun handleNotificationIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("open_group_room", false) == true) {
            selectedHomeTab = HomeTab.GROUP_ROOM
            returnToHome()
            return
        }
        if (intent?.getBooleanExtra(
                MuseNotificationHelper.EXTRA_OPEN_TEAM_BOARD, false
            ) == true
        ) {
            // Open the Satu Meja board of the notification's group.
            val groupId = intent.getStringExtra(
                MuseNotificationHelper.EXTRA_TEAM_GROUP_ID
            ).orEmpty()
            if (groupId.isNotBlank() && ::groupRoom.isInitialized &&
                groupId != groupRoom.config.groupId
            ) {
                groupRoom.selectGroup(groupId)
                refreshGroupRoom()
            }
            activeAccountId = null
            selectedHomeTab = HomeTab.TEAM
            return
        }
        if (intent?.getBooleanExtra(MuseNotificationHelper.EXTRA_OPEN_GROUP, false) == true) {
            activeAccountId = null
            selectedHomeTab = HomeTab.GROUP_ROOM
            if (::groupRoom.isInitialized) {
                refreshGroupRoom()
                groupRoom.wakeActiveGroup()
            }
            return
        }
        val targetAccountId = intent?.getStringExtra(MuseNotificationHelper.EXTRA_ACCOUNT_ID) ?: return
        val target = accounts.firstOrNull { it.id == targetAccountId } ?: return
        openAccount(target)
    }

    private fun handleWebPermissionRequest(request: PermissionRequest) {
        val needed = mutableListOf<String>()
        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.CAMERA)
        }
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (needed.isEmpty()) {
            val allowed = request.resources.filter {
                it == PermissionRequest.RESOURCE_VIDEO_CAPTURE ||
                    it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
            }.toTypedArray()
            if (allowed.isEmpty()) request.deny() else request.grant(allowed)
            return
        }
        pendingWebPermissionRequest?.deny()
        pendingWebPermissionRequest = request
        Toast.makeText(
            this,
            "muse.ai meminta izin kamera/mikrofon untuk fitur yang sedang dibuka",
            Toast.LENGTH_LONG
        ).show()
        webPermissionLauncher.launch(needed.toTypedArray())
    }

    private fun buildBackupJson(): String {
        return JSONObject().apply {
            put("format", "warkop-muse-backup")
            put("formatVersion", 2)
            put("exportedAtEpochMs", System.currentTimeMillis())
            put("appVersion", installedVersion)
            put("accounts", accountRepository.exportConfigJson(accounts))
            if (backupIncludeSessionCookies) {
                // Opt-in only; buildBackupExportText refuses to emit
                // this unencrypted. Values never reach logs/previews.
                put(
                    "sessionCookies",
                    AccountSessionBackup.encode(
                        webViewManager.exportSessionCookies(
                            accounts.map { it.id }
                        )
                    )
                )
                put(
                    "sessionWarning",
                    "Berisi cookie sesi login. Siapa pun dengan file " +
                        "dan passphrase dapat masuk akun. Cookie bisa " +
                        "kedaluwarsa/dicabut server."
                )
            }
            put("group", groupRoom.exportBackupJson())
            put("settings", JSONObject().apply {
                put("themeMode", themeMode.name)
                put("autoUpdateEnabled", autoUpdateEnabled)
                put("cardSoundEnabled", cardSoundEnabled)
                put("backgroundMonitorEnabled", backgroundMonitorEnabled)
                put("maxWarmWebViews", maxWarmWebViews)
                put("sleepDelaySeconds", sleepDelaySeconds)
                put("backupEncryptionEnabled", backupEncryptionEnabled)
                put("backupSchedule", backupSchedule.name)
            })
        }.toString(2)
    }

    private fun writeTextToUri(
        uri: Uri,
        text: String,
        successMessage: String,
        onSuccess: () -> Unit = {}
    ) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use {
                        it.write(text)
                    } ?: error("File tujuan tidak bisa dibuka")
                }
            }
            result.onSuccess {
                onSuccess()
                Toast.makeText(this@MainActivity, successMessage, Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(this@MainActivity, "Gagal menyimpan file", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ---- 1.8.0 encrypted / scheduled backup + safe restore ----

    private fun buildBackupExportText(): String {
        val refusal = AccountSessionBackup.exportRefusalReason(
            backupIncludeSessionCookies,
            backupEncryptionEnabled,
            backupPassphrase.length
        )
        require(refusal == null) { refusal ?: "Backup sesi ditolak" }
        val plain = buildBackupJson()
        if (!backupEncryptionEnabled) return plain
        require(backupPassphrase.length >= 8) {
            "Passphrase backup minimal 8 karakter"
        }
        return encryptBackupText(plain, backupPassphrase)
    }

    private fun deriveBackupKey(
        passphrase: String,
        salt: ByteArray,
        iterations: Int
    ): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(keyBytes, "AES")
    }

    private fun encryptBackupText(plain: String, passphrase: String): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val iterations = 120_000
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            deriveBackupKey(passphrase, salt, iterations),
            GCMParameterSpec(128, iv)
        )
        val cipherBytes = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        return JSONObject().apply {
            put("format", "warkop-muse-backup-encrypted")
            put("formatVersion", 1)
            put("appVersion", installedVersion)
            put("exportedAtEpochMs", System.currentTimeMillis())
            put("kdf", "PBKDF2WithHmacSHA256")
            put("iterations", iterations)
            put("salt", encoder.encodeToString(salt))
            put("iv", encoder.encodeToString(iv))
            put("ciphertext", encoder.encodeToString(cipherBytes))
        }.toString(2)
    }

    private fun decryptBackupText(envelope: JSONObject, passphrase: String): String {
        require(envelope.optString("format") == "warkop-muse-backup-encrypted") {
            "Bukan backup terenkripsi Warkop Muse"
        }
        val decoder = Base64.getDecoder()
        val salt = decoder.decode(envelope.getString("salt"))
        val iv = decoder.decode(envelope.getString("iv"))
        val cipherBytes = decoder.decode(envelope.getString("ciphertext"))
        val iterations = envelope.optInt("iterations", 120_000)
            .coerceIn(10_000, 1_000_000)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            deriveBackupKey(passphrase, salt, iterations),
            GCMParameterSpec(128, iv)
        )
        return String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }

    private fun formatBackupTime(epochMs: Long): String =
        SimpleDateFormat("d MMM yyyy HH:mm", Locale("id", "ID"))
            .format(Date(epochMs))

    private fun nextBackupReminderText(): String {
        if (backupSchedule == BackupSchedule.OFF) {
            return "Backup terjadwal mati."
        }
        if (lastBackupEpochMs <= 0L) {
            return "Backup ${backupSchedule.label.lowercase(Locale.ROOT)} aktif: " +
                "ekspor pertama disarankan sekarang."
        }
        val dueAt = lastBackupEpochMs + backupSchedule.intervalMs
        return if (System.currentTimeMillis() >= dueAt) {
            "Backup ${backupSchedule.label.lowercase(Locale.ROOT)} sudah waktunya: " +
                "ketuk Ekspor untuk membuat backup baru."
        } else {
            "Pengingat backup berikutnya: ${formatBackupTime(dueAt)} " +
                "(saat aplikasi dibuka)."
        }
    }

    private fun backupScheduleDue(): Boolean =
        backupSchedule != BackupSchedule.OFF &&
            (lastBackupEpochMs <= 0L ||
                System.currentTimeMillis() >=
                lastBackupEpochMs + backupSchedule.intervalMs)

    private fun buildRestorePreview(
        root: JSONObject,
        encrypted: Boolean
    ): BackupRestorePreview {
        val group = root.optJSONObject("group")
        var messageCount = group?.optJSONArray("messages")?.length() ?: 0
        var groupCount = 0
        val groups = group?.optJSONArray("groups")
        if (groups != null) {
            groupCount = groups.length()
            // Per-group messages supersede the legacy top-level copy.
            var groupedMessages = 0
            for (i in 0 until groups.length()) {
                groupedMessages += groups.optJSONObject(i)
                    ?.optJSONArray("messages")?.length() ?: 0
            }
            if (groupedMessages > 0) messageCount = groupedMessages
        } else if (group != null) {
            groupCount = 1
        }
        val exportedAt = root.optLong("exportedAtEpochMs", 0L)
        val sessionSummary = AccountSessionBackup.summary(
            root.optJSONArray("sessionCookies")
        )
        return BackupRestorePreview(
            accountCount = root.optJSONArray("accounts")?.length() ?: 0,
            groupCount = groupCount,
            messageCount = messageCount,
            appVersion = root.optString("appVersion", ""),
            exportedAtText = if (exportedAt > 0L) {
                formatBackupTime(exportedAt)
            } else {
                ""
            },
            encrypted = encrypted,
            sessionAccountCount = sessionSummary.accountCount,
            sessionCookieCount = sessionSummary.cookieCount
        )
    }

    private fun stagePendingRestore(root: JSONObject, encrypted: Boolean) {
        if (root.optString("format") != "warkop-muse-backup") {
            Toast.makeText(
                this,
                "File ini bukan backup Warkop Muse",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        pendingRestoreRoot = root
        pendingRestoreEncrypted = encrypted
        restorePreview = buildRestorePreview(root, encrypted)
        // The preview dialog lives in Settings; make sure it is visible.
        activeAccountId = null
        selectedHomeTab = HomeTab.SETTINGS
    }

    private fun cancelPendingRestore() {
        pendingRestoreRoot = null
        pendingEncryptedBackupText = null
        pendingRestoreEncrypted = false
        restorePreview = null
        restoreNeedsPassphrase = false
        restorePassphrase = ""
    }

    private fun submitRestorePassphrase() {
        val encryptedText = pendingEncryptedBackupText ?: run {
            cancelPendingRestore()
            return
        }
        val passphrase = restorePassphrase
        lifecycleScope.launch {
            val plain = withContext(Dispatchers.IO) {
                runCatching {
                    decryptBackupText(JSONObject(encryptedText), passphrase)
                }
            }
            plain.onSuccess { text ->
                val root = runCatching { JSONObject(text) }.getOrNull()
                restoreNeedsPassphrase = false
                restorePassphrase = ""
                pendingEncryptedBackupText = null
                if (root == null) {
                    Toast.makeText(
                        this@MainActivity,
                        "Isi backup terenkripsi tidak valid",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    stagePendingRestore(root, encrypted = true)
                }
            }.onFailure {
                // Wrong passphrase / tampered file: keep the dialog open.
                Toast.makeText(
                    this@MainActivity,
                    "Passphrase salah atau file backup rusak",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun confirmPendingRestore() {
        val root = pendingRestoreRoot ?: run {
            cancelPendingRestore()
            return
        }
        val wasEncrypted = pendingRestoreEncrypted
        cancelPendingRestore()
        applyBackupRestore(root, wasEncrypted)
    }

    private fun applyBackupRestore(root: JSONObject, wasEncrypted: Boolean) {
        lifecycleScope.launch {
            root.optJSONArray("accounts")?.let { array ->
                accounts = accountRepository.importConfigJson(array, accounts)
                accountRepository.saveAccounts(accounts)
            }
            // 1.9.12: restore session cookies into profiles without
            // waking any WebView. Merge by account+domain+name.
            val sessionEntries = AccountSessionBackup.decode(
                root.optJSONArray("sessionCookies"),
                accounts.map { it.id }.toSet()
            )
            val restoredSessions = if (sessionEntries.isNotEmpty()) {
                webViewManager.restoreSessionCookies(sessionEntries)
            } else {
                0 to 0
            }
            if (restoredSessions.second > 0) {
                refreshGroupRoom()
                Toast.makeText(
                    this@MainActivity,
                    "Sesi login dipulihkan untuk " +
                        "${restoredSessions.first} akun " +
                        "(${restoredSessions.second} cookie). Server " +
                        "masih bisa menolak sesi yang kedaluwarsa.",
                    Toast.LENGTH_LONG
                ).show()
            }
            root.optJSONObject("settings")?.let { settings ->
                themeMode = ThemeMode.entries.firstOrNull {
                    it.name == settings.optString("themeMode", themeMode.name)
                } ?: themeMode
                autoUpdateEnabled = settings.optBoolean("autoUpdateEnabled", autoUpdateEnabled)
                cardSoundEnabled = settings.optBoolean("cardSoundEnabled", cardSoundEnabled)
                CardSoundEffects.enabled = cardSoundEnabled
                backgroundMonitorEnabled = settings.optBoolean(
                    "backgroundMonitorEnabled",
                    backgroundMonitorEnabled
                )
                maxWarmWebViews = settings.optInt("maxWarmWebViews", maxWarmWebViews).coerceIn(1, 4)
                webViewManager.maxWarmWebViews = maxWarmWebViews
                sleepDelaySeconds = settings.optInt("sleepDelaySeconds", sleepDelaySeconds)
                    .takeIf { it in setOf(15, 45, 120, 300) } ?: sleepDelaySeconds
                backupEncryptionEnabled = settings.optBoolean(
                    "backupEncryptionEnabled",
                    backupEncryptionEnabled
                )
                backupSchedule = BackupSchedule.fromName(
                    settings.optString("backupSchedule", backupSchedule.name)
                )
                getSharedPreferences("muse_app_prefs", MODE_PRIVATE).edit()
                    .putString("theme_mode", themeMode.name)
                    .putBoolean("auto_update_enabled", autoUpdateEnabled)
                    .putBoolean("card_sound_enabled", cardSoundEnabled)
                    .putBoolean("bg_monitor_enabled", backgroundMonitorEnabled)
                    .putInt("max_warm_webviews", maxWarmWebViews)
                    .putInt("sleep_delay_seconds", sleepDelaySeconds)
                    .putBoolean("backup_encryption_enabled", backupEncryptionEnabled)
                    .putString("backup_schedule", backupSchedule.name)
                    .apply()
            }
            val group = root.optJSONObject("group")
            if (group != null) {
                groupRoom.importBackupJson(group) { result ->
                    result.onSuccess { added ->
                        refreshGroupRoom()
                        // 1.9.12: restore does not wake the group;
                        // members wake in rotation when Ruang Ngopi
                        // is opened.
                        Toast.makeText(
                            this@MainActivity,
                            "Backup diimpor • $added pesan grup baru" +
                                if (wasEncrypted) " • dari file terenkripsi" else "",
                            Toast.LENGTH_LONG
                        ).show()
                    }.onFailure {
                        Toast.makeText(this@MainActivity, "Konfigurasi diimpor, chat grup gagal diimpor", Toast.LENGTH_LONG).show()
                    }
                }
            } else {
                refreshGroupRoom()
                Toast.makeText(this@MainActivity, "Backup konfigurasi diimpor", Toast.LENGTH_LONG).show()
            }
            warmAccountIds = webViewManager.warmAccountIds
        }
    }

    private fun importBackup(uri: Uri) {
        lifecycleScope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                        val text = reader.readText()
                        require(text.length <= 10_000_000) { "File backup terlalu besar" }
                        text
                    } ?: error("File backup tidak bisa dibuka")
                }
            }.getOrElse {
                Toast.makeText(this@MainActivity, FailureClassifier.appFailureText("restore", it.localizedMessage), Toast.LENGTH_LONG).show()
                return@launch
            }
            val root = runCatching { JSONObject(raw) }.getOrElse {
                Toast.makeText(this@MainActivity, "Format backup tidak valid", Toast.LENGTH_LONG).show()
                return@launch
            }
            when (root.optString("format")) {
                "warkop-muse-backup-encrypted" -> {
                    pendingEncryptedBackupText = raw
                    restorePassphrase = ""
                    restoreNeedsPassphrase = true
                    activeAccountId = null
                    selectedHomeTab = HomeTab.SETTINGS
                }
                "warkop-muse-backup" -> stagePendingRestore(root, encrypted = false)
                else -> Toast.makeText(
                    this@MainActivity,
                    "File ini bukan backup Warkop Muse",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun clearWebViewCache() {
        lifecycleScope.launch {
            val freed = withContext(Dispatchers.IO) {
                webViewManager.clearAllWebViewCache(this@MainActivity)
            }
            refreshTelemetry(probeNetwork = false, checkCookies = false)
            Toast.makeText(
                this@MainActivity,
                "Cache WebView dibersihkan (${formatBytesForDiagnostics(freed)}), login tetap tersimpan",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun buildDiagnosticsText(): String {
        val signer = GitHubUpdateManager.getSignerSha256(this)
        return buildString {
            appendLine("Warkop Muse v$installedVersion (${GitHubUpdateManager.getInstalledVersionCode(this@MainActivity)})")
            appendLine("Package: $packageName")
            appendLine("Signer SHA-256: ${signer.take(16)}…${signer.takeLast(8)}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("WebView: ${telemetry.webViewVersion}")
            appendLine("Multi-profile: ${if (webViewManager.isMultiProfileSupported) "didukung" else "tidak didukung"}")
            appendLine("Akun: ${accounts.size} • WebView hangat: ${webViewManager.warmCount}/$maxWarmWebViews")
            // Counts only: no account labels, group names, or login data.
            val readyCount = accounts.count {
                it.id in warmAccountIds && it.id !in rendererDeadAccountIds
            }
            val notLoggedCount = accounts.count {
                it.sessionExpired || it.id !in cookieAccountIds
            }
            val sleepingCount = accounts.count {
                it.id !in warmAccountIds &&
                    it.id !in rendererDeadAccountIds &&
                    !it.sessionExpired &&
                    it.id in cookieAccountIds
            }
            appendLine(
                "Kesehatan akun: siap $readyCount • tidur $sleepingCount • " +
                    "belum login $notLoggedCount • " +
                    "renderer mati ${rendererDeadAccountIds.size}"
            )
            appendLine(
                "RAM HP: ${telemetry.deviceRamPercent}% • " +
                    "mode ${SmartRamMode.matching(maxWarmWebViews, sleepDelaySeconds)?.label ?: "manual"} • " +
                    "tidur otomatis ${sleepDelaySeconds}d"
            )
            appendLine(
                "Grup: ${groupRoom.groups.size} grup • " +
                    "${groupRoom.members.size} anggota grup aktif • " +
                    "${groupRoom.activeDispatchAccountIds.size} tugas berjalan • " +
                    "${groupRoom.callMemberIds.size} di call"
            )
            appendLine(
                "Backup: enkripsi ${if (backupEncryptionEnabled) "aktif" else "mati"} • " +
                    "jadwal ${backupSchedule.label} • " +
                    "terakhir ${if (lastBackupEpochMs > 0L) formatBackupTime(lastBackupEpochMs) else "belum tercatat"}"
            )
            appendLine("Data profil: ${formatBytesForDiagnostics(telemetry.profileStorageBytes)}")
            appendLine("Ruang bebas: ${"%.1f".format(telemetry.deviceFreeGb)} GB")
            appendLine("Splash: ${if (showWarkopSplash) "masih tampil" else "sudah hilang"} • batas ${SPLASH_HARD_TIMEOUT_MS} ms")
            appendLine("Startup warning: ${startupWarningMessage ?: "tidak ada"}")
            val recoveryLog = startupCrashLog?.read().orEmpty()
            if (recoveryLog.isNotBlank() || startupIssues.isNotEmpty()) {
                appendLine("Log pemulihan startup:")
                startupIssues.forEach {
                    appendLine(SafeStartupPolicy.issueLine(it))
                }
                if (recoveryLog.isNotBlank()) {
                    appendLine(
                        SafeStartupPolicy.redact(recoveryLog).take(4000)
                    )
                }
            }
            append("Update repo: Cerminsiji/musemulti • branch build-apk")
        }
    }

    private fun copyDiagnostics() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(
            ClipData.newPlainText("Diagnostik Warkop Muse", buildDiagnosticsText())
        )
        Toast.makeText(this, "Laporan diagnostik disalin", Toast.LENGTH_SHORT).show()
    }

    private fun formatBytesForDiagnostics(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "${"%.1f".format(kb)} KB"
        val mb = kb / 1024.0
        if (mb < 1024.0) return "${"%.1f".format(mb)} MB"
        return "${"%.1f".format(mb / 1024.0)} GB"
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun checkForAppUpdate(manual: Boolean) {
        if (isCheckingUpdate) return
        isCheckingUpdate = true
        lastUpdateCheckElapsedMs = SystemClock.elapsedRealtime()
        if (manual) {
            updateStatusMessage = "Memeriksa rilis terbaru di GitHub..."
        }
        lifecycleScope.launch {
          try {
            when (val result = GitHubUpdateManager.checkForUpdate(installedVersion)) {
                is UpdateCheckResult.Available -> {
                    availableUpdate = result.info
                    updateStatusMessage = "Update v${result.info.latestVersion} tersedia"
                    if (manual) {
                        showUpdateDialog = true
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    availableUpdate = null
                    updateStatusMessage = "Sudah versi terbaru (v${result.currentVersion})"
                    if (manual) {
                        Toast.makeText(
                            this@MainActivity,
                            "Warkop Muse sudah versi terbaru (v${result.currentVersion})",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                is UpdateCheckResult.Error -> {
                    if (manual) {
                        updateStatusMessage = result.message
                        Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
          } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
            startupIssues += StartupIssue(
                "update",
                "${error.javaClass.simpleName}: " +
                    SafeStartupPolicy.redact(error.message)
            )
            startupCrashLog?.record(startupIssues.last())
            publishStartupRecovery()
            if (manual) updateStatusMessage = "Pemeriksaan update dilewati; aplikasi tetap dibuka."
          } finally {
            isCheckingUpdate = false
          }
        }
    }

    private fun startOrInstallUpdate() {
        val info = availableUpdate ?: return
        val existingFile = downloadedApkFile
        if (existingFile != null && existingFile.exists()) {
            GitHubUpdateManager.installApk(this, existingFile)
            return
        }
        if (isDownloadingUpdate) return

        isDownloadingUpdate = true
        downloadProgress = 0
        downloadError = null

        lifecycleScope.launch {
            val result = GitHubUpdateManager.downloadApk(
                context = this@MainActivity,
                info = info,
                onProgress = { pct -> downloadProgress = pct }
            )
            isDownloadingUpdate = false
            result.onSuccess { apkFile ->
                downloadedApkFile = apkFile
                GitHubUpdateManager.installApk(this@MainActivity, apkFile)
            }.onFailure { err ->
                downloadError = FailureClassifier.appFailureText(
                    "update", err.localizedMessage
                )
            }
        }
    }

    private fun updateAccountField(accountId: String, transform: (MuseAccount) -> MuseAccount) {
        val updated = accounts.map { if (it.id == accountId) transform(it) else it }
        accounts = updated
        accountRepository.saveAccounts(updated)
    }

    override fun onDestroy() {
        splashDismissJob?.cancel()
        splashDismissJob = null
        splashTimeoutHandler.removeCallbacksAndMessages(null)
        sleepJobs.values.forEach { it.cancel() }
        sleepJobs.clear()
        if (::voiceCallManager.isInitialized) voiceCallManager.shutdown()
        runCatching { flushActiveSessionDuration() }
        runCatching { pendingFileCallback?.onReceiveValue(null) }
        pendingFileCallback = null
        runCatching { pendingWebPermissionRequest?.deny() }
        pendingWebPermissionRequest = null
        runCatching { webViewManager.destroyAll() }
        super.onDestroy()
    }
}
