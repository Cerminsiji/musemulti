package com.museai.container

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** A saved push-to-talk voice note (app-private storage only). */
internal data class VoiceNote(
    val file: File,
    val accountId: String,
    val createdAtEpochMs: Long,
    val durationMs: Long,
    val sizeBytes: Long,
    val mimeType: String = "audio/mp4"
)

/** Per-account TTS voice. Null fields fall back to the account default. */
internal data class AccountVoiceProfile(
    val pitch: Float? = null,
    val speechRate: Float? = null,
    val localeTag: String? = null
)

internal enum class PushToTalkState { IDLE, RECORDING, STOPPING, ERROR }

/**
 * Local voice for Muse Space calls and voice notes (1.8.0).
 *
 * - TTS is per account: each account gets a stable pitch/rate (explicit
 *   [AccountVoiceProfile] or a deterministic default from its id), and
 *   [speakingAccountId] drives the speaking indicator in the UI.
 * - Push-to-talk records a short AAC voice note into app-private storage
 *   (`filesDir/voice_notes/<account>/`) while the app is in the
 *   foreground. There is deliberately NO foreground microphone service:
 *   the UI must call [handleAppBackground] when the app leaves the
 *   foreground, which finalizes/discards the take instead of recording
 *   in the background.
 * - Nothing is sent to a speech server by this class.
 */
internal class VoiceCallManager(context: Context) {
    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    // ------------------------------------------------------------- TTS

    @Volatile
    private var ttsReady = false

    @Volatile
    private var ttsFailed = false

    /** Latest utterance requested before the engine finished starting. */
    private var pendingSpeak: Pair<String, String>? = null

    private val voiceProfiles = ConcurrentHashMap<String, AccountVoiceProfile>()
    private val utteranceAccounts = ConcurrentHashMap<String, String>()
    private val utteranceSeq = AtomicLong(0L)

    private val _speakingAccountId = MutableStateFlow<String?>(null)

    /** Account whose reply is currently being read aloud, or null. */
    val speakingAccountId: StateFlow<String?> = _speakingAccountId.asStateFlow()

    val isSpeaking: Boolean
        get() = _speakingAccountId.value != null

    /** Optional UI hook mirroring [speakingAccountId] for non-flow callers. */
    @Volatile
    var onSpeakingAccountChanged: ((String?) -> Unit)? = null

    private val audioManager: AudioManager? =
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null

    // 1.9.14: TTS is created lazily on first speak(), never during app
    // startup. A broken/absent speech engine must not force-close the
    // account UI before it is even shown.
    @Volatile
    private var tts: TextToSpeech? = null

