package com.iliakole.foldkeys.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Ink, off-white and grey, with orange for anything sounding. */
object Palette {
    val Ink = Color(0xFF15161A)
    val Panel = Color(0xFF1E2026)
    val PanelHigh = Color(0xFF282B32)
    val Line = Color(0xFF3A3D45)
    val Text = Color(0xFFECEAE6)
    val TextDim = Color(0xFF9A9CA3)
    val Orange = Color(0xFFFF7A1A)
    val Green = Color(0xFF3DBE7A)

    // Lanes: the rotated piano, as a DAW piano roll draws it.
    val LaneWhite = Color(0xFF2C2F36)
    val LaneBlack = Color(0xFF1A1C21)
    val LaneOutOfScale = Color(0xFF131418)
}

@Composable
fun FoldKeysTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Orange,
            onPrimary = Palette.Ink,
            secondary = Palette.Green,
            background = Palette.Ink,
            surface = Palette.Panel,
            surfaceVariant = Palette.PanelHigh,
            onBackground = Palette.Text,
            onSurface = Palette.Text,
            onSurfaceVariant = Palette.TextDim,
            outline = Palette.Line,
        ),
        content = content,
    )
}
