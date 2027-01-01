package com.museai.container

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.museai.container.ui.MuseAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal data class RoomMember(
    val account: MuseAccount,
    val mention: String,
    val hasSavedCookie: Boolean
)

/** Per-account group task lifecycle, for UI status chips. */
internal enum class AccountTaskPhase {
    WAITING, WAKING, TYPING, SENT, REPLYING, FAILED
}

internal data class AccountTaskStatus(
    val accountId: String,
    val phase: AccountTaskPhase,
    /** Human detail; for FAILED this is the failure reason. */
    val detail: String = "",
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val turnToken: Long = 0L,
    val rootKey: String = ""
)

internal data class PendingGroupAttachment(
    val id: String,
    val uri: Uri,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long
)

internal class GroupRoom(
    private val scope: CoroutineScope,
    private val spaceClient: LocalSpaceStore,
    private val webBridge: SpaceWebViewBridge? = null,
    private val onAccountTurnFinished: (String) -> Unit = {},
    private val onAccountIdle: (String) -> Unit = {},
    private val onAgentReply: (RoomMember, String, String, Long) -> Unit =
        { _, _, _, _ -> },
    private val onCallEnded: () -> Unit = {},
    private val onGroupSelected: (List<RoomMember>) -> Unit = {},
    /** Satu Meja board summary per account (source of truth in prompts). */
    private val boardSummaryProvider: (String, String) -> String = { _, _ -> "" },
    /**
     * Owner message posted to this group (message, group id, attachments):
     * auto-fill this group's Satu Meja board and register local files.
     */
    private val onUserMessagePosted:
        (SpaceMessage, String, List<PendingGroupAttachment>) -> Unit =
        { _, _, _ -> },
    // 1.9.6 outbox + wake budget wiring (persisted in Papan Kerja store).
    private val onOutboxEnqueue: (List<OutboxEntry>) -> Unit = {},
    private val onOutboxSending: (String, String) -> Unit = { _, _ -> },
    private val onOutboxDelivered: (String, String, String) -> Unit =
        { _, _, _ -> },
    private val onOutboxFailed: (String, String, String, Boolean) -> Unit =
        { _, _, _, _ -> },
    private val dueOutboxProvider:
        (String, Set<String>) -> List<OutboxEntry> = { _, _ -> emptyList() },
    private val wakeGate: (
        String, String, String, String, String, String, String, Long, Int,
        Set<String>
    ) -> Boolean = { _, _, _, _, _, _, _, _, _, _ -> true },
    private val releasableHeldProvider:
        (String, Set<String>) -> List<HeldWake> = { _, _ -> emptyList() },
    private val onHeldReleased: (Set<String>) -> Unit = {},
    /** 1.9.13 watchdog: poke/warm one stuck account once. */
    private val onDispatchWatchdogRecover: (String) -> Unit = {}
) {
    var config by mutableStateOf(
        runCatching { spaceClient.loadConfig() }.getOrDefault(SpaceConfig())
    )
        private set
    var groups by mutableStateOf<List<WarkopGroup>>(
        runCatching { spaceClient.loadGroups() }.getOrDefault(emptyList())
    )
        private set
    var allMembers by mutableStateOf<List<RoomMember>>(emptyList())
        private set
    var members by mutableStateOf<List<RoomMember>>(emptyList())
        private set
    var memberWakeStatuses by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    /** Latest task phase per account (waiting/waking/typing/sent/replying/failed). */
    var accountTaskStatuses by mutableStateOf<Map<String, AccountTaskStatus>>(emptyMap())
        private set
    private val taskStatusLock = Any()
    var messages by mutableStateOf<List<SpaceMessage>>(emptyList())
        private set
    var draft by mutableStateOf("")
    var selectedIds by mutableStateOf<Set<String>>(emptySet())
    var pendingAttachments by mutableStateOf<List<PendingGroupAttachment>>(emptyList())
        private set
    var replyingTo by mutableStateOf<SpaceMessage?>(null)
        private set
    /** Accounts in the active voice call. Only these are woken for call turns. */
    var callMemberIds by mutableStateOf<Set<String>>(emptySet())
        private set

    var isTestingConnection by mutableStateOf(false)
        private set
    var connectionStatus by mutableStateOf<String?>(null)
        private set
    var isConnected by mutableStateOf(false)
        private set
    var isLoadingMessages by mutableStateOf(false)
        private set
    var isSending by mutableStateOf(false)
        private set
    var dispatchStatus by mutableStateOf<String?>(null)
        private set
    /** 1.9.13 one queue truth: acting / ready / waiting / failed. */
    var actingDispatchAccountId by mutableStateOf<String?>(null)
        private set
    var readyDispatchAccountIds by mutableStateOf<List<String>>(emptyList())
        private set
    var failedDispatchAccountIds by mutableStateOf<List<String>>(emptyList())
        private set
    var dispatchStatusButtonText by mutableStateOf("Status")
        private set
    var queueCapacity by mutableStateOf(WakeQueuePolicy.MAX_ACTIVE)
        private set
    var ecoShortLabel by mutableStateOf("")
        private set
    /** Backing property: an explicit setNetworkOnline() fun would clash
     *  with the var setter's JVM signature (platform declaration clash). */
    private var networkOnlineState by mutableStateOf(true)
    val networkOnline: Boolean get() = networkOnlineState
    fun setQueueCapacity(capacity: Int, ecoLabel: String = "") {
        queueCapacity = capacity.coerceIn(1, WakeQueuePolicy.MAX_ACTIVE)
        ecoShortLabel = ecoLabel
        publishAggregateStatus()
    }
    fun setNetworkOnline(online: Boolean) {
        if (networkOnlineState != online) {
            networkOnlineState = online
            publishAggregateStatus()
        }
    }
    var activeDispatchAccountIds by mutableStateOf<Set<String>>(emptySet())
        private set
    /** FIFO queue behind the max-3 active slots, for UI + Papan Kerja. */
    var waitingDispatchAccountIds by mutableStateOf<List<String>>(emptyList())
        private set
    /** 1.9.9: pause the action queue without dropping tasks/outbox/board.
     *  Backing property: an explicit setDispatchPaused() fun would clash
     *  with the var setter's JVM signature. */
    private var dispatchPausedState by mutableStateOf(false)
    val dispatchPaused: Boolean get() = dispatchPausedState
    fun setDispatchPaused(paused: Boolean) { dispatchPausedState = paused }
    /** 1.9.9 eco-mode label shown in Ruang Ngopi when active. */
    private var ecoModeLabelState by mutableStateOf("")
    val ecoModeLabel: String get() = ecoModeLabelState
    fun setEcoModeLabel(label: String) { ecoModeLabelState = label }
    var errorMessage by mutableStateOf<String?>(null)
        private set

    private var pollingJob: Job? = null
    // Polling generation: stop/start or a group switch invalidates every
    // in-flight fetch from the previous polling session, even if the user
    // switches back to the same group.
    private val pollingGeneration = AtomicLong(0L)
    private val fetchMutex = Mutex()
    private var sendJob: Job? = null
    private val activeDispatchJobs = CopyOnWriteArrayList<Job>()
    private val accountMutexes = ConcurrentHashMap<String, Mutex>()
    // 1.9.8 (Fatih: maksimal 3 siap, aksi antre): at most three tagged
    // active-group accounts are awake/ready, but heavy dispatch actions
    // run one at a time so the system stays light; the queue advances
    // automatically as each action finishes/hands off/times out.
    private val dispatchSemaphore = Semaphore(MAX_PARALLEL_DISPATCH)
    // Generation + per-turn tokens (audit B9/B15): cancelling bumps the
    // generation and clears the token registry, so a stale job's `finally`
    // can only remove its own token and can never lower the count or clear
    // the status of a newer turn.
    private val dispatchGeneration = AtomicLong(0L)
    private val turnTokenSeq = AtomicLong(0L)
    private val activeTurnAccount = ConcurrentHashMap<Long, String>()
    /** Tokens that actually hold a max-3 slot (others are queued). */
    private val runningTurnTokens: MutableSet<Long> =
        ConcurrentHashMap.newKeySet()
    private val turnStatus = ConcurrentHashMap<Long, String>()
    private val turnJobs = ConcurrentHashMap<Long, Job>()
    private val cancelledTurnTokens: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    /** 1.9.13 watchdog heartbeat per live turn token. */
    private data class TurnRecord(
        val accountId: String,
        val label: String,
        val startedAtEpochMs: Long,
        @Volatile var lastProgressAtEpochMs: Long,
        @Volatile var recoveryAttemptedAtEpochMs: Long = 0L,
        @Volatile var detail: String = ""
    )
    private val turnRecords = ConcurrentHashMap<Long, TurnRecord>()
    /** Failed turns stay visible until the account turns again. */
    private val failedTurns = ConcurrentHashMap<String, QueueTruthPolicy.Turn>()
    private var watchdogJob: Job? = null
    // Dedup of agent replies already posted for a root message (audit B14).
    private val postedReplyKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val suppressUnreadUntilMs = ConcurrentHashMap<String, Long>()
    private var lastMessageId: Long = 0L

    /** Identity of the group a job belongs to; results for another group are dropped. */
    private fun groupKeyOf(cfg: SpaceConfig): String = "${cfg.groupId}|${cfg.normalizedRoom}"

    private fun isCurrentGroup(cfg: SpaceConfig): Boolean =
        groupKeyOf(cfg) == groupKeyOf(config)

    fun isDispatchingAccount(accountId: String): Boolean = accountId in activeDispatchAccountIds

    fun markUnreadSuppressed(accountId: String, durationMs: Long = 5_000L) {
        val targetUntil = SystemClock.elapsedRealtime() + durationMs
        suppressUnreadUntilMs.compute(accountId) { _, existing ->
            if (existing != null && existing > targetUntil) existing else targetUntil
        }
    }

    fun shouldSuppressUnread(accountId: String): Boolean {
        if (accountId in activeDispatchAccountIds) return true
        val until = suppressUnreadUntilMs[accountId] ?: return false
        if (SystemClock.elapsedRealtime() <= until) return true
        suppressUnreadUntilMs.remove(accountId, until)
        return false
    }

    fun syncAccounts(accounts: List<MuseAccount>, cookieAccountIds: Set<String>) {
        val previousMemberIds = members.map { it.account.id }.toSet()
        val roster = buildRoomMembers(accounts, cookieAccountIds)
        allMembers = roster
        groups = spaceClient.ensureLegacyGroupMembers(accounts.map { it.id })
        config = spaceClient.loadConfig()
        refreshActiveMembers()
        val validIds = members.map { it.account.id }.toSet()
        // Accounts removed from the active group (or deleted entirely)
        // must stop dispatching into it immediately.
        val removedFromGroup = previousMemberIds - validIds
        val vanishedDispatching = activeTurnAccount.values.toSet() -
            roster.map { it.account.id }.toSet()
        val toCancel = removedFromGroup + vanishedDispatching
        if (toCancel.isNotEmpty()) cancelDispatchForAccounts(toCancel)
        selectedIds = selectedIds.intersect(validIds)
        callMemberIds = callMemberIds.intersect(validIds)
    }

    private fun refreshActiveMembers() {
        val active = groups.firstOrNull { it.id == config.groupId }
        val memberIds = active?.memberAccountIds.orEmpty().toSet()
        members = allMembers.filter { it.account.id in memberIds }
        memberWakeStatuses = memberWakeStatuses.filterKeys { it in memberIds }
        synchronized(taskStatusLock) {
            accountTaskStatuses = accountTaskStatuses.filterKeys { it in memberIds }
        }
    }

    fun setMemberWakeStatus(accountId: String, status: String?) {
        memberWakeStatuses = if (status.isNullOrBlank()) {
            memberWakeStatuses - accountId
        } else {
            memberWakeStatuses + (accountId to status)
        }
    }

    fun setAccountTaskStatus(
        accountId: String,
        phase: AccountTaskPhase,
        detail: String = "",
        turnToken: Long = 0L,
        rootKey: String = ""
    ) {
        synchronized(taskStatusLock) {
            accountTaskStatuses = accountTaskStatuses + (accountId to AccountTaskStatus(
                accountId = accountId,
                phase = phase,
                detail = detail.take(240),
                turnToken = turnToken,
                rootKey = rootKey
            ))
        }
    }

    /** Only set a terminal note when no live turn owns the account's status. */
    private fun setAccountTaskStatusIfIdle(
        accountId: String,
        phase: AccountTaskPhase,
        detail: String
    ) {
        if (activeTurnAccount.values.none { it == accountId }) {
            setAccountTaskStatus(accountId, phase, detail)
        }
    }

    fun accountTaskStatus(accountId: String): AccountTaskStatus? =
        accountTaskStatuses[accountId]

    fun wakeActiveGroup() {
        if (members.isEmpty()) return
        members.forEach { member ->
            setMemberWakeStatus(
                member.account.id,
                if (member.hasSavedCookie) "Menyiapkan" else "Belum login"
            )
        }
        onGroupSelected(members)
        resumeOutbox()
        releaseReleasableHeld()
    }

    /** 1.9.6: re-dispatch due outbox entries for active members only. */
    fun resumeOutbox() {
        if (webBridge == null || members.isEmpty()) return
        val memberIds = members.map { it.account.id }.toSet()
        val due = runCatching {
            dueOutboxProvider(config.groupId, memberIds)
        }.getOrDefault(emptyList())
        due.groupBy { it.messageId }.forEach { (messageId, entries) ->
            val targets = members.filter { member ->
                entries.any { it.recipientAccountId == member.account.id }
            }
            if (targets.isEmpty()) return@forEach
            val first = entries.first()
            targets.forEach { onOutboxSending(messageId, it.account.id) }
            launchParallelAgentRelay(
                activeConfig = config,
                targets = targets,
                roster = members,
                latestUserText = first.text,
                replyTo = null,
                fromSender = if (first.senderAccountId == TEAM_OWNER_ID) {
                    null
                } else first.senderLabel,
                relayDepth = first.relayDepth,
                afterMessageId = first.rootMessageId,
                budget = RelayBudget.forRoot(
                    config, first.rootMessageId, targets.size
                ),
                senderAccountId = first.senderAccountId
                    .takeIf { it != TEAM_OWNER_ID },
                outboxMessageId = messageId,
                bypassWakeGate = true
            )
        }
    }

    /** Gradual release of held wakes whose budget window has passed. */
    fun releaseReleasableHeld() {
        if (members.isEmpty()) return
        val memberIds = members.map { it.account.id }.toSet()
        val releasable = runCatching {
            releasableHeldProvider(config.groupId, memberIds)
        }.getOrDefault(emptyList())
        if (releasable.isNotEmpty()) releaseHeldWakes(releasable)
    }

    /** Manual/gradual release: held -> outbox -> dispatch (members only). */
    fun releaseHeldWakes(held: List<HeldWake>) {
        val memberIds = members.map { it.account.id }.toSet()
        val valid = held.filter {
            it.groupId == config.groupId && it.targetAccountId in memberIds
        }
        if (valid.isEmpty()) return
        onHeldReleased(valid.map { it.id }.toSet())
        valid.groupBy { it.messageId }.forEach { (messageId, items) ->
            val targets = members.filter { member ->
                items.any { it.targetAccountId == member.account.id }
            }
            val first = items.first()
            onOutboxEnqueue(targets.map { member ->
                OutboxEntry(
                    messageId = messageId, groupId = config.groupId,
                    rootMessageId = first.rootMessageId,
                    senderAccountId = first.senderAccountId,
                    senderLabel = first.senderLabel,
                    recipientAccountId = member.account.id,
                    recipientLabel = member.account.label,
                    text = first.text, relayDepth = first.relayDepth
                )
            })
            launchParallelAgentRelay(
                activeConfig = config, targets = targets, roster = members,
                latestUserText = first.text, replyTo = null,
                fromSender = first.senderLabel,
                relayDepth = first.relayDepth,
                afterMessageId = first.rootMessageId,
                budget = RelayBudget.forRoot(
                    config, first.rootMessageId, targets.size
                ),
                senderAccountId = first.senderAccountId
                    .takeIf { it != TEAM_OWNER_ID },
                outboxMessageId = messageId, bypassWakeGate = true
            )
        }
    }

    /** 1.9.6 backup restore of group metadata (merge by ID / replace). */
    fun restoreGroupsMetadata(groupsJson: org.json.JSONArray, replace: Boolean) {
        val imported = buildList {
            for (i in 0 until groupsJson.length()) {
                val o = groupsJson.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (id.isBlank()) continue
                val memberIds = o.optJSONArray("memberAccountIds")?.let { arr ->
                    List(arr.length()) { arr.optString(it) }
                        .filter { it.isNotBlank() }
                } ?: emptyList()
                add(
                    WarkopGroup(
                        id = id,
                        name = o.optString("name").ifBlank { "Ruang Ngopi" },
                        roomName = o.optString("roomName").ifBlank { id },
                        memberAccountIds = memberIds,
                        accentId = o.optString("accentId").ifBlank { "emerald" },
                        iconId = o.optString("iconId").ifBlank { "coffee" },
                        createdAt = o.optLong(
                            "createdAt", System.currentTimeMillis()
                        ),
                        instructionTemplate = o.optString("instructionTemplate")
                    )
                )
            }
        }
        if (imported.isEmpty()) return
        groups = spaceClient.importGroupsMetadata(imported, replace)
        config = spaceClient.loadConfig()
        refreshActiveMembers()
    }

    fun selectGroup(groupId: String): Result<String> {
        if (groupId == config.groupId) {
            wakeActiveGroup()
            return Result.success(config.safeRoomDisplayName)
        }
        cancelDispatch()
        endCall()
        return spaceClient.selectGroup(groupId).map { saved ->
            config = saved
            groups = spaceClient.loadGroups()
            refreshActiveMembers()
            messages = emptyList()
            lastMessageId = 0L
            draft = ""
            selectedIds = emptySet()
            pendingAttachments = emptyList()
            replyingTo = null
            errorMessage = null
            isConnected = true
            connectionStatus = "Grup ${saved.safeRoomDisplayName} aktif"
            refreshNow()
            wakeActiveGroup()
            saved.safeRoomDisplayName
        }
    }

    fun createGroup(
        name: String,
        memberAccountIds: List<String>,
        accentId: String,
        iconId: String,
        instructionTemplate: String = ""
    ): Result<String> = spaceClient.createGroup(
        name, memberAccountIds, accentId, iconId, instructionTemplate
    )
        .mapCatching { group ->
            groups = spaceClient.loadGroups()
            selectGroup(group.id).getOrThrow()
        }

    fun updateGroup(
        groupId: String,
        name: String,
        memberAccountIds: List<String>,
        accentId: String,
        iconId: String,
        instructionTemplate: String? = null
    ): Result<String> {
        val previousMemberIds = groups.firstOrNull { it.id == groupId }
            ?.memberAccountIds.orEmpty().toSet()
        return spaceClient.updateGroup(
            groupId, name, memberAccountIds, accentId, iconId, instructionTemplate
        ).map { group ->
            // Members removed from the active group must not keep dispatching
            // into it (audit B15); other members' turns continue.
            if (group.id == config.groupId) {
                val removed = previousMemberIds - group.memberAccountIds.toSet()
                if (removed.isNotEmpty()) cancelDispatchForAccounts(removed)
            }
            groups = spaceClient.loadGroups()
            config = spaceClient.loadConfig()
            refreshActiveMembers()
            selectedIds = selectedIds.intersect(members.map { it.account.id }.toSet())
            callMemberIds = callMemberIds.intersect(members.map { it.account.id }.toSet())
            if (group.id == config.groupId) wakeActiveGroup()
            group.safeName
        }
    }

    fun setGroupInstructionTemplate(instructionTemplate: String): Result<String> =
        spaceClient.setGroupInstructionTemplate(config.groupId, instructionTemplate)
            .map { group ->
                groups = spaceClient.loadGroups()
                config = spaceClient.loadConfig()
                group.instructionTemplate
            }

    fun deleteGroup(groupId: String): Result<String> {
        val wasActive = groupId == config.groupId
        if (wasActive) {
            cancelDispatch()
            endCall()
        }
        return spaceClient.deleteGroup(groupId).map {
            groups = spaceClient.loadGroups()
            config = spaceClient.loadConfig()
            refreshActiveMembers()
            if (wasActive) {
                messages = emptyList()
                lastMessageId = 0L
                draft = ""
                selectedIds = emptySet()
                pendingAttachments = emptyList()
                replyingTo = null
                refreshNow()
                wakeActiveGroup()
            }
            config.safeRoomDisplayName
        }
    }

    fun updateConfig(newConfig: SpaceConfig, onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        cancelDispatch()
        val saved = spaceClient.saveConfig(newConfig)
        config = saved
        groups = spaceClient.loadGroups()
        refreshActiveMembers()
        messages = emptyList()
        lastMessageId = 0L
        errorMessage = null
        if (!saved.isConfigured) {
            isConnected = false
            connectionStatus = "Ruang lokal belum siap"
            onResult(false, connectionStatus!!)
            return
        }
        isTestingConnection = true
        connectionStatus = "Menyiapkan ruang lokal..."
        scope.launch {
            val res = spaceClient.testHealth(saved)
            isTestingConnection = false
            res.onSuccess { okMsg ->
                isConnected = true
                connectionStatus = okMsg
                refreshNow()
                onResult(true, okMsg)
            }.onFailure { err ->
                isConnected = false
                val msg = err.localizedMessage ?: "Gagal menyiapkan ruang lokal"
                connectionStatus = msg
                onResult(false, msg)
            }
        }
    }

    fun createNewPrivateRoom(onResult: (Boolean, String) -> Unit = { _, _ -> }) {
        val fresh = spaceClient.createFreshPrivateConfig(
            currentDisplayName = config.displayName,
            currentRoomDisplayName = config.safeRoomDisplayName
        )
        updateConfig(fresh, onResult)
    }

    /** Rename the visible room title without changing room id or message history. */
    fun renameRoom(newName: String): Result<String> {
        return spaceClient.renameRoomDisplayName(config, newName).map { saved ->
            config = saved
            saved.safeRoomDisplayName
        }
    }

    fun resetRoomName(): Result<String> = renameRoom(DEFAULT_ROOM_DISPLAY_NAME)

    fun exportBackupJson(): org.json.JSONObject = spaceClient.exportBackupJson(config)

    fun exportChatText(): String = spaceClient.exportChatText(config)

    fun importBackupJson(backup: org.json.JSONObject, onResult: (Result<Int>) -> Unit) {
        // Import rewrites groups/history: stop dispatch first and bind the
        // work to the config captured now, not whatever is active later.
        cancelDispatch()
        stopPolling()
        val importConfig = config
        scope.launch {
            val result = spaceClient.importBackupJson(importConfig, backup)
            result.onSuccess {
                groups = spaceClient.loadGroups()
                config = spaceClient.loadConfig()
                refreshActiveMembers()
                messages = emptyList()
                lastMessageId = 0L
                refreshNow()
            }
            onResult(result)
        }
    }

    fun exportEncryptedBackupJson(
        passphrase: CharArray,
        onResult: (Result<org.json.JSONObject>) -> Unit
    ) {
        val exportConfig = config
        scope.launch {
            onResult(spaceClient.exportEncryptedBackupJson(exportConfig, passphrase))
        }
    }

    fun importEncryptedBackupJson(
        envelope: org.json.JSONObject,
        passphrase: CharArray,
        onResult: (Result<Int>) -> Unit
    ) {
        cancelDispatch()
        stopPolling()
        val importConfig = config
        scope.launch {
            val result = spaceClient.importEncryptedBackupJson(
                importConfig, envelope, passphrase
            )
            result.onSuccess {
                groups = spaceClient.loadGroups()
                config = spaceClient.loadConfig()
                refreshActiveMembers()
                messages = emptyList()
                lastMessageId = 0L
                refreshNow()
            }
            onResult(result)
        }
    }

    fun backupSchedule(): BackupScheduleConfig = spaceClient.loadBackupSchedule()

    fun saveBackupSchedule(schedule: BackupScheduleConfig): BackupScheduleConfig =
        spaceClient.saveBackupSchedule(schedule)

    fun markBackupCompleted(success: Boolean): BackupScheduleConfig =
        spaceClient.markBackupCompleted(success)

    fun startPolling() {
        if (!config.isConfigured) return
        if (pollingJob?.isActive == true) return
        val pollingConfig = config
        val generation = pollingGeneration.incrementAndGet()
        pollingJob = scope.launch {
            // Bound to the group AND polling generation that started it;
            // a stale fetch is discarded in fetchIncremental even after
            // switching away and back to the same group.
            fetchIncremental(
                initial = messages.isEmpty(),
                expectedConfig = pollingConfig,
                expectedPollingGeneration = generation
            )
            var ticks = 0
            while (isActive && isCurrentGroup(pollingConfig) &&
                generation == pollingGeneration.get()
            ) {
                delay(2500L)
                ticks++
                if (ticks % 12 == 0) {
                    // Outbox retry + held-wake gradual release.
                    resumeOutbox()
                    releaseReleasableHeld()
                }
                if (!isCurrentGroup(pollingConfig) ||
                    generation != pollingGeneration.get()
                ) break
                fetchIncremental(
                    initial = false,
                    expectedConfig = pollingConfig,
                    expectedPollingGeneration = generation
                )
            }
        }
    }

    fun stopPolling() {
        pollingGeneration.incrementAndGet()
        pollingJob?.cancel()
        pollingJob = null
    }

    fun cancelDispatch() {
        // Bump generation first: any job still unwinding belongs to the old
        // generation and its finally/status writes become no-ops.
        dispatchGeneration.incrementAndGet()
        activeTurnAccount.values.toSet().forEach { accountId ->
            setAccountTaskStatus(
                accountId, AccountTaskPhase.FAILED, "Dibatalkan"
            )
        }
        sendJob?.cancel()
        sendJob = null
        isSending = false
        val jobs = activeDispatchJobs.toList()
        activeDispatchJobs.clear()
        turnJobs.values.forEach { it.cancel() }
        turnJobs.clear()
        jobs.forEach { it.cancel() }
        activeTurnAccount.clear()
        turnStatus.clear()
        turnRecords.clear()
        failedTurns.clear()
        watchdogJob?.cancel()
        watchdogJob = null
        dispatchStatus = null
        actingDispatchAccountId = null
        readyDispatchAccountIds = emptyList()
        failedDispatchAccountIds = emptyList()
        dispatchStatusButtonText = "Status"
        activeDispatchAccountIds = emptySet()
        waitingDispatchAccountIds = emptyList()
        runningTurnTokens.clear()
    }

    /** Cancel only the given accounts' turns; other members keep running. */
    private fun cancelDispatchForAccounts(accountIds: Set<String>) {
        val tokens = activeTurnAccount.entries
            .filter { it.value in accountIds }
            .map { it.key }
        tokens.forEach { token ->
            cancelledTurnTokens.add(token)
            turnJobs[token]?.cancel()
            activeTurnAccount.remove(token)?.let { accountId ->
                setAccountTaskStatus(
                    accountId, AccountTaskPhase.FAILED,
                    "Dibatalkan: bukan lagi anggota grup aktif",
                    turnToken = token
                )
            }
            turnStatus.remove(token)
            turnRecords.remove(token)
            runningTurnTokens.remove(token)
        }
        if (tokens.isNotEmpty()) publishAggregateStatus()
    }

    fun refreshNow() {
        if (!config.isConfigured) return
        val refreshConfig = config
        val generation = pollingGeneration.get()
        scope.launch {
            if (!isCurrentGroup(refreshConfig)) return@launch
            fetchIncremental(
                initial = true,
                expectedConfig = refreshConfig,
                expectedPollingGeneration = generation
            )
        }
    }

    private suspend fun fetchIncremental(
        initial: Boolean,
        expectedConfig: SpaceConfig = config,
        expectedPollingGeneration: Long = pollingGeneration.get()
    ) {
        if (!expectedConfig.isConfigured) return
        // Serialised: an initial reload and a polling tick must never race
        // on messages/lastMessageId.
        fetchMutex.withLock {
            if (!isCurrentGroup(expectedConfig) ||
                expectedPollingGeneration != pollingGeneration.get()
            ) return
            if (initial) isLoadingMessages = true
            val res = spaceClient.fetchMessages(
                expectedConfig,
                afterId = if (initial) 0L else lastMessageId
            )
            if (initial && isCurrentGroup(expectedConfig)) isLoadingMessages = false
            // Group/generation changed while fetching: never mix the old
            // group's messages (or resurrect deleted ones) into the new one.
            if (!isCurrentGroup(expectedConfig) ||
                expectedPollingGeneration != pollingGeneration.get()
            ) return
            res.onSuccess { fetched ->
                isConnected = true
                if (errorMessage?.contains("memuat", ignoreCase = true) == true) {
                    errorMessage = null
                }
                if (initial) {
                    messages = fetched
                    lastMessageId = fetched.maxOfOrNull { it.id } ?: 0L
                } else if (fetched.isNotEmpty()) {
                    val existingIds = messages.map { it.id }.toHashSet()
                    val appended = fetched.filter { it.id !in existingIds }
                    if (appended.isNotEmpty()) {
                        messages = (messages + appended).takeLast(200)
                    }
                    lastMessageId = maxOf(
                        lastMessageId,
                        fetched.maxOfOrNull { it.id } ?: lastMessageId
                    )
                }
            }.onFailure { err ->
                if (initial) {
                    isConnected = false
                    errorMessage = err.localizedMessage ?: "Gagal memuat pesan Space"
                }
            }
        }
    }

    fun toggleMember(accountId: String) {
        selectedIds = if (accountId in selectedIds) {
            selectedIds - accountId
        } else {
            selectedIds + accountId
        }
    }

    fun insertMention(member: RoomMember) {
        selectedIds = selectedIds + member.account.id
        val current = draft
        draft = if (ACTIVE_MENTION_QUERY.containsMatchIn(current)) {
            ACTIVE_MENTION_QUERY.replace(current) { match ->
                val leadingSpace = match.groupValues[1]
                "$leadingSpace@${member.mention} "
            }
        } else {
            val sep = if (current.isEmpty() || current.endsWith(" ")) "" else " "
            "$current$sep@${member.mention} "
        }
    }

    fun removeSelectedMember(member: RoomMember) {
        selectedIds = selectedIds - member.account.id
        val tokenRegex = Regex("(?i)(?:^|\\s)@${Regex.escape(member.mention)}(?=\\s|$)")
        draft = tokenRegex.replace(draft, " ").replace(Regex("\\s{2,}"), " ").trimStart()
    }

    fun activeMentionQuery(): String? {
        val match = ACTIVE_MENTION_QUERY.find(draft) ?: return null
        return match.groupValues[2]
    }

    fun dismissMentionQuery() {
        draft = ACTIVE_MENTION_QUERY.replace(draft, "").trimEnd()
    }

    fun resolvedSelectedMembers(): List<RoomMember> {
        val mentionedIds = resolveMentions(
            text = draft,
            roster = members,
            excludeAccountId = null,
            fromAgentReply = false
        ).members.map { it.account.id }.toSet()
        return members.filter { it.account.id in selectedIds || it.account.id in mentionedIds }
    }

    fun hasMessageBodyText(): Boolean {
        var stripped = ROOM_MENTION.replace(draft, " ")
        stripped = EVERYONE_MENTION.replace(stripped, " ")
        members.forEach { member ->
            if (member.account.label.isNotBlank()) {
                val labelRe = Regex(
                    "(?<![\\p{L}\\p{N}_@])@${Regex.escape(member.account.label.trim())}(?![\\p{L}\\p{N}_])",
                    RegexOption.IGNORE_CASE
                )
                stripped = labelRe.replace(stripped, " ")
            }
        }
        return stripped.trim().isNotEmpty()
    }

    fun addAttachments(context: Context, uris: List<Uri>): String? {
        if (uris.isEmpty()) return null
        val current = pendingAttachments.toMutableList()
        var warning: String? = null
        val resolver = context.contentResolver
        for (uri in uris) {
            if (current.size >= MAX_GROUP_ATTACHMENTS) {
                warning = "Maksimal $MAX_GROUP_ATTACHMENTS lampiran per pesan."
                break
            }
            if (current.any { it.uri == uri }) continue
            var name = "lampiran_${System.currentTimeMillis()}"
            var size = -1L
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (nameIdx >= 0) {
                                cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                            }
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                size = cursor.getLong(sizeIdx)
                            }
                        }
                    }
            }
            if (size > MAX_ATTACHMENT_BYTES) {
                warning = "Ukuran file maksimal 6 MB per lampiran ($name terlalu besar)."
                continue
            }
            val mime = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
            current.add(
                PendingGroupAttachment(
                    id = "${SystemClock.elapsedRealtimeNanos()}_${current.size}",
                    uri = uri,
                    fileName = name,
                    mimeType = mime,
                    sizeBytes = size.coerceAtLeast(0L)
                )
            )
        }
        pendingAttachments = current
        return warning
    }

    fun removeAttachment(id: String) {
        pendingAttachments = pendingAttachments.filterNot { it.id == id }
    }

    fun appendDictatedText(spoken: String) {
        val clean = spoken.trim()
        if (clean.isEmpty()) return
        val current = draft
        val sep = if (current.isEmpty() || current.endsWith(" ") || current.endsWith("\n")) "" else " "
        draft = "$current$sep$clean"
    }

    fun startCall(targets: List<RoomMember>) {
        val ready = targets.filter { it.hasSavedCookie }
        if (ready.isEmpty()) {
            errorMessage = "Pilih akun yang sudah login untuk memulai call."
            return
        }
        callMemberIds = ready.map { it.account.id }.toSet()
        selectedIds = callMemberIds
        errorMessage = null
    }

    fun endCall() {
        callMemberIds = emptySet()
        onCallEnded()
    }

    fun agentPromptFor(member: RoomMember): String =
        spaceClient.buildAgentInstructionPrompt(config, member)

    fun startReplyTo(message: SpaceMessage): RoomMember? {
        replyingTo = message
        val matched = findMemberForMessage(message)
        if (matched != null) {
            selectedIds = selectedIds + matched.account.id
        }
        return matched
    }

    fun tagMemberOnlyFromMessage(message: SpaceMessage): RoomMember? {
        // Swipe right: tag account only without quoting the message
        replyingTo = null
        val matched = findMemberForMessage(message)
        if (matched != null) {
            selectedIds = selectedIds + matched.account.id
            if (!draft.contains("@${matched.mention}", ignoreCase = true)) {
                val sep = if (draft.isEmpty() || draft.endsWith(" ")) "" else " "
                draft = "$draft$sep@${matched.mention} "
            }
            return matched
        }
        if (activeMentionQuery() == null) {
            val sep = if (draft.isEmpty() || draft.endsWith(" ")) "" else " "
            draft = "$draft$sep@"
        }
        return null
    }

    private fun findMemberForMessage(message: SpaceMessage): RoomMember? {
        if (message.role == "agent") {
            members.firstOrNull { it.mention.equals(message.sender, ignoreCase = true) }
                ?.let { return it }
            val byLabel = members.filter {
                it.account.label.equals(message.sender, ignoreCase = true)
            }
            // Ambiguous label: never guess which account sent it.
            return byLabel.singleOrNull()
        }
        val firstMention = message.mentions.firstOrNull()
        if (!firstMention.isNullOrBlank()) {
            return members.firstOrNull { it.mention.equals(firstMention, ignoreCase = true) }
        }
        return null
    }

    fun deleteMessage(message: SpaceMessage) {
        if (!config.isConfigured) return
        if (replyingTo?.id == message.id) {
            replyingTo = null
        }
        messages = messages.filterNot { it.id == message.id }
        val activeConfig = config
        scope.launch {
            spaceClient.deleteMessage(activeConfig, message.id).onFailure { err ->
                if (isCurrentGroup(activeConfig)) {
                    errorMessage = err.localizedMessage ?: "Gagal menghapus pesan"
                    refreshNow()
                }
            }
        }
    }

    fun resendMessageToAgents(message: SpaceMessage) {
        if (!config.isConfigured || webBridge == null) return
        val resolution = if (message.mentions.isNotEmpty()) {
            // Stored mentions are exact handles; match them exactly, never
            // by compacted alias (audit B8).
            val exactHandles = message.mentions.map { it.lowercase(Locale.ROOT) }.toSet()
            MentionResolution(
                members = members.filter { it.mention.lowercase(Locale.ROOT) in exactHandles },
                ambiguousHandles = emptyList()
            )
        } else {
            resolveMentions(message.text, members, excludeAccountId = null, fromAgentReply = false)
        }
        if (resolution.ambiguousHandles.isNotEmpty()) {
            errorMessage = "Mention ambigu (${resolution.ambiguousHandles.joinToString(", ") { "@$it" }}) " +
                "cocok ke lebih dari satu akun; tidak ada yang dibangunkan. Pakai @handle persis."
            return
        }
        // Only accounts mentioned in the original message are woken.
        val targets = resolution.members
        if (targets.isEmpty()) {
            errorMessage = "Pesan ini tidak men-tag akun mana pun. Tag akun tujuan dulu, lalu kirim ulang."
            return
        }
        errorMessage = null
        val outboxId = UUID.randomUUID().toString()
        onOutboxEnqueue(targets.map { member ->
            OutboxEntry(
                messageId = outboxId, groupId = config.groupId,
                rootMessageId = message.id,
                senderAccountId = TEAM_OWNER_ID, senderLabel = "Anda",
                recipientAccountId = member.account.id,
                recipientLabel = member.account.label, text = message.text
            )
        })
        launchParallelAgentRelay(
            activeConfig = config,
            targets = targets,
            roster = members,
            latestUserText = message.text,
            replyTo = null,
            fromSender = null,
            relayDepth = 0,
            afterMessageId = message.id,
            budget = RelayBudget.forRoot(config, message.id, targets.size),
            senderAccountId = null,
            outboxMessageId = outboxId
        )
    }

    fun clearReplyTarget() {
        replyingTo = null
    }

    fun clearHistory() {
        if (!config.isConfigured || isSending) return
        cancelDispatch()
        sendJob?.cancel()
        replyingTo = null
        // Capture now: reading `config` inside the launch could clear the
        // group the user switched to in the meantime.
        val clearConfig = config
        scope.launch {
            spaceClient.clearRoom(clearConfig).onSuccess {
                if (isCurrentGroup(clearConfig)) {
                    messages = emptyList()
                    lastMessageId = 0L
                    errorMessage = null
                }
            }.onFailure { err ->
                if (isCurrentGroup(clearConfig)) {
                    errorMessage = err.localizedMessage ?: "Gagal membersihkan room"
                }
            }
        }
    }

    fun invalidate(accountId: String) {
        // Stop only this account's turns; do not kill other members' work.
        cancelDispatchForAccounts(setOf(accountId))
        allMembers = allMembers.filterNot { it.account.id == accountId }
        groups.forEach { group ->
            if (accountId in group.memberAccountIds) {
                spaceClient.updateGroup(
                    group.id,
                    group.name,
                    group.memberAccountIds - accountId,
                    group.accentId,
                    group.iconId
                )
            }
        }
        groups = spaceClient.loadGroups()
        config = spaceClient.loadConfig()
        refreshActiveMembers()
        selectedIds = selectedIds - accountId
        memberWakeStatuses = memberWakeStatuses - accountId
    }

    fun send(context: Context): String? {
        if (!config.isConfigured) return "Ruang lokal belum siap."
        if (isSending) return "Sedang mengirim pesan..."

        val rawInput = draft.trim()
        val attachedItems = pendingAttachments.toList()
        if (rawInput.isEmpty() && attachedItems.isEmpty()) return "Tulis pesan atau lampirkan file terlebih dahulu."

        // @semua inside quotes/code/examples is not an instruction, and it
        // only ever wakes members of the currently active group.
        val unquotedInput = stripQuotedAndCode(rawInput)
        val wantsEveryone = EVERYONE_MENTION.containsMatchIn(unquotedInput)
        val mentionResolution = resolveMentions(
            text = rawInput,
            roster = members,
            excludeAccountId = null,
            fromAgentReply = false
        )
        if (!wantsEveryone && mentionResolution.ambiguousHandles.isNotEmpty()) {
            return "Mention ambigu (" +
                mentionResolution.ambiguousHandles.joinToString(", ") { "@$it" } +
                ") cocok ke lebih dari satu akun, jadi tidak ada yang dibangunkan. " +
                "Pakai @handle persis dari daftar anggota."
        }
        val explicitRecipients = when {
            wantsEveryone -> members
            else -> members.filter {
                it.account.id in selectedIds ||
                    it.account.id in mentionResolution.members.map { m -> m.account.id }
            }.ifEmpty {
                // Voice-call turns go only to the accounts in the call.
                members.filter { it.account.id in callMemberIds }
            }
        }
        if (explicitRecipients.isEmpty()) {
            return "Tag minimal satu anggota grup (@nama) atau ketuk Semua untuk men-tag semua anggota grup aktif."
        }
        val dispatchTargets = explicitRecipients
        // The board auto-fills after the message is posted (stable id =
        // idempotency key), never from an unsent draft.

        val replyTarget = replyingTo
        val mentionHandles = explicitRecipients.map { it.mention }
        val effectiveInput = rawInput.ifEmpty {
            if (attachedItems.size == 1) "Tolong periksa file lampiran ini." else "Tolong periksa ${attachedItems.size} file lampiran ini."
        }
        val bodyText = buildString {
            val missingPrefix = explicitRecipients
                .filter { member -> !effectiveInput.contains("@${member.mention}", ignoreCase = true) }
                .joinToString(" ") { "@${it.mention}" }
            if (missingPrefix.isNotEmpty()) {
                append(missingPrefix)
                append(" ")
            }
            append(effectiveInput)
        }
        val attachmentBadgeLines = if (attachedItems.isNotEmpty()) {
            attachedItems.joinToString("\n") { item ->
                val sizeLabel = formatAttachmentSize(item.sizeBytes)
                if (sizeLabel.isNotEmpty()) {
                    "📎 Lampiran diminta: ${item.fileName} ($sizeLabel)"
                } else {
                    "📎 Lampiran diminta: ${item.fileName}"
                }
            }
        } else {
            ""
        }
        val displayBody = if (attachmentBadgeLines.isNotEmpty()) {
            "$bodyText\n$attachmentBadgeLines"
        } else {
            bodyText
        }
        val formattedText = if (replyTarget != null) {
            val snippet = replyTarget.text.replace('\n', ' ').trim().take(90)
            "↩ ${replyTarget.sender}: \"$snippet\"\n$displayBody"
        } else {
            displayBody
        }

        isSending = true
        errorMessage = null
        draft = ""
        selectedIds = emptySet()
        pendingAttachments = emptyList()
        replyingTo = null

        val activeConfig = config
        val currentRoster = members
        val appContext = context.applicationContext
        val sendGeneration = dispatchGeneration.get()

        sendJob = scope.launch {
            val localPayloads = if (attachedItems.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    readAttachmentPayloads(appContext, attachedItems)
                }
            } else {
                emptyList()
            }
            if (localPayloads.size != attachedItems.size) {
                // One unreadable file fails the whole send; never silently
                // drop it and claim the rest were attached.
                if (sendGeneration == dispatchGeneration.get()) isSending = false
                if (isCurrentGroup(activeConfig)) {
                    draft = rawInput
                    pendingAttachments = attachedItems
                    replyingTo = replyTarget
                    errorMessage = "Gagal membaca sebagian file lampiran " +
                        "(${localPayloads.size}/${attachedItems.size} terbaca, pastikan ukuran <= 6 MB); pesan tidak dikirim."
                }
                return@launch
            }

            val res = spaceClient.postMessage(
                config = activeConfig,
                sender = activeConfig.displayName,
                text = formattedText,
                mentions = mentionHandles,
                role = "user"
            )
            if (sendGeneration == dispatchGeneration.get()) isSending = false
            res.onSuccess { created ->
                // Posted to the group it was written in. If the user has
                // since switched groups (or cancelled), do not mix the
                // result into the new group and do not start its relay.
                if (!isCurrentGroup(activeConfig) ||
                    sendGeneration != dispatchGeneration.get()
                ) {
                    return@onSuccess
                }
                if (messages.none { it.id == created.id }) {
                    messages = (messages + created).takeLast(200)
                }
                lastMessageId = maxOf(lastMessageId, created.id)
                isConnected = true
                runCatching {
                    onUserMessagePosted(
                        created.copy(text = rawInput),
                        activeConfig.groupId,
                        attachedItems
                    )
                }

                if (webBridge != null && dispatchTargets.isNotEmpty()) {
                    val outboxId = UUID.randomUUID().toString()
                    // Saved locally first: kill/blank never loses it and
                    // retry reuses this ID (recipient dedupes by receipt).
                    onOutboxEnqueue(dispatchTargets.map { member ->
                        OutboxEntry(
                            messageId = outboxId,
                            groupId = activeConfig.groupId,
                            rootMessageId = created.id,
                            senderAccountId = TEAM_OWNER_ID,
                            senderLabel = activeConfig.displayName,
                            recipientAccountId = member.account.id,
                            recipientLabel = member.account.label,
                            text = bodyText
                        )
                    })
                    // Owner action clears held wakes / wake counts.
                    dispatchTargets.forEach { member ->
                        wakeGate(
                            activeConfig.groupId, TEAM_OWNER_ID,
                            activeConfig.displayName, member.account.id,
                            member.account.label, outboxId, bodyText,
                            created.id, 0,
                            currentRoster.map { it.account.id }.toSet()
                        )
                    }
                    launchParallelAgentRelay(
                        activeConfig = activeConfig,
                        targets = dispatchTargets,
                        roster = currentRoster,
                        latestUserText = bodyText,
                        replyTo = replyTarget,
                        fromSender = null,
                        relayDepth = 0,
                        afterMessageId = created.id,
                        attachments = localPayloads,
                        budget = RelayBudget.forRoot(
                            activeConfig, created.id, dispatchTargets.size
                        ),
                        senderAccountId = null,
                        outboxMessageId = outboxId
                    )
                }
            }.onFailure { err ->
                if (!isCurrentGroup(activeConfig)) return@onFailure
                draft = rawInput
                pendingAttachments = attachedItems
                replyingTo = replyTarget
                errorMessage = err.localizedMessage ?: "Gagal mengirim pesan ke Space"
            }
        }
        return null
    }

    private fun phaseForProgress(status: String): AccountTaskPhase = when {
        status.startsWith("Terkirim ke") -> AccountTaskPhase.SENT
        status.contains("sedang menjawab") || status.contains("memproses") ->
            AccountTaskPhase.REPLYING
        status.startsWith("Mengirim") || status.startsWith("Melampirkan") ->
            AccountTaskPhase.TYPING
        status.startsWith("Antre") -> AccountTaskPhase.WAITING
        else -> AccountTaskPhase.WAKING
    }

    /**
     * 1.9.13: chip, banner, Status count, and protection set all
     * derive from QueueTruthPolicy over the same turn records.
     * Failed is never acting; only the semaphore holder acts;
     * ready is capped by eco-aware capacity.
     */
    private fun publishAggregateStatus() {
        val now = System.currentTimeMillis()
        val labelOf = { accountId: String ->
            members.firstOrNull { it.account.id == accountId }
                ?.account?.label ?: accountId
        }
        val liveTurns = activeTurnAccount.entries
            .sortedBy { it.key }
            .map { (token, accountId) ->
                val record = turnRecords[token]
                QueueTruthPolicy.Turn(
                    accountId = accountId,
                    label = record?.label ?: labelOf(accountId),
                    state = if (token in runningTurnTokens) {
                        QueueTruthPolicy.TurnState.ACTING
                    } else {
                        QueueTruthPolicy.TurnState.WAITING
                    },
                    startedAtEpochMs = record?.startedAtEpochMs ?: 0L,
                    lastProgressAtEpochMs =
                        record?.lastProgressAtEpochMs ?: 0L,
                    detail = record?.detail ?: turnStatus[token] ?: ""
                )
            }
        val liveIds = liveTurns.map { it.accountId }.toSet()
        val truth = QueueTruthPolicy.derive(
            turns = liveTurns + failedTurns.values
                .filter { it.accountId !in liveIds },
            capacity = queueCapacity
        )
        actingDispatchAccountId = truth.acting?.accountId
        readyDispatchAccountIds = truth.ready.map { it.accountId }
        waitingDispatchAccountIds = truth.waiting.map { it.accountId }
        failedDispatchAccountIds = truth.failed.map { it.accountId }
        activeDispatchAccountIds = truth.activeAccountIds
        dispatchStatusButtonText = truth.statusButtonText()
        dispatchStatus = QueueTruthPolicy.bannerText(
            truth = truth,
            now = now,
            paused = dispatchPaused,
            ecoLabel = ecoShortLabel,
            offline = !networkOnline
        ).ifBlank { null }
    }

    /** Watchdog loop: runs only while turns exist, 5s tick. */
    private fun ensureWatchdog() {
        if (watchdogJob?.isActive == true) return
        watchdogJob = scope.launch {
            while (activeTurnAccount.isNotEmpty()) {
                delay(5_000L)
                val now = System.currentTimeMillis()
                var changed = false
                turnRecords.entries.toList().forEach { (token, record) ->
                    if (token !in runningTurnTokens) return@forEach
                    val verdict = DispatchWatchdogPolicy.decide(
                        startedAtEpochMs = record.startedAtEpochMs,
                        lastProgressAtEpochMs =
                            record.lastProgressAtEpochMs,
                        recoveryAttemptedAtEpochMs =
                            record.recoveryAttemptedAtEpochMs,
                        paused = dispatchPaused,
                        now = now
                    )
                    when (verdict.decision) {
                        DispatchWatchdogPolicy.Decision.RECOVER_ONCE -> {
                            record.recoveryAttemptedAtEpochMs = now
                            record.detail = verdict.reason
                            setAccountTaskStatus(
                                record.accountId,
                                AccountTaskPhase.WAKING,
                                "Macet • ${verdict.reason}",
                                turnToken = token
                            )
                            withContext(Dispatchers.Main) {
                                setMemberWakeStatus(
                                    record.accountId,
                                    "Macet • memulihkan"
                                )
                            }
                            runCatching {
                                onDispatchWatchdogRecover(record.accountId)
                            }
                            changed = true
                        }
                        DispatchWatchdogPolicy.Decision.RELEASE_STUCK -> {
                            // Release the serial slot; never resend a
                            // prompt that may already be sent. The
                            // account stays visibly failed/blocker
                            // for handoff, queue advances.
                            failedTurns[record.accountId] =
                                QueueTruthPolicy.Turn(
                                    accountId = record.accountId,
                                    label = record.label,
                                    state = QueueTruthPolicy.TurnState.FAILED,
                                    startedAtEpochMs =
                                        record.startedAtEpochMs,
                                    lastProgressAtEpochMs = now,
                                    detail = verdict.reason
                                )
                            setAccountTaskStatus(
                                record.accountId,
                                AccountTaskPhase.FAILED,
                                "Blocker: ${verdict.reason}. " +
                                    "Handoff ke anggota grup aktif lain " +
                                    "atau ketuk chip untuk pulihkan.",
                                turnToken = token
                            )
                            withContext(Dispatchers.Main) {
                                setMemberWakeStatus(
                                    record.accountId, "Gagal"
                                )
                            }
                            cancelledTurnTokens.add(token)
                            turnJobs[token]?.cancel()
                            changed = true
                        }
                        DispatchWatchdogPolicy.Decision.WARN_LONG -> {
                            if (record.detail != verdict.reason) {
                                record.detail = verdict.reason
                                changed = true
                            }
                        }
                        DispatchWatchdogPolicy.Decision.OK -> Unit
                    }
                }
                withContext(Dispatchers.Main) { publishAggregateStatus() }
                if (!changed && activeTurnAccount.isEmpty()) break
            }
        }
    }

    private fun launchParallelAgentRelay(
        activeConfig: SpaceConfig,
        targets: List<RoomMember>,
        roster: List<RoomMember>,
        latestUserText: String,
        replyTo: SpaceMessage?,
        fromSender: String? = null,
        relayDepth: Int = 0,
        afterMessageId: Long,
        attachments: List<LocalAttachmentPayload> = emptyList(),
        budget: RelayBudget,
        senderAccountId: String?,
        outboxMessageId: String = "",
        bypassWakeGate: Boolean = false
    ) {
        val bridge = webBridge ?: return
        // Never dispatch into a group the user has already left.
        if (!isCurrentGroup(activeConfig)) return
        val effectiveOutboxId = outboxMessageId.ifBlank {
            UUID.randomUUID().toString()
        }
        // Estafet/handoff also lands in the outbox before dispatch.
        onOutboxEnqueue(targets.map { member ->
            OutboxEntry(
                messageId = effectiveOutboxId, groupId = activeConfig.groupId,
                rootMessageId = afterMessageId,
                senderAccountId = senderAccountId ?: TEAM_OWNER_ID,
                senderLabel = fromSender ?: "Anda",
                recipientAccountId = member.account.id,
                recipientLabel = member.account.label,
                text = latestUserText, relayDepth = relayDepth
            )
        })
        val generation = dispatchGeneration.get()
        val job = scope.launch {
            val failures = mutableListOf<String>()
            val notes = mutableListOf<String>()

            // Targets must still be members of this group right now.
            val currentMemberIds = groups.firstOrNull { it.id == activeConfig.groupId }
                ?.memberAccountIds?.toSet()
            val inGroupTargets = targets.distinctBy { it.account.id }.filter { member ->
                currentMemberIds == null || member.account.id in currentMemberIds
            }
            if (inGroupTargets.size != targets.distinctBy { it.account.id }.size) {
                notes.add("Sebagian target bukan lagi anggota grup ini dan tidak dibangunkan.")
            }

            // Global budget + sender->target dedup for the whole root
            // message (audit B8): branching cannot multiply turns without
            // bound, and the same pair is never woken twice per root.
            val reservedTargets = mutableListOf<RoomMember>()
            for (member in inGroupTargets) {
                // Wake budget: agent->agent mention storms are held in
                // Papan Kerja, never dropped, never wake outside group.
                if (!bypassWakeGate && senderAccountId != null) {
                    val allowed = runCatching {
                        wakeGate(
                            activeConfig.groupId, senderAccountId,
                            fromSender ?: senderAccountId, member.account.id,
                            member.account.label, effectiveOutboxId,
                            latestUserText, afterMessageId, relayDepth,
                            roster.map { it.account.id }.toSet()
                        )
                    }.getOrDefault(true)
                    if (!allowed) {
                        notes.add(
                            "Bangun ${member.account.label} tertahan " +
                                "anggaran; terlihat di Papan Kerja."
                        )
                        setAccountTaskStatusIfIdle(
                            member.account.id, AccountTaskPhase.WAITING,
                            "Tertahan anggaran bangun"
                        )
                        continue
                    }
                }
                when (budget.tryReserve(senderAccountId, member.account.id)) {
                    RelayBudget.ReserveResult.RESERVED -> reservedTargets.add(member)
                    RelayBudget.ReserveResult.DUPLICATE_PAIR -> {
                        notes.add("Estafet ke ${member.account.label} dilewati (sudah pernah dari pengirim yang sama untuk pesan ini).")
                        setAccountTaskStatusIfIdle(
                            member.account.id, AccountTaskPhase.FAILED,
                            "Estafet duplikat untuk pesan ini, dilewati"
                        )
                    }
                    RelayBudget.ReserveResult.BUDGET_EXHAUSTED -> {
                        notes.add("Budget estafet pesan ini habis (${budget.maxTotalTurns} turn); ${member.account.label} tidak dibangunkan.")
                        setAccountTaskStatusIfIdle(
                            member.account.id, AccountTaskPhase.FAILED,
                            "Budget estafet pesan ini habis (${budget.maxTotalTurns} turn)"
                        )
                    }
                }
            }

            val readyTargets = mutableListOf<RoomMember>()
            for (member in reservedTargets) {
                if (!member.hasSavedCookie) {
                    onOutboxFailed(
                        effectiveOutboxId, member.account.id,
                        "Belum login di muse.ai", true
                    )
                    failures.add("${member.account.label} belum login di muse.ai")
                    setAccountTaskStatusIfIdle(
                        member.account.id, AccountTaskPhase.FAILED,
                        "Belum login di muse.ai"
                    )
                } else {
                    readyTargets.add(member)
                }
            }

            if (readyTargets.isEmpty()) {
                val combined = (failures + notes).distinct()
                if (combined.isNotEmpty() && isCurrentGroup(activeConfig) &&
                    generation == dispatchGeneration.get()
                ) {
                    errorMessage = combined.joinToString(" | ")
                }
                return@launch
            }

            // History excludes the root/latest message itself (it is sent
            // separately as the newest prompt): less duplication, less leak.
            val snapshotMessages = messages.filter { it.id < afterMessageId }
            // 1.9.9 priority: blocker, stage owner, deadline, FIFO.
            // Weekly guard: nearly-exhausted Muse go last for heavy
            // work with a handoff warning (no quota-bypass rotation).
            val prioritizedTargets = run {
                val items = readyTargets.mapIndexed { index, member ->
                    val task = accountTaskStatuses[member.account.id]
                    val remaining = member.account.usageQuota
                        ?.weeklyUsedPercent?.let { 100 - it }
                    if (remaining != null &&
                        WeeklyGuardPolicy.evaluate(remaining) !=
                        WeeklyGuardPolicy.Guard.OK
                    ) {
                        notes.add(
                            WeeklyGuardPolicy.warningText(
                                member.account.label, remaining
                            )
                        )
                    }
                    QueuePriorityPolicy.Item(
                        accountId = member.account.id,
                        isBlocker = task?.detail
                            ?.contains("blocker", ignoreCase = true) == true,
                        isStageOwner = task != null &&
                            task.phase != AccountTaskPhase.WAITING,
                        sequence = index.toLong() +
                            if (WeeklyGuardPolicy.evaluate(remaining) ==
                                WeeklyGuardPolicy.Guard.NO_HEAVY
                            ) 10_000L else 0L
                    )
                }
                val order = QueuePriorityPolicy.sort(items)
                    .map { it.accountId }
                readyTargets.sortedBy { order.indexOf(it.account.id) }
            }
            val tokensByAccount = prioritizedTargets.associate { member ->
                val token = turnTokenSeq.incrementAndGet()
                activeTurnAccount[token] = member.account.id
                failedTurns.remove(member.account.id)
                val turnNow = System.currentTimeMillis()
                turnRecords[token] = TurnRecord(
                    accountId = member.account.id,
                    label = member.account.label,
                    startedAtEpochMs = turnNow,
                    lastProgressAtEpochMs = turnNow
                )
                turnStatus[token] = if (!fromSender.isNullOrBlank()) {
                    "Estafet $fromSender -> ${member.account.label}..."
                } else {
                    "Bangun..."
                }
                setAccountTaskStatus(
                    member.account.id, AccountTaskPhase.WAITING,
                    "Antre giliran", turnToken = token, rootKey = budget.rootKey
                )
                member.account.id to token
            }
            ensureWatchdog()
            withContext(Dispatchers.Main) {
                if (generation == dispatchGeneration.get()) {
                    prioritizedTargets.forEach { setMemberWakeStatus(it.account.id, "Menyiapkan") }
                    publishAggregateStatus()
                }
            }

            try {
                // Supervisor: cancelling one member's turn (removed from the
                // group / invalidated) must not cancel its siblings.
                supervisorScope {
                    prioritizedTargets.map { member ->
                        async(Dispatchers.Default) {
                            val token = tokensByAccount.getValue(member.account.id)
                            turnJobs[token] = coroutineContext[Job] ?: return@async
                            val mutex = accountMutexes.computeIfAbsent(member.account.id) { Mutex() }
                            var permitAcquired = false
                            try {
                                // Account mutex BEFORE the global semaphore
                                // (audit B13): a queued second turn for the
                                // same account must not hold a permit that
                                // starves other accounts. No tryAcquire
                                // queue-jumping either.
                                mutex.withLock {
                                    if (token in cancelledTurnTokens ||
                                        generation != dispatchGeneration.get()
                                    ) {
                                        return@withLock
                                    }
                                    turnStatus[token] = "Antre: ${member.account.label}..."
                                    withContext(Dispatchers.Main) {
                                        if (generation == dispatchGeneration.get()) {
                                            publishAggregateStatus()
                                        }
                                    }
                                    // Fair queue: account mutex first (above),
                                    // then the global permit, so one account's
                                    // queued turns never starve the others.
                                    setAccountTaskStatus(
                                        member.account.id, AccountTaskPhase.WAITING,
                                        "Antre izin jalan paralel",
                                        turnToken = token, rootKey = budget.rootKey
                                    )
                                    // Jeda Semua: hold here, keeping the
                                    // turn/outbox/board intact, until
                                    // Lanjutkan or cancellation.
                                    while (dispatchPaused &&
                                        token !in cancelledTurnTokens &&
                                        generation == dispatchGeneration.get()
                                    ) {
                                        turnStatus[token] =
                                            "Antre dijeda: ${member.account.label}"
                                        delay(500L)
                                    }
                                    dispatchSemaphore.acquire()
                                    permitAcquired = true
                                    runningTurnTokens.add(token)
                                    withContext(Dispatchers.Main) {
                                        if (generation ==
                                            dispatchGeneration.get()
                                        ) {
                                            publishAggregateStatus()
                                        }
                                    }
                                    try {
                                        val stillMember = groups
                                            .firstOrNull { it.id == activeConfig.groupId }
                                            ?.memberAccountIds
                                            ?.contains(member.account.id) == true
                                        if (token in cancelledTurnTokens ||
                                            generation != dispatchGeneration.get() ||
                                            !isCurrentGroup(activeConfig) ||
                                            !stillMember
                                        ) {
                                            if (!stillMember) {
                                                setAccountTaskStatus(
                                                    member.account.id,
                                                    AccountTaskPhase.FAILED,
                                                    "Bukan lagi anggota grup aktif",
                                                    turnToken = token,
                                                    rootKey = budget.rootKey
                                                )
                                            }
                                            return@withLock
                                        }
                                        onOutboxSending(
                                            effectiveOutboxId, member.account.id
                                        )
                                        setAccountTaskStatus(
                                            member.account.id, AccountTaskPhase.WAKING,
                                            "Membangunkan akun",
                                            turnToken = token, rootKey = budget.rootKey
                                        )
                                        val turnResult = bridge.dispatchTurn(
                                            member = member,
                                            roomName = activeConfig.normalizedRoom,
                                            allMembers = roster,
                                            recentMessages = snapshotMessages,
                                            latestUserText = latestUserText,
                                            replyTo = replyTo,
                                            fromSender = fromSender,
                                            relayDepth = relayDepth,
                                            attachments = attachments,
                                            replyStableMs = if (member.account.id in callMemberIds) {
                                                CALL_REPLY_STABLE_MS
                                            } else {
                                                GROUP_REPLY_STABLE_MS
                                            },
                                            groupInstruction = listOf(
                                                activeConfig.instructionTemplate,
                                                runCatching {
                                                    boardSummaryProvider(
                                                        member.account.id,
                                                        activeConfig.groupId
                                                    )
                                                }.getOrDefault("")
                                            ).filter { it.isNotBlank() }
                                                .joinToString("\n\n"),
                                            historySinceEpochMs = activeConfig
                                                .memberJoinedAtEpochMs[member.account.id] ?: 0L,
                                            onProgress = { status ->
                                                val labeledStatus = if (!fromSender.isNullOrBlank()) {
                                                    "Estafet: $status"
                                                } else {
                                                    status
                                                }
                                                // Stale generation writes nothing.
                                                if (generation == dispatchGeneration.get() &&
                                                    token !in cancelledTurnTokens
                                                ) {
                                                    turnStatus[token] = labeledStatus
                                                    turnRecords[token]?.let { record ->
                                                        record.lastProgressAtEpochMs =
                                                            System.currentTimeMillis()
                                                        record.detail = status
                                                    }
                                                    setAccountTaskStatus(
                                                        member.account.id,
                                                        phaseForProgress(status),
                                                        status,
                                                        turnToken = token,
                                                        rootKey = budget.rootKey
                                                    )
                                                    scope.launch(Dispatchers.Main) {
                                                        if (generation == dispatchGeneration.get()) {
                                                            setMemberWakeStatus(member.account.id, labeledStatus)
                                                            publishAggregateStatus()
                                                        }
                                                    }
                                                }
                                            }
                                        )

                                        withContext(Dispatchers.Main) {
                                            // Group/generation changed mid-turn:
                                            // drop the result instead of mixing
                                            // it into the new group.
                                            if (generation != dispatchGeneration.get() ||
                                                token in cancelledTurnTokens ||
                                                !isCurrentGroup(activeConfig)
                                            ) {
                                                return@withContext
                                            }
                                            turnResult.onSuccess { replyText ->
                                                failedTurns.remove(member.account.id)
                                                onOutboxDelivered(
                                                    effectiveOutboxId,
                                                    member.account.id,
                                                    member.account.label
                                                )
                                                setMemberWakeStatus(member.account.id, "Siap")
                                                fetchIncremental(initial = false, expectedConfig = activeConfig)
                                                val estafet = resolveMentions(
                                                    text = replyText,
                                                    roster = roster,
                                                    excludeAccountId = member.account.id,
                                                    fromAgentReply = true
                                                )
                                                if (estafet.ambiguousHandles.isNotEmpty()) {
                                                    notes.add(
                                                        "Mention ambigu dari ${member.account.label} (" +
                                                            estafet.ambiguousHandles.joinToString(", ") { "@$it" } +
                                                            ") tidak membangunkan akun mana pun."
                                                    )
                                                }
                                                val estafetTargets = estafet.members
                                                // Dedup bound to room + root +
                                                // this exact turn token: it only
                                                // stops a double-post of THIS
                                                // turn. An identical reply from
                                                // another turn/account is never
                                                // swallowed.
                                                if (postedReplyKeys.size > 1024) {
                                                    postedReplyKeys.clear()
                                                }
                                                val replyKey = "${budget.rootKey}|turn=$token|" +
                                                    "${member.account.id}|depth=$relayDepth|" +
                                                    "after=$afterMessageId|" +
                                                    "${replyText.trim().length}:" +
                                                    replyText.trim().hashCode()
                                                var publishedReply: SpaceMessage? = null
                                                if (postedReplyKeys.add(replyKey)) {
                                                    spaceClient.postMessage(
                                                        config = activeConfig,
                                                        sender = member.account.label,
                                                        text = replyText,
                                                        mentions = estafetTargets.map { it.mention },
                                                        role = "agent"
                                                    ).onSuccess { savedReply ->
                                                        publishedReply = savedReply
                                                        setAccountTaskStatus(
                                                            member.account.id,
                                                            AccountTaskPhase.SENT,
                                                            "Balasan terkirim ke grup",
                                                            turnToken = token,
                                                            rootKey = budget.rootKey
                                                        )
                                                        if (isCurrentGroup(activeConfig) &&
                                                            messages.none { it.id == savedReply.id }
                                                        ) {
                                                            messages = (messages + savedReply).takeLast(200)
                                                            lastMessageId = maxOf(lastMessageId, savedReply.id)
                                                        }
                                                    }.onFailure { err ->
                                                        postedReplyKeys.remove(replyKey)
                                                        setAccountTaskStatus(
                                                            member.account.id,
                                                            AccountTaskPhase.FAILED,
                                                            err.localizedMessage
                                                                ?: "Gagal menyimpan balasan ke grup",
                                                            turnToken = token,
                                                            rootKey = budget.rootKey
                                                        )
                                                        val clean = err.localizedMessage?.takeIf { it.isNotBlank() } ?: "gagal simpan ke Space"
                                                        failures.add(
                                                            if (clean.contains("DNS") || clean.contains("koneksi", ignoreCase = true) || clean.contains("jaringan", ignoreCase = true)) {
                                                                clean
                                                            } else {
                                                                "${member.account.label}: $clean"
                                                            }
                                                        )
                                                    }
                                                }

                                                onAgentReply(
                                                    member, replyText,
                                                    activeConfig.groupId,
                                                    publishedReply?.id ?: 0L
                                                )

                                                val savedMsg = publishedReply
                                                if (savedMsg != null &&
                                                    estafetTargets.isNotEmpty() &&
                                                    relayDepth < MAX_AGENT_RELAY_DEPTH &&
                                                    generation == dispatchGeneration.get() &&
                                                    isCurrentGroup(activeConfig)
                                                ) {
                                                    launchParallelAgentRelay(
                                                        activeConfig = activeConfig,
                                                        targets = estafetTargets,
                                                        roster = roster,
                                                        latestUserText = replyText,
                                                        replyTo = savedMsg,
                                                        fromSender = member.account.label,
                                                        relayDepth = relayDepth + 1,
                                                        afterMessageId = savedMsg.id,
                                                        budget = budget,
                                                        senderAccountId = member.account.id
                                                    )
                                                } else if (estafetTargets.isNotEmpty() &&
                                                    relayDepth >= MAX_AGENT_RELAY_DEPTH
                                                ) {
                                                    notes.add("Estafet berhenti di kedalaman maksimum ($MAX_AGENT_RELAY_DEPTH).")
                                                }
                                            }.onFailure { err ->
                                                if (err is CancellationException) throw err
                                                val classified =
                                                    FailureClassifier.classify(
                                                        err.localizedMessage,
                                                        member.account.label
                                                    )
                                                onOutboxFailed(
                                                    effectiveOutboxId,
                                                    member.account.id,
                                                    err.localizedMessage
                                                        ?: "Gagal menjawab",
                                                    classified.permanent
                                                )
                                                failedTurns[member.account.id] =
                                                    QueueTruthPolicy.Turn(
                                                        accountId = member.account.id,
                                                        label = member.account.label,
                                                        state = QueueTruthPolicy.TurnState.FAILED,
                                                        startedAtEpochMs =
                                                            turnRecords[token]
                                                                ?.startedAtEpochMs ?: 0L,
                                                        lastProgressAtEpochMs =
                                                            System.currentTimeMillis(),
                                                        detail = classified.humanStatus
                                                    )
                                                setMemberWakeStatus(member.account.id, "Gagal")
                                                setAccountTaskStatus(
                                                    member.account.id,
                                                    AccountTaskPhase.FAILED,
                                                    classified.humanStatus +
                                                        ". " +
                                                        classified.recoveryAction,
                                                    turnToken = token,
                                                    rootKey = budget.rootKey
                                                )
                                                failures.add(
                                                    classified.humanStatus +
                                                        ". " +
                                                        classified.recoveryAction
                                                )
                                            }
                                        }
                                    } finally {
                                        if (permitAcquired) dispatchSemaphore.release()
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                // This turn was cancelled (generation bump,
                                // member removed, group switch). Siblings in
                                // the supervisor scope are unaffected; the
                                // finally below only removes this token.
                            } finally {
                                markUnreadSuppressed(member.account.id, 5_000L)
                                // Remove ONLY this turn's token. If cancel
                                // already cleared the registry, this is a
                                // no-op and cannot touch a newer turn.
                                runningTurnTokens.remove(token)
                                turnRecords.remove(token)
                                val wasActive = activeTurnAccount.remove(token) != null
                                turnStatus.remove(token)
                                turnJobs.remove(token)
                                cancelledTurnTokens.remove(token)
                                withContext(Dispatchers.Main) {
                                    if (generation == dispatchGeneration.get()) {
                                        onAccountTurnFinished(member.account.id)
                                        if (wasActive &&
                                            activeTurnAccount.values.none { it == member.account.id }
                                        ) {
                                            onAccountIdle(member.account.id)
                                        }
                                        publishAggregateStatus()
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                withContext(Dispatchers.Main) {
                    if (generation == dispatchGeneration.get()) publishAggregateStatus()
                }
            }

            val combined = (failures + notes).distinct()
            if (combined.isNotEmpty() && isCurrentGroup(activeConfig) &&
                generation == dispatchGeneration.get()
            ) {
                errorMessage = combined.joinToString(" | ")
            }
        }
        activeDispatchJobs.add(job)
        job.invokeOnCompletion { activeDispatchJobs.remove(job) }
    }
}

private const val MAX_AGENT_RELAY_DEPTH = 4
private const val MAX_PARALLEL_DISPATCH = WakeQueuePolicy.MAX_PARALLEL_ACTION
private const val GROUP_REPLY_STABLE_MS = 10_000L
private const val CALL_REPLY_STABLE_MS = 2_500L
private val EVERYONE_MENTION = Regex("(?i)(?<![\\p{L}\\p{N}_@])@(semua|all|everyone)(?![\\p{L}\\p{N}_])")
private const val MAX_GROUP_ATTACHMENTS = 3
private const val MAX_ATTACHMENT_BYTES = 6L * 1024L * 1024L
private val ROOM_MENTION = Regex("(?<![\\p{L}\\p{N}_@])@([a-zA-Z0-9_-]+)")
private val ACTIVE_MENTION_QUERY = Regex("(^|\\s)@([a-zA-Z0-9_-]*)$")

private fun readAttachmentPayloads(
    context: Context,
    items: List<PendingGroupAttachment>
): List<LocalAttachmentPayload> {
    val resolver = context.contentResolver
    return items.mapNotNull { item ->
        runCatching {
            val bytes = resolver.openInputStream(item.uri)?.use { input ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_ATTACHMENT_BYTES) return@use null
                    buf.write(chunk, 0, read)
                }
                buf.toByteArray()
            } ?: return@mapNotNull null
            if (bytes.isEmpty()) return@mapNotNull null
            LocalAttachmentPayload(
                fileName = item.fileName,
                mimeType = item.mimeType,
                base64Data = Base64.encodeToString(bytes, Base64.NO_WRAP)
            )
        }.getOrNull()
    }
}

internal fun formatAttachmentSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    return if (kb >= 1024.0) {
        String.format(Locale.US, "%.1f MB", kb / 1024.0)
    } else {
        "${kb.toInt().coerceAtLeast(1)} KB"
    }
}

/**
 * Global estafet budget for ONE root message in ONE group (audit B8):
 * total turns across all branches, plus sender->target pair dedup.
 * Depth alone never bounds a branching relay; this does.
 */
internal class RelayBudget private constructor(
    val rootKey: String,
    val maxTotalTurns: Int
) {
    enum class ReserveResult { RESERVED, DUPLICATE_PAIR, BUDGET_EXHAUSTED }

    private val usedTurns = AtomicInteger(0)
    private val seenPairs: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun tryReserve(senderAccountId: String?, targetAccountId: String): ReserveResult {
        val pair = "${senderAccountId ?: "user"}->$targetAccountId"
        if (!seenPairs.add(pair)) return ReserveResult.DUPLICATE_PAIR
        while (true) {
            val used = usedTurns.get()
            if (used >= maxTotalTurns) {
                seenPairs.remove(pair)
                return ReserveResult.BUDGET_EXHAUSTED
            }
            if (usedTurns.compareAndSet(used, used + 1)) return ReserveResult.RESERVED
        }
    }

    companion object {
        fun forRoot(config: SpaceConfig, rootMessageId: Long, initialTargets: Int): RelayBudget {
            // Enough for the initial fan-out plus a bounded estafet chain,
            // never unbounded branching.
            val maxTotal = (initialTargets.coerceAtLeast(1) * 2)
                .coerceIn(MIN_RELAY_BUDGET_TURNS, MAX_RELAY_BUDGET_TURNS)
            return RelayBudget(
                rootKey = "${config.groupId}|${config.normalizedRoom}|$rootMessageId",
                maxTotalTurns = maxTotal
            )
        }
    }
}

private const val MIN_RELAY_BUDGET_TURNS = 8
private const val MAX_RELAY_BUDGET_TURNS = 24

internal data class MentionResolution(
    val members: List<RoomMember>,
    /** Alias tokens matching more than one account; nobody is woken for them. */
    val ambiguousHandles: List<String>
)

/**
 * Remove fenced/inline code, blockquote lines, quoted spans, and
 * example lines so a quoted "@handle" / "@semua" example cannot trigger
 * a wake (audit B8). Used for agent replies and @semua detection.
 */
internal fun stripQuotedAndCode(text: String): String {
    var stripped = text
    stripped = Regex("(?s)```.*?```").replace(stripped, " ")
    stripped = Regex("`[^`\\n]*`").replace(stripped, " ")
    stripped = stripped.lineSequence()
        .filterNot { line ->
            val trimmed = line.trimStart()
            trimmed.startsWith(">") ||
                Regex("(?i)^(contoh|example|misal|misalnya|e\\.g\\.)\\b").containsMatchIn(trimmed)
        }
        .joinToString("\n")
    stripped = Regex("\"[^\"]*\"").replace(stripped, " ")
    stripped = Regex("“[^”]*”").replace(stripped, " ")
    stripped = Regex("'[^'\\n]*'").replace(stripped, " ")
    return stripped
}

/**
 * Deterministic mention routing (audit B8):
 * 1. Exact unique @handle is the primary routing key (case-insensitive,
 *    punctuation significant: @muse-1 is not @muse1).
 * 2. A spaced alias (@Account Label / detected name) only routes when it
 *    belongs to exactly one roster member; ambiguous aliases wake nobody
 *    and are reported.
 * 3. Agent replies are stripped of quotes/code/examples first, and
 *    @semua in an agent reply never wakes anyone.
 */
internal fun resolveMentions(
    text: String,
    roster: List<RoomMember>,
    excludeAccountId: String?,
    fromAgentReply: Boolean
): MentionResolution {
    if (text.isBlank() || roster.isEmpty()) {
        return MentionResolution(emptyList(), emptyList())
    }
    val searchable = if (fromAgentReply) stripQuotedAndCode(text) else text
    val candidates = roster.filter { it.account.id != excludeAccountId }

    val resolved = linkedSetOf<String>()
    val ambiguous = linkedSetOf<String>()

    // 1. Exact handles.
    val handleTokens = ROOM_MENTION.findAll(searchable)
        .map { it.groupValues[1].lowercase(Locale.ROOT) }
        .toSet()
    val everyoneTokens = setOf("semua", "all", "everyone")
    for (token in handleTokens) {
        if (token in everyoneTokens) continue
        val exact = candidates.filter { it.mention.lowercase(Locale.ROOT) == token }
        when {
            exact.size == 1 -> resolved.add(exact.first().account.id)
            exact.size > 1 -> ambiguous.add(token)
            else -> {
                // Single-token alias (label without spaces etc.): only if unique.
                val aliasMatches = candidates.filter { member ->
                    listOf(
                        member.account.label,
                        member.account.detectedName.orEmpty(),
                        member.account.vmName.orEmpty()
                    ).any { alias ->
                        alias.trim().lowercase(Locale.ROOT) == token
                    }
                }
                when {
                    aliasMatches.size == 1 -> resolved.add(aliasMatches.first().account.id)
                    aliasMatches.size > 1 -> ambiguous.add(token)
                }
            }
        }
    }

    // 2. Spaced aliases, e.g. "@Muse 1" — exact text, unique owner only.
    val aliasOwners = mutableMapOf<String, MutableList<RoomMember>>()
    candidates.forEach { member ->
        listOf(member.account.label, member.account.detectedName.orEmpty())
            .map { it.trim() }
            .filter { it.contains(' ') }
            .forEach { alias ->
                aliasOwners.getOrPut(alias.lowercase(Locale.ROOT)) { mutableListOf() }
                    .add(member)
            }
    }
    for ((aliasLower, owners) in aliasOwners) {
        val aliasPattern = Regex(
            "(?<![\\p{L}\\p{N}_@])@${Regex.escape(aliasLower)}(?![\\p{L}\\p{N}_])",
            RegexOption.IGNORE_CASE
        )
        if (!aliasPattern.containsMatchIn(searchable)) continue
        val distinctOwners = owners.distinctBy { it.account.id }
        if (distinctOwners.size == 1) {
            resolved.add(distinctOwners.first().account.id)
        } else {
            ambiguous.add(aliasLower)
        }
    }

    return MentionResolution(
        members = candidates.filter { it.account.id in resolved },
        ambiguousHandles = ambiguous.toList()
    )
}

private fun buildRoomMembers(
    accounts: List<MuseAccount>,
    cookieAccountIds: Set<String>
): List<RoomMember> {
    val used = mutableSetOf<String>()
    return accounts.map { account ->
        val base = account.label.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifEmpty { "muse" }
        var mention = base
        var suffix = 2
        while (!used.add(mention)) mention = "$base-${suffix++}"
        RoomMember(
            account = account,
            mention = mention,
            hasSavedCookie = account.id in cookieAccountIds
        )
    }
}
