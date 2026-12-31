package com.museai.container

import java.util.Calendar
import java.util.Locale

/**
 * Papan Kerja auto-fill (1.9.1): one Ruang Ngopi group chat IS the team, and
 * its board fills itself from that group's chat. Owner messages and Muse
 * replies are parsed for tasks, owners/roles, status, deadlines, blockers,
 * decisions/pivots, files/evidence, and handoffs — in natural Indonesian,
 * not only the rigid UPDATE PAPAN line (which stays supported).
 *
 * Every extraction carries its source message, sender, time, and a
 * confidence score. Ambiguous or conflicting extractions go to the owner's
 * confirmation queue instead of silently changing board truth. Ingest is
 * idempotent per message key, so reprocessing or reopening the app never
 * duplicates tasks, decisions, or receipts.
 */
object BoardAutoFill {

    data class MemberRef(
        val accountId: String,
        val label: String,
        val mention: String = ""
    )

    data class IngestInput(
        val groupId: String,
        val messageKey: String,
        val senderAccountId: String = "",
        val senderLabel: String,
        val isOwner: Boolean = false,
        val text: String,
        val atEpochMs: Long = System.currentTimeMillis(),
        val members: List<MemberRef> = emptyList(),
        /** Local shared files already registered from this message. */
        val attachmentFileIds: List<String> = emptyList(),
        val attachmentNames: List<String> = emptyList()
    )

    const val APPLY_CONFIDENCE = 70

    private data class Extraction(
        val kind: String,
        val title: String,
        val detail: String = "",
        val confidence: Int,
        val taskId: String = "",
        val taskTitle: String = "",
        val ownerAccountId: String = "",
        val status: TeamTaskStatus? = null,
        val decisionTitle: String = "",
        val decisionBody: String = "",
        val supersedesId: String = "",
        val role: String = "",
        val roleAccountId: String = "",
        val handoffToAccountId: String = "",
        val dueAtEpochMs: Long = 0L,
        val evidenceText: String = "",
        val evidenceFileId: String = "",
        val conflictReason: String = "",
        val workaroundText: String = "",
        val forwardedText: String = "",
        val openerLabel: String = ""
    )

    fun ingest(state: TeamWorkspaceState, input: IngestInput): TeamWorkspaceState {
        if (input.groupId.isBlank() || input.messageKey.isBlank()) return state
        // Outside-group accounts never update this group's board.
        if (!input.isOwner && input.members.isNotEmpty() &&
            input.members.none { it.accountId == input.senderAccountId }
        ) {
            return state.copy(
                audit = state.audit + TeamHistoryEntry(
                    input.atEpochMs, input.senderLabel,
                    "Update papan ditolak: bukan anggota grup aktif",
                    input.text.take(160)
                ),
                processedMessageKeys = (state.processedMessageKeys +
                    input.messageKey).distinct().takeLast(1000)
            )
        }
        if (input.messageKey in state.processedMessageKeys) return state
        var next = TeamLogic.migrateLegacyBoard(state, input.groupId, input.atEpochMs)
        next = TeamLogic.ensureGroupRoleCards(
            next, input.groupId,
            input.members.map { it.accountId to it.label },
            input.atEpochMs
        )

        val extractions = mutableListOf<Extraction>()
        val text = input.text.trim().take(4000)

        // Rigid line first; it is never also parsed as natural language.
        TeamLogic.parseBoardUpdate(text)?.let { update ->
            extractions += boardUpdateExtractions(next, input, update)
        }
        val naturalText = text.lineSequence()
            .filterNot { it.trim().startsWith("UPDATE PAPAN", ignoreCase = true) }
            .joinToString("\n")
        clauses(naturalText).forEach { clause ->
            extractions += parseClause(next, input, clause)
        }
        // Attachments registered locally by the store become board evidence.
        input.attachmentFileIds.forEachIndexed { index, fileId ->
            val name = input.attachmentNames.getOrElse(index) { "lampiran" }
            val task = matchingTask(next, input.groupId, name)
                ?: senderActiveTask(next, input)
            extractions += Extraction(
                kind = "FILE",
                title = "File lokal terdaftar: $name",
                detail = "Lampiran chat tersimpan di file bersama lokal Papan Kerja",
                confidence = 95,
                taskId = task?.id ?: "",
                taskTitle = task?.title ?: "",
                evidenceText = "File lokal: $name",
                evidenceFileId = fileId
            )
        }

        val seen = mutableSetOf<String>()
        var appliedSummaries = mutableListOf<String>()
        extractions.forEach { extraction ->
            val dedupeKey = extraction.kind + "|" +
                normalize(extraction.title) + "|" +
                extraction.ownerAccountId + "|" +
                (extraction.status?.name ?: "") + "|" +
                extraction.handoffToAccountId
            if (!seen.add(dedupeKey)) return@forEach
            // 1.9.6 anti dobel: a brand-new task overlapping a running
            // task warns via the confirmation queue, never silently
            // duplicates and never hard-blocks.
            var effective = extraction
            // Each Muse edits only its own section (owner exempt).
            if (!input.isOwner && extraction.kind in setOf(
                    "TASK", "STATUS", "BLOCKER", "WORKAROUND", "FORWARDED",
                    "UNBLOCKED", "FILE"
                ) && extraction.conflictReason.isBlank()
            ) {
                val targetTask = resolveTask(next, input, extraction)
                if (targetTask != null &&
                    targetTask.ownerAccountId.isNotBlank() &&
                    targetTask.ownerAccountId != input.senderAccountId &&
                    targetTask.handoffToAccountId != input.senderAccountId
                ) {
                    val ownerLabel = input.members.firstOrNull {
                        it.accountId == targetTask.ownerAccountId
                    }?.label ?: next.roleCards.firstOrNull {
                        it.accountId == targetTask.ownerAccountId &&
                            it.groupId == input.groupId
                    }?.name ?: "Muse pemilik tugas"
                    effective = extraction.copy(
                        conflictReason = "Tugas ini bagian $ownerLabel. " +
                            "Minta handoff dari $ownerLabel atau terima " +
                            "update ini sebagai konfirmasi pemilik."
                    )
                }
            }
            if (extraction.kind in setOf("TASK", "STATUS", "BLOCKER") &&
                extraction.conflictReason.isBlank() &&
                resolveTask(next, input, extraction) == null
            ) {
                val overlap = Warkop196Logic.findOverlap(
                    next, input.groupId,
                    extraction.taskTitle.ifBlank { extraction.title },
                    evidenceFileId = extraction.evidenceFileId
                )
                if (overlap != null) {
                    val ownerLabel = input.members.firstOrNull {
                        it.accountId == overlap.task.ownerAccountId
                    }?.label ?: next.roleCards.firstOrNull {
                        it.accountId == overlap.task.ownerAccountId &&
                            it.groupId == input.groupId
                    }?.name ?: overlap.task.ownerAccountId.ifBlank { "belum ada pemilik" }
                    effective = extraction.copy(
                        conflictReason = "Mirip tugas \"${overlap.task.title}\" " +
                            "milik $ownerLabel (${overlap.reason}). " +
                            "Terima hanya bila memang tugas berbeda."
                    )
                }
            }
            val mustConfirm = effective.confidence < APPLY_CONFIDENCE ||
                effective.conflictReason.isNotBlank()
            next = if (mustConfirm) {
                queueConfirmation(next, input, effective)
            } else {
                appliedSummaries += effective.title
                recordSource(
                    applyExtraction(next, input, effective),
                    input, effective, applied = true
                )
            }
        }

        // The sender Muse's role card journal/heartbeat follows its chat.
        if (!input.isOwner && input.senderAccountId.isNotBlank() &&
            input.members.any { it.accountId == input.senderAccountId }
        ) {
            val summary = appliedSummaries.firstOrNull()
                ?: text.replace('\n', ' ').take(160)
            val card = TeamLogic.boardRoleCards(next, input.groupId)
                .firstOrNull { it.accountId == input.senderAccountId }
            next = TeamLogic.addJournalUpdate(
                next, input.senderAccountId, input.senderLabel,
                role = card?.role ?: "",
                statusText = card?.statusText ?: "",
                update = summary,
                now = input.atEpochMs,
                groupId = input.groupId,
                wakeStatus = "Aktif • anggota grup aktif"
            )
        }

        return next.copy(
            processedMessageKeys = (next.processedMessageKeys + input.messageKey)
                .distinct().takeLast(1000)
        )
    }

