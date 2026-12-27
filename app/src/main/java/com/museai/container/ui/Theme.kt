package com.museai.container.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

/**
 * Warkop Muse palette: cream canvas, warm brown ink, deep-green primary
 * actions, and a dark coffee navigation bar. Colors keep strong contrast
 * for outdoor/Android 11 readability without heavy visual effects.
 */
object MuseColors {
    var darkMode by mutableStateOf(false)
        internal set

    // Warm, airy surfaces inspired by the commerce reference
    val CanvasBg = Color(0xFFFFF6E8)
        get() = if (darkMode) Color(0xFF17100B) else field
    val SurfaceWhite = Color(0xFFFFFCF4)
        get() = if (darkMode) Color(0xFF24180F) else field
    val SurfaceSoft = Color(0xFFF4E8D2)
        get() = if (darkMode) Color(0xFF322214) else field
    val SurfaceMuted = Color(0xFFE8D7B9)
        get() = if (darkMode) Color(0xFF43301D) else field

    // Borders
    val BorderSubtle = Color(0xFFE4D0AF)
        get() = if (darkMode) Color(0xFF4A3520) else field
    val BorderStrong = Color(0xFFC7A574)
        get() = if (darkMode) Color(0xFF7A5A36) else field

    // Text hierarchy
    val TextPrimary = Color(0xFF2B1D12)
        get() = if (darkMode) Color(0xFFFFF1DC) else field
    val TextSecondary = Color(0xFF66503A)
        get() = if (darkMode) Color(0xFFE2C9A8) else field
    val TextMuted = Color(0xFF8A7157)
        get() = if (darkMode) Color(0xFFB99A76) else field

    // Deep-green primary action, like a painted warkop sign
    val Accent = Color(0xFF14532D)
        get() = if (darkMode) Color(0xFF2F7D4F) else field
    val AccentSoft = Color(0xFFE2EFE0)
        get() = if (darkMode) Color(0xFF173D28) else field
    val AccentBorder = Color(0xFFA9C3A4)
        get() = if (darkMode) Color(0xFF3E7A55) else field
    val AccentText = Color(0xFF14532D)
        get() = if (darkMode) Color(0xFF9ED8AE) else field
    val InkOnAccent = Color(0xFFFFFFFF)

    // Dark coffee bottom navigation bar
    val NavBarBg = Color(0xFF2B1D12)
        get() = if (darkMode) Color(0xFF120B07) else field
    val NavIconActive = Color(0xFFFFF6E8)
        get() = if (darkMode) Color(0xFFFFF1DC) else field
    val NavIconInactive = Color(0xFFD8C3A5)
        get() = if (darkMode) Color(0xFFC7A574) else field

    // Semantic status tokens
    val StatusLive = Color(0xFF189E68)
    val StatusLiveBg = Color(0xFFE6F7F0)
        get() = if (darkMode) Color(0xFF123524) else field
    val StatusLiveText = Color(0xFF0E6E47)
        get() = if (darkMode) Color(0xFF8FE3B7) else field

    val StatusInfo = Color(0xFF7C4A1E)
    val StatusInfoBg = Color(0xFFF7E8CF)
        get() = if (darkMode) Color(0xFF3D2A12) else field
    val StatusInfoText = Color(0xFF6B3F16)
        get() = if (darkMode) Color(0xFFF0C987) else field

    val StatusDanger = Color(0xFFE03E59)
    val StatusDangerBg = Color(0xFFFDECEF)
        get() = if (darkMode) Color(0xFF421923) else field
    val StatusDangerText = Color(0xFFA31B33)
        get() = if (darkMode) Color(0xFFFFA8B8) else field

    // Chart capsule accents
    val BarViolet = Color(0xFF7C4A1E)
    val BarBlue = Color(0xFF2F6B3A)
    val BarOlive = Color(0xFF6B8E23)
    val BarOchre = Color(0xFFD97706)
    val BarOrange = Color(0xFFB45309)

    // Dark WebView workspace overlay tokens
    val ObsidianBg = Color(0xFF20150D)
    val SurfaceGlass = Color(0xF02B1D12)
    val SurfaceElevated = Color(0xFF3A2818)
    val SurfaceHigh = Color(0xFF4A3420)
    val WorkspaceBorder = Color(0xFF6B5138)
    val WorkspaceTextPrimary = Color(0xFFFFF6E8)
    val WorkspaceTextSecondary = Color(0xFFE8D7B9)
    val WorkspaceTextMuted = Color(0xFFC7A574)
}