    private fun ensureTts(): TextToSpeech? {
        tts?.let { return it }
        if (ttsFailed) return null
        return synchronized(lock) {
            tts?.let { return@synchronized it }
            if (ttsFailed) return@synchronized null
            val created = runCatching {
                TextToSpeech(appContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        runCatching { applyLocaleLocked(null) }
                        ttsReady = true
                        val pending = synchronized(lock) {
                            val p = pendingSpeak
                            pendingSpeak = null
                            p
                        }
                        if (pending != null) speak(pending.first, pending.second)
                    } else {
                        ttsFailed = true
                        synchronized(lock) { pendingSpeak = null }
                    }
                }.apply {
                    setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            val accountId = utteranceId?.let { utteranceAccounts[it] } ?: return
                            setSpeakingAccount(accountId)
                        }
                        override fun onDone(utteranceId: String?) = onUtteranceFinished(utteranceId)
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) = onUtteranceFinished(utteranceId)
                        override fun onError(utteranceId: String?, errorCode: Int) =
                            onUtteranceFinished(utteranceId)
                    })
                }
            }.getOrElse {
                ttsFailed = true
                null
            }
            tts = created
            created
        }
    }

    val isTtsReady: Boolean get() = ttsReady
    val isTtsFailed: Boolean get() = ttsFailed

    private fun onUtteranceFinished(utteranceId: String?) {
        val accountId = utteranceId?.let { utteranceAccounts.remove(it) } ?: return
        // Only clear the indicator when no queued chunk of any account
        // remains; otherwise onStart of the next chunk updates it.
        if (utteranceAccounts.isEmpty() && _speakingAccountId.value == accountId) {
            setSpeakingAccount(null)
            abandonAudioFocus()
        }
    }

    private fun setSpeakingAccount(accountId: String?) {
        if (_speakingAccountId.value == accountId) return
        _speakingAccountId.value = accountId
        val callback = onSpeakingAccountChanged
        if (callback != null) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                callback(accountId)
            } else {
                mainHandler.post { callback(accountId) }
            }
        }
    }

    /** Set/clear an explicit voice for [accountId]; applies from the next reply. */
    fun setVoiceProfile(accountId: String, profile: AccountVoiceProfile?) {
        if (profile == null) {
            voiceProfiles.remove(accountId)
        } else {
            voiceProfiles[accountId] = profile
        }
    }

    fun voiceProfile(accountId: String): AccountVoiceProfile =
        voiceProfiles[accountId] ?: defaultVoiceProfile(accountId)

    /**
     * Stable per-account default so members of a call sound different
     * without any configuration: pitch 0.85–1.15, rate 0.95–1.05.
     */
    private fun defaultVoiceProfile(accountId: String): AccountVoiceProfile {
        val bucket = (accountId.hashCode() and Int.MAX_VALUE) % 7
        return AccountVoiceProfile(
            pitch = 0.85f + bucket * 0.05f,
            speechRate = 0.95f + (bucket % 3) * 0.05f,
            localeTag = "id-ID"
        )
    }

    /** Caller must hold no lock assumptions; safe to call from TTS init. */
    private fun applyLocaleLocked(profile: AccountVoiceProfile?) {
        val locale = profile?.localeTag
            ?.let { runCatching { Locale.forLanguageTag(it) }.getOrNull() }
            ?: Locale("id", "ID")
        val result = runCatching { tts?.setLanguage(locale) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            runCatching { tts?.language = Locale.getDefault() }
        }
    }

    private fun requestAudioFocus() {
        val manager = audioManager ?: return
        runCatching {
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener { change ->
                    if (change == AudioManager.AUDIOFOCUS_LOSS) stop()
                }
                .build()
            audioFocusRequest = request
            manager.requestAudioFocus(request)
        }
    }

    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        val request = audioFocusRequest ?: return
        audioFocusRequest = null
        runCatching { manager.abandonAudioFocusRequest(request) }
    }

    /** Legacy call-site API: read [rawText] aloud (default voice). */
    fun speak(rawText: String) = speak(accountId = DEFAULT_ACCOUNT_ID, rawText = rawText)

    /**
     * Read [rawText] aloud in [accountId]'s voice. A reply from a
     * different account interrupts the current one (call semantics);
     * chunks of the same reply queue in order. Requests made before the
     * engine is ready keep only the latest one instead of being dropped.
     */
    fun speak(accountId: String, rawText: String) {
        val clean = cleanForSpeech(rawText)
        if (clean.isEmpty()) return
        ensureTts()
        if (!ttsReady) {
            if (!ttsFailed) {
                synchronized(lock) { pendingSpeak = accountId to clean }
            }
            return
        }
        val profile = voiceProfile(accountId)
        synchronized(lock) {
            applyLocaleLocked(profile)
            runCatching { tts?.setPitch((profile.pitch ?: 1.0f).coerceIn(0.5f, 2.0f)) }
            runCatching { tts?.setSpeechRate((profile.speechRate ?: 1.0f).coerceIn(0.5f, 2.0f)) }
            requestAudioFocus()
            val chunks = chunkForSpeech(clean)
            chunks.forEachIndexed { index, chunk ->
                val utteranceId =
                    "warkop-${utteranceSeq.incrementAndGet()}-$index"
                utteranceAccounts[utteranceId] = accountId
                val result = runCatching {
                    tts?.speak(
                        chunk,
                        if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                        null,
                        utteranceId
                    ) ?: TextToSpeech.ERROR
                }.getOrDefault(TextToSpeech.ERROR)
                if (result == TextToSpeech.ERROR) {
                    utteranceAccounts.remove(utteranceId)
                }
            }
            if (utteranceAccounts.isEmpty()) abandonAudioFocus()
        }
    }

    private fun cleanForSpeech(rawText: String): String = rawText
        .replace(Regex("(?m)^#{1,6}\\s*"), "")
        .replace(Regex("[*_`>#]+"), "")
        .replace(Regex("""\[(.*?)]\(.*?\)"""), "$1")
        .replace(Regex("""https?://\S+"""), "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(MAX_SPEECH_CHARS)

    /** Split on sentence boundaries so chunks never cut mid-word. */
    private fun chunkForSpeech(text: String): List<String> {
        if (text.length <= MAX_CHUNK_CHARS) return listOf(text)
        val chunks = mutableListOf<String>()
        var rest = text
        while (rest.length > MAX_CHUNK_CHARS) {
            val window = rest.substring(0, MAX_CHUNK_CHARS)
            val cut = maxOf(
                window.lastIndexOf(". "),
                window.lastIndexOf("! "),
                window.lastIndexOf("? "),
                window.lastIndexOf(", "),
                window.lastIndexOf(' ')
            ).takeIf { it > MAX_CHUNK_CHARS / 2 } ?: MAX_CHUNK_CHARS - 1
            chunks += rest.substring(0, cut + 1).trim()
            rest = rest.substring(cut + 1).trim()
        }
        if (rest.isNotEmpty()) chunks += rest
        return chunks.filter { it.isNotEmpty() }
    }

    /** Stop reading aloud and clear the speaking indicator. */
    fun stop() {
        synchronized(lock) { pendingSpeak = null }
        runCatching { tts?.stop() }
        utteranceAccounts.clear()
        setSpeakingAccount(null)
        abandonAudioFocus()
    }

    // ------------------------------------------------- push-to-talk notes

    private val _pushToTalkState = MutableStateFlow(PushToTalkState.IDLE)
    val pushToTalkState: StateFlow<PushToTalkState> = _pushToTalkState.asStateFlow()

    val isRecording: Boolean
        get() = _pushToTalkState.value == PushToTalkState.RECORDING

    @Volatile
    var recordingAccountId: String? = null
        private set

    @Volatile
    private var recordingStartedAtElapsedMs: Long = 0L

    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var recordingCreatedAtEpochMs: Long = 0L

    val recordingElapsedMs: Long
        get() = if (isRecording) {
            (SystemClock.elapsedRealtime() - recordingStartedAtElapsedMs).coerceAtLeast(0L)
        } else {
            0L
        }

    fun hasRecordPermission(): Boolean =
        appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun voiceNotesRoot(): File = File(appContext.filesDir, "voice_notes")

    private fun accountDir(accountId: String): File {
        val safe = accountId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
            .ifEmpty { DEFAULT_ACCOUNT_ID }
        return File(voiceNotesRoot(), safe)
    }

    /**
     * Start a push-to-talk take for [accountId]. Returns false (and
     * leaves no partial file) when permission is missing, a take is
     * already running, or the recorder fails to start. Recording is
     * foreground-only by design; see [handleAppBackground].
     */
    fun startPushToTalk(accountId: String = DEFAULT_ACCOUNT_ID): Boolean {
        if (!hasRecordPermission()) {
            _pushToTalkState.value = PushToTalkState.ERROR
            return false
        }
        synchronized(lock) {
            if (recorder != null) return false
            // A voice note and TTS playback at once would record the TTS.
            stop()
            val dir = accountDir(accountId)
            if (!dir.exists() && !dir.mkdirs()) {
                _pushToTalkState.value = PushToTalkState.ERROR
                return false
            }
            val createdAt = System.currentTimeMillis()
            val file = File(dir, "vn-$createdAt.m4a")
            val created = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(appContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            return try {
                created.apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioSamplingRate(44_100)
                    setAudioEncodingBitRate(64_000)
                    setOutputFile(file.absolutePath)
                    setMaxDuration(MAX_VOICE_NOTE_MS)
                    setOnInfoListener { _, what, _ ->
                        if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                            // Auto-finalize at the cap; the note is saved.
                            mainHandler.post { stopPushToTalk() }
                        }
                    }
                    prepare()
                    start()
                }
                recorder = created
                recordingFile = file
                recordingAccountId = accountId
                recordingCreatedAtEpochMs = createdAt
                recordingStartedAtElapsedMs = SystemClock.elapsedRealtime()
                _pushToTalkState.value = PushToTalkState.RECORDING
                true
            } catch (_: Exception) {
                runCatching { created.reset() }
                runCatching { created.release() }
                runCatching { file.delete() }
                recorder = null
                recordingFile = null
                recordingAccountId = null
                _pushToTalkState.value = PushToTalkState.ERROR
                false
            }
        }
    }

    /**
     * Finish the current take and save it. Returns the saved [VoiceNote],
     * or null when there was no take, it was shorter than
     * [MIN_VOICE_NOTE_MS] (accidental tap — file deleted), or stopping
     * failed (partial file deleted, never left behind as a "note").
     */
    fun stopPushToTalk(): VoiceNote? {
        synchronized(lock) {
            val active = recorder ?: return null
            val file = recordingFile
            val accountId = recordingAccountId ?: DEFAULT_ACCOUNT_ID
            val createdAt = recordingCreatedAtEpochMs
            val durationMs = recordingElapsedMs
            _pushToTalkState.value = PushToTalkState.STOPPING
            recorder = null
            recordingFile = null
            recordingAccountId = null
            val stopped = runCatching { active.stop() }.isSuccess
            runCatching { active.reset() }
            runCatching { active.release() }
            _pushToTalkState.value = PushToTalkState.IDLE
            if (!stopped || file == null || durationMs < MIN_VOICE_NOTE_MS ||
                !file.isFile || file.length() == 0L
            ) {
                if (file != null) runCatching { file.delete() }
                return null
            }
            pruneVoiceNotesLocked()
            return VoiceNote(
                file = file,
                accountId = accountId,
                createdAtEpochMs = createdAt,
                durationMs = durationMs,
                sizeBytes = file.length()
            )
        }
    }

    /** Discard the current take without saving it. */
    fun cancelPushToTalk() {
        synchronized(lock) {
            val active = recorder ?: return
            val file = recordingFile
            recorder = null
            recordingFile = null
            recordingAccountId = null
            runCatching { active.stop() }
            runCatching { active.reset() }
            runCatching { active.release() }
            if (file != null) runCatching { file.delete() }
            _pushToTalkState.value = PushToTalkState.IDLE
        }
    }

    /**
     * App left the foreground: finalize a real take, discard an
     * accidental tap, and stop TTS. No microphone foreground service is
     * used, so recording never continues in the background.
     */
    fun handleAppBackground(): VoiceNote? {
        val note = if (isRecording) stopPushToTalk() else null
        stop()
        stopPlayback()
        return note
    }

    /** Current mic level (0..32767) for a recording meter, 0 when idle. */
    fun currentAmplitude(): Int {
        val active = synchronized(lock) { recorder } ?: return 0
        return runCatching { active.maxAmplitude }.getOrDefault(0)
    }

    /** Saved notes, newest first; optionally only one account's. */
    fun listVoiceNotes(accountId: String? = null): List<VoiceNote> {
        val dirs = if (accountId != null) {
            listOf(accountDir(accountId))
        } else {
            voiceNotesRoot().listFiles()?.filter { it.isDirectory }.orEmpty()
        }
        return dirs.flatMap { dir ->
            dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".m4a") && it.length() > 0L }
                ?.map { file ->
                    VoiceNote(
                        file = file,
                        accountId = accountId ?: dir.name,
                        createdAtEpochMs = file.name
                            .removePrefix("vn-").removeSuffix(".m4a")
                            .toLongOrNull() ?: file.lastModified(),
                        // Duration is only known at record time; 0 = unknown
                        // for notes listed after a process restart.
                        durationMs = 0L,
                        sizeBytes = file.length()
                    )
                }
                .orEmpty()
        }.sortedByDescending { it.createdAtEpochMs }
    }

    /** Delete a saved note; refuses paths outside the voice-notes root. */
    fun deleteVoiceNote(note: VoiceNote): Boolean {
        return runCatching {
            val root = voiceNotesRoot().canonicalFile
            val target = note.file.canonicalFile
            if (!target.path.startsWith(root.path + File.separator)) return false
            if (target == recordingFile?.canonicalFile) return false
            target.delete()
        }.getOrDefault(false)
    }

    /** Keep storage bounded: newest [MAX_SAVED_VOICE_NOTES], max 30 days. */
    fun pruneVoiceNotes() {
        synchronized(lock) { pruneVoiceNotesLocked() }
    }

    private fun pruneVoiceNotesLocked() {
        val notes = listVoiceNotes()
        val cutoff = System.currentTimeMillis() - MAX_VOICE_NOTE_AGE_MS
        notes.forEachIndexed { index, note ->
            if (index >= MAX_SAVED_VOICE_NOTES || note.createdAtEpochMs < cutoff) {
                if (note.file != recordingFile) runCatching { note.file.delete() }
            }
        }
    }

    // ------------------------------------------------------- note playback

    private var player: MediaPlayer? = null

    @Volatile
    var playingVoiceNote: VoiceNote? = null
        private set

    val isPlayingVoiceNote: Boolean get() = playingVoiceNote != null

    /** Play a saved note; [onFinished] fires on completion/error/stop. */
    fun playVoiceNote(note: VoiceNote, onFinished: (() -> Unit)? = null): Boolean {
        if (isRecording || !note.file.isFile) return false
        synchronized(lock) {
            stopPlaybackLocked()
            return try {
                val created = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(note.file.absolutePath)
                    setOnCompletionListener {
                        synchronized(lock) { stopPlaybackLocked() }
                        onFinished?.invoke()
                    }
                    setOnErrorListener { _, _, _ ->
                        synchronized(lock) { stopPlaybackLocked() }
                        onFinished?.invoke()
                        true
                    }
                    prepare()
                    start()
                }
                player = created
                playingVoiceNote = note
                true
            } catch (_: Exception) {
                stopPlaybackLocked()
                false
            }
        }
    }

    fun stopPlayback() {
        synchronized(lock) { stopPlaybackLocked() }
    }

    private fun stopPlaybackLocked() {
        val active = player ?: run {
            playingVoiceNote = null
            return
        }
        player = null
        playingVoiceNote = null
        runCatching { if (active.isPlaying) active.stop() }
        runCatching { active.release() }
    }

    /** Release TTS, recorder, and player. The manager is unusable after. */
    fun shutdown() {
        cancelPushToTalk()
        stopPlayback()
        stop()
        runCatching { tts?.shutdown() }; tts = null; ttsReady = false
        ttsReady = false
    }

    private companion object {
        const val DEFAULT_ACCOUNT_ID = "default"
        const val MAX_SPEECH_CHARS = 8_000
        const val MAX_CHUNK_CHARS = 1_500
        const val MIN_VOICE_NOTE_MS = 400L
        const val MAX_VOICE_NOTE_MS = 120_000
        const val MAX_SAVED_VOICE_NOTES = 50
        const val MAX_VOICE_NOTE_AGE_MS = 30L * 24L * 60L * 60L * 1000L
    }
}