    fun acceptConfirmation(
        state: TeamWorkspaceState,
        confirmationId: String,
        actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val pending = state.pendingConfirmations
            .firstOrNull { it.id == confirmationId } ?: return state
        val input = IngestInput(
            groupId = pending.groupId,
            messageKey = pending.sourceMessageKey,
            senderLabel = pending.senderLabel,
            isOwner = true,
            text = pending.detail,
            atEpochMs = now
        )
        val extraction = Extraction(
            kind = pending.kind,
            title = pending.title,
            detail = pending.detail,
            confidence = 100,
            taskId = pending.taskId,
            taskTitle = pending.taskTitle,
            ownerAccountId = pending.ownerAccountId,
            status = pending.statusName.takeIf { it.isNotBlank() }
                ?.let { TeamTaskStatus.fromName(it) },
            decisionTitle = pending.decisionTitle,
            decisionBody = pending.decisionBody,
            supersedesId = pending.supersedesId,
            role = pending.role,
            roleAccountId = pending.roleAccountId,
            handoffToAccountId = pending.handoffToAccountId,
            dueAtEpochMs = pending.dueAtEpochMs,
            evidenceText = pending.evidenceText
        )
        var next = state.copy(
            pendingConfirmations = state.pendingConfirmations
                .filterNot { it.id == confirmationId }
        )
        next = applyExtraction(next, input, extraction)
        next = recordSource(next, input, extraction, applied = true)
        return next.copy(
            audit = next.audit + TeamHistoryEntry(
                now, actor, "Konfirmasi papan diterima", pending.title
            )
        )
    }

    fun rejectConfirmation(
        state: TeamWorkspaceState,
        confirmationId: String,
        actor: String,
        now: Long = System.currentTimeMillis()
    ): TeamWorkspaceState {
        val pending = state.pendingConfirmations
            .firstOrNull { it.id == confirmationId } ?: return state
        val next = state.copy(
            pendingConfirmations = state.pendingConfirmations
                .filterNot { it.id == confirmationId }
        )
        return next.copy(
            boardUpdates = (listOf(
                BoardSourceUpdate(
                    groupId = pending.groupId,
                    messageKey = pending.sourceMessageKey,
                    senderLabel = pending.senderLabel,
                    atEpochMs = now,
                    kind = pending.kind,
                    summary = "Ditolak pemilik: ${pending.title}",
                    confidence = pending.confidence,
                    applied = false
                )
            ) + next.boardUpdates).take(300),
            audit = next.audit + TeamHistoryEntry(
                now, actor, "Konfirmasi papan ditolak", pending.title
            )
        )
    }

    // ---- clause parsing (natural Indonesian) ----

    private fun clauses(text: String): List<String> =
        text.split(Regex("[;\\n]+|(?<=\\.)\\s+"))
            .map { it.trim().trim('.', ' ') }
            .filter { it.length >= 4 }
            .take(24)

