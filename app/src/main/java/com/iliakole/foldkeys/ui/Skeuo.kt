package com.iliakole.foldkeys.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.sin

/*
 * V3's materials. The Fold in Flex mode is a Minimoog with its panel tilted
 * up: an aluminium panel standing behind a flat keybed, walnut cheeks either
 * side, red felt where the keys disappear under the panel.
 */

/** Panel colour, after the Fold 7's own finishes. `ink` is the silkscreen on it. */
enum class Finish(val label: String, val top: Color, val bottom: Color, val ink: Color, val engrave: Color) {
    Silver("Silver Shadow", Color(0xFFE4E3DF), Color(0xFFBDBCB7), Color(0xFF2A2C30), Color(0x99FFFFFF)),
    Jet("Jetblack", Color(0xFF4A4B50), Color(0xFF2E2F33), Color(0xFFD2CFC8), Color(0x80000000)),
    Blue("Blue Shadow", Color(0xFF8FA3B8), Color(0xFF5F7389), Color(0xFF141D27), Color(0x59FFFFFF)),
}

val LocalFinish = staticCompositionLocalOf { Finish.Silver }

/** Brushed aluminium: a soft top-light, fine horizontal grain, darker toward the hinge. */
fun Modifier.brushedMetal(f: Finish): Modifier = drawBehind {
    drawRect(Brush.verticalGradient(listOf(f.top, f.bottom)))
    val step = 2.dp.toPx() / 2f
    var y = 0f
    var i = 0
    while (y < size.height) {
        // Irregular grain: brightness wobbles a little from line to line.
        val a = 0.025f + 0.02f * sin(i * 1.7f) * sin(i * 0.31f)
        drawRect(if (i % 2 == 0) Color.White.copy(alpha = a) else Color.Black.copy(alpha = a * 0.8f), Offset(0f, y), Size(size.width, step))
        y += step
        i++
    }
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.16f)), startY = size.height - 22.dp.toPx(), endY = size.height),
        Offset(0f, size.height - 22.dp.toPx()), Size(size.width, 22.dp.toPx()),
    )
}

/** Walnut end cheek. */
@Composable
fun WoodCheek(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawRect(Color(0xFF5B3A22))
        // Grain: a few long, slightly wavy streaks of darker and lighter wood.
        val n = (size.width / 2.5f).toInt().coerceAtLeast(4)
        for (k in 0 until n) {
            val x = k * size.width / n
            val shade = sin(k * 2.3f) * 0.5f + sin(k * 0.7f) * 0.5f
            val c = if (shade > 0) Color(0xFF7A512F).copy(alpha = 0.25f + 0.4f * shade) else Color(0xFF3E2614).copy(alpha = 0.3f - 0.4f * shade)
            drawRect(c, Offset(x, 0f), Size(size.width / n * 0.7f, size.height))
        }
        drawRect(Brush.horizontalGradient(listOf(Color(0x33FFDCB4), Color.Transparent, Color(0x73000000))))
    }
}

@Composable
fun Screw(modifier: Modifier = Modifier) {
    Canvas(modifier.size(12.dp)) {
        val r = size.minDimension / 2
        drawCircle(Color.Black.copy(alpha = 0.35f), r, center.copy(y = center.y + 1f))
        drawCircle(Brush.radialGradient(listOf(Color(0xFFF4F4F2), Color(0xFF9A9CA0), Color(0xFF55585D)), center = Offset(r * 0.7f, r * 0.6f), radius = r * 1.6f), r)
        val dx = r * 0.75f * 0.82f
        val dy = r * 0.75f * 0.57f
        drawLine(Color(0xFF4A4C50), Offset(center.x - dx, center.y - dy), Offset(center.x + dx, center.y + dy), 2f)
    }
}