private val MuseDarkColorScheme = darkColorScheme(
    primary = Color(0xFF2F7D4F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF173D28),
    onPrimaryContainer = Color(0xFF9ED8AE),
    secondary = Color(0xFF189E68),
    onSecondary = Color.White,
    background = Color(0xFF17100B),
    onBackground = Color(0xFFFFF1DC),
    surface = Color(0xFF24180F),
    onSurface = Color(0xFFFFF1DC),
    surfaceVariant = Color(0xFF322214),
    onSurfaceVariant = Color(0xFFE2C9A8),
    outline = Color(0xFF4A3520),
    error = Color(0xFFE03E59),
    onError = Color.White
)

private val MuseEditorialColorScheme = lightColorScheme(
    primary = MuseColors.Accent,
    onPrimary = Color.White,
    primaryContainer = MuseColors.AccentSoft,
    onPrimaryContainer = MuseColors.AccentText,
    secondary = MuseColors.StatusLive,
    onSecondary = Color.White,
    background = MuseColors.CanvasBg,
    onBackground = MuseColors.TextPrimary,
    surface = MuseColors.SurfaceWhite,
    onSurface = MuseColors.TextPrimary,
    surfaceVariant = MuseColors.SurfaceSoft,
    onSurfaceVariant = MuseColors.TextSecondary,
    outline = MuseColors.BorderSubtle,
    error = MuseColors.StatusDanger,
    onError = Color.White
)

val MuseTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 38.sp,
        letterSpacing = (-1.0).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.5).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontFeatureSettings = "tnum"
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = "tnum"
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontFeatureSettings = "tnum"
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum"
    )
)

@Composable
fun MuseVaultTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MuseColors.darkMode = dark
    MaterialTheme(
        colorScheme = if (dark) MuseDarkColorScheme else MuseEditorialColorScheme,
        typography = MuseTypography,
        content = content
    )
}

@Composable
fun MonitorCanvasBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MuseColors.CanvasBg),
        content = content
    )
}

@Composable
fun EditorialCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    containerColor: Color = MuseColors.SurfaceWhite,
    borderColor: Color = MuseColors.BorderSubtle,
    borderWidth: Dp = 1.dp,
    shadowElevation: Dp = 0.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = containerColor,
            border = BorderStroke(borderWidth, borderColor),
            shadowElevation = shadowElevation,
            content = content
        )
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = containerColor,
            border = BorderStroke(borderWidth, borderColor),
            shadowElevation = shadowElevation,
            content = content
        )
    }
}

fun avatarPresetVector(preset: AvatarIconPreset): ImageVector? = when (preset) {
    AvatarIconPreset.INITIALS -> null
    AvatarIconPreset.PERSON -> Icons.Rounded.Person
    AvatarIconPreset.HEADPHONES -> Icons.Rounded.Headphones
    AvatarIconPreset.WORK -> Icons.Rounded.WorkOutline
    AvatarIconPreset.CODE -> Icons.Rounded.Code
    AvatarIconPreset.FACE -> Icons.Rounded.Face
    AvatarIconPreset.BOLT -> Icons.Rounded.Bolt
}

@Composable
fun AccountAvatar(
    account: MuseAccount,
    size: Dp = 46.dp,
    showLiveDot: Boolean = false,
    modifier: Modifier = Modifier
) {
    val bitmap = remember(account.avatarPath) {
        account.avatarPath?.takeIf { File(it).exists() }?.let { path ->
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }
    val iconVector = avatarPresetVector(AvatarIconPreset.fromId(account.avatarIconId))

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "Avatar ${account.label}",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .border(1.5.dp, account.accentColor.copy(alpha = 0.45f), CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(account.accentColor.copy(alpha = 0.14f))
                    .border(1.dp, account.accentColor.copy(alpha = 0.30f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (iconVector != null) {
                    Icon(
                        imageVector = iconVector,
                        contentDescription = "Avatar ${account.label}",
                        tint = account.accentColor,
                        modifier = Modifier.size(size * 0.48f)
                    )
                } else {
                    Text(
                        text = account.initials,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = (size.value * 0.33f).sp
                        ),
                        color = account.accentColor
                    )
                }
            }
        }

        if (showLiveDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(MuseColors.SurfaceWhite)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(MuseColors.StatusLive)
            )
        }
    }
}