    private fun parseClause(
        state: TeamWorkspaceState,
        input: IngestInput,
        clause: String
    ): List<Extraction> {
        val lower = clause.lowercase(Locale.ROOT)
        val hedge = listOf(
            "mungkin", "kira-kira", "sepertinya", "kayaknya",
            "barangkali", "kalau bisa", "coba dulu"
        ).any { lower.contains(it) }
        val hedgePenalty = if (hedge) 35 else 0
        val members = mentionedMembers(input, clause)
        val member = members.singleOrNull()
        val due = parseDue(clause, input.atEpochMs)
        val result = mutableListOf<Extraction>()

        // Decision / pivot first: it may also mention a cancelled old title.
        decisionExtraction(state, input, clause, lower, hedgePenalty)
            ?.let { result += it; return result }

        // Handoff.
        val handoffWords = listOf(
            "handoff", "serahkan ke", "oper ke", "diteruskan ke",
            "lanjutkan oleh", "dilanjutkan oleh", "lempar ke"
        )
        val isForwardedInfo = listOf(
            "info diteruskan", "informasi diteruskan",
            "kabar diteruskan", "sudah info ke"
        ).any { lower.contains(it) }
        if (!isForwardedInfo &&
            handoffWords.any { lower.contains(it) }
        ) {
            val targets = resolveHandoffTargets(clause, input.members)
                .filter { it.accountId != input.senderAccountId }
                .ifEmpty {
                    listOfNotNull(member ?: members.firstOrNull {
                        it.accountId != input.senderAccountId
                    })
                }
            val purpose = clause.substringAfter("untuk", "")
                .trim().trim('.', ' ')
            val task = matchingTask(state, input.groupId, clause)
                ?: senderActiveTask(state, input)
            if (targets.isEmpty()) {
                result += Extraction(
                    kind = "HANDOFF",
                    title = "Handoff ke ?",
                    detail = clause,
                    confidence = 45 - hedgePenalty,
                    taskId = task?.id ?: "",
                    taskTitle = task?.title ?: purpose
                        .takeIf { it.isNotBlank() }
                        ?.let { capitalize(it) } ?: "",
                    conflictReason =
                        "Penerima handoff tidak jelas dari chat"
                )
            } else {
                targets.forEach { target ->
                    result += Extraction(
                        kind = "HANDOFF",
                        title = "Handoff ke ${target.label}",
                        detail = clause,
                        confidence = 88 - hedgePenalty,
                        taskId = task?.id ?: "",
                        taskTitle = task?.title ?: purpose
                            .takeIf { it.isNotBlank() }
                            ?.let { capitalize(it) } ?: "",
                        handoffToAccountId = target.accountId
                    )
                }
            }
            return result
        }

        // Blocker resolved / workaround / forwarded info (1.9.7 flow).
        val flowKind = when {
            listOf(
                "blocker selesai", "blocker teratasi", "hambatan selesai",
                "hambatan teratasi", "sudah tidak terhambat",
                "tidak lagi terhambat", "blocker beres"
            ).any { lower.contains(it) } -> "UNBLOCKED"
            listOf(
                "workaround", "alternatifnya", "jalan lain",
                "sementara pakai", "sementara gunakan", "fallback"
            ).any { lower.contains(it) } -> "WORKAROUND"
            listOf(
                "info diteruskan", "informasi diteruskan",
                "sudah diteruskan ke", "sudah info ke",
                "kabar diteruskan", "sudah kuteruskan",
                "sudah saya teruskan"
            ).any { lower.contains(it) } -> "FORWARDED"
            else -> ""
        }
        if (flowKind.isNotBlank()) {
            val task = matchingTask(state, input.groupId, clause)
                ?: senderActiveTask(state, input)
            result += Extraction(
                kind = flowKind,
                title = when (flowKind) {
                    "UNBLOCKED" -> "Blocker selesai: ${task?.title ?: clause.take(60)}"
                    "WORKAROUND" -> "Workaround: ${clause.take(70)}"
                    else -> "Info diteruskan: ${clause.take(70)}"
                },
                detail = clause,
                confidence = 90 - hedgePenalty,
                taskId = task?.id ?: "",
                taskTitle = task?.title ?: "",
                ownerAccountId = task?.ownerAccountId
                    ?: input.senderAccountId,
                status = if (flowKind == "UNBLOCKED") {
                    TeamTaskStatus.RUNNING
                } else task?.status,
                workaroundText = if (flowKind == "WORKAROUND") clause else "",
                forwardedText = if (flowKind == "FORWARDED") clause else ""
            )
            return result
        }

        // Blocker.
        if (listOf("blocker", "terhambat", "kendala", "mentok", "tertahan")
                .any { lower.contains(it) }
        ) {
            // Full phrase before any ';' (clauses already split there):
            // keep slashes, hyphens and digits, e.g.
            // "blocker paket Sabtu/long-form 2" -> "paket Sabtu/long-form 2".
            val reason = clause
                .replace(Regex("(?i)^.*?\\bblocker\\b\\s*[:=\\-]*\\s*"), "")
                .replace(
                    Regex("(?i)^(terhambat|kendala|mentok|tertahan)\\b\\s*[:=\\-]*\\s*"),
                    ""
                )
                .trim().trim('.', ' ')
            val task = matchingTask(state, input.groupId, clause)
                ?: senderActiveTask(state, input)
            result += Extraction(
                kind = "BLOCKER",
                title = "Blocker: ${reason.take(80)}",
                detail = clause,
                confidence = 88 - hedgePenalty,
                taskId = task?.id ?: "",
                taskTitle = task?.title ?: capitalize(reason.take(80)),
                ownerAccountId = member?.accountId
                    ?: task?.ownerAccountId
                    ?: input.senderAccountId,
                status = TeamTaskStatus.BLOCKER,
                evidenceText = reason,
                openerLabel = member?.takeIf {
                    it.accountId != input.senderAccountId
                }?.label ?: "Fatih (pemilik)"
            )
            return result
        }

        // Role assignment.
        roleExtraction(state, input, clause, lower, member, hedgePenalty)
            ?.let { result += it; return result }

        // Status: done / review / running / queue.
        statusExtraction(state, input, clause, lower, member, hedgePenalty)
            ?.let { result += it; return result }

        // File / evidence mention.
        fileExtraction(state, input, clause, lower)?.let {
            result += it; return result
        }

        // Task assignment.
        taskExtraction(state, input, clause, lower, member, members, due, hedgePenalty)
            ?.let { result += it }
        return result
    }

    private fun decisionExtraction(
        state: TeamWorkspaceState,
        input: IngestInput,
        clause: String,
        lower: String,
        hedgePenalty: Int
    ): Extraction? {
        val markers = listOf(
            "keputusan terbaru", "keputusan:", "keputusan ",
            "sepakat", "pivot", "mulai sekarang", "ganti jadi",
            "diganti jadi", "batalkan keputusan", "keputusan baru"
        )
        val cancelled = Regex("(?i)(.+?)\\s+(batal|dibatalkan|tidak jadi)\\b")
            .find(clause)
        val hasMarker = markers.any { lower.contains(it) } ||
            (lower.contains("pakai") && cancelled != null)
        if (!hasMarker) return null

        var title = clause
        listOf(
            Regex("(?i)^keputusan terbaru[:\\s-]*"),
            Regex("(?i)^keputusan baru[:\\s-]*"),
            Regex("(?i)^keputusan[:\\s-]*"),
            Regex("(?i)^sepakat[:\\s-]*"),
            Regex("(?i)^pivot( ke)?[:\\s-]*")
        ).forEach { title = title.replace(it, "") }
        // "pakai judul B, judul A batal" -> new title is the "pakai ..." part.
        val cancelPart = cancelled?.groupValues?.getOrNull(1)
            ?.substringAfterLast(',')?.trim()
        if (cancelled != null && clause.contains(',')) {
            title = clause.substringBefore(',').trim()
        }
        title = capitalize(title.trim().trim('.', ' ').take(100))
        if (title.length < 4) return null

        val active = TeamLogic.boardDecisions(state, input.groupId)
            .filter { it.status == TeamDecisionStatus.ACTIVE }
        if (active.any { normalize(it.title) == normalize(title) }) return null
        val superseded = when {
            !cancelPart.isNullOrBlank() -> active.firstOrNull {
                normalize(it.title).contains(normalize(cancelPart)) ||
                    normalize(cancelPart).contains(normalize(it.title))
            }
            else -> active.firstOrNull {
                lower.contains(it.title.lowercase(Locale.ROOT)) &&
                    (lower.contains("batal") || lower.contains("ganti"))
            }
        }
        val contradictsActive = !input.isOwner && superseded == null &&
            active.any {
                val words = normalize(it.title).split(' ')
                    .filter { w -> w.length >= 5 }
                words.isNotEmpty() && words.count { w ->
                    normalize(clause).contains(w)
                } >= words.size.coerceAtMost(2) &&
                    (lower.contains("batal") || lower.contains("jangan pakai"))
            }
        return Extraction(
            kind = "DECISION",
            title = "Keputusan: $title",
            detail = clause,
            confidence = (if (input.isOwner) 92 else 82) - hedgePenalty,
            decisionTitle = title,
            decisionBody = clause,
            supersedesId = superseded?.id ?: "",
            conflictReason = if (contradictsActive)
                "Bertentangan dengan keputusan aktif di papan" else ""
        )
    }