/** The big convex START/STOP button, with an LED in its face. */
@Composable
fun ArcadeButton(label: String, led: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 82.dp) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val depth = if (pressed) 1.dp else 5.dp
    Box(modifier.size(size + 6.dp), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.size(size).offset(y = 5.dp).clip(CircleShape).background(Color(0xFF7A3104)))
        Box(
            Modifier.size(size).offset(y = 5.dp - depth).clip(CircleShape)
                .drawBehind {
                    drawCircle(
                        Brush.radialGradient(listOf(Color(0xFFFFB26B), Palette.Orange, Color(0xFFC24F06)), center = Offset(this.size.width * 0.4f, this.size.height * 0.32f), radius = this.size.width * 0.75f),
                    )
                }
                .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(if (led) Color(0xFFFFF6E0) else Color(0xFF7A3104)))
                Text(label.uppercase(), color = Color(0xFF3A1803), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
            }
        }
    }
}

/** Red LED readout (tempo). */
@Composable
fun LedReadout(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(5.dp)).background(Color(0xFF120808)).drawBehind {
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent), endY = 5.dp.toPx()))
        },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, fontFamily = Hw.Dot, fontSize = 22.sp, color = Color(0xFFFF4D2E),
            style = TextStyle(shadow = Shadow(Color(0xCCFF4D2E), blurRadius = 12f)),
        )
    }
}

/** A three-position bat toggle; tap it to step, or tap a label. */
@Composable
fun ThreeWayToggle(position: Int, labels: List<String>, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val ink = LocalFinish.current.ink
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.size(width = 28.dp, height = 54.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFF1B1C1F), Color(0xFF3A3C42), Color(0xFF1B1C1F))))
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onChange((position + 1) % labels.size) },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val r = 10.dp.toPx()
                val y = 4.dp.toPx() + r + position * (size.height - 8.dp.toPx() - 2 * r) / (labels.size - 1)
                drawCircle(Color.Black.copy(alpha = 0.5f), r, Offset(size.width / 2, y + 3f))
                drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFA9ABB0), Color(0xFF6A6C71)), center = Offset(size.width / 2 - r * 0.3f, y - r * 0.4f), radius = r * 1.6f), r, Offset(size.width / 2, y))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            labels.forEachIndexed { i, l ->
                Text(
                    l.uppercase(), fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp,
                    color = if (i == position) Color(0xFFC2410C) else ink,
                    modifier = Modifier.clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onChange(i) }.padding(vertical = 6.dp),
                )
            }
        }
    }
}

/**
 * A pitch or mod wheel, seen edge-on in its slot. Drag up/down. `value` is
 * -1..1 (pitch, springs back to 0 on release) or 0..1 (mod, stays put).
 */
@Composable
fun Wheel(label: String, value: Float, springBack: Boolean, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val change by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(value)
    val scope = rememberCoroutineScope()
    val anim = remember { Animatable(0f) }
    val min = if (springBack) -1f else 0f
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.width(30.dp).weight(1f).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0C0C0E)).padding(3.dp)
                .pointerInput(springBack) {
                    var v = 0f
                    detectVerticalDragGestures(
                        onDragStart = { v = current },
                        onDragEnd = {
                            if (springBack) scope.launch {
                                anim.snapTo(v)
                                anim.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 900f)) { change(this.value) }
                            }
                        },
                    ) { c, dy ->
                        c.consume()
                        v = (v - dy / (size.height * 0.45f) * (1f - min)).coerceIn(min, 1f)
                        change(v)
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val r = CornerRadius(6.dp.toPx())
                drawRoundRect(Color(0xFF2A2C31), cornerRadius = r)
                // Ridges that roll with the wheel.
                val period = 6.dp.toPx()
                val shift = (value * size.height * 0.45f) % period
                var y = -period + shift
                while (y < size.height) {
                    drawRect(Color(0xFF3C3E44), Offset(0f, y), Size(size.width, period / 2))
                    y += period
                }
                // The curve of the wheel: darker toward its ends.
                drawRoundRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.75f))), cornerRadius = r)
                val markY = size.height / 2 - (if (springBack) value else value - 0.5f) * size.height * 0.45f
                drawRect(Color(0xCCF2EFE8), Offset(0f, markY - 2f), Size(size.width, 4f))
            }
        }
        Silk(label, color = Color(0xFFC9C6BF), size = 8.sp)
    }
}

/** Lighter top for a moulded button face. */
fun Color.lit(amount: Float = 0.18f): Color = lerp(this, Color.White, amount)
