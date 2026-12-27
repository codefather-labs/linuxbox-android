package dev.linuxbox.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object RetroColors {
    val Bg = Color(0xFF050705)
    val PanelBg = Color(0xFF080C08)
    val KeyBg = Color(0xFF0B110B)
    val Green = Color(0xFF33FF66)
    val GreenMuted = Color(0xFF1F9D44)
    val GreenBorder = Color(0xFF1D4D28)
    val Amber = Color(0xFFFFB000)
    val AmberMuted = Color(0xFF9E6E0B)
    val AmberBorder = Color(0xFF5C4209)
    val Red = Color(0xFFFF4D4D)
    val Cyan = Color(0xFF33E6CC)
    val TextDim = Color(0xFF6B8A6E)
}

val RetroDarkColorScheme = darkColorScheme(
    primary = RetroColors.Green,
    secondary = RetroColors.Amber,
    background = RetroColors.Bg,
    surface = RetroColors.PanelBg,
    onPrimary = RetroColors.Bg,
    onSecondary = RetroColors.Bg,
    onBackground = RetroColors.Green,
    onSurface = RetroColors.Green
)

fun asciiBar(fraction: Float, width: Int = 14): String {
    val clamped = fraction.coerceIn(0f, 1f)
    val filled = (clamped * width).toInt().coerceIn(0, width)
    return "[" + "|".repeat(filled) + ".".repeat(width - filled) + "]"
}

@Composable
fun RetroTitledBox(
    title: String,
    borderColor: Color = RetroColors.GreenBorder,
    titleColor: Color = RetroColors.Green,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 8.dp)
                .background(RetroColors.PanelBg)
                .border(BorderStroke(1.dp, borderColor))
                .padding(top = 14.dp, start = 8.dp, end = 8.dp, bottom = 8.dp),
            content = content
        )
        Text(
            text = " [ $title ] ",
            color = titleColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            modifier = Modifier
                .padding(start = 12.dp)
                .background(RetroColors.Bg)
        )
    }
}

@Composable
fun CrtScanlinesOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val step = 6f
        var y = 0f
        while (y < size.height) {
            drawLine(
                color = Color(0x16000000),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 2f
            )
            y += step
        }
    }
}