    private fun roleExtraction(
        state: TeamWorkspaceState,
        input: IngestInput,
        clause: String,
        lower: String,
        member: MemberRef?,
        hedgePenalty: Int
    ): Extraction? {
        val roleKeywords = listOf(
            "editor", "narasi", "penulis", "riset", "peneliti", "review",
            "reviewer", "upload", "desainer", "thumbnail", "caption",
            "produser", "analis", "pemeriksa", "script", "voice", "animator"
        )
        var roleAccount: MemberRef? = null
        var roleText = ""
        val explicit = Regex(
            "(?i)(?:peran(?:nya)?|sebagai|menjadi|jadi)\\s*[:=]?\\s*(.+)$"
        ).find(clause)
        when {
            lower.startsWith("peranku") || lower.startsWith("peran saya") ||
                lower.startsWith("saya sebagai") || lower.startsWith("aku sebagai") -> {
                roleAccount = input.members.firstOrNull {
                    it.accountId == input.senderAccountId
                }
                roleText = explicit?.groupValues?.getOrNull(1) ?: ""
            }
            member != null && explicit != null &&
                (lower.contains("peran") || lower.contains("sebagai") ||
                    lower.contains("menjadi") || lower.contains(" jadi ")) -> {
                roleAccount = member
                roleText = explicit.groupValues[1]
            }
            member != null -> {
                // "Muse 1 editor dan pembuat narasi" — member + role phrase.
                val after = clause.substringAfter(member.label, "")
                    .trim().trim(':', '-', ' ')
                val afterMention = if (member.mention.isNotBlank()) {
                    clause.substringAfter("@${member.mention}", "")
                        .trim().trim(':', '-', ' ')
                } else ""
                val candidate = listOf(after, afterMention)
                    .firstOrNull { it.isNotBlank() } ?: ""
                val candidateLower = candidate.lowercase(Locale.ROOT)
                val taskVerbs = listOf(
                    "buat", "kerjakan", "tolong", "siapkan", "tulis",
                    "upload", "cek", "periksa", "selesaikan"
                )
                if (candidate.length in 4..70 &&
                    roleKeywords.any { candidateLower.contains(it) } &&
                    taskVerbs.none { candidateLower.startsWith(it) } &&
                    !candidateLower.contains("selesai")
                ) {
                    roleAccount = member
                    roleText = candidate
                }
            }
        }
        roleText = roleText.trim().trim('.', ' ')
            .replace(Regex("(?i)^(adalah)\\s+"), "")
            .take(70)
        if (roleAccount == null || roleText.length < 3) return null
        val role = capitalize(roleText)
        val existing = TeamLogic.boardRoleCards(state, input.groupId)
            .firstOrNull { it.accountId == roleAccount.accountId }
        if (existing != null && normalize(existing.role) == normalize(role)) {
            return null
        }
        val conflict = existing != null && existing.role.isNotBlank() &&
            !input.isOwner && roleAccount.accountId != input.senderAccountId
        return Extraction(
            kind = "ROLE",
            title = "Peran ${roleAccount.label}: $role",
            detail = clause,
            confidence = (if (input.isOwner) 92 else 84) - hedgePenalty,
            role = role,
            roleAccountId = roleAccount.accountId,
            conflictReason = if (conflict)
                "Peran ${roleAccount.label} di papan adalah " +
                    "\"${existing.role}\"; perubahan oleh Muse lain perlu konfirmasi"
            else ""
        )
    }

    private fun statusExtraction(
        state: TeamWorkspaceState,
        input: IngestInput,
        clause: String,
        lower: String,
        member: MemberRef?,
        hedgePenalty: Int
    ): Extraction? {
        val status: TeamTaskStatus
        val subject: String
        when {
            Regex("(?i)\\b(selesai|beres|done|rampung)\\b").containsMatchIn(lower) &&
                !lower.contains("belum selesai") &&
                !lower.contains("tidak selesai") -> {
                status = TeamTaskStatus.DONE
                subject = clause
                    .replace(
                        Regex("(?i)\\b(sudah|telah)?\\s*(selesai|beres|done|rampung)\\b.*$"),
                        ""
                    )
                    .replace(Regex("(?i),?\\s*file.*$"), "")
                    .trim().trim(',', ' ')
            }
            lower.contains("masuk review") || lower.contains("siap review") ||
                lower.contains("status review") ||
                lower.contains("butuh review") || lower.contains("minta review") -> {
                status = TeamTaskStatus.REVIEW
                subject = clause
                    .replace(Regex("(?i)(masuk|siap|butuh|minta)\\s+review.*$"), "")
                    .trim().trim(',', ' ')
            }
            lower.contains("status dikerjakan") ||
                lower.contains("status berjalan") ||
                lower.contains("sedang dikerjakan") || lower.contains("lagi dikerjakan") ||
                lower.contains("sedang mengerjakan") || lower.contains("lagi mengerjakan") ||
                lower.contains("mulai kerjakan") || lower.contains("mulai mengerjakan") -> {
                status = TeamTaskStatus.RUNNING
                subject = clause
                    .replace(
                        Regex("(?i)(sedang|lagi)\\s+(dikerjakan|mengerjakan).*"), ""
                    )
                    .replace(Regex("(?i)mulai\\s+(kerjakan|mengerjakan)\\s*"), "")
                    .trim().trim(',', ' ')
            }
            lower.contains("pending") -> {
                status = TeamTaskStatus.PENDING
                subject = clause
                    .replace(Regex("(?i)(status\\s*)?pending.*$"), "")
                    .trim().trim(',', ' ')
            }
            lower.contains("masuk antre") || lower.contains("antre dulu") ||
                lower.contains("status antre") ||
                lower.contains("menunggu giliran") -> {
                status = TeamTaskStatus.QUEUE
                subject = clause
                    .replace(Regex("(?i)(masuk antre|antre dulu|menunggu giliran).*"), "")
                    .trim().trim(',', ' ')
            }
            else -> return null
        }
        val cleanSubject = stripMemberPrefix(subject, input)
            .ifBlank { "Tugas ${input.senderLabel}" }
        val task = matchingTask(state, input.groupId, cleanSubject)
            ?: matchingTask(state, input.groupId, clause)
            ?: senderActiveTask(state, input)
        val gated = status == TeamTaskStatus.DONE && task != null &&
            TeamLogic.stageGateBlocker(state, task) != null &&
            task.evidenceFileId.isBlank()
        return Extraction(
            kind = "STATUS",
            title = "${task?.title ?: capitalize(cleanSubject.take(80))}: ${status.label}",
            detail = clause,
            confidence = 86 - hedgePenalty,
            taskId = task?.id ?: "",
            taskTitle = task?.title ?: capitalize(cleanSubject.take(80)),
            ownerAccountId = member?.accountId
                ?: task?.ownerAccountId
                ?: input.senderAccountId,
            status = status,
            evidenceText = if (status == TeamTaskStatus.DONE) clause else "",
            conflictReason = if (gated)
                "Tahap ini butuh file bukti + receipt sebelum dinyatakan selesai"
            else ""
        )
    }

