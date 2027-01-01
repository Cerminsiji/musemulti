package com.museai.container.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.museai.container.AccountTaskPhase
import com.museai.container.QueueTruthPolicy
import com.museai.container.DEFAULT_ROOM_DISPLAY_NAME
import com.museai.container.GroupRoom
import com.museai.container.MAX_ROOM_DISPLAY_NAME_LENGTH
import com.museai.container.PendingGroupAttachment
import com.museai.container.RoomMember
import com.museai.container.SpaceConfig
import com.museai.container.SpaceMessage
import com.museai.container.formatAttachmentSize
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Batas layout composer Ruang Ngopi agar teks tetap terlihat saat IME terbuka. */
internal object RuangNgopiComposerLayout {
    const val MIN_HEIGHT_DP = 56
    const val MAX_HEIGHT_DP = 132
    const val MIN_LINES = 2
    const val MAX_LINES = 4
    const val COMPACT_HEIGHT_DP = 560

    /**
     * Keyboard terbuka di Android 11 tidak selalu dilaporkan WindowInsets.ime
     * (adjustResize menyusutkan window, insets bisa 0), jadi tinggi window
     * yang menyusut adalah sinyal cadangan. Fokus composer SENGAJA tidak
     * dipakai: fokus bisa tetap aktif setelah keyboard ditutup, dan itu
     * membuat header hilang serta composer tertutup bottom navigation.
     * Sinyal ini sama dengan yang dipakai induk untuk menyembunyikan nav,
     * sehingga composer dan nav tidak pernah bertabrakan.
     */
    fun isCompact(heightDp: Int, imeVisible: Boolean, composerFocused: Boolean): Boolean =
        imeVisible || heightDp < COMPACT_HEIGHT_DP

    /** Lebar kolom ketik pada layar sempit setelah padding dan tombol aksi. */
    fun textFieldWidthDp(screenWidthDp: Int): Int =
        screenWidthDp - 20 - 40 - 42 - 12
}

/** Ukuran visual Ruang Ngopi 1.8.3: ringkas, seimbang, target sentuh aman. */
internal object RuangNgopiUiMetrics {
    const val PAGE_PADDING_DP = 16
    const val GROUP_CARD_HEIGHT_DP = 44
    const val GROUP_AVATAR_DP = 26
    const val ADD_GROUP_HEIGHT_DP = 44
    const val MEMBER_CHIP_HEIGHT_DP = 32
    const val SEARCH_HEIGHT_DP = 40
    const val TASK_BUTTON_HEIGHT_DP = 32
    const val MENTION_CHIP_HEIGHT_DP = 36
    const val COMPOSER_ACTION_DP = 48
    const val COMPOSER_SEND_DP = 48
    const val BOTTOM_NAV_RESERVE_DP = 62
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GroupRoomPage(
    room: GroupRoom,
    warmAccountIds: Set<String>,
    onOpenAccount: (MuseAccount) -> Unit,
    onWakeAccount: (MuseAccount) -> Unit,
    /** Wake every member of the active group (staged by the caller). */
    onWakeGroup: () -> Unit = {},
    onOpenTeamWorkspace: () -> Unit = {},
    onCreateTeamTask: (String) -> Unit = {},
    onCreateTeamDecision: (String) -> Unit = {},
    onCreateTeamBlocker: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var localError by remember { mutableStateOf<String?>(null) }
    var showRenameRoomDialog by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var showGroupEditorDialog by remember { mutableStateOf(false) }
    var editingGroupId by remember { mutableStateOf<String?>(null) }
    var groupEditorName by remember { mutableStateOf("") }
    var groupEditorMemberIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var groupEditorAccentId by remember { mutableStateOf(AccentPreset.ORANGE.id) }
    var groupEditorIconId by remember { mutableStateOf("coffee") }
    var groupEditorError by remember { mutableStateOf<String?>(null) }

    fun openCreateGroup() {
        editingGroupId = null
        groupEditorName = ""
        groupEditorMemberIds = emptySet()
        groupEditorAccentId = AccentPreset.ORANGE.id
        groupEditorIconId = "coffee"
        groupEditorError = null
        showGroupEditorDialog = true
    }

    fun openEditGroup(group: com.museai.container.WarkopGroup) {
        editingGroupId = group.id
        groupEditorName = group.safeName
        groupEditorMemberIds = group.memberAccountIds.toSet()
        groupEditorAccentId = group.accentId
        groupEditorIconId = group.iconId
        groupEditorError = null
        showGroupEditorDialog = true
    }
    var messageSearchQuery by rememberSaveable { mutableStateOf("") }
    var messageSearchExpanded by rememberSaveable { mutableStateOf(false) }
    val messageSearchFocus = remember { FocusRequester() }
    LaunchedEffect(messageSearchExpanded) {
        if (messageSearchExpanded) runCatching { messageSearchFocus.requestFocus() }
    }
    var roomNameDraft by remember(room.config.safeRoomDisplayName) {
        mutableStateOf(room.config.safeRoomDisplayName)
    }
    var roomNameError by remember { mutableStateOf<String?>(null) }
    var draftFieldValue by remember { mutableStateOf(TextFieldValue(room.draft)) }
    val listState = rememberLazyListState()
    val composerFocusRequester = remember { FocusRequester() }
    var composerFocused by remember { mutableStateOf(false) }
    // 1.8.0 local UI hooks: template row + per-account task markers.
    // Real dispatch/call state always wins over these local markers.
    var showInstructionPresets by rememberSaveable { mutableStateOf(false) }
    var showTaskStatus by rememberSaveable { mutableStateOf(false) }
    var taskStatusOverrides by remember {
        mutableStateOf<Map<String, GroupTaskStatus>>(emptyMap())
    }
    var callStartedAtMs by remember { mutableStateOf(0L) }
    var callElapsedSeconds by remember { mutableStateOf(0) }

    LaunchedEffect(room.callMemberIds.isNotEmpty()) {
        if (room.callMemberIds.isNotEmpty()) {
            if (callStartedAtMs == 0L) callStartedAtMs = System.currentTimeMillis()
            while (room.callMemberIds.isNotEmpty()) {
                callElapsedSeconds =
                    ((System.currentTimeMillis() - callStartedAtMs) / 1000L).toInt()
                delay(1000L)
            }
        } else {
            callStartedAtMs = 0L
            callElapsedSeconds = 0
        }
    }

    fun mentionTokenRegex(handle: String): Regex =
        Regex("(?i)(?<![\\p{L}\\p{N}_@])@${Regex.escape(handle)}(?![\\p{L}\\p{N}_])")

    fun draftHasMention(handle: String): Boolean =
        mentionTokenRegex(handle).containsMatchIn(draftFieldValue.text)

    /**
     * Insert [token] (e.g. "@semua") at the composer cursor, replacing any
     * selection. No-op when the token is already present, so chips can
     * never create duplicate mentions.
     */
    fun insertMentionAtCursor(handle: String) {
        val token = "@$handle"
        if (draftHasMention(handle)) {
            runCatching { composerFocusRequester.requestFocus() }
            return
        }
        val current = draftFieldValue
        val start = current.selection.start.coerceIn(0, current.text.length)
        val end = current.selection.end.coerceIn(start, current.text.length)
        val before = current.text.substring(0, start)
        val after = current.text.substring(end)
        val prefix = if (before.isEmpty() || before.last().isWhitespace()) "" else " "
        val suffix = if (after.isNotEmpty() && after.first().isWhitespace()) "" else " "
        val inserted = "$prefix$token$suffix"
        val newText = before + inserted + after
        val cursor = before.length + inserted.length
        draftFieldValue = TextFieldValue(newText, TextRange(cursor))
        room.draft = newText
        localError = null
        runCatching { composerFocusRequester.requestFocus() }
    }

    fun removeMentionToken(handle: String) {
        val cleaned = mentionTokenRegex(handle)
            .replace(draftFieldValue.text, " ")
            .replace(Regex("[ \\t]{2,}"), " ")
            .trimStart()
        draftFieldValue = TextFieldValue(cleaned, TextRange(cleaned.length))
        room.draft = cleaned
        localError = null
    }

    /** Insert a template/instruction text at the cursor (keeps mentions). */
    fun insertTextAtCursor(text: String) {
        val current = draftFieldValue
        val start = current.selection.start.coerceIn(0, current.text.length)
        val end = current.selection.end.coerceIn(start, current.text.length)
        val before = current.text.substring(0, start)
        val after = current.text.substring(end)
        val prefix = if (before.isEmpty() || before.last().isWhitespace()) "" else " "
        val suffix = if (after.isEmpty() || after.first().isWhitespace()) "" else " "
        val inserted = "$prefix$text$suffix"
        val newText = before + inserted + after
        draftFieldValue = TextFieldValue(
            newText,
            TextRange(before.length + inserted.length)
        )
        room.draft = newText
        localError = null
        runCatching { composerFocusRequester.requestFocus() }
    }

    val coroutineScope = rememberCoroutineScope()
    var isRecordingVoice by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableStateOf(0) }
    var speechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var partialTranscript by remember { mutableStateOf("") }

