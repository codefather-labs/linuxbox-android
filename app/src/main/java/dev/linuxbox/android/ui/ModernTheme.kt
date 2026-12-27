package dev.linuxbox.android.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

object ModernColors {
    val Bg = Color(0xFF0B0D12)
    val TopBarBg = Color(0xFF0E1016)
    val Surface = Color(0xFF141720)
    val SurfaceElevated = Color(0xFF1A1E2A)
    val Border = Color(0xFF232838)
    val BorderActive = Color(0xFF4F46E5)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF8B95A8)
    val TextMuted = Color(0xFF5A6478)
    val Accent = Color(0xFF6366F1)
    val AccentSoft = Color(0xFFA5B4FC)
    val Mint = Color(0xFF10B981)
    val Amber = Color(0xFFF59E0B)
    val Danger = Color(0xFFEF4444)
}

val ModernDarkColorScheme = darkColorScheme(
    primary = ModernColors.Accent,
    secondary = ModernColors.Mint,
    background = ModernColors.Bg,
    surface = ModernColors.Surface,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = ModernColors.TextPrimary,
    onSurface = ModernColors.TextPrimary
)
