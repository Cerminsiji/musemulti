package com.museai.container.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun MonitorPage(
    accounts: List<MuseAccount>,
    telemetry: HomeTelemetry,
    warmAccountIds: Set<String>,
    cookieAccountIds: Set<String> = emptySet(),
    onRefreshTelemetry: () -> Unit,
    onAddAccountClick: () -> Unit,
    onOpenAccount: (MuseAccount) -> Unit,
    onSyncAccountQuota: (MuseAccount) -> Unit,
    onCloseWarmTab: (MuseAccount) -> Unit = {},
    onCloseAllWarmTabs: () -> Unit = {},
    onResetSession: (MuseAccount) -> Unit = {},
    /** 1.8.0 health dashboard inputs (all optional, derived when absent). */
    rendererDeadAccountIds: Set<String> = emptySet(),
    memberWakeStatuses: Map<String, String> = emptyMap(),
    groupMemberIds: Set<String> = emptySet(),
    activeDispatchAccountIds: Set<String> = emptySet(),
    maxWarmWebViews: Int = 3,
    onWakeGroup: () -> Unit = {},
    onWakeAccount: (MuseAccount) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val syncedCount = remember(accounts) { accounts.count { it.usageQuota != null } }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "monitor_header", contentType = "header") {
            LightPageHeader(
                title = "Monitor",
                onRefresh = onRefreshTelemetry,
                onAddClick = onAddAccountClick
            )
        }

        // Card 1: Performa & Koneksi
        item(key = "perf_card", contentType = "perf") {
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = MuseColors.BorderSubtle
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Performa & Koneksi",
                                style = MaterialTheme.typography.titleSmall,
                                color = MuseColors.TextSecondary
                            )
                            Text(
                                text = telemetry.lastUpdatedText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MuseColors.TextMuted
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val primaryMetric = when {
                                telemetry.isProbing -> "..."
                                telemetry.museOnline == true -> "${telemetry.museLatencyMs ?: 0}"
                                telemetry.museOnline == false -> "Off"
                                else -> "${telemetry.appHeapUsedMb}"
                            }
                            val primaryUnit = when {
                                telemetry.isProbing -> "uji koneksi"
                                telemetry.museOnline == true -> "ms muse.ai"
                                telemetry.museOnline == false -> "muse.ai offline"
                                else -> "MB heap"
                            }
                            Text(
                                text = primaryMetric,
                                style = MaterialTheme.typography.displaySmall.copy(fontSize = 36.sp),
                                color = if (telemetry.museOnline == false) MuseColors.StatusDanger else MuseColors.TextPrimary
                            )
                            Text(
                                text = primaryUnit,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MuseColors.TextSecondary,
                                modifier = Modifier.padding(bottom = 5.dp)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val ramDots = ((telemetry.deviceRamPercent / 100f) * 15f).toInt().coerceIn(1, 15)
                            val storageRatio = (telemetry.profileStorageBytes.toFloat() / (256f * 1024f * 1024f)).coerceIn(0.08f, 1f)
                            val storageDots = (storageRatio * 15f).toInt().coerceIn(1, 15)
                            val heapRatio = (telemetry.appHeapUsedMb.toFloat() / telemetry.appHeapMaxMb.coerceAtLeast(1)).coerceIn(0.08f, 1f)
                            val heapDots = (heapRatio * 15f).toInt().coerceIn(1, 15)

                            DotMetricColumn(
                                icon = Icons.Rounded.Memory,
                                value = "${telemetry.deviceRamPercent}% RAM HP",
                                filledDots = ramDots,
                                modifier = Modifier.weight(1f)
                            )
                            DotMetricColumn(
                                icon = Icons.Rounded.Storage,
                                value = formatBytes(telemetry.profileStorageBytes),
                                filledDots = storageDots,
                                modifier = Modifier.weight(1f)
                            )
                            DotMetricColumn(
                                icon = Icons.Rounded.Language,
                                value = "${telemetry.appHeapUsedMb} MB App",
                                filledDots = heapDots,
                                onClick = onRefreshTelemetry,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Card 2 (1.8.0): Account health dashboard
        item(key = "health_card", contentType = "health") {
            val healthByAccount = accounts.map { account ->
                val wakeStatus = memberWakeStatuses[account.id].orEmpty()
                val state = when {
                    wakeStatus.startsWith("Memulihkan") ->
                        AccountHealthState.RECOVERING
                    account.id in rendererDeadAccountIds ->
                        AccountHealthState.RENDERER_DEAD
                    account.id !in groupMemberIds ->
                        AccountHealthState.SLEEPING
                    account.sessionExpired || account.id !in cookieAccountIds ->
                        AccountHealthState.NOT_LOGGED_IN
                    wakeStatus.startsWith("Menyiapkan") ||
                        wakeStatus.startsWith("Antre bangun") ->
                        AccountHealthState.WAKING
                    wakeStatus.startsWith("Gagal") ||
                        wakeStatus.startsWith("Diblokir") ->
                        AccountHealthState.FAILED
                    account.id in warmAccountIds -> AccountHealthState.READY
                    wakeStatus.startsWith("Siap") -> AccountHealthState.READY
                    else -> AccountHealthState.SLEEPING
                }
                account to AccountHealth(
                    accountId = account.id,
                    state = state,
                    isWarm = account.id in warmAccountIds,
                    hasLoginCookie = account.id in cookieAccountIds,
                    detail = wakeStatus
                )
            }
            val ramLevel = ramWarningLevel(
                deviceRamPercent = telemetry.deviceRamPercent,
                warmCount = warmAccountIds.size,
                maxWarmWebViews = maxWarmWebViews
            )
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = if (ramLevel == RamWarningLevel.OK) {
                        MuseColors.BorderSubtle
                    } else {
                        MuseColors.StatusDanger.copy(alpha = 0.45f)
                    }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Rounded.HealthAndSafety,
                                    contentDescription = null,
                                    tint = MuseColors.Accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        "Kesehatan Akun",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = MuseColors.TextPrimary
                                    )
                                    Text(
                                        "Grup aktif bangun, luar grup tidur wajib, " +
                                            "memulihkan, renderer mati, RAM hangat",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 11.sp
                                        ),
                                        color = MuseColors.TextSecondary
                                    )
                                }
                            }
                            if (groupMemberIds.isNotEmpty()) {
                                Surface(
                                    onClick = onWakeGroup,
                                    shape = CircleShape,
                                    color = MuseColors.Accent
                                ) {
                                    Row(
                                        modifier = Modifier.padding(
                                            horizontal = 11.dp,
                                            vertical = 7.dp
                                        ),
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
                                            "Bangunkan grup",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Bold
                                            ),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AccountHealthState.entries.forEach { state ->
                                val count = healthByAccount.count {
                                    it.second.state == state
                                }
                                CompactStatTile(
                                    label = state.label,
                                    value = "$count",
                                    valueColor = when (state) {
                                        AccountHealthState.READY ->
                                            MuseColors.StatusLiveText
                                        AccountHealthState.RENDERER_DEAD,
                                        AccountHealthState.FAILED ->
                                            MuseColors.StatusDanger
                                        AccountHealthState.NOT_LOGGED_IN ->
                                            MuseColors.StatusDangerText
                                        else -> MuseColors.TextPrimary
                                    }
                                )
                            }
                            CompactStatTile(
                                label = "Hangat di RAM",
                                value = "${warmAccountIds.size}/$maxWarmWebViews",
                                valueColor = MuseColors.TextPrimary
                            )
                            CompactStatTile(
                                label = "RAM HP",
                                value = "${telemetry.deviceRamPercent}%",
                                valueColor = if (ramLevel == RamWarningLevel.OK) {
                                    MuseColors.TextPrimary
                                } else {
                                    MuseColors.StatusDanger
                                }
                            )
                        }

                        if (ramLevel != RamWarningLevel.OK) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MuseColors.StatusDanger.copy(alpha = 0.10f),
                                border = BorderStroke(
                                    1.dp,
                                    MuseColors.StatusDanger.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = MuseColors.StatusDanger,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (ramLevel == RamWarningLevel.CRITICAL) {
                                            "RAM kritis (${telemetry.deviceRamPercent}%). " +
                                                "Tutup tab hangat atau pakai mode Hemat di Pengaturan " +
                                                "agar renderer tidak mati."
                                        } else {
                                            "RAM mulai penuh (${telemetry.deviceRamPercent}%, " +
                                                "${warmAccountIds.size}/$maxWarmWebViews WebView hangat). " +
                                                "Pertimbangkan mode Hemat/Seimbang."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MuseColors.TextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (warmAccountIds.isNotEmpty()) {
                                        Surface(
                                            onClick = onCloseAllWarmTabs,
                                            shape = CircleShape,
                                            color = MuseColors.StatusDangerBg
                                        ) {
                                            Text(
                                                "Bebaskan",
                                                color = MuseColors.StatusDangerText,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                modifier = Modifier.padding(
                                                    horizontal = 10.dp,
                                                    vertical = 6.dp
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (accounts.isEmpty()) {
                            Text(
                                "Belum ada akun untuk dipantau.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MuseColors.TextSecondary
                            )
                        } else {
                            healthByAccount.forEach { (account, health) ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MuseColors.SurfaceSoft)
                                        .padding(horizontal = 11.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    AccountAvatar(
                                        account = account,
                                        size = 30.dp,
                                        showLiveDot = health.isWarm
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            account.label +
                                                if (account.id in groupMemberIds) {
                                                    " • grup aktif"
                                                } else {
                                                    ""
                                                },
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = MuseColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                append(health.state.label)
                                                if (health.isWarm) append(" • di RAM")
                                                if (account.id in activeDispatchAccountIds) {
                                                    append(" • mengerjakan tugas grup")
                                                }
                                                if (account.id !in groupMemberIds) {
                                                    append(" • tidur wajib di luar grup aktif")
                                                } else if (account.id in
                                                    activeDispatchAccountIds
                                                ) {
                                                    append(" • wake lease tugas aktif")
                                                }
                                                if (health.detail.isNotBlank() &&
                                                    health.detail != health.state.label
                                                ) {
                                                    append(" • ${health.detail}")
                                                }
                                            },
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontSize = 11.sp
                                            ),
                                            color = MuseColors.TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = when (health.state) {
                                            AccountHealthState.READY ->
                                                Icons.Rounded.CheckCircle
                                            AccountHealthState.SLEEPING ->
                                                Icons.Rounded.Bedtime
                                            AccountHealthState.NOT_LOGGED_IN ->
                                                Icons.Rounded.Lock
                                            AccountHealthState.WAKING,
                                            AccountHealthState.RECOVERING ->
                                                Icons.Rounded.Refresh
                                            AccountHealthState.RENDERER_DEAD,
                                            AccountHealthState.FAILED ->
                                                Icons.Rounded.WarningAmber
                                        },
                                        contentDescription = health.state.label,
                                        tint = when (health.state) {
                                            AccountHealthState.READY ->
                                                MuseColors.StatusLiveText
                                            AccountHealthState.RENDERER_DEAD,
                                            AccountHealthState.FAILED,
                                            AccountHealthState.NOT_LOGGED_IN ->
                                                MuseColors.StatusDanger
                                            else -> MuseColors.TextMuted
                                        },
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Surface(
                                        onClick = {
                                            when {
                                                account.id !in groupMemberIds ->
                                                    onOpenAccount(account)
                                                health.state ==
                                                    AccountHealthState.NOT_LOGGED_IN ||
                                                    health.state ==
                                                    AccountHealthState.RENDERER_DEAD ||
                                                    health.state ==
                                                    AccountHealthState.READY ->
                                                    onOpenAccount(account)
                                                else -> onWakeAccount(account)
                                            }
                                        },
                                        shape = CircleShape,
                                        color = MuseColors.SurfaceWhite,
                                        border = BorderStroke(
                                            1.dp,
                                            MuseColors.BorderSubtle
                                        )
                                    ) {
                                        Text(
                                            text = when {
                                                account.id !in groupMemberIds ->
                                                    "Buka manual"
                                                health.state ==
                                                    AccountHealthState.NOT_LOGGED_IN ->
                                                    "Login"
                                                health.state ==
                                                    AccountHealthState.RENDERER_DEAD ->
                                                    "Pulihkan"
                                                health.state ==
                                                    AccountHealthState.READY -> "Buka"
                                                health.state ==
                                                    AccountHealthState.RECOVERING ->
                                                    "Memulihkan"
                                                health.state ==
                                                    AccountHealthState.WAKING ->
                                                    "Menyiapkan"
                                                else -> "Bangunkan"
                                            },
                                            color = MuseColors.TextPrimary,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Bold
                                            ),
                                            modifier = Modifier.padding(
                                                horizontal = 10.dp,
                                                vertical = 6.dp
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Card 3: Status, Sesi & Kuota Akun (merged Sesi & RAM + per-account quotas)
        item(key = "ops_quota_card", contentType = "ops_quota") {
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = MuseColors.BorderSubtle
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Status, Sesi & Kuota",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MuseColors.TextPrimary
                            )
                            if (warmAccountIds.isNotEmpty()) {
                                Surface(
                                    onClick = onCloseAllWarmTabs,
                                    shape = CircleShape,
                                    color = MuseColors.StatusDangerBg
                                ) {
                                    Text(
                                        text = "Bebaskan RAM",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MuseColors.StatusDangerText,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CompactStatTile(
                                label = "Tab RAM",
                                value = "${warmAccountIds.size}/${accounts.size}",
                                valueColor = if (warmAccountIds.isNotEmpty()) MuseColors.StatusLiveText else MuseColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            CompactStatTile(
                                label = "Cookie Login",
                                value = "${cookieAccountIds.size}/${accounts.size}",
                                valueColor = if (cookieAccountIds.isNotEmpty()) MuseColors.StatusInfoText else MuseColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            CompactStatTile(
                                label = "Kuota Sync",
                                value = "$syncedCount/${accounts.size}",
                                valueColor = if (syncedCount > 0) MuseColors.AccentText else MuseColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (accounts.isEmpty()) {
                            Text(
                                text = "Belum ada akun Muse. Tambahkan akun untuk mulai memantau sesi, RAM, dan kuota.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MuseColors.TextSecondary
                            )
                        } else {
                            accounts.forEach { account ->
                                val isWarm = account.id in warmAccountIds
                                val hasCookie = account.id in cookieAccountIds
                                val quota = account.usageQuota
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MuseColors.SurfaceSoft)
                                        .clickable { onOpenAccount(account) }
                                        .padding(12.dp),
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
                                            AccountAvatar(account = account, size = 34.dp, showLiveDot = isWarm)
                                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = account.label,
                                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                                        color = MuseColors.TextPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (account.unreadCount > 0) {
                                                        Surface(
                                                            shape = CircleShape,
                                                            color = MuseColors.StatusDanger
                                                        ) {
                                                            Row(
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Rounded.MarkChatUnread,
                                                                    contentDescription = "Pesan baru",
                                                                    tint = Color.White,
                                                                    modifier = Modifier.size(11.dp)
                                                                )
                                                                Text(
                                                                    text = "${account.unreadCount}",
                                                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                                                    color = Color.White
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                val stateText = buildString {
                                                    append(if (isWarm) "RAM Aktif" else "Standby")
                                                    if (hasCookie) append(" • Login")
                                                    if (!account.vmState.isNullOrBlank()) append(" • VM ${account.vmState}")
                                                    if (account.sessionExpired) append(" • Kedaluwarsa")
                                                }
                                                Text(
                                                    text = stateText,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                                    color = if (account.sessionExpired) MuseColors.StatusDanger else MuseColors.TextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }

                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Surface(
                                                onClick = { onSyncAccountQuota(account) },
                                                shape = CircleShape,
                                                color = if (isWarm) MuseColors.AccentSoft else MuseColors.SurfaceWhite
                                            ) {
                                                Text(
                                                    text = if (isWarm) "Sync" else "Buka",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = if (isWarm) MuseColors.AccentText else MuseColors.TextPrimary,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                )
                                            }
                                            if (isWarm) {
                                                Surface(
                                                    onClick = { onCloseWarmTab(account) },
                                                    shape = CircleShape,
                                                    color = MuseColors.StatusDangerBg
                                                ) {
                                                    Text(
                                                        text = "Tutup",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                        color = MuseColors.StatusDangerText,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                    )
                                                }
                                            } else if (hasCookie) {
                                                Surface(
                                                    onClick = { onResetSession(account) },
                                                    shape = CircleShape,
                                                    color = MuseColors.SurfaceWhite
                                                ) {
                                                    Text(
                                                        text = "Reset",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MuseColors.TextSecondary,
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (quota != null) {
                                        quota.weeklyUsedPercent?.let { usedPct ->
                                            val leftPct = (100 - usedPct).coerceIn(0, 100)
                                            val barColor = when {
                                                usedPct >= 90 -> MuseColors.StatusDanger
                                                usedPct >= 70 -> Color(0xFFF2994A)
                                                else -> MuseColors.StatusLive
                                            }
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = "Weekly" + if (quota.weeklyResetText.isNotEmpty()) " • Reset ${quota.weeklyResetText}" else "",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                                        color = MuseColors.TextMuted
                                                    )
                                                    Text(
                                                        text = "Sisa $leftPct%",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                                                        color = MuseColors.TextPrimary
                                                    )
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(5.dp)
                                                        .clip(CircleShape)
                                                        .background(MuseColors.SurfaceWhite)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth((usedPct.coerceIn(0, 100) / 100f).coerceAtLeast(if (usedPct > 0) 0.04f else 0f))
                                                            .fillMaxHeight()
                                                            .clip(CircleShape)
                                                            .background(barColor)
                                                    )
                                                }
                                            }
                                        }

                                        if (quota.additionalUsedPercent != null || quota.additionalLeftText.isNotEmpty()) {
                                            val extraInfo = buildString {
                                                append("Additional: ")
                                                if (quota.additionalLeftText.isNotEmpty()) {
                                                    append(quota.additionalLeftText)
                                                } else if (quota.additionalUsedPercent != null) {
                                                    append("Sisa ${(100 - quota.additionalUsedPercent).coerceIn(0, 100)}%")
                                                }
                                            }
                                            Text(
                                                text = extraInfo,
                                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                                color = MuseColors.StatusInfoText
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = "Kuota belum tersinkron. Tekan ${if (isWarm) "Sync" else "Buka"} setelah login muse.ai.",
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                            color = MuseColors.TextMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DotMetricColumn(
    icon: ImageVector,
    value: String,
    filledDots: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DotMatrixIndicator(
            filledCount = filledDots,
            totalSlots = 15,
            columns = 5
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MuseColors.TextMuted,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = MuseColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactStatTile(
    label: String,
    value: String,
    valueColor: Color,
    showMessageIcon: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MuseColors.SurfaceSoft)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
            color = MuseColors.TextMuted,
            maxLines = 1
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (showMessageIcon) {
                Icon(
                    imageVector = Icons.Rounded.MarkChatUnread,
                    contentDescription = null,
                    tint = valueColor,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = valueColor,
                maxLines = 1
            )
        }
    }
}