    private fun fileExtraction(
        state: TeamWorkspaceState,
        input: IngestInput,
        clause: String,
        lower: String
    ): Extraction? {
        val fileName = Regex(
            "(?i)([\\w][\\w .()\\-]*\\.(txt|pdf|mp4|mov|png|jpe?g|docx?|xlsx?|pptx?|md|zip|mp3|wav))"
        ).find(clause)?.groupValues?.getOrNull(1)?.trim()
        val evidenceMarker = lower.contains("bukti selesai") ||
            lower.contains("hasilnya di") || lower.contains("file sudah") ||
            lower.contains("sudah di drive") || lower.contains("sudah jadi")
        if (fileName == null && !evidenceMarker) return null
        val file = fileName?.let { name ->
            TeamLogic.boardFiles(state, input.groupId)
                .firstOrNull { it.name.equals(name, ignoreCase = true) }
        }
        val task = matchingTask(state, input.groupId, clause)
            ?: senderActiveTask(state, input)
        return Extraction(
            kind = "FILE",
            title = if (fileName != null) "Bukti file: $fileName"
            else "Bukti selesai dicatat",
            detail = clause,
            confidence = 84,
            taskId = task?.id ?: "",
            taskTitle = task?.title ?: "",
            evidenceText = clause.take(200),
            evidenceFileId = file?.id ?: ""
        )
    }

    private fun taskExtraction(
        state: TeamWorkspaceState,
        input: IngestInput,
        clause: String,
        lower: String,
        member: MemberRef?,
        members: List<MemberRef>,
        due: Long,
        hedgePenalty: Int
    ): Extraction? {
        val verbs = listOf(
            "buat", "buatkan", "kerjakan", "siapkan", "tulis", "tuliskan",
            "edit", "review", "periksa", "cek", "upload", "unggah",
            "riset", "cari", "analisis", "selesaikan", "susun", "desain"
        )
        var title = ""
        var owner = member
        val taskFor = Regex("(?i)tugas(?:nya)?\\s*(?:untuk\\s+\\S+)?\\s*[:=]\\s*(.+)$")
            .find(clause)
        when {
            taskFor != null -> title = taskFor.groupValues[1]
            member != null -> {
                val after = stripMemberPrefix(clause, input)
                    .replace(Regex("(?i)^tolong\\s+"), "")
                    .replace(Regex("(?i)^tugasnya\\s+"), "")
                    .trim()
                val firstWord = after.lowercase(Locale.ROOT)
                    .split(Regex("\\s+")).firstOrNull() ?: ""
                if (firstWord in verbs || lower.contains("tenggat") ||
                    lower.contains("deadline")
                ) {
                    title = after
                }
            }
            input.isOwner && members.size > 1 &&
                verbs.any { lower.contains(" $it ") || lower.startsWith(it) } -> {
                // Ambiguous owner: queue instead of guessing.
                return Extraction(
                    kind = "TASK",
                    title = "Tugas: ${capitalize(clause.take(80))}",
                    detail = clause,
                    confidence = 45,
                    taskTitle = capitalize(clause.take(90)),
                    dueAtEpochMs = due,
                    conflictReason = "Pemilik tugas ambigu: " +
                        members.joinToString { it.label }
                )
            }
            !input.isOwner && verbs.any { lower.startsWith(it) } &&
                (lower.contains("akan ") || lower.contains("saya ") ||
                    lower.contains("aku ")) -> {
                owner = input.members.firstOrNull {
                    it.accountId == input.senderAccountId
                }
                title = clause
                    .replace(Regex("(?i)^(saya|aku)\\s+(akan\\s+)?"), "")
                    .trim()
            }
        }
        title = title
            .replace(Regex("(?i),?\\s*(tenggat|deadline).*"), "")
            .trim().trim('.', ' ')
            .take(100)
        if (title.length < 5 || owner == null) return null
        val existing = TeamLogic.boardTasks(state, input.groupId)
            .firstOrNull {
                it.status != TeamTaskStatus.DONE &&
                    normalize(it.title) == normalize(title)
            }
        val ownerConflict = existing != null &&
            existing.ownerAccountId.isNotBlank() &&
            existing.ownerAccountId != owner.accountId && !input.isOwner
        return Extraction(
            kind = "TASK",
            title = "Tugas ${owner.label}: ${capitalize(title)}",
            detail = clause,
            confidence = (if (input.isOwner) 90 else 80) - hedgePenalty,
            taskId = existing?.id ?: "",
            taskTitle = capitalize(title),
            ownerAccountId = owner.accountId,
            status = TeamTaskStatus.QUEUE,
            dueAtEpochMs = due,
            conflictReason = if (ownerConflict)
                "Tugas ini di papan milik Muse lain; pindah pemilik perlu handoff/konfirmasi"
            else ""
        )
    }