    val attachFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val warning = room.addAttachments(context, uris)
            localError = warning
        }
    }

    fun destroyRecognizer() {
        speechRecognizer?.let { recognizer ->
            runCatching { recognizer.cancel() }
            runCatching { recognizer.destroy() }
        }
        speechRecognizer = null
        partialTranscript = ""
    }

    fun cancelVoiceCapture() {
        isRecordingVoice = false
        recordingSeconds = 0
        destroyRecognizer()
    }

    fun finishVoiceCapture(spoken: String) {
        val clean = spoken.trim()
        isRecordingVoice = false
        recordingSeconds = 0
        destroyRecognizer()
        if (clean.isEmpty()) {
            localError = "Suara tidak terdengar jelas, coba ulangi."
            return
        }
        localError = null
        room.appendDictatedText(clean)
        if (room.callMemberIds.isNotEmpty()) {
            // Voice-call turn: send straight to the accounts in the call;
            // their reply is read aloud.
            localError = room.send(context)
        } else {
            runCatching { composerFocusRequester.requestFocus() }
        }
    }

    fun stopAndTranscribeVoice() {
        // Ask the recognizer to finalize; onResults/onError completes the turn.
        runCatching { speechRecognizer?.stopListening() }
            .onFailure { finishVoiceCapture(partialTranscript) }
    }

    fun startVoiceCapture() {
        localError = null
        cancelVoiceCapture()
        // Voice input is deliberately on-device only. Do not fall back to a
        // system recognition service, which may send audio to a third party.
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            localError = "Pengenalan suara lokal tidak tersedia di perangkat ini. Ketik pesan secara manual."
            return
        }
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (text.isNotBlank()) partialTranscript = text
            }
            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                finishVoiceCapture(text.ifBlank { partialTranscript })
            }
            override fun onError(error: Int) {
                if (partialTranscript.isNotBlank()) {
                    finishVoiceCapture(partialTranscript)
                } else {
                    isRecordingVoice = false
                    recordingSeconds = 0
                    destroyRecognizer()
                    localError = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "Izin mikrofon diperlukan untuk merekam suara."
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            "Suara tidak terdengar jelas, coba ulangi."
                        else -> "Pengenalan suara gagal (kode $error), coba lagi."
                    }
                }
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        recordingSeconds = 0
        isRecordingVoice = true
        runCatching { recognizer.startListening(intent) }
            .onFailure {
                isRecordingVoice = false
                destroyRecognizer()
                localError = "Tidak dapat memulai pengenalan suara."
            }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            coroutineScope.launch {
                delay(280L)
                startVoiceCapture()
            }
        } else {
            localError = "Izin mikrofon diperlukan untuk merekam suara."
        }
    }

    LaunchedEffect(isRecordingVoice) {
        if (!isRecordingVoice) return@LaunchedEffect
        while (isRecordingVoice) {
            delay(1000L)
            recordingSeconds += 1
            if (recordingSeconds >= 55) {
                stopAndTranscribeVoice()
                break
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cancelVoiceCapture()
        }
    }

    LaunchedEffect(room.draft) {
        if (draftFieldValue.text != room.draft) {
            draftFieldValue = TextFieldValue(
                text = room.draft,
                selection = TextRange(room.draft.length)
            )
        }
    }

    val mentionQuery = room.activeMentionQuery()
    val mentionSuggestions = remember(room.members, mentionQuery) {
        if (mentionQuery == null) {
            emptyList()
        } else {
            val q = mentionQuery.trim().lowercase()
            room.members.filter { member ->
                q.isEmpty() ||
                    member.account.label.lowercase().contains(q) ||
                    member.mention.contains(q)
            }
        }
    }
    val selectedMembers = room.resolvedSelectedMembers()
    val visibleMessages = remember(room.messages, messageSearchQuery) {
        val query = messageSearchQuery.trim().lowercase(Locale.ROOT)
        if (query.isBlank()) {
            room.messages
        } else {
            room.messages.filter { message ->
                message.sender.lowercase(Locale.ROOT).contains(query) ||
                    message.text.lowercase(Locale.ROOT).contains(query) ||
                    message.mentions.any { it.lowercase(Locale.ROOT).contains(query) }
            }
        }
    }

    DisposableEffect(room.config.normalizedRoom) {
        if (room.config.isConfigured) {
            room.startPolling()
        }
        onDispose {
            room.stopPolling()
        }
    }

    LaunchedEffect(visibleMessages.size, messageSearchQuery) {
        if (visibleMessages.isNotEmpty() && messageSearchQuery.isBlank()) {
            listState.animateScrollToItem(visibleMessages.lastIndex)
        }
    }

    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val compact = RuangNgopiComposerLayout.isCompact(
        heightDp = maxHeight.value.toInt(),
        imeVisible = imeVisible,
        composerFocused = composerFocused
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            // Bottom navigation disembunyikan saat keyboard terbuka, jadi
            // ruang 78dp untuknya tidak lagi menekan composer.
            .padding(bottom = if (compact) 0.dp else RuangNgopiUiMetrics.BOTTOM_NAV_RESERVE_DP.dp)
    ) {
        // Header, pemilih grup, status anggota, dan pencarian disembunyikan
        // saat keyboard terbuka agar chat + composer mendapat ruang penuh.
        // Chip @semua/mention tetap ada di composer.
        if (!compact) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MuseColors.AccentSoft,
                border = BorderStroke(1.dp, MuseColors.AccentBorder)
            ) {
                Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Coffee,
                        contentDescription = "Logo cangkir kopi panas Ruang Ngopi",
                        tint = MuseColors.Accent,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(9.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                // Judul halaman tetap; nama grup tampil terpisah di bawahnya
                // dan tidak mengubah judul saat grup diganti nama.
                Text(
                    text = "Ruang Ngopi",
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 19.sp, lineHeight = 22.sp),
                    color = MuseColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = null,
                        tint = if (room.config.isConfigured && room.isConnected) MuseColors.StatusLive else MuseColors.TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = when {
                            !room.config.isConfigured -> "Grup lokal belum siap"
                            room.isConnected -> "${room.config.safeRoomDisplayName} • ${room.members.size} anggota aktif • lokal"
                            else -> "${room.config.safeRoomDisplayName} • ${room.members.size} anggota • lokal"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
                        color = if (room.isConnected) MuseColors.StatusLiveText else MuseColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    onClick = {
                        roomNameDraft = room.config.safeRoomDisplayName
                        roomNameError = null
                        showRenameRoomDialog = true
                    },
                    shape = CircleShape,
                    color = MuseColors.SurfaceWhite,
                    border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                ) {
                    Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Ganti nama grup",
                            tint = MuseColors.TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (room.config.isConfigured) {
                    Surface(
                        onClick = { room.refreshNow() },
                        shape = CircleShape,
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                    ) {
                        Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Muat ulang grup",
                                tint = MuseColors.TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (room.messages.isNotEmpty()) {
                    Surface(
                        onClick = { showClearHistoryDialog = true },
                        shape = CircleShape,
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                    ) {
                        Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = "Bersihkan pesan grup",
                                tint = MuseColors.StatusDanger,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Multi-group selector: choosing a group activates all its members.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            room.groups.forEach { group ->
                val isActive = group.id == room.config.groupId
                val accent = AccentPreset.fromId(group.accentId).color
                Surface(
                    onClick = {
                        room.selectGroup(group.id)
                            .onFailure { localError = it.message }
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = if (isActive) accent.copy(alpha = 0.16f) else MuseColors.SurfaceWhite,
                    border = BorderStroke(
                        if (isActive) 2.dp else 1.dp,
                        if (isActive) accent else MuseColors.BorderSubtle
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .height(RuangNgopiUiMetrics.GROUP_CARD_HEIGHT_DP.dp)
                            .padding(start = 7.dp, end = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(RuangNgopiUiMetrics.GROUP_AVATAR_DP.dp)
                                .clip(CircleShape)
                                .background(accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = group.safeName.take(1).uppercase(),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        Column {
                            Text(
                                text = group.safeName,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.sp,
                                    lineHeight = 15.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MuseColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 128.dp)
                            )
                            Text(
                                text = "${group.memberAccountIds.size} anggota" +
                                    if (isActive) " • aktif" else "",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                                color = MuseColors.TextSecondary,
                                maxLines = 1
                            )
                        }
                        Surface(
                            onClick = { openEditGroup(group) },
                            shape = CircleShape,
                            color = MuseColors.SurfaceSoft
                        ) {
                            Icon(
                                Icons.Rounded.Edit,
                                contentDescription = "Edit grup ${group.safeName}",
                                tint = MuseColors.TextSecondary,
                                modifier = Modifier.padding(5.dp).size(14.dp)
                            )
                        }
                    }
                }
            }
            Surface(
                onClick = { openCreateGroup() },
                shape = RoundedCornerShape(14.dp),
                color = MuseColors.Accent,
                border = BorderStroke(1.dp, MuseColors.Accent)
            ) {
                Row(
                    modifier = Modifier
                        .height(RuangNgopiUiMetrics.ADD_GROUP_HEIGHT_DP.dp)
                        .padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Text(
                        "Grup",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)
                    )
                }
            }
            // Pencarian pesan fleksibel di sebelah + Grup (1.9.5):
            // chip ringkas, melebar saat diklik, tidak makan baris permanen.
            if (room.messages.isNotEmpty()) {
                if (!messageSearchExpanded && messageSearchQuery.isBlank()) {
                    Surface(
                        onClick = { messageSearchExpanded = true },
                        shape = CircleShape,
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                    ) {
                        Row(
                            modifier = Modifier.height(RuangNgopiUiMetrics.GROUP_CARD_HEIGHT_DP.dp)
                                .padding(horizontal = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = "Cari pesan", tint = MuseColors.TextMuted, modifier = Modifier.size(16.dp))
                            Text("Cari pesan", color = MuseColors.TextMuted, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp), maxLines = 1)
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(1.dp, MuseColors.AccentBorder)
                    ) {
                        Row(
                            modifier = Modifier.height(RuangNgopiUiMetrics.GROUP_CARD_HEIGHT_DP.dp)
                                .width(210.dp)
                                .padding(start = 11.dp, end = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = MuseColors.TextMuted, modifier = Modifier.size(17.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (messageSearchQuery.isEmpty()) {
                                    Text("Cari pesan...", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = MuseColors.TextMuted, maxLines = 1)
                                }
                                BasicTextField(
                                    value = messageSearchQuery,
                                    onValueChange = { messageSearchQuery = it.take(100) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, color = MuseColors.TextPrimary),
                                    cursorBrush = SolidColor(MuseColors.Accent),
                                    modifier = Modifier.fillMaxWidth().focusRequester(messageSearchFocus)
                                )
                            }
                            Surface(onClick = { messageSearchQuery = ""; messageSearchExpanded = false }, shape = CircleShape, color = MuseColors.SurfaceSoft) {
                                Box(modifier = Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Tutup pencarian", tint = MuseColors.TextSecondary, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        if (room.members.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Surface(
                    onClick = {
                        onWakeGroup()
                        Toast.makeText(
                            context,
                            "Membangunkan semua anggota grup...",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    shape = CircleShape,
                    color = MuseColors.Accent
                ) {
                    Row(
                        modifier = Modifier
                            .height(RuangNgopiUiMetrics.MEMBER_CHIP_HEIGHT_DP.dp)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            Icons.Rounded.WbSunny,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            "Bangunkan",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }
                }
                room.members.forEach { member ->
                    // 1.9.13: chip reads the same queue truth as the
                    // banner/count; a failed account never shows as
                    // acting and an acting one never shows failed.
                    val truth = QueueTruthPolicy.derive(
                        turns = buildList {
                            room.actingDispatchAccountId?.let {
                                add(QueueTruthPolicy.Turn(
                                    it, it,
                                    QueueTruthPolicy.TurnState.ACTING
                                ))
                            }
                            room.readyDispatchAccountIds.forEach {
                                add(QueueTruthPolicy.Turn(
                                    it, it,
                                    QueueTruthPolicy.TurnState.READY
                                ))
                            }
                            room.waitingDispatchAccountIds.forEach {
                                add(QueueTruthPolicy.Turn(
                                    it, it,
                                    QueueTruthPolicy.TurnState.WAITING
                                ))
                            }
                            room.failedDispatchAccountIds.forEach {
                                add(QueueTruthPolicy.Turn(
                                    it, it,
                                    QueueTruthPolicy.TurnState.FAILED
                                ))
                            }
                        },
                        capacity = room.queueCapacity
                    )
                    val status = QueueTruthPolicy.chipStatus(
                        accountId = member.account.id,
                        truth = truth,
                        now = System.currentTimeMillis(),
                        fallback = room.memberWakeStatuses[member.account.id]
                            ?.let {
                                if (it == "Gagal") {
                                    "Gagal • ketuk untuk pulihkan"
                                } else it
                            }
                            ?: when {
                                member.account.sessionExpired ->
                                    "Sesi kedaluwarsa • ketuk untuk login"
                                !member.hasSavedCookie -> "Belum login"
                                member.account.id in warmAccountIds -> "Siap"
                                else -> "Antre bangun"
                            }
                    )
                    Surface(
                        onClick = {
                            if (member.hasSavedCookie) onWakeAccount(member.account)
                            else onOpenAccount(member.account)
                        },
                        shape = CircleShape,
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                    ) {
                        Row(
                            modifier = Modifier
                                .height(RuangNgopiUiMetrics.MEMBER_CHIP_HEIGHT_DP.dp)
                                .padding(start = 5.dp, end = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            AccountAvatar(
                                account = member.account,
                                size = 18.dp,
                                showLiveDot = status.startsWith("Siap")
                            )
                            Column {
                                Text(
                                    member.account.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 11.sp,
                                        lineHeight = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MuseColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 76.dp)
                                )
                                Text(
                                    status,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                                    color = MuseColors.TextSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Text(
                text = "Grup ini belum punya anggota. Ketuk ikon edit pada grup untuk memilih akun.",
                style = MaterialTheme.typography.bodySmall,
                color = MuseColors.StatusDanger,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
        }

        if (messageSearchQuery.isNotBlank()) {
            Text(
                text = "${visibleMessages.size} pesan ditemukan",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = MuseColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 1.dp)
            )
        }

        // Template tugas + Status tugas di atas, jauh dari composer,
        // agar tidak menekan kolom ketik saat keyboard terbuka.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                onClick = { showInstructionPresets = !showInstructionPresets },
                shape = CircleShape,
                color = if (showInstructionPresets) MuseColors.AccentSoft else MuseColors.SurfaceSoft,
                border = BorderStroke(1.dp, if (showInstructionPresets) MuseColors.Accent else MuseColors.BorderSubtle)
            ) {
                Box(
                    modifier = Modifier
                        .height(RuangNgopiUiMetrics.TASK_BUTTON_HEIGHT_DP.dp)
                        .padding(horizontal = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Template",
                        color = MuseColors.TextPrimary,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
            Surface(
                modifier = Modifier.weight(1f),
                onClick = { showTaskStatus = !showTaskStatus },
                shape = CircleShape,
                color = if (showTaskStatus) MuseColors.AccentSoft else MuseColors.SurfaceSoft,
                border = BorderStroke(1.dp, if (showTaskStatus) MuseColors.Accent else MuseColors.BorderSubtle)
            ) {
                Box(
                    modifier = Modifier
                        .height(RuangNgopiUiMetrics.TASK_BUTTON_HEIGHT_DP.dp)
                        .padding(horizontal = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        room.dispatchStatusButtonText,
                        color = MuseColors.TextPrimary,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
            }
            Surface(
                modifier = Modifier.weight(1f),
                onClick = onOpenTeamWorkspace,
                shape = CircleShape,
                color = MuseColors.AccentSoft,
                border = BorderStroke(1.dp, MuseColors.Accent)
            ) {
                Box(
                    modifier = Modifier
                        .height(RuangNgopiUiMetrics.TASK_BUTTON_HEIGHT_DP.dp)
                        .padding(horizontal = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Papan Kerja",
                        color = MuseColors.AccentText,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
            }
        }


        } // akhir header ringkas saat keyboard terbuka

        // Main content: Setup card OR Live Space messages
        if (!room.config.isConfigured) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = MuseColors.BorderSubtle,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = room.config.safeRoomDisplayName,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MuseColors.TextPrimary
                        )
                        Text(
                            text = "Buat beberapa grup Ruang Ngopi, pilih anggota tiap grup, lalu pilih grup untuk mengaktifkan semua anggotanya. Chat tersimpan lokal tanpa server bersama.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MuseColors.TextSecondary
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MuseColors.SurfaceSoft,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Langkah cepat:",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MuseColors.TextPrimary
                                )
                                Text(
                                    text = "1. Buat grup dan pilih akun anggota.\n2. Pilih grup: semua anggota otomatis disiapkan.\n3. Tag @nama atau ketuk Semua, lalu kirim pesan.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MuseColors.TextSecondary
                                )
                            }
                        }

                        Button(
                            onClick = { room.refreshNow() },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MuseColors.Accent,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("Muat Ulang Ruang", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (room.isLoadingMessages && room.messages.isEmpty()) {
                    item(key = "loading_space") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            WarkopCoffeeLoading(
                                statusText = "Muse lagi ngopi, memuat ${room.config.safeRoomDisplayName}...",
                                size = 96.dp
                            )
                        }
                    }
                } else if (visibleMessages.isEmpty() && messageSearchQuery.isNotBlank()) {
                    item(key = "search_empty") {
                        EditorialCard(
                            shape = RoundedCornerShape(22.dp),
                            containerColor = MuseColors.SurfaceWhite,
                            borderColor = MuseColors.BorderSubtle,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Pesan tidak ditemukan", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MuseColors.TextPrimary)
                                Text("Coba kata kunci lain atau bersihkan pencarian.", style = MaterialTheme.typography.bodySmall, color = MuseColors.TextSecondary)
                            }
                        }
                    }
                } else if (room.messages.isEmpty()) {
                    item(key = "empty_space") {
                        EditorialCard(
                            shape = RoundedCornerShape(22.dp),
                            containerColor = MuseColors.SurfaceWhite,
                            borderColor = MuseColors.BorderSubtle,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "${room.config.safeRoomDisplayName} siap ngopi",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.TextPrimary
                                )
                                Text(
                                    text = "Ruang Ngopi masih kosong. Anggota grup ini sudah disiapkan; ketik @nama atau ketuk Semua lalu kirim pesan.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MuseColors.TextSecondary
                                )
                                if (room.members.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        room.members.forEach { member ->
                                            Surface(
                                                onClick = {
                                                    if (member.hasSavedCookie) {
                                                        room.insertMention(member)
                                                    } else {
                                                        onOpenAccount(member.account)
                                                    }
                                                },
                                                shape = CircleShape,
                                                color = if (member.hasSavedCookie) MuseColors.AccentSoft else MuseColors.SurfaceSoft,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (member.hasSavedCookie) MuseColors.AccentBorder else MuseColors.BorderSubtle
                                                )
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(start = 5.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    AccountAvatar(
                                                        account = member.account,
                                                        size = 22.dp,
                                                        showLiveDot = member.hasSavedCookie
                                                    )
                                                    Text(
                                                        text = if (member.hasSavedCookie) "@${member.mention}" else "${member.account.label} (Login)",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = if (member.hasSavedCookie) MuseColors.AccentText else MuseColors.TextSecondary,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(visibleMessages, key = { it.id }) { msg ->
                        SwipeableReplyMessageItem(
                            message = msg,
                            members = room.members,
                            onSwipeReply = { swipedMsg ->
                                // Tagging only; the account wakes on send.
                                room.startReplyTo(swipedMsg)
                                runCatching { composerFocusRequester.requestFocus() }
                                localError = null
                            },
                            onSwipeTagOnly = { swipedMsg ->
                                room.tagMemberOnlyFromMessage(swipedMsg)
                                runCatching { composerFocusRequester.requestFocus() }
                                localError = null
                            },
                            onDeleteMessage = { targetMsg ->
                                room.deleteMessage(targetMsg)
                            },
                            onResendMessage = { targetMsg ->
                                room.resendMessageToAgents(targetMsg)
                            },
                            onCopyMessage = { targetMsg ->
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("Pesan ${room.config.safeRoomDisplayName}", targetMsg.text)
                                )
                                Toast.makeText(context, "Pesan disalin", Toast.LENGTH_SHORT).show()
                            },
                            onCreateTeamTask = { onCreateTeamTask(it.text) },
                            onCreateTeamDecision = { onCreateTeamDecision(it.text) },
                            onCreateTeamBlocker = { onCreateTeamBlocker(it.text) }
                        )
                    }
                }
            }
        }

        // @ Mention Autocomplete Popup (triggers automatically when typing "@")
        if (mentionSuggestions.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MuseColors.SurfaceWhite,
                border = BorderStroke(1.dp, MuseColors.AccentBorder),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .heightIn(max = 210.dp)
            ) {
                LazyColumn(contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(mentionSuggestions, key = { "suggest_${it.account.id}" }) { member ->
                        val isWarm = member.account.id in warmAccountIds
                        val isSelected = member.account.id in room.selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    room.insertMention(member)
                                    localError = null
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AccountAvatar(account = member.account, size = 34.dp, showLiveDot = isWarm)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = member.account.label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "@${member.mention}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = MuseColors.TextSecondary
                                )
                            }
                            if (isSelected) {
                                Surface(shape = CircleShape, color = MuseColors.AccentSoft) {
                                    Text(
                                        text = "Dipilih",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MuseColors.AccentText,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom composer bar
        Surface(
            color = MuseColors.SurfaceWhite,
            border = BorderStroke(1.dp, MuseColors.BorderSubtle),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = if (compact) 6.dp else 8.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)
            ) {
                // Swipe-to-reply active banner
                val replyTarget = room.replyingTo
                if (replyTarget != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MuseColors.SurfaceSoft,
                        border = BorderStroke(1.dp, MuseColors.AccentBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(30.dp)
                                    .clip(CircleShape)
                                    .background(MuseColors.Accent)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = "Membalas ${replyTarget.sender}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.AccentText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = replyTarget.text.replace('\n', ' ').trim(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MuseColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                onClick = { room.clearReplyTarget() },
                                shape = CircleShape,
                                color = Color.Transparent
                            ) {
                                Box(
                                    modifier = Modifier.size(28.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Batalkan balasan",
                                        tint = MuseColors.TextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 1.8.0 mention chips: prominent @semua + one chip per member.
                // Tap inserts at the cursor (never duplicates); tap again on an
                // active chip removes that mention.
                if (room.members.isNotEmpty()) {
                    val everyoneActive = room.members.isNotEmpty() && room.members.all { draftHasMention(it.mention) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                if (everyoneActive) {
                                    room.members.forEach { removeMentionToken(it.mention) }
                                    room.selectedIds = room.selectedIds - room.members.map { it.account.id }.toSet()
                                } else {
                                    // Semua = tag tiap anggota satu per satu,
                                    // tanpa variabel @semua yang dobel.
                                    room.members.forEach { member ->
                                        if (member.hasSavedCookie) {
                                            room.selectedIds = room.selectedIds + member.account.id
                                            insertMentionAtCursor(member.mention)
                                        }
                                    }
                                }
                            },
                            enabled = !isRecordingVoice,
                            shape = CircleShape,
                            color = if (everyoneActive) MuseColors.Accent else MuseColors.AccentSoft,
                            border = BorderStroke(
                                if (everyoneActive) 2.dp else 1.dp,
                                MuseColors.Accent
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .height(RuangNgopiUiMetrics.MENTION_CHIP_HEIGHT_DP.dp)
                                    .padding(horizontal = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Groups,
                                    contentDescription = null,
                                    tint = if (everyoneActive) Color.White else MuseColors.Accent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    "Semua",
                                    color = if (everyoneActive) Color.White else MuseColors.AccentText,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                                Text(
                                    "${room.members.size} anggota",
                                    color = if (everyoneActive) Color.White else MuseColors.TextSecondary,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp)
                                )
                                if (everyoneActive) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = "Semua anggota ter-tag",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                        room.members.forEach { member ->
                            val active = draftHasMention(member.mention) ||
                                member.account.id in room.selectedIds
                            Surface(
                                onClick = {
                                    if (draftHasMention(member.mention)) {
                                        removeMentionToken(member.mention)
                                        room.selectedIds =
                                            room.selectedIds - member.account.id
                                    } else if (!member.hasSavedCookie) {
                                        onOpenAccount(member.account)
                                    } else {
                                        room.selectedIds =
                                            room.selectedIds + member.account.id
                                        insertMentionAtCursor(member.mention)
                                    }
                                },
                                enabled = !isRecordingVoice,
                                shape = CircleShape,
                                color = if (active) member.account.identityTint else MuseColors.SurfaceSoft,
                                border = BorderStroke(
                                    1.dp,
                                    if (active) member.account.identityColor else MuseColors.BorderSubtle
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .height(RuangNgopiUiMetrics.MENTION_CHIP_HEIGHT_DP.dp)
                                        .padding(start = 5.dp, end = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    AccountAvatar(
                                        account = member.account,
                                        size = 19.dp,
                                        showLiveDot = member.account.id in warmAccountIds
                                    )
                                    Text(
                                        if (member.hasSavedCookie) {
                                            "@${member.mention}"
                                        } else {
                                            "${member.account.label} (login)"
                                        },
                                        color = member.account.identityColor,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (active) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Normal
                                            }
                                        ),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // Indikator rekaman/call saja di composer; tombol Template
                // tugas dan Status tugas sudah pindah ke bagian atas layar.
                if (!compact && (isRecordingVoice || room.callMemberIds.isNotEmpty())) Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isRecordingVoice) {
                        Surface(shape = CircleShape, color = MuseColors.StatusDanger) {
                            Row(
                                modifier = Modifier.padding(
                                    horizontal = 10.dp,
                                    vertical = 7.dp
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    "Voice note → teks lokal",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    } else if (room.callMemberIds.isNotEmpty()) {
                        Surface(shape = CircleShape, color = MuseColors.Accent) {
                            Row(
                                modifier = Modifier.padding(
                                    horizontal = 10.dp,
                                    vertical = 7.dp
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.RecordVoiceOver,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    "Call ${callElapsedSeconds / 60}:" +
                                        "%02d".format(callElapsedSeconds % 60),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }
                }

                if (!compact && showInstructionPresets) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            GroupInstructionPreset.entries.forEach { preset ->
                                val icon = when (preset) {
                                    GroupInstructionPreset.RISET -> Icons.Rounded.Search
                                    GroupInstructionPreset.PRODUKSI -> Icons.Rounded.Movie
                                    GroupInstructionPreset.REVIEW -> Icons.Rounded.RateReview
                                    GroupInstructionPreset.UPLOAD -> Icons.Rounded.CloudUpload
                                }
                                Surface(
                                    onClick = {
                                        insertTextAtCursor(preset.template)
                                        showInstructionPresets = false
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = MuseColors.SurfaceSoft,
                                    border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(
                                            horizontal = 11.dp,
                                            vertical = 8.dp
                                        ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            icon,
                                            contentDescription = null,
                                            tint = MuseColors.Accent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Column {
                                            Text(
                                                preset.label,
                                                color = MuseColors.TextPrimary,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = FontWeight.Bold
                                                )
                                            )
                                            Text(
                                                preset.hint,
                                                color = MuseColors.TextSecondary,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontSize = 10.sp
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            "Template disisipkan di posisi kursor. Tag @nama atau ketuk Semua dulu, lalu isi bagian [dalam kurung].",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MuseColors.TextSecondary
                        )
                    }
                }

                if (!compact && showTaskStatus && room.members.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MuseColors.SurfaceSoft,
                        border = BorderStroke(1.dp, MuseColors.BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "Status tugas per akun",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MuseColors.TextPrimary
                            )
                            room.members.forEach { member ->
                                val backendTask = room.accountTaskStatuses[member.account.id]
                                val realStatus = when {
                                    backendTask != null -> when (backendTask.phase) {
                                        AccountTaskPhase.WAITING -> GroupTaskStatus.WAITING
                                        AccountTaskPhase.WAKING -> GroupTaskStatus.WAKING
                                        AccountTaskPhase.TYPING -> GroupTaskStatus.TYPING
                                        AccountTaskPhase.SENT -> GroupTaskStatus.SENT
                                        AccountTaskPhase.REPLYING -> GroupTaskStatus.REPLYING
                                        AccountTaskPhase.FAILED -> GroupTaskStatus.FAILED
                                    }
                                    member.account.id in room.activeDispatchAccountIds ->
                                        GroupTaskStatus.WORKING
                                    member.account.id in room.callMemberIds ->
                                        GroupTaskStatus.IN_CALL
                                    member.account.id in room.selectedIds ||
                                        draftHasMention(member.mention) ||
                                        draftHasMention("semua") ->
                                        GroupTaskStatus.SELECTED
                                    else -> null
                                }
                                val shownStatus = realStatus
                                    ?: taskStatusOverrides[member.account.id]
                                    ?: GroupTaskStatus.IDLE
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AccountAvatar(
                                        account = member.account,
                                        size = 24.dp,
                                        showLiveDot =
                                            member.account.id in warmAccountIds
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            member.account.label,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = MuseColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            backendTask?.detail?.takeIf { it.isNotBlank() }
                                                ?: room.memberWakeStatuses[member.account.id]
                                                ?: when {
                                                    !member.hasSavedCookie -> "Belum login"
                                                    member.account.id in warmAccountIds -> "Siap"
                                                    else -> "Tidur"
                                                },
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontSize = 10.sp
                                            ),
                                            color = MuseColors.TextSecondary,
                                            maxLines = 1
                                        )
                                    }
                                    Surface(
                                        onClick = {
                                            // Local marker hook: cycles only when
                                            // no real dispatch/call state is live.
                                            if (realStatus == null) {
                                                val next = when (
                                                    taskStatusOverrides[member.account.id]
                                                ) {
                                                    null, GroupTaskStatus.IDLE ->
                                                        GroupTaskStatus.WAITING
                                                    GroupTaskStatus.WAITING ->
                                                        GroupTaskStatus.DONE
                                                    GroupTaskStatus.DONE ->
                                                        GroupTaskStatus.FAILED
                                                    else -> GroupTaskStatus.IDLE
                                                }
                                                taskStatusOverrides =
                                                    taskStatusOverrides +
                                                        (member.account.id to next)
                                            }
                                        },
                                        shape = CircleShape,
                                        color = when (shownStatus) {
                                            GroupTaskStatus.WORKING,
                                            GroupTaskStatus.WAKING,
                                            GroupTaskStatus.TYPING,
                                            GroupTaskStatus.SENT,
                                            GroupTaskStatus.REPLYING,
                                            GroupTaskStatus.IN_CALL -> MuseColors.Accent
                                            GroupTaskStatus.DONE -> MuseColors.AccentSoft
                                            GroupTaskStatus.FAILED ->
                                                MuseColors.StatusDanger.copy(alpha = 0.14f)
                                            else -> MuseColors.SurfaceWhite
                                        },
                                        border = BorderStroke(
                                            1.dp,
                                            MuseColors.BorderSubtle
                                        )
                                    ) {
                                        Text(
                                            shownStatus.label,
                                            color = when (shownStatus) {
                                                GroupTaskStatus.WORKING,
                                                GroupTaskStatus.WAKING,
                                                GroupTaskStatus.TYPING,
                                                GroupTaskStatus.SENT,
                                                GroupTaskStatus.REPLYING,
                                                GroupTaskStatus.IN_CALL -> Color.White
                                                GroupTaskStatus.FAILED ->
                                                    MuseColors.StatusDanger
                                                else -> MuseColors.TextPrimary
                                            },
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Bold
                                            ),
                                            modifier = Modifier.padding(
                                                horizontal = 10.dp,
                                                vertical = 5.dp
                                            )
                                        )
                                    }
                                }
                            }
                            if (room.ecoModeLabel.isNotBlank()) {
                                Text(
                                    room.ecoModeLabel,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                    color = MuseColors.TextSecondary
                                )
                            }
                            Text(
                                "Shortcut grup di layar utama",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MuseColors.AccentText,
                                modifier = Modifier
                                    .clickable {
                                        runCatching {
                                            val shortcutManager =
                                                context.getSystemService(
                                                    android.content.pm.ShortcutManager::class.java
                                                )
                                            if (shortcutManager != null &&
                                                shortcutManager.isRequestPinShortcutSupported
                                            ) {
                                                val intent = android.content.Intent(
                                                    context,
                                                    com.museai.container.MainActivity::class.java
                                                ).apply {
                                                    action = android.content.Intent.ACTION_VIEW
                                                    putExtra("open_group_room", true)
                                                }
                                                val info = android.content.pm.ShortcutInfo
                                                    .Builder(context, "ruang-ngopi")
                                                    .setShortLabel(
                                                        room.config.safeRoomDisplayName.take(20)
                                                    )
                                                    .setLongLabel(
                                                        "Buka Ruang Ngopi " +
                                                            room.config.safeRoomDisplayName
                                                    )
                                                    .setIcon(
                                                        android.graphics.drawable.Icon
                                                            .createWithResource(
                                                                context,
                                                                context.applicationInfo.icon
                                                            )
                                                    )
                                                    .setIntent(intent)
                                                    .build()
                                                shortcutManager.requestPinShortcut(info, null)
                                            }
                                        }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                            Text(
                                "Grup ini Ruang Ngopi lokal di HP, bukan Muse Network resmi. Muse Network hanya lewat aplikasi Muse.",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                color = MuseColors.TextSecondary
                            )
                            Text(
                                "Status mengikuti proses nyata per akun, termasuk alasan gagal. Ketuk label hanya untuk penanda lokal saat akun siaga.",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                color = MuseColors.TextSecondary
                            )
                        }
                    }
                }

                // Selected Muse account chips (clearly show selected account names)
                if (!compact && (selectedMembers.isNotEmpty() || draftHasMention("semua"))) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Ke:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MuseColors.TextMuted
                        )
                        if (draftHasMention("semua")) {
                            Surface(
                                onClick = { removeMentionToken("semua") },
                                shape = CircleShape,
                                color = MuseColors.Accent
                            ) {
                                Row(
                                    modifier = Modifier.padding(
                                        start = 10.dp,
                                        end = 7.dp,
                                        top = 5.dp,
                                        bottom = 5.dp
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        "Semua (${room.members.size})",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Hapus tag semua anggota",
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                        selectedMembers.forEach { member ->
                            SelectedRecipientChip(
                                member = member,
                                onRemove = { room.removeSelectedMember(member) }
                            )
                        }
                    }
                }

                // Voice call: only the selected (tagged) accounts take part.
                if (room.callMemberIds.isNotEmpty() || (!compact && selectedMembers.isNotEmpty())) {
                    val callActive = room.callMemberIds.isNotEmpty()
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (callActive) MuseColors.AccentSoft else MuseColors.SurfaceSoft,
                        border = BorderStroke(1.dp, MuseColors.AccentBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (callActive) Icons.Rounded.Call else Icons.Rounded.CallEnd,
                                contentDescription = null,
                                tint = MuseColors.Accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (callActive) {
                                        val names = room.members
                                            .filter { it.account.id in room.callMemberIds }
                                            .joinToString(", ") { it.account.label }
                                        "Call aktif ${callElapsedSeconds / 60}:" +
                                            "%02d".format(callElapsedSeconds % 60) +
                                            if (names.isNotBlank()) " • $names" else ""
                                    } else {
                                        "Call suara dengan akun terpilih (${selectedMembers.size})"
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MuseColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (callActive) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                isRecordingVoice -> Icons.Rounded.Mic
                                                room.activeDispatchAccountIds.isNotEmpty() ->
                                                    Icons.Rounded.VolumeUp
                                                else -> Icons.Rounded.GraphicEq
                                            },
                                            contentDescription = null,
                                            tint = MuseColors.Accent,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = when {
                                                isRecordingVoice -> "Kamu bicara..."
                                                room.activeDispatchAccountIds.isNotEmpty() ->
                                                    "Muse menjawab, jawaban dibacakan"
                                                else -> "Ketuk mic, bicara, lalu Stop"
                                            },
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontSize = 11.sp
                                            ),
                                            color = MuseColors.TextSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            Text(
                                text = if (callActive) "Akhiri" else "Mulai Call",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (callActive) MuseColors.StatusDanger else MuseColors.Accent,
                                modifier = Modifier
                                    .clickable {
                                        if (callActive) {
                                            room.endCall()
                                        } else {
                                            room.startCall(selectedMembers)
                                            // Explicit call: wake only its participants.
                                            selectedMembers.forEach { onWakeAccount(it.account) }
                                        }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                val activeStatus = room.dispatchStatus
                if (!activeStatus.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MuseColors.AccentSoft,
                        border = BorderStroke(1.dp, MuseColors.AccentBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WarkopCoffeeLoading(
                                statusText = activeStatus,
                                size = 30.dp,
                                compact = true
                            )
                            Text(
                                text = activeStatus,
                                style = MaterialTheme.typography.labelMedium,
                                color = MuseColors.AccentText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (room.dispatchPaused) {
                                    "Lanjutkan"
                                } else {
                                    "Jeda Semua"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MuseColors.AccentText,
                                modifier = Modifier
                                    .clickable {
                                        room.setDispatchPaused(
                                            !room.dispatchPaused
                                        )
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                            Text(
                                text = "Batal",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MuseColors.StatusDanger,
                                modifier = Modifier
                                    .clickable { room.cancelDispatch() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Live microphone recording OR Whisper transcription status bar
                if (isRecordingVoice) {
                    val mm = recordingSeconds / 60
                    val ss = recordingSeconds % 60
                    val timerText = String.format(Locale.US, "%d:%02d", mm, ss)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MuseColors.StatusDanger.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, MuseColors.StatusDanger.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val pulseTransition = rememberInfiniteTransition(
                                label = "voice_pulse"
                            )
                            val pulseAlpha by pulseTransition.animateFloat(
                                initialValue = 0.35f,
                                targetValue = 1f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(durationMillis = 520),
                                    repeatMode = RepeatMode.Reverse
                                ),
                                label = "voice_pulse_alpha"
                            )
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .alpha(pulseAlpha)
                                    .clip(CircleShape)
                                    .background(MuseColors.StatusDanger)
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                listOf(7, 13, 18, 11, 15).forEachIndexed { index, heightDp ->
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(
                                                (heightDp *
                                                    (0.55f + 0.45f * pulseAlpha) *
                                                    if (index % 2 == 0) 1f else 0.8f).dp
                                            )
                                            .clip(CircleShape)
                                            .background(MuseColors.StatusDanger)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Voice note  $timerText  •  ketuk Stop untuk selesai",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MuseColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = partialTranscript.ifBlank {
                                        "Mendengarkan... transkrip lokal di perangkat"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 11.sp
                                    ),
                                    color = MuseColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Batal",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MuseColors.StatusDanger,
                                modifier = Modifier
                                    .clickable { cancelVoiceCapture() }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Pending local file attachment chips
                if (room.pendingAttachments.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        room.pendingAttachments.forEach { file ->
                            PendingAttachmentChip(
                                attachment = file,
                                onRemove = { room.removeAttachment(file.id) }
                            )
                        }
                    }
                }

                val shownError = localError ?: room.errorMessage
                if (!shownError.isNullOrBlank()) {
                    Text(
                        text = shownError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MuseColors.StatusDanger
                    )
                }

                val canSendNow = (room.hasMessageBodyText() || room.pendingAttachments.isNotEmpty()) &&
                    !isRecordingVoice

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        onClick = {
                            runCatching { attachFilesLauncher.launch(arrayOf("*/*")) }
                                .onFailure { localError = "Tidak bisa membuka pemilih file." }
                        },
                        enabled = !room.isSending && !isRecordingVoice,
                        shape = RoundedCornerShape(14.dp),
                        color = if (room.pendingAttachments.isNotEmpty()) MuseColors.Accent else MuseColors.AccentSoft,
                        border = BorderStroke(1.dp, MuseColors.BorderStrong),
                        modifier = Modifier
                            .width(RuangNgopiUiMetrics.COMPOSER_ACTION_DP.dp)
                            .height(RuangNgopiComposerLayout.MIN_HEIGHT_DP.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.AttachFile,
                                contentDescription = "Lampirkan file",
                                tint = if (room.pendingAttachments.isNotEmpty()) Color.White else MuseColors.Accent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = draftFieldValue,
                        onValueChange = { value ->
                            draftFieldValue = value
                            room.draft = value.text
                            localError = null
                        },
                        placeholder = {
                            Text(
                                text = "Ketik @akun atau pesan...",
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                color = MuseColors.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 19.sp
                        ),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MuseColors.Accent,
                            unfocusedBorderColor = MuseColors.BorderStrong,
                            focusedContainerColor = MuseColors.SurfaceSoft,
                            unfocusedContainerColor = MuseColors.SurfaceSoft,
                            focusedTextColor = MuseColors.TextPrimary,
                            unfocusedTextColor = MuseColors.TextPrimary,
                            cursorColor = MuseColors.Accent
                        ),
                        minLines = RuangNgopiComposerLayout.MIN_LINES,
                        maxLines = RuangNgopiComposerLayout.MAX_LINES,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(
                                min = RuangNgopiComposerLayout.MIN_HEIGHT_DP.dp,
                                max = RuangNgopiComposerLayout.MAX_HEIGHT_DP.dp
                            )
                            .focusRequester(composerFocusRequester)
                            .onFocusChanged { composerFocused = it.isFocused }
                    )

                    Surface(
                        onClick = {
                            when {
                                isRecordingVoice -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    stopAndTranscribeVoice()
                                }
                                canSendNow -> {
                                    if (room.config.isConfigured) {
                                        localError = room.send(context)
                                        runCatching { composerFocusRequester.requestFocus() }
                                    } else {
                                        room.refreshNow()
                                    }
                                }
                                else -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val hasPerm = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasPerm) {
                                        startVoiceCapture()
                                    } else {
                                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            }
                        },
                        enabled = !room.isSending,
                        shape = RoundedCornerShape(14.dp),
                        color = if (isRecordingVoice) MuseColors.StatusDanger else MuseColors.Accent,
                        modifier = Modifier
                            .width(RuangNgopiUiMetrics.COMPOSER_SEND_DP.dp)
                            .height(RuangNgopiComposerLayout.MIN_HEIGHT_DP.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (room.isSending) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(
                                    imageVector = when {
                                        isRecordingVoice -> Icons.Rounded.Stop
                                        canSendNow -> Icons.AutoMirrored.Rounded.Send
                                        else -> Icons.Rounded.Mic
                                    },
                                    contentDescription = when {
                                        isRecordingVoice -> "Hentikan rekaman dan transkrip"
                                        canSendNow -> "Kirim pesan ke Space"
                                        else -> "Rekam suara ke teks"
                                    },
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    } // BoxWithConstraints

    if (showGroupEditorDialog) {
        AlertDialog(
            onDismissRequest = { showGroupEditorDialog = false },
            containerColor = MuseColors.SurfaceWhite,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    if (editingGroupId == null) "Buat grup Ruang Ngopi" else "Edit grup",
                    color = MuseColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = groupEditorName,
                        onValueChange = {
                            groupEditorName = it.take(MAX_ROOM_DISPLAY_NAME_LENGTH + 10)
                            groupEditorError = null
                        },
                        label = { Text("Nama grup") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Warna grup", style = MaterialTheme.typography.labelLarge, color = MuseColors.TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AccentPreset.entries.forEach { preset ->
                            Surface(
                                onClick = { groupEditorAccentId = preset.id },
                                shape = CircleShape,
                                color = preset.color,
                                border = BorderStroke(
                                    if (groupEditorAccentId == preset.id) 3.dp else 1.dp,
                                    if (groupEditorAccentId == preset.id) MuseColors.TextPrimary else MuseColors.BorderSubtle
                                ),
                                modifier = Modifier.size(34.dp)
                            ) {
                                if (groupEditorAccentId == preset.id) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.Check, contentDescription = preset.label, tint = Color.White, modifier = Modifier.size(17.dp))
                                    }
                                }
                            }
                        }
                    }
                    Text("Ikon grup", style = MaterialTheme.typography.labelLarge, color = MuseColors.TextPrimary)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "coffee" to "Ngopi",
                            "groups" to "Diskusi",
                            "work" to "Kerja",
                            "face" to "Santai",
                            "bolt" to "Cepat",
                            "headphones" to "Audio",
                            "code" to "Kode"
                        ).forEach { (iconId, label) ->
                            val selected = groupEditorIconId == iconId
                            Surface(
                                onClick = { groupEditorIconId = iconId },
                                shape = CircleShape,
                                color = if (selected) MuseColors.AccentSoft else MuseColors.SurfaceSoft,
                                border = BorderStroke(1.dp, if (selected) MuseColors.Accent else MuseColors.BorderSubtle)
                            ) {
                                Text(
                                    label,
                                    color = if (selected) MuseColors.AccentText else MuseColors.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Text(
                        "Pilih anggota (${groupEditorMemberIds.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MuseColors.TextPrimary
                    )
                    if (room.allMembers.isEmpty()) {
                        Text(
                            "Belum ada akun. Tambahkan akun dulu di tab Akun.",
                            color = MuseColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    room.allMembers.forEach { member ->
                        val checked = member.account.id in groupEditorMemberIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    groupEditorMemberIds = if (checked) {
                                        groupEditorMemberIds - member.account.id
                                    } else {
                                        groupEditorMemberIds + member.account.id
                                    }
                                    groupEditorError = null
                                }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    groupEditorMemberIds = if (isChecked) {
                                        groupEditorMemberIds + member.account.id
                                    } else {
                                        groupEditorMemberIds - member.account.id
                                    }
                                    groupEditorError = null
                                }
                            )
                            AccountAvatar(account = member.account, size = 32.dp, showLiveDot = member.hasSavedCookie)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(member.account.label, color = MuseColors.TextPrimary, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text(
                                    if (member.hasSavedCookie) "@${member.mention} • sudah login" else "@${member.mention} • belum login",
                                    color = MuseColors.TextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    if (!groupEditorError.isNullOrBlank()) {
                        Text(groupEditorError!!, color = MuseColors.StatusDanger, style = MaterialTheme.typography.bodySmall)
                    }
                    if (editingGroupId != null && room.groups.size > 1) {
                        Text(
                            "Hapus grup ini",
                            color = MuseColors.StatusDanger,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable {
                                    room.deleteGroup(editingGroupId!!)
                                        .onSuccess {
                                            showGroupEditorDialog = false
                                            Toast.makeText(context, "Grup dihapus", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure { groupEditorError = it.message }
                                }
                                .padding(vertical = 6.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (groupEditorMemberIds.isEmpty()) {
                            groupEditorError = "Pilih minimal satu akun anggota."
                            return@Button
                        }
                        val result = if (editingGroupId == null) {
                            room.createGroup(
                                groupEditorName,
                                groupEditorMemberIds.toList(),
                                groupEditorAccentId,
                                groupEditorIconId
                            )
                        } else {
                            room.updateGroup(
                                editingGroupId!!,
                                groupEditorName,
                                groupEditorMemberIds.toList(),
                                groupEditorAccentId,
                                groupEditorIconId
                            )
                        }
                        result.onSuccess {
                            showGroupEditorDialog = false
                            Toast.makeText(context, "Grup $it aktif", Toast.LENGTH_SHORT).show()
                        }.onFailure { groupEditorError = it.message }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = MuseColors.Accent, contentColor = Color.White)
                ) { Text("Simpan & Aktifkan") }
            },
            dismissButton = {
                Surface(onClick = { showGroupEditorDialog = false }, shape = CircleShape, color = MuseColors.SurfaceSoft) {
                    Text("Batal", color = MuseColors.TextPrimary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
                }
            }
        )
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            containerColor = MuseColors.SurfaceWhite,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Bersihkan riwayat?", color = MuseColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Semua pesan lokal di ${room.config.safeRoomDisplayName} akan dihapus dari perangkat ini. Ekspor backup dulu bila masih diperlukan.",
                    color = MuseColors.TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearHistoryDialog = false
                        room.clearHistory()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = MuseColors.StatusDanger, contentColor = Color.White)
                ) { Text("Bersihkan") }
            },
            dismissButton = {
                Surface(onClick = { showClearHistoryDialog = false }, shape = CircleShape, color = MuseColors.SurfaceSoft) {
                    Text("Batal", color = MuseColors.TextPrimary, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
                }
            }
        )
    }

    if (showRenameRoomDialog) {
        AlertDialog(
            onDismissRequest = { showRenameRoomDialog = false },
            title = { Text("Ganti nama grup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = roomNameDraft,
                        onValueChange = {
                            roomNameDraft = it.take(MAX_ROOM_DISPLAY_NAME_LENGTH + 10)
                            roomNameError = null
                        },
                        label = { Text("Nama grup") },
                        supportingText = {
                            Text(
                                roomNameError
                                    ?: "Maksimal $MAX_ROOM_DISPLAY_NAME_LENGTH karakter. Riwayat pesan tidak berubah."
                            )
                        },
                        isError = roomNameError != null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        room.renameRoom(roomNameDraft)
                            .onSuccess {
                                showRenameRoomDialog = false
                                Toast.makeText(context, "Nama grup diganti jadi $it", Toast.LENGTH_SHORT).show()
                            }
                            .onFailure { roomNameError = it.message }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MuseColors.Accent,
                        contentColor = Color.White
                    )
                ) { Text("Simpan") }
            },
            dismissButton = {
                Row {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            room.resetRoomName()
                                .onSuccess {
                                    roomNameDraft = DEFAULT_ROOM_DISPLAY_NAME
                                    showRenameRoomDialog = false
                                    Toast.makeText(context, "Nama grup direset", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { roomNameError = it.message }
                        }
                    ) { Text("Reset") }
                    androidx.compose.material3.TextButton(
                        onClick = { showRenameRoomDialog = false }
                    ) { Text("Batal") }
                }
            }
        )
    }
}

@Composable
private fun PendingAttachmentChip(
    attachment: PendingGroupAttachment,
    onRemove: () -> Unit
) {
    val isImage = attachment.mimeType.startsWith("image/", ignoreCase = true)
    val sizeText = formatAttachmentSize(attachment.sizeBytes)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MuseColors.SurfaceSoft,
        border = BorderStroke(1.dp, MuseColors.AccentBorder)
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (isImage) Icons.Rounded.Image else Icons.Rounded.InsertDriveFile,
                contentDescription = null,
                tint = MuseColors.Accent,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = if (sizeText.isNotEmpty()) "${attachment.fileName} ($sizeText)" else attachment.fileName,
                style = MaterialTheme.typography.labelMedium,
                color = MuseColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 170.dp)
            )
            Surface(
                onClick = onRemove,
                shape = CircleShape,
                color = Color.Transparent
            ) {
                Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Hapus lampiran",
                        tint = MuseColors.TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SwipeableReplyMessageItem(
    message: SpaceMessage,
    members: List<RoomMember>,
    onSwipeReply: (SpaceMessage) -> Unit,
    onSwipeTagOnly: (SpaceMessage) -> Unit,
    onDeleteMessage: (SpaceMessage) -> Unit,
    onResendMessage: (SpaceMessage) -> Unit,
    onCopyMessage: (SpaceMessage) -> Unit,
    onCreateTeamTask: (SpaceMessage) -> Unit = {},
    onCreateTeamDecision: (SpaceMessage) -> Unit = {},
    onCreateTeamBlocker: (SpaceMessage) -> Unit = {}
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val maxDragPx = with(density) { 78.dp.toPx() }
    val triggerPx = with(density) { 48.dp.toPx() }
    val offsetX = remember(message.id) { Animatable(0f) }
    var hapticTriggered by remember(message.id) { mutableStateOf(false) }

    val leftProgress = ((-offsetX.value) / triggerPx).coerceIn(0f, 1f)
    val rightProgress = ((offsetX.value) / triggerPx).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(message.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val current = offsetX.value
                        hapticTriggered = false
                        when {
                            -current >= triggerPx -> onSwipeReply(message)
                            current >= triggerPx -> onSwipeTagOnly(message)
                        }
                        scope.launch {
                            offsetX.animateTo(0f, animationSpec = spring(dampingRatio = 0.78f, stiffness = 500f))
                        }
                    },
                    onDragCancel = {
                        hapticTriggered = false
                        scope.launch {
                            offsetX.animateTo(0f, animationSpec = spring(dampingRatio = 0.78f, stiffness = 500f))
                        }
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        val next = (offsetX.value + dragAmount).coerceIn(-maxDragPx, maxDragPx)
                        scope.launch { offsetX.snapTo(next) }
                        val absNext = kotlin.math.abs(next)
                        if (!hapticTriggered && absNext >= triggerPx) {
                            hapticTriggered = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        } else if (hapticTriggered && absNext < triggerPx * 0.7f) {
                            hapticTriggered = false
                        }
                    }
                )
            }
    ) {
        // Right swipe indicator: tag name only (@)
        if (rightProgress > 0.05f) {
            Surface(
                shape = CircleShape,
                color = if (rightProgress >= 1f) MuseColors.Accent else MuseColors.AccentSoft,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .size(34.dp)
                    .alpha(rightProgress)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.AlternateEmail,
                        contentDescription = "Tag nama akun",
                        tint = if (rightProgress >= 1f) Color.White else MuseColors.Accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Left swipe indicator: quote reply
        if (leftProgress > 0.05f) {
            Surface(
                shape = CircleShape,
                color = if (leftProgress >= 1f) MuseColors.Accent else MuseColors.AccentSoft,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .size(34.dp)
                    .alpha(leftProgress)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = "Balas pesan ini",
                        tint = if (leftProgress >= 1f) Color.White else MuseColors.Accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
        ) {
            SpaceMessageBubble(
                message = message,
                members = members,
                onReplyClick = { onSwipeReply(message) },
                onDeleteClick = { onDeleteMessage(message) },
                onResendClick = if (message.role != "agent") ({ onResendMessage(message) }) else null,
                onCopyClick = { onCopyMessage(message) },
                onCreateTeamTask = { onCreateTeamTask(message) },
                onCreateTeamDecision = { onCreateTeamDecision(message) },
                onCreateTeamBlocker = { onCreateTeamBlocker(message) }
            )
        }
    }
}

@Composable
private fun SpaceMessageBubble(
    message: SpaceMessage,
    members: List<RoomMember>,
    onReplyClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onResendClick: (() -> Unit)? = null,
    onCopyClick: () -> Unit = {},
    onCreateTeamTask: () -> Unit = {},
    onCreateTeamDecision: () -> Unit = {},
    onCreateTeamBlocker: () -> Unit = {}
) {
    var menuExpanded by remember(message.id) { mutableStateOf(false) }
    val isUser = message.role != "agent"
    val matchedAccount = remember(members, message.sender) {
        members.firstOrNull {
            it.account.label.equals(message.sender, ignoreCase = true) ||
                it.mention.equals(message.sender, ignoreCase = true)
        }?.account
    }
    val timeText = remember(message.createdAt) {
        if (message.createdAt > 0L) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.createdAt))
        } else {
            ""
        }
    }

    if (isUser) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF1E1D1B),
            border = BorderStroke(1.dp, Color(0xFF2E2C28)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = message.sender,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFD6D2C9),
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (timeText.isNotEmpty()) {
                            Text(
                                text = timeText,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                color = Color(0xFFA6A198)
                            )
                        }
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable { menuExpanded = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Aksi pesan",
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            MessageActionDropdown(
                                expanded = menuExpanded,
                                onDismiss = { menuExpanded = false },
                                onReply = {
                                    menuExpanded = false
                                    onReplyClick()
                                },
                                onResend = onResendClick?.let { resend ->
                                    {
                                        menuExpanded = false
                                        resend()
                                    }
                                },
                                onCopy = {
                                    menuExpanded = false
                                    onCopyClick()
                                },
                                onDelete = {
                                    menuExpanded = false
                                    onDeleteClick()
                                },
                                onCreateTeamTask = {
                                    menuExpanded = false
                                    onCreateTeamTask()
                                },
                                onCreateTeamDecision = {
                                    menuExpanded = false
                                    onCreateTeamDecision()
                                },
                                onCreateTeamBlocker = {
                                    menuExpanded = false
                                    onCreateTeamBlocker()
                                }
                            )
                        }
                    }
                }
                SelectionContainer {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        ),
                        color = Color.White
                    )
                }
            }
        }
    } else {
        EditorialCard(
            shape = RoundedCornerShape(16.dp),
            containerColor = matchedAccount?.identityTint ?: MuseColors.SurfaceWhite,
            borderColor = matchedAccount?.identityColor ?: MuseColors.BorderSubtle,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (matchedAccount != null) {
                        AccountAvatar(account = matchedAccount, size = 26.dp)
                    } else {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(MuseColors.AccentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = message.sender.take(1).uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MuseColors.AccentText
                            )
                        }
                    }
                    Text(
                        text = message.sender,
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                        color = matchedAccount?.identityColor ?: MuseColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (timeText.isNotEmpty()) {
                            Text(
                                text = timeText,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                color = MuseColors.TextMuted
                            )
                        }
                        Box {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable { menuExpanded = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Aksi pesan",
                                    tint = MuseColors.TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            MessageActionDropdown(
                                expanded = menuExpanded,
                                onDismiss = { menuExpanded = false },
                                onReply = {
                                    menuExpanded = false
                                    onReplyClick()
                                },
                                onResend = onResendClick?.let { resend ->
                                    {
                                        menuExpanded = false
                                        resend()
                                    }
                                },
                                onCopy = {
                                    menuExpanded = false
                                    onCopyClick()
                                },
                                onDelete = {
                                    menuExpanded = false
                                    onDeleteClick()
                                },
                                onCreateTeamTask = {
                                    menuExpanded = false
                                    onCreateTeamTask()
                                },
                                onCreateTeamDecision = {
                                    menuExpanded = false
                                    onCreateTeamDecision()
                                },
                                onCreateTeamBlocker = {
                                    menuExpanded = false
                                    onCreateTeamBlocker()
                                }
                            )
                        }
                    }
                }
                SelectionContainer {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        ),
                        color = MuseColors.TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageActionDropdown(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onReply: () -> Unit,
    onResend: (() -> Unit)? = null,
    onCopy: () -> Unit = {},
    onDelete: () -> Unit,
    onCreateTeamTask: () -> Unit = {},
    onCreateTeamDecision: () -> Unit = {},
    onCreateTeamBlocker: () -> Unit = {}
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MuseColors.SurfaceWhite
    ) {
        DropdownMenuItem(
            text = { Text("Balas", color = MuseColors.TextPrimary) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Reply,
                    contentDescription = null,
                    tint = MuseColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
            },
            onClick = onReply
        )
        if (onResend != null) {
            DropdownMenuItem(
                text = { Text("Kirim ulang ke Muse", color = MuseColors.TextPrimary) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Replay,
                        contentDescription = null,
                        tint = MuseColors.Accent,
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = onResend
            )
        }
        DropdownMenuItem(
            text = { Text("Salin pesan", color = MuseColors.TextPrimary) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    tint = MuseColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
            },
            onClick = onCopy
        )
        DropdownMenuItem(
            text = { Text("Jadikan tugas Papan Kerja", color = MuseColors.TextPrimary) },
            onClick = onCreateTeamTask
        )
        DropdownMenuItem(
            text = { Text("Jadikan keputusan", color = MuseColors.TextPrimary) },
            onClick = onCreateTeamDecision
        )
        DropdownMenuItem(
            text = { Text("Tandai blocker", color = MuseColors.TextPrimary) },
            onClick = onCreateTeamBlocker
        )
        DropdownMenuItem(
            text = { Text("Hapus", color = MuseColors.StatusDanger) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = MuseColors.StatusDanger,
                    modifier = Modifier.size(18.dp)
                )
            },
            onClick = onDelete
        )
    }
}

@Composable
private fun SelectedRecipientChip(
    member: RoomMember,
    onRemove: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = MuseColors.AccentSoft,
        border = BorderStroke(1.dp, MuseColors.AccentBorder)
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onRemove)
                .padding(start = 5.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            AccountAvatar(account = member.account, size = 20.dp)
            Text(
                text = member.account.label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MuseColors.AccentText,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Hapus ${member.account.label}",
                tint = MuseColors.AccentText,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}
