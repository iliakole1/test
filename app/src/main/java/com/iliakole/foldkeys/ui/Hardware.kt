package com.iliakole.foldkeys.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iliakole.foldkeys.R

/*
 * V2's hardware vocabulary: a dark plastic body, a grey-green dot-matrix LCD,
 * rubber buttons that sink when pressed, LEDs, and knobs you drag up/down.
 */

object Hw {
    val Body = Color(0xFF1D1E22)
    val Bezel = Color(0xFF0E0F11)
    val Lcd = Color(0xFFAEBB9C)
    val LcdEdge = Color(0xFF8F9C7E)
    val LcdInk = Color(0xFF1F261A)
    val Rubber = Color(0xFF3A3C42)
    val RubberSel = Color(0xFF4A4D54)
    val RubberShadow = Color(0xFF18191C)
    val Small = Color(0xFF2C2E33)
    val SmallShadow = Color(0xFF141517)
    val OrangeShadow = Color(0xFFA34A0A)
    val LedOff = Color(0xFF17181B)
    val Silk = Color(0xFFA7A9AF)
    val Ivory = Color(0xFFECE8DF)
    val IvoryShadow = Color(0xFFA8A39A)
    val ZoneIvory = Color(0xFFDDE9DF)
    val ZoneShadow = Color(0xFF8FAE97)
    val BlackKey = Color(0xFF2A2B30)
    val BlackKeyShadow = Color(0xFF0D0E10)
    val RollWhite = Color(0xFF24262A)
    val RollBlack = Color(0xFF17181B)
    val Line = Color(0xFF2A2C31)
    val Dot = FontFamily(Font(R.font.dotgothic16))
}

/** Silkscreen label printed on the panel. */
@Composable
fun Silk(text: String, modifier: Modifier = Modifier, color: Color = Hw.Silk, size: TextUnit = 10.sp) {
    Text(
        text.uppercase(), modifier = modifier, color = color, fontSize = size,
        fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, maxLines = 1,
    )
}

/** The LCD: a recessed bezel around a grey-green screen. Content draws in LCD ink. */
@Composable
fun Lcd(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(Hw.Bezel).padding(9.dp)) {
        Column(
            Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Hw.Lcd)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            CompositionLocalProvider(LocalContentColor provides Hw.LcdInk) { content() }
        }
    }
}

@Composable
fun LcdText(text: String, size: TextUnit, modifier: Modifier = Modifier, dim: Boolean = false) {
    Text(
        text, modifier = modifier, fontFamily = Hw.Dot, fontSize = size, color = Hw.LcdInk.copy(alpha = if (dim) 0.7f else 1f),
        maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = size,
    )
}

@Composable
fun Led(on: Boolean, color: Color = Palette.Green, size: Dp = 8.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(if (on) color else Hw.LedOff))
}

/**
 * A rubber button with real travel: the face sits `depth` above its shadow and
 * drops onto it while pressed.
 */
@Composable
fun RubberButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Hw.Rubber,
    shadow: Color = Hw.RubberShadow,
    contentColor: Color = Palette.Text,
    depth: Dp = 4.dp,
    corner: Dp = 12.dp,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(corner)
    Box(modifier.padding(bottom = depth).alpha(if (enabled) 1f else 0.4f)) {
        Box(Modifier.matchParentSize().offset(y = depth).clip(shape).background(shadow))
        // The face sizes the button: it fills a fixed size, or wraps its
        // content when the parent leaves a dimension open (a scrolling row).
        Box(
            Modifier.fillMaxSize().offset(y = if (pressed) depth - 1.dp else 0.dp).clip(shape).background(color)
                .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
        }
    }
}

@Composable
fun ButtonLabel(text: String, size: TextUnit = 12.sp, color: Color = LocalContentColor.current) {
    Text(text.uppercase(), fontSize = size, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = color, maxLines = 1)
}

/**
 * Drag up/down to turn (the whole knob is the handle), tap to focus.
 * `fraction` null = nothing to control on this instrument; drawn dimmed.
 * `steps` > 0 snaps to that many positions (option lists, on/off).
 */
@Composable
fun Knob(
    fraction: Float?,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 60.dp,
    focused: Boolean = false,
    steps: Int = 0,
    onFocus: () -> Unit = {},
    onChange: (Float) -> Unit,
) {
    val current by rememberUpdatedState(fraction ?: 0f)
    val change by rememberUpdatedState(onChange)
    val focus by rememberUpdatedState(onFocus)
    Column(modifier.alpha(if (fraction == null) 0.35f else 1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size + 8.dp).pointerInput(fraction == null, steps) {
                if (fraction == null) return@pointerInput
                var acc = 0f
                detectDragGestures(onDragStart = { acc = current; focus() }) { c, drag ->
                    c.consume()
                    acc = (acc - drag.y / (size.toPx() * 2.5f) + drag.x / (size.toPx() * 5f)).coerceIn(0f, 1f)
                    val out = if (steps > 0) Math.round(acc * steps).toFloat() / steps else acc
                    change(out)
                }
            }.clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { focus() },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(size + 8.dp)) {
                val r = this.size.minDimension / 2
                val c = Offset(this.size.width / 2, this.size.height / 2)
                // Ring (focus) and the arc of travel
                drawCircle(if (focused) Palette.Orange else Hw.LedOff, r, c)
                drawArc(
                    Hw.Line, 135f, 270f, useCenter = false,
                    topLeft = Offset(c.x - r + 2f, c.y - r + 2f), size = Size(2 * r - 4f, 2 * r - 4f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(3f),
                )
                drawArc(
                    Palette.Orange.copy(alpha = 0.55f), 135f, 270f * (fraction ?: 0f), useCenter = false,
                    topLeft = Offset(c.x - r + 2f, c.y - r + 2f), size = Size(2 * r - 4f, 2 * r - 4f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(3f),
                )
                val body = r - 9f
                drawCircle(Hw.SmallShadow, body, c.copy(y = c.y + 5f))
                drawCircle(Hw.Small, body, c)
            }
            Box(Modifier.size(size - 10.dp).rotate(-135f + 270f * (fraction ?: 0f))) {
                Box(
                    Modifier.align(Alignment.TopCenter).padding(top = 4.dp).size(width = 4.dp, height = size * 0.26f)
                        .clip(RoundedCornerShape(2.dp)).background(Palette.Orange),
                )
            }
        }
        Silk(label, size = 9.sp)
    }
}

/** Two small arrow buttons with a label, like a keyboard's tone/style selectors. */
@Composable
fun Stepper(label: String, onPrev: () -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier, extra: (@Composable () -> Unit)? = null) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label.uppercase(), color = Hw.Silk, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, modifier = Modifier.size(width = 44.dp, height = 14.dp))
        RubberButton(onPrev, Modifier.size(width = 48.dp, height = 44.dp), depth = 3.dp, corner = 10.dp) { ButtonLabel("◀", 13.sp) }
        RubberButton(onNext, Modifier.size(width = 48.dp, height = 44.dp), depth = 3.dp, corner = 10.dp) { ButtonLabel("▶", 13.sp) }
        extra?.invoke()
    }
}