    private fun boardUpdateExtractions(
        state: TeamWorkspaceState,
        input: IngestInput,
        update: TeamLogic.BoardUpdate
    ): List<Extraction> {
        val result = mutableListOf<Extraction>()
        if (update.role.isNotBlank() && input.senderAccountId.isNotBlank()) {
            result += Extraction(
                kind = "ROLE",
                title = "Peran ${input.senderLabel}: ${update.role}",
                detail = "UPDATE PAPAN",
                confidence = 95,
                role = update.role,
                roleAccountId = input.senderAccountId
            )
        }
        if (update.blocker.isNotBlank()) {
            val task = senderActiveTask(state, input)
            result += Extraction(
                kind = "BLOCKER",
                title = "Blocker: ${update.blocker.take(80)}",
                detail = update.blocker,
                confidence = 95,
                taskId = task?.id ?: "",
                taskTitle = task?.title ?: capitalize(update.blocker.take(80)),
                ownerAccountId = input.senderAccountId,
                status = TeamTaskStatus.BLOCKER,
                evidenceText = update.blocker,
                workaroundText = update.workaround,
                forwardedText = update.forwarded,
                openerLabel = update.opener.ifBlank { "Fatih (pemilik)" }
            )
        }
        // Structured status for every stage (antre..selesai).
        val structuredStatus = when (update.statusText.lowercase(Locale.ROOT).trim()) {
            "antre", "queue" -> TeamTaskStatus.QUEUE
            "pending" -> TeamTaskStatus.PENDING
            "dikerjakan", "berjalan", "running", "proses" ->
                TeamTaskStatus.RUNNING
            "blocker", "terhambat" -> TeamTaskStatus.BLOCKER
            "review" -> TeamTaskStatus.REVIEW
            "selesai", "done", "beres" -> TeamTaskStatus.DONE
            else -> null
        }
        if (structuredStatus != null &&
            structuredStatus != TeamTaskStatus.BLOCKER
        ) {
            val task = (if (update.taskTitle.isNotBlank()) {
                matchingTask(state, input.groupId, update.taskTitle)
            } else null) ?: senderActiveTask(state, input)
            result += Extraction(
                kind = "STATUS",
                title = "${task?.title ?: update.taskTitle.ifBlank { "Tugas" }}: " +
                    structuredStatus.label,
                detail = "UPDATE PAPAN",
                confidence = 95,
                taskId = task?.id ?: "",
                taskTitle = task?.title ?: update.taskTitle,
                ownerAccountId = task?.ownerAccountId
                    ?: input.senderAccountId,
                status = structuredStatus,
                evidenceText = update.result,
                workaroundText = update.workaround,
                forwardedText = update.forwarded
            )
        } else if (update.workaround.isNotBlank() ||
            update.forwarded.isNotBlank()
        ) {
            val task = senderActiveTask(state, input)
            result += Extraction(
                kind = if (update.workaround.isNotBlank()) {
                    "WORKAROUND"
                } else "FORWARDED",
                title = "Update blocker ${input.senderLabel}",
                detail = listOf(update.workaround, update.forwarded)
                    .filter { it.isNotBlank() }.joinToString(" | "),
                confidence = 95,
                taskId = task?.id ?: "",
                taskTitle = task?.title ?: update.taskTitle,
                ownerAccountId = task?.ownerAccountId
                    ?: input.senderAccountId,
                status = task?.status,
                workaroundText = update.workaround,
                forwardedText = update.forwarded
            )
        }
        if (update.decision.isNotBlank()) {
            result += Extraction(
                kind = "DECISION",
                title = "Keputusan: ${update.decision.take(80)}",
                detail = "UPDATE PAPAN",
                confidence = 95,
                decisionTitle = capitalize(update.decision.take(100)),
                decisionBody = update.decision
            )
        }
        if (update.file.isNotBlank()) {
            val task = senderActiveTask(state, input)
            result += Extraction(
                kind = "FILE",
                title = "Bukti file: ${update.file.take(70)}",
                detail = "UPDATE PAPAN",
                confidence = 95,
                taskId = task?.id ?: "",
                taskTitle = task?.title ?: update.taskTitle,
                evidenceText = update.file
            )
        }
        if (update.handoff.isNotBlank()) {
            // 1.9.10: "@muse-1 @muse-3" is two recipients and
            // "@muse-1 produksi" is one recipient plus task context.
            // Resolve every handle token against active-group members
            // instead of exact-matching the whole string.
            val targets = resolveHandoffTargets(update.handoff, input.members)
            val task = senderActiveTask(state, input)
            if (targets.isEmpty()) {
                result += Extraction(
                    kind = "HANDOFF",
                    title = "Handoff ke ${update.handoff}",
                    detail = "UPDATE PAPAN",
                    confidence = 45,
                    taskId = task?.id ?: "",
                    taskTitle = task?.title ?: "",
                    conflictReason =
                        "Penerima handoff tidak dikenal di grup ini"
                )
            } else {
                targets.forEach { target ->
                    result += Extraction(
                        kind = "HANDOFF",
                        title = "Handoff ke ${target.label}",
                        detail = "UPDATE PAPAN",
                        confidence = 95,
                        taskId = task?.id ?: "",
                        taskTitle = task?.title ?: "",
                        handoffToAccountId = target.accountId
                    )
                }
            }
        }
        if (update.result.isNotBlank()) {
            val lower = update.result.lowercase(Locale.ROOT)
            val status = when {
                lower.contains("selesai") -> TeamTaskStatus.DONE
                lower.contains("review") -> TeamTaskStatus.REVIEW
                else -> null
            }
            val task = matchingTask(state, input.groupId, update.result)
                ?: senderActiveTask(state, input)
            result += Extraction(
                kind = "STATUS",
                title = "Update ${input.senderLabel}: ${update.result.take(70)}",
                detail = update.result,
                confidence = 95,
                taskId = task?.id ?: "",
                taskTitle = task?.title ?: capitalize(update.result.take(80)),
                ownerAccountId = input.senderAccountId,
                status = status,
                evidenceText = update.result.take(200)
            )
        }
        return result
    }

    // ---- applying / queueing ----

