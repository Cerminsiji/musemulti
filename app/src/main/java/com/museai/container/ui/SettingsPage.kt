package com.museai.container.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.museai.container.AppUpdateInfo
import com.museai.container.R

@Composable
fun SettingsPage(
    installedVersion: String,
    availableUpdate: AppUpdateInfo?,
    isCheckingUpdate: Boolean,
    updateStatusMessage: String?,
    cardSoundEnabled: Boolean,
    backgroundMonitorEnabled: Boolean,
    warmCount: Int,
    profileStorageBytes: Long,
    onCheckUpdateClick: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onToggleCardSound: (Boolean) -> Unit,
    onToggleBackgroundMonitor: (Boolean) -> Unit,
    onCloseAllWarmTabs: () -> Unit,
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
    /** 1.8.0 smart RAM + backup hooks (defaults keep old callers working). */
    deviceRamPercent: Int = 0,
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
    val context = LocalContext.current
    var showPassphrase by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "settings_header", contentType = "header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Pengaturan",
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp),
                    color = MuseColors.TextPrimary
                )
                Text(
                    text = "Update aplikasi, preferensi, dan memori",
                    style = MaterialTheme.typography.bodySmall,
                    color = MuseColors.TextSecondary
                )
            }
        }

        // Card 1: Versi & Auto-Update GitHub
        item(key = "update_card", contentType = "update_card") {
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = if (availableUpdate != null) MuseColors.AccentBorder else MuseColors.BorderSubtle
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            WarkopLogoImage(
                                contentDescription = "Warkop Muse",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .width(72.dp)
                                    .height(36.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Warkop Muse v$installedVersion",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.TextPrimary
                                )
                                Text(
                                    text = updateStatusMessage
                                        ?: "Update: Cerminsiji/musemulti • branch build-apk",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (availableUpdate != null) MuseColors.AccentText else MuseColors.TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (availableUpdate != null && availableUpdate.releaseNotes.isNotBlank()) {
                            Text(
                                text = availableUpdate.releaseNotes.take(600),
                                style = MaterialTheme.typography.bodySmall,
                                color = MuseColors.TextSecondary,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                onClick = {
                                    if (availableUpdate != null) onOpenUpdateDialog() else onCheckUpdateClick()
                                },
                                enabled = !isCheckingUpdate,
                                shape = CircleShape,
                                color = if (availableUpdate != null) MuseColors.Accent else MuseColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .height(44.dp)
                                        .padding(horizontal = 14.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SystemUpdate,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = when {
                                            isCheckingUpdate -> "  Mengecek..."
                                            availableUpdate != null -> "  Update v${availableUpdate.latestVersion}"
                                            else -> "  Cek Update"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Color.White,
                                        maxLines = 1
                                    )
                                }
                            }

                            Surface(
                                onClick = {
                                    val url = availableUpdate?.releasePageUrl
                                        ?: "https://github.com/Cerminsiji/musemulti/tree/build-apk"
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                shape = CircleShape,
                                color = MuseColors.SurfaceSoft,
                                border = BorderStroke(1.dp, MuseColors.BorderSubtle)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .height(44.dp)
                                        .padding(horizontal = 14.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Releases",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MuseColors.TextPrimary
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = "Buka GitHub Releases",
                                        tint = MuseColors.TextSecondary,
                                        modifier = Modifier
                                            .padding(start = 5.dp)
                                            .size(15.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Card 2: Preferensi Aplikasi
        item(key = "prefs_card", contentType = "prefs_card") {
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = MuseColors.BorderSubtle
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = "Preferensi",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MuseColors.TextPrimary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )

                        SettingsToggleRow(
                            icon = Icons.Rounded.VolumeUp,
                            title = "Bunyi Geser Kartu",
                            subtitle = "Putar efek suara ringan saat menukar kartu akun",
                            checked = cardSoundEnabled,
                            onCheckedChange = onToggleCardSound
                        )

                        HorizontalDivider(
                            color = MuseColors.BorderSubtle,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )

                        SettingsToggleRow(
                            icon = Icons.Rounded.MarkChatUnread,
                            title = "Pantau Pesan Latar Belakang",
                            subtitle = "Deteksi balasan baru pada tab RAM aktif untuk badge pesan",
                            checked = backgroundMonitorEnabled,
                            onCheckedChange = onToggleBackgroundMonitor
                        )
                    }
                }
            }
        }

        // Card 3: Memori & Penyimpanan
        item(key = "memory_card", contentType = "memory_card") {
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = MuseColors.BorderSubtle
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MuseColors.SurfaceSoft,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.CleaningServices,
                                        contentDescription = null,
                                        tint = MuseColors.TextSecondary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Memori WebView",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MuseColors.TextPrimary
                                )
                                Text(
                                    text = "$warmCount tab di RAM • ${formatBytes(profileStorageBytes)} data profil",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MuseColors.TextSecondary
                                )
                            }
                        }

                        Surface(
                            onClick = onCloseAllWarmTabs,
                            enabled = warmCount > 0,
                            shape = CircleShape,
                            color = if (warmCount > 0) MuseColors.StatusDangerBg else MuseColors.SurfaceSoft
                        ) {
                            Text(
                                text = "Bebaskan",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (warmCount > 0) MuseColors.StatusDangerText else MuseColors.TextMuted,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
        item(key = "appearance_card", contentType = "appearance_card") {
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = MuseColors.BorderSubtle
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.DarkMode, contentDescription = null, tint = MuseColors.Accent)
                            Column {
                                Text("Tampilan", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MuseColors.TextPrimary)
                                Text("Tema warkop terang/gelap", style = MaterialTheme.typography.bodySmall, color = MuseColors.TextSecondary)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                val selected = mode == themeMode
                                Surface(
                                    onClick = { onThemeModeChange(mode) },
                                    shape = CircleShape,
                                    color = if (selected) MuseColors.Accent else MuseColors.SurfaceSoft,
                                    border = if (selected) null else BorderStroke(1.dp, MuseColors.BorderSubtle),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(modifier = Modifier.height(38.dp), contentAlignment = Alignment.Center) {
                                        Text(mode.label, color = if (selected) Color.White else MuseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = MuseColors.BorderSubtle)
                        SettingsToggleRow(
                            icon = Icons.Rounded.SystemUpdate,
                            title = "Cek Update Otomatis",
                            subtitle = "Periksa GitHub Releases saat aplikasi dibuka",
                            checked = autoUpdateEnabled,
                            onCheckedChange = onToggleAutoUpdate
                        )
                    }
                }
            }
        }

        item(key = "ram_card", contentType = "ram_card") {
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = MuseColors.BorderSubtle
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.Memory, contentDescription = null, tint = MuseColors.Accent)
                            Column {
                                Text("Hemat RAM", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MuseColors.TextPrimary)
                                Text("Batas WebView hangat dan tidur otomatis", style = MaterialTheme.typography.bodySmall, color = MuseColors.TextSecondary)
                            }
                        }
                        val ramLevel = ramWarningLevel(deviceRamPercent, warmCount, maxWarmWebViews)
                        if (ramLevel != RamWarningLevel.OK) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MuseColors.StatusDanger.copy(alpha = 0.10f),
                                border = BorderStroke(1.dp, MuseColors.StatusDanger.copy(alpha = 0.35f)),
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
                                        text = "${ramLevel.label}: RAM HP $deviceRamPercent%, " +
                                            "$warmCount/$maxWarmWebViews WebView hangat. " +
                                            "Mode Hemat mengurangi risiko renderer mati.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MuseColors.TextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        Text("Mode RAM pintar", style = MaterialTheme.typography.labelLarge, color = MuseColors.TextPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SmartRamMode.entries.forEach { mode ->
                                val selected = SmartRamMode.matching(
                                    maxWarmWebViews,
                                    sleepDelaySeconds
                                ) == mode
                                Surface(
                                    onClick = {
                                        onMaxWarmWebViewsChange(mode.maxWarmWebViews)
                                        onSleepDelayChange(mode.sleepDelaySeconds)
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) MuseColors.Accent else MuseColors.SurfaceSoft,
                                    border = if (selected) null else BorderStroke(1.dp, MuseColors.BorderSubtle),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            mode.label,
                                            color = if (selected) Color.White else MuseColors.TextPrimary,
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                        )
                                        Text(
                                            mode.hint,
                                            color = if (selected) Color.White else MuseColors.TextSecondary,
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            "Mode mengatur batas hangat + tidur otomatis sekaligus; angka manual di bawah tetap bisa diubah.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MuseColors.TextSecondary
                        )
                        Text("WebView hangat maksimal: $maxWarmWebViews", style = MaterialTheme.typography.labelLarge, color = MuseColors.TextPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 2, 3, 4).forEach { value ->
                                val selected = value == maxWarmWebViews
                                Surface(
                                    onClick = { onMaxWarmWebViewsChange(value) },
                                    shape = CircleShape,
                                    color = if (selected) MuseColors.Accent else MuseColors.SurfaceSoft,
                                    border = if (selected) null else BorderStroke(1.dp, MuseColors.BorderSubtle),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(modifier = Modifier.height(36.dp), contentAlignment = Alignment.Center) {
                                        Text("$value", color = if (selected) Color.White else MuseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                        Text("Tidur otomatis setelah: ${sleepDelaySeconds} detik", style = MaterialTheme.typography.labelLarge, color = MuseColors.TextPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15, 45, 120, 300).forEach { value ->
                                val selected = value == sleepDelaySeconds
                                Surface(
                                    onClick = { onSleepDelayChange(value) },
                                    shape = CircleShape,
                                    color = if (selected) MuseColors.Accent else MuseColors.SurfaceSoft,
                                    border = if (selected) null else BorderStroke(1.dp, MuseColors.BorderSubtle),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(modifier = Modifier.height(36.dp), contentAlignment = Alignment.Center) {
                                        Text(if (value >= 60) "${value / 60}m" else "${value}d", color = if (selected) Color.White else MuseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                        Text(
                            "Agen grup aktif tidur sendiri? Di Android 11 / " +
                                "OnePlus, optimalisasi baterai bisa membunuh " +
                                "WebView latar. Buka Pengaturan baterai, pilih " +
                                "Warkop Muse, lalu izinkan aktivitas latar / " +
                                "jangan optimalkan. Hanya anggota grup aktif " +
                                "yang dijaga bangun; akun luar grup tetap " +
                                "tidur wajib demi baterai.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MuseColors.TextSecondary
                        )
                        Surface(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            android.provider.Settings
                                                .ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            shape = CircleShape,
                            color = MuseColors.SurfaceSoft,
                            border = BorderStroke(1.dp, MuseColors.BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.height(42.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Buka pengecualian optimalisasi baterai",
                                    color = MuseColors.TextPrimary,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                        Surface(
                            onClick = onClearWebViewCache,
                            shape = CircleShape,
                            color = MuseColors.SurfaceSoft,
                            border = BorderStroke(1.dp, MuseColors.BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.height(42.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = MuseColors.TextPrimary, modifier = Modifier.size(18.dp))
                                Text("  Bersihkan Cache WebView", color = MuseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Text("Cache dibersihkan tanpa menghapus cookie/login akun.", style = MaterialTheme.typography.bodySmall, color = MuseColors.TextSecondary)
                    }
                }
            }
        }

        item(key = "backup_card", contentType = "backup_card") {
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = MuseColors.BorderSubtle
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.Backup, contentDescription = null, tint = MuseColors.Accent)
                            Column {
                                Text("Backup Lokal", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MuseColors.TextPrimary)
                                Text("Akun + grup + riwayat Ruang Ngopi; cookie sesi hanya bila kamu aktifkan di bawah", style = MaterialTheme.typography.bodySmall, color = MuseColors.TextSecondary)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(onClick = onExportBackup, shape = CircleShape, color = MuseColors.Accent, modifier = Modifier.weight(1f)) {
                                Row(modifier = Modifier.height(42.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                    Text("  Ekspor", color = Color.White, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            Surface(onClick = onImportBackup, shape = CircleShape, color = MuseColors.SurfaceSoft, border = BorderStroke(1.dp, MuseColors.BorderSubtle), modifier = Modifier.weight(1f)) {
                                Row(modifier = Modifier.height(42.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.FileUpload, contentDescription = null, tint = MuseColors.TextPrimary, modifier = Modifier.size(18.dp))
                                    Text("  Impor", color = MuseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                        Surface(onClick = onExportChat, shape = CircleShape, color = MuseColors.SurfaceSoft, border = BorderStroke(1.dp, MuseColors.BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                            Box(modifier = Modifier.height(40.dp), contentAlignment = Alignment.Center) {
                                Text("Ekspor Chat Ruang Ngopi (.txt)", color = MuseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        HorizontalDivider(color = MuseColors.BorderSubtle)
                        SettingsToggleRow(
                            icon = Icons.Rounded.Lock,
                            title = "Sertakan cookie sesi login akun",
                            subtitle = "Opt-in per ekspor. File berisi sesi login: siapa pun dengan file + passphrase dapat masuk akun. Wajib terenkripsi, passphrase min. 12 karakter.",
                            checked = backupIncludeSessionCookies,
                            onCheckedChange =
                                onToggleBackupIncludeSessionCookies
                        )
                        if (backupIncludeSessionCookies) {
                            Text(
                                "Cookie sesi dipulihkan tanpa login ulang " +
                                    "bila server masih menerimanya; cookie " +
                                    "bisa kedaluwarsa atau dicabut server. " +
                                    "Password tidak pernah disimpan aplikasi, " +
                                    "jadi tidak bisa diambil dari cookie atau " +
                                    "halaman login.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MuseColors.StatusDangerText
                            )
                        }
                        SettingsToggleRow(
                            icon = Icons.Rounded.Lock,
                            title = "Enkripsi Backup (AES-GCM)",
                            subtitle = "Ekspor dilindungi passphrase; tanpa passphrase file tidak bisa dibaca",
                            checked = backupEncryptionEnabled,
                            onCheckedChange = onToggleBackupEncryption
                        )
                        if (backupEncryptionEnabled) {
                            OutlinedTextField(
                                value = backupPassphrase,
                                onValueChange = { onBackupPassphraseChange(it.take(128)) },
                                label = { Text(if (backupIncludeSessionCookies) "Passphrase backup sesi (min. 12 karakter)" else "Passphrase backup (min. 8 karakter)") },
                                supportingText = {
                                    Text(
                                        when {
                                            backupPassphrase.isEmpty() ->
                                                "Passphrase tidak disimpan di perangkat. Lupa passphrase = backup tidak bisa dipulihkan."
                                            backupIncludeSessionCookies &&
                                                backupPassphrase.length < 12 ->
                                                "Backup sesi: masih kurang ${12 - backupPassphrase.length} karakter."
                                            backupPassphrase.length < 8 ->
                                                "Masih kurang ${8 - backupPassphrase.length} karakter."
                                            else -> "Siap. Ekspor berikutnya terenkripsi."
                                        }
                                    )
                                },
                                isError = backupPassphrase.isNotEmpty() &&
                                    backupPassphrase.length <
                                    (if (backupIncludeSessionCookies) 12 else 8),
                                singleLine = true,
                                visualTransformation = if (showPassphrase) {
                                    androidx.compose.ui.text.input.VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    Text(
                                        if (showPassphrase) "Sembunyikan" else "Lihat",
                                        color = MuseColors.AccentText,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier
                                            .clickable { showPassphrase = !showPassphrase }
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        HorizontalDivider(color = MuseColors.BorderSubtle)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MuseColors.Accent)
                            Column {
                                Text("Backup Terjadwal", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MuseColors.TextPrimary)
                                Text(
                                    "Pengingat ekspor saat aplikasi dibuka bila sudah waktunya",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MuseColors.TextSecondary
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BackupSchedule.entries.forEach { schedule ->
                                val selected = schedule == backupSchedule
                                Surface(
                                    onClick = { onBackupScheduleChange(schedule) },
                                    shape = CircleShape,
                                    color = if (selected) MuseColors.Accent else MuseColors.SurfaceSoft,
                                    border = if (selected) null else BorderStroke(1.dp, MuseColors.BorderSubtle),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(modifier = Modifier.height(38.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            schedule.label,
                                            color = if (selected) Color.White else MuseColors.TextPrimary,
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                            }
                        }
                        if (lastBackupText.isNotBlank() || nextBackupText.isNotBlank()) {
                            Text(
                                text = listOf(lastBackupText, nextBackupText)
                                    .filter { it.isNotBlank() }
                                    .joinToString("\n"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MuseColors.TextSecondary
                            )
                        }
                        Text(
                            "Impor selalu menampilkan ringkasan isi backup dulu dan hanya diterapkan setelah kamu konfirmasi. Bila backup berisi cookie sesi, sesi dipulihkan ke profil akun tanpa membangunkan WebView; server masih bisa menolak sesi yang kedaluwarsa.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MuseColors.TextSecondary
                        )
                    }
                }
            }
        }

        item(key = "about_card", contentType = "about_card") {
            Box(modifier = Modifier.padding(horizontal = 18.dp)) {
                EditorialCard(
                    shape = RoundedCornerShape(24.dp),
                    containerColor = MuseColors.SurfaceWhite,
                    borderColor = MuseColors.BorderSubtle
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = MuseColors.Accent)
                            Text("Tentang & Diagnostik", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MuseColors.TextPrimary)
                        }
                        Text(
                            text = diagnosticsText.ifBlank { "Warkop Muse v$installedVersion" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MuseColors.TextSecondary
                        )
                        Surface(onClick = onCopyDiagnostics, shape = CircleShape, color = MuseColors.SurfaceSoft, border = BorderStroke(1.dp, MuseColors.BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.height(40.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = MuseColors.TextPrimary, modifier = Modifier.size(17.dp))
                                Text("  Salin Laporan Diagnostik", color = MuseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Surface(
                            onClick = {
                                val report = diagnosticsText.ifBlank {
                                    "Warkop Muse v$installedVersion"
                                }
                                runCatching {
                                    context.startActivity(
                                        Intent.createChooser(
                                            Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(
                                                    Intent.EXTRA_SUBJECT,
                                                    "Diagnostik Warkop Muse v$installedVersion"
                                                )
                                                putExtra(Intent.EXTRA_TEXT, report)
                                            },
                                            "Bagikan laporan diagnostik"
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            shape = CircleShape,
                            color = MuseColors.Accent,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.height(40.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Share, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
                                Text("  Bagikan Laporan Diagnostik", color = Color.White, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Text("Laporan tidak berisi nama/label akun, password, cookie, token, passphrase, atau isi chat.", style = MaterialTheme.typography.bodySmall, color = MuseColors.TextSecondary)
                    }
                }
            }
        }

    }

    // Safe-restore hook 1: encrypted backup needs its passphrase first.
    if (restoreNeedsPassphrase) {
        AlertDialog(
            onDismissRequest = onCancelRestore,
            containerColor = MuseColors.SurfaceWhite,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    "Backup terenkripsi",
                    color = MuseColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Masukkan passphrase backup ini. Passphrase hanya dipakai untuk membuka file dan tidak disimpan.",
                        color = MuseColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = restorePassphrase,
                        onValueChange = { onRestorePassphraseChange(it.take(128)) },
                        label = { Text("Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onSubmitRestorePassphrase,
                    enabled = restorePassphrase.isNotEmpty(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MuseColors.Accent,
                        contentColor = Color.White
                    )
                ) { Text("Buka Backup") }
            },
            dismissButton = {
                Surface(
                    onClick = onCancelRestore,
                    shape = CircleShape,
                    color = MuseColors.SurfaceSoft
                ) {
                    Text(
                        "Batal",
                        color = MuseColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        )
    }

    // Safe-restore hook 2: preview summary, apply only on explicit confirm.
    restorePreview?.let { preview ->
        AlertDialog(
            onDismissRequest = onCancelRestore,
            containerColor = MuseColors.SurfaceWhite,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    "Pulihkan backup ini?",
                    color = MuseColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Isi backup" + if (preview.encrypted) " (terenkripsi, sudah dibuka)" else "",
                        color = MuseColors.TextPrimary,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        "• ${preview.accountCount} konfigurasi akun\n" +
                            "• ${preview.groupCount} grup Ruang Ngopi\n" +
                            "• ${preview.messageCount} pesan grup\n" +
                            (if (preview.appVersion.isNotBlank()) {
                                "• Dibuat oleh Warkop Muse v${preview.appVersion}\n"
                            } else {
                                ""
                            }) +
                            (if (preview.exportedAtText.isNotBlank()) {
                                "• Diekspor ${preview.exportedAtText}\n"
                            } else {
                                ""
                            }) +
                            (if (preview.sessionCookieCount > 0) {
                                "• ${preview.sessionAccountCount} akun " +
                                    "dengan sesi login " +
                                    "(${preview.sessionCookieCount} cookie)\n"
                            } else {
                                ""
                            }) +
                            "\nPengaturan dan konfigurasi akun akan digabung/ditimpa sesuai isi backup. " +
                            if (preview.sessionCookieCount > 0) {
                                "Cookie sesi akan dipulihkan; siapa pun " +
                                    "dengan file ini + passphrase dapat " +
                                    "masuk akun, dan server bisa menolak " +
                                    "sesi yang kedaluwarsa."
                            } else {
                                "Backup ini tidak berisi cookie sesi."
                            },
                        color = MuseColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onConfirmRestore,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MuseColors.Accent,
                        contentColor = Color.White
                    )
                ) { Text("Ya, Pulihkan") }
            },
            dismissButton = {
                Surface(
                    onClick = onCancelRestore,
                    shape = CircleShape,
                    color = MuseColors.SurfaceSoft
                ) {
                    Text(
                        "Batal",
                        color = MuseColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        )
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MuseColors.SurfaceSoft,
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (checked) MuseColors.Accent else MuseColors.TextMuted,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MuseColors.TextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = MuseColors.TextSecondary
                )
            }
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = MuseColors.Accent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = MuseColors.SurfaceMuted,
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}
