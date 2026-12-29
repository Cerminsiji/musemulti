package com.museai.container

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicInteger

object MuseNotificationHelper {
    const val EXTRA_ACCOUNT_ID = "extra_account_id"
    const val EXTRA_OPEN_GROUP = "extra_open_group"
    const val EXTRA_OPEN_TEAM_BOARD = "extra_open_team_board"
    const val EXTRA_TEAM_GROUP_ID = "extra_team_group_id"
    const val EXTRA_TEAM_TASK_ID = "extra_team_task_id"
    private const val CHANNEL_MESSAGES = "muse_incoming_messages"
    private const val CHANNEL_APPROVALS = "muse_approvals"
    // Namespaced ID ranges so message/approval/group notifications can
    // never overwrite each other; group replies get a fresh ID per reply.
    private const val ID_BASE_MESSAGE = 100_000
    private const val ID_BASE_APPROVAL = 200_000
    private const val ID_BASE_GROUP = 300_000
    private val groupNotificationSeq = AtomicInteger(0)

    private fun stableId(base: Int, key: String): Int =
        base + (key.hashCode() and 0xFFFF)

    private fun cleanPreview(raw: String, maxChars: Int = 500): String =
        raw.filter { it == '\n' || !it.isISOControl() }.trim().take(maxChars)

    /** Redacted lockscreen version: no account label, no message text. */
    private fun publicVersion(context: Context, channel: String) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notif_muse)
            .setContentTitle("Warkop Muse")
            .setContentText("Ada aktivitas baru")
            .build()

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val msgChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            "Pesan Masuk Muse",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifikasi balasan atau pesan baru dari akun Muse AI"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        }

        val approvalChannel = NotificationChannel(
            CHANNEL_APPROVALS,
            "Persetujuan Muse",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifikasi permintaan persetujuan (Approvals) yang menunggu tindakan"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        }

        manager.createNotificationChannel(msgChannel)
        manager.createNotificationChannel(approvalChannel)
    }

    fun showIncomingMessage(
        context: Context,
        accountId: String,
        accountLabel: String,
        preview: String
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val label = cleanPreview(accountLabel, 60).ifEmpty { "Muse" }
        val contentText = cleanPreview(preview)
            .ifEmpty { "Ada pesan baru di akun $label" }
        val pendingIntent = buildAccountPendingIntent(
            context, accountId, requestCode = stableId(ID_BASE_MESSAGE, accountId)
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notif_muse)
            .setContentTitle("$label • Pesan Baru")
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context, CHANNEL_MESSAGES))
            .setOnlyAlertOnce(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context)
                .notify(stableId(ID_BASE_MESSAGE, accountId), notification)
        }
    }

    fun showGroupReply(
        context: Context,
        roomName: String,
        accountLabel: String,
        preview: String
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)
        val room = cleanPreview(roomName, 60).ifEmpty { "Grup" }
        val label = cleanPreview(accountLabel, 60).ifEmpty { "Muse" }
        val contentText = cleanPreview(preview)
            .ifEmpty { "$label selesai membalas di $room" }
        // Unique ID + request code per reply: simultaneous replies from
        // several accounts stack instead of overwriting one fixed ID.
        val notificationId = ID_BASE_GROUP +
            (groupNotificationSeq.incrementAndGet() and 0xFFFF)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_GROUP, true)
            // Extras are not part of Intent equality; a unique data URI
            // keeps each PendingIntent distinct.
            data = android.net.Uri.parse("warkop://group-reply/$notificationId")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notif_muse)
            .setContentTitle("$room • $label")
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context, CHANNEL_MESSAGES))
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    fun showApprovalAlert(
        context: Context,
        accountId: String,
        accountLabel: String,
        count: Int
    ) {
        if (count <= 0 || !canPostNotifications(context)) return
        ensureChannels(context)

        val label = cleanPreview(accountLabel, 60).ifEmpty { "Muse" }
        val contentText = "$count permintaan persetujuan menunggu di $label"
        val pendingIntent = buildAccountPendingIntent(
            context, accountId, requestCode = stableId(ID_BASE_APPROVAL, accountId)
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_APPROVALS)
            .setSmallIcon(R.drawable.ic_notif_muse)
            .setContentTitle("$label • Approval Dibutuhkan")
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(context, CHANNEL_APPROVALS))
            .setOnlyAlertOnce(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context)
                .notify(stableId(ID_BASE_APPROVAL, accountId), notification)
        }
    }

    private fun buildAccountPendingIntent(
        context: Context,
        accountId: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ACCOUNT_ID, accountId)
            data = android.net.Uri.parse(
                "warkop://account/${android.net.Uri.encode(accountId)}/$requestCode"
            )
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }
}