    private fun applyExtraction(
        state: TeamWorkspaceState,
        input: IngestInput,
        extraction: Extraction
    ): TeamWorkspaceState {
        var next = state
        val now = input.atEpochMs
        val sourceLabel = "Ruang Ngopi • ${input.senderLabel}"
        when (extraction.kind) {
            "ROLE" -> {
                val card = TeamLogic.boardRoleCards(next, input.groupId)
                    .firstOrNull { it.accountId == extraction.roleAccountId }
                val label = input.members
                    .firstOrNull { it.accountId == extraction.roleAccountId }
                    ?.label ?: card?.name ?: extraction.roleAccountId
                next = TeamLogic.upsertRoleCard(
                    next,
                    TeamRoleCard(
                        accountId = extraction.roleAccountId,
                        name = label,
                        role = extraction.role,
                        statusText = card?.statusText ?: "",
                        lastUpdate = extraction.detail.take(200),
                        journal = card?.journal ?: emptyList(),
                        groupId = input.groupId,
                        wakeStatus = card?.wakeStatus ?: "",
                        heartbeatAtEpochMs = card?.heartbeatAtEpochMs ?: 0L
                    ),
                    input.senderLabel, now
                )
            }
            "DECISION" -> {
                val exists = TeamLogic.boardDecisions(next, input.groupId).any {
                    it.status == TeamDecisionStatus.ACTIVE &&
                        normalize(it.title) == normalize(extraction.decisionTitle)
                }
                if (!exists && extraction.decisionTitle.isNotBlank()) {
                    next = TeamLogic.addDecision(
                        next,
                        TeamDecision(
                            groupId = input.groupId,
                            title = extraction.decisionTitle,
                            body = extraction.decisionBody,
                            supersedesId = extraction.supersedesId,
                            createdBy = input.senderLabel,
                            createdAtEpochMs = now,
                            sourceMessageKey = input.messageKey,
                            sourceLabel = sourceLabel,
                            sourceConfidence = extraction.confidence,
                            autoExtracted = true
                        ),
                        now
                    )
                }
            }
            "HANDOFF" -> {
                val task = resolveTask(next, input, extraction)
                if (task != null && extraction.handoffToAccountId.isNotBlank()) {
                    val targetLabel = input.members
                        .firstOrNull { it.accountId == extraction.handoffToAccountId }
                        ?.label ?: extraction.handoffToAccountId
                    next = TeamLogic.handoffTask(
                        next, task.id, extraction.handoffToAccountId,
                        targetLabel, input.senderLabel, now
                    )
                    // Editor lock follows the new stage owner.
                    next = TeamLogic.syncTaskLockToOwner(
                        next, task.id, extraction.handoffToAccountId,
                        targetLabel, now
                    )
                }
            }
            else -> {
                // TASK / STATUS / BLOCKER / FILE all land on a board task.
                val existing = resolveTask(next, input, extraction)
                if (existing == null && extraction.taskTitle.isBlank() &&
                    extraction.kind == "FILE"
                ) {
                    return next
                }
                val ownerId = extraction.ownerAccountId
                    .ifBlank { existing?.ownerAccountId ?: "" }
                val ownerLabel = input.members
                    .firstOrNull { it.accountId == ownerId }?.label
                    ?: if (ownerId == input.senderAccountId) input.senderLabel
                    else ownerId
                val status = extraction.status ?: existing?.status
                    ?: TeamTaskStatus.QUEUE
                val task = (existing ?: TeamTask(
                    groupId = input.groupId,
                    title = extraction.taskTitle.ifBlank { extraction.title },
                    description = extraction.detail,
                    createdBy = input.senderLabel,
                    createdAtEpochMs = now
                )).copy(
                    groupId = input.groupId,
                    title = existing?.title
                        ?: extraction.taskTitle.ifBlank { extraction.title },
                    ownerAccountId = ownerId,
                    status = status,
                    dueAtEpochMs = if (extraction.dueAtEpochMs > 0) {
                        extraction.dueAtEpochMs
                    } else {
                        existing?.dueAtEpochMs ?: 0L
                    },
                    evidenceText = extraction.evidenceText
                        .ifBlank { existing?.evidenceText ?: "" },
                    evidenceFileId = extraction.evidenceFileId
                        .ifBlank { existing?.evidenceFileId ?: "" },
                    sourceMessageKey = input.messageKey,
                    sourceLabel = sourceLabel,
                    sourceConfidence = extraction.confidence,
                    autoExtracted = true,
                    blockerReason = when (extraction.kind) {
                        "BLOCKER" -> extraction.evidenceText
                            .ifBlank { extraction.detail }
                        "UNBLOCKED" -> ""
                        else -> existing?.blockerReason ?: ""
                    },
                    blockerOpenerLabel = when (extraction.kind) {
                        "BLOCKER" -> extraction.openerLabel
                            .ifBlank { "Fatih (pemilik)" }
                        "UNBLOCKED" -> ""
                        else -> existing?.blockerOpenerLabel ?: ""
                    },
                    blockerSinceEpochMs = when {
                        extraction.kind == "UNBLOCKED" -> 0L
                        extraction.kind == "BLOCKER" &&
                            (existing?.blockerSinceEpochMs ?: 0L) == 0L -> now
                        else -> existing?.blockerSinceEpochMs ?: 0L
                    },
                    workaroundText = extraction.workaroundText
                        .ifBlank { existing?.workaroundText ?: "" },
                    forwardedInfoText = extraction.forwardedText
                        .ifBlank { existing?.forwardedInfoText ?: "" },
                    escalationDueEpochMs = when {
                        extraction.kind == "UNBLOCKED" -> 0L
                        extraction.kind == "BLOCKER" &&
                            (existing?.escalationDueEpochMs ?: 0L) == 0L ->
                            now + Warkop196Logic.BLOCKER_ESCALATION_MS
                        else -> existing?.escalationDueEpochMs ?: 0L
                    },
                    escalated = if (extraction.kind == "UNBLOCKED") {
                        false
                    } else existing?.escalated ?: false
                )
                // Dedup: identical re-extraction of the same state is a no-op.
                val unchanged = existing != null &&
                    existing.status == task.status &&
                    existing.ownerAccountId == task.ownerAccountId &&
                    existing.evidenceText == task.evidenceText &&
                    existing.evidenceFileId == task.evidenceFileId &&
                    existing.dueAtEpochMs == task.dueAtEpochMs &&
                    existing.blockerReason == task.blockerReason &&
                    existing.workaroundText == task.workaroundText &&
                    existing.forwardedInfoText == task.forwardedInfoText &&
                    existing.escalationDueEpochMs ==
                        task.escalationDueEpochMs
                if (!unchanged) {
                    next = TeamLogic.upsertTask(next, task, input.senderLabel, now)
                }
                next = if (status == TeamTaskStatus.DONE) {
                    TeamLogic.syncTaskLockToOwner(next, task.id, "", "", now)
                } else if (ownerId.isNotBlank()) {
                    TeamLogic.syncTaskLockToOwner(
                        next, task.id, ownerId, ownerLabel, now
                    )
                } else {
                    next
                }
            }
        }
        return next
    }

    private fun queueConfirmation(
        state: TeamWorkspaceState,
        input: IngestInput,
        extraction: Extraction
    ): TeamWorkspaceState {
        val duplicate = state.pendingConfirmations.any {
            it.groupId == input.groupId &&
                it.sourceMessageKey == input.messageKey &&
                normalize(it.title) == normalize(extraction.title)
        }
        if (duplicate) return state
        val reason = extraction.conflictReason.ifBlank {
            "Keyakinan ekstraksi ${extraction.confidence}% di bawah ambang " +
                "$APPLY_CONFIDENCE%; perlu konfirmasi pemilik"
        }
        var next = state.copy(
            pendingConfirmations = (listOf(
                PendingBoardConfirmation(
                    groupId = input.groupId,
                    kind = extraction.kind,
                    title = extraction.title,
                    detail = extraction.detail,
                    reason = reason,
                    confidence = extraction.confidence,
                    sourceMessageKey = input.messageKey,
                    sourceLabel = "Ruang Ngopi • ${input.senderLabel}",
                    senderLabel = input.senderLabel,
                    createdAtEpochMs = input.atEpochMs,
                    taskId = extraction.taskId,
                    taskTitle = extraction.taskTitle,
                    ownerAccountId = extraction.ownerAccountId,
                    statusName = extraction.status?.name ?: "",
                    decisionTitle = extraction.decisionTitle,
                    decisionBody = extraction.decisionBody,
                    supersedesId = extraction.supersedesId,
                    role = extraction.role,
                    roleAccountId = extraction.roleAccountId,
                    handoffToAccountId = extraction.handoffToAccountId,
                    dueAtEpochMs = extraction.dueAtEpochMs,
                    evidenceText = extraction.evidenceText
                )
            ) + state.pendingConfirmations).take(100)
        )
        next = recordSource(next, input, extraction, applied = false)
        return TeamLogic.notify(
            next, TeamNotifKind.CONFIRMATION,
            "Perlu konfirmasi papan: ${extraction.title}",
            reason,
            dedupeKey = "confirm:${input.messageKey}:${normalize(extraction.title)}",
            now = input.atEpochMs
        )
    }

    private fun recordSource(
        state: TeamWorkspaceState,
        input: IngestInput,
        extraction: Extraction,
        applied: Boolean
    ): TeamWorkspaceState = state.copy(
        boardUpdates = (listOf(
            BoardSourceUpdate(
                groupId = input.groupId,
                messageKey = input.messageKey,
                senderAccountId = input.senderAccountId,
                senderLabel = input.senderLabel,
                atEpochMs = input.atEpochMs,
                kind = extraction.kind,
                summary = extraction.title,
                confidence = extraction.confidence,
                applied = applied
            )
        ) + state.boardUpdates).take(300)
    )

    // ---- helpers ----

    private fun resolveTask(
        state: TeamWorkspaceState,
        input: IngestInput,
        extraction: Extraction
    ): TeamTask? {
        if (extraction.taskId.isNotBlank()) {
            TeamLogic.boardTasks(state, input.groupId)
                .firstOrNull { it.id == extraction.taskId }
                ?.let { return it }
        }
        if (extraction.taskTitle.isNotBlank()) {
            TeamLogic.boardTasks(state, input.groupId)
                .firstOrNull {
                    normalize(it.title) == normalize(extraction.taskTitle)
                }?.let { return it }
            matchingTask(state, input.groupId, extraction.taskTitle)
                ?.let { return it }
        }
        return null
    }

    private fun senderActiveTask(
        state: TeamWorkspaceState,
        input: IngestInput
    ): TeamTask? {
        if (input.senderAccountId.isBlank()) return null
        return TeamLogic.boardTasks(state, input.groupId)
            .filter {
                (it.ownerAccountId == input.senderAccountId ||
                    it.handoffToAccountId == input.senderAccountId) &&
                    it.status != TeamTaskStatus.DONE
            }
            .maxByOrNull { it.updatedAtEpochMs }
    }

    private fun matchingTask(
        state: TeamWorkspaceState,
        groupId: String,
        text: String
    ): TeamTask? {
        val normalizedText = normalize(text)
        if (normalizedText.length < 4) return null
        return TeamLogic.boardTasks(state, groupId)
            .map { task ->
                val title = normalize(task.title)
                val score = when {
                    title.isBlank() -> 0
                    normalizedText.contains(title) -> 100
                    title.contains(normalizedText) &&
                        normalizedText.length >= 6 -> 80
                    else -> {
                        val words = title.split(' ')
                            .filter { it.length >= 4 }
                        if (words.isEmpty()) 0
                        else words.count { normalizedText.contains(it) } * 20 /
                            words.size
                    }
                }
                task to score
            }
            .filter { it.second >= 40 }
            .maxByOrNull { it.second }
            ?.first
    }

    /**
     * Resolve handoff recipients from free text: "@muse-1 @muse-3",
     * "@muse1", "Muse 1", and "@muse-1 produksi" (produksi is task
     * context, not part of the name) all map to active-group members.
     */
    fun resolveHandoffTargets(
        text: String,
        members: List<MemberRef>
    ): List<MemberRef> {
        fun key(raw: String): String =
            raw.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        val tokens = text.lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }
        val keys = mutableSetOf<String>()
        tokens.forEach { keys += key(it) }
        tokens.zipWithNext().forEach { (a, b) -> keys += key(a + b) }
        return members.filter { member ->
            val memberKeys = setOf(
                key(member.label),
                key(member.mention),
                "muse" + member.label.filter { it.isDigit() }
            ).filter { it.isNotBlank() && it != "muse" }
            memberKeys.any { it in keys }
        }.distinctBy { it.accountId }
    }

    private fun mentionedMembers(
        input: IngestInput,
        clause: String
    ): List<MemberRef> {
        val lower = clause.lowercase(Locale.ROOT)
        return input.members.filter { member ->
            val label = member.label.lowercase(Locale.ROOT)
            (label.isNotBlank() && lower.contains(label)) ||
                (member.mention.isNotBlank() &&
                    lower.contains("@${member.mention.lowercase(Locale.ROOT)}")) ||
                Regex("(?i)\\bmuse\\s*${Regex.escape(label.filter { it.isDigit() })}\\b")
                    .containsMatchIn(clause) &&
                label.any { it.isDigit() }
        }.distinctBy { it.accountId }
    }

    private fun stripMemberPrefix(text: String, input: IngestInput): String {
        var result = text.trim()
        input.members.forEach { member ->
            result = result
                .replace(Regex("(?i)^@?${Regex.escape(member.label)}[,:\\s-]*"), "")
            if (member.mention.isNotBlank()) {
                result = result.replace(
                    Regex("(?i)^@${Regex.escape(member.mention)}[,:\\s-]*"), ""
                )
            }
        }
        return result.trim()
    }

    internal fun parseDue(text: String, now: Long): Long {
        val lower = text.lowercase(Locale.ROOT)
        if (!listOf(
                "tenggat", "deadline", "besok", "lusa", "hari ini",
                "malam ini", "jam ", "tanggal"
            ).any { lower.contains(it) }
        ) {
            return 0L
        }
        val calendar = Calendar.getInstance().apply { timeInMillis = now }
        when {
            lower.contains("lusa") -> calendar.add(Calendar.DAY_OF_YEAR, 2)
            lower.contains("besok") -> calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        val months = mapOf(
            "januari" to 0, "februari" to 1, "maret" to 2, "april" to 3,
            "mei" to 4, "juni" to 5, "juli" to 6, "agustus" to 7,
            "september" to 8, "oktober" to 9, "november" to 10,
            "desember" to 11
        )
        Regex("(?i)tanggal\\s+(\\d{1,2})\\s+([a-z]+)")
            .find(lower)?.let { match ->
                val day = match.groupValues[1].toIntOrNull()
                val month = months[match.groupValues[2]]
                if (day != null && month != null) {
                    calendar.set(Calendar.DAY_OF_MONTH, day)
                    calendar.set(Calendar.MONTH, month)
                    if (calendar.timeInMillis < now - 24 * 3600 * 1000L) {
                        calendar.add(Calendar.YEAR, 1)
                    }
                }
            }
        val time = Regex("(?i)jam\\s+(\\d{1,2})(?:[.:](\\d{2}))?")
            .find(lower)
        if (time != null) {
            calendar.set(Calendar.HOUR_OF_DAY, time.groupValues[1].toInt())
            calendar.set(
                Calendar.MINUTE,
                time.groupValues[2].toIntOrNull() ?: 0
            )
        } else if (lower.contains("malam")) {
            calendar.set(Calendar.HOUR_OF_DAY, 21)
            calendar.set(Calendar.MINUTE, 0)
        } else {
            calendar.set(Calendar.HOUR_OF_DAY, 23)
            calendar.set(Calendar.MINUTE, 59)
        }
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    internal fun normalize(text: String): String =
        text.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private fun capitalize(text: String): String =
        text.trim().replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
        }
}
