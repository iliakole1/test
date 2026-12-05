package com.iliakole.foldkeys.keys

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.iliakole.foldkeys.ui.Hw
import com.iliakole.foldkeys.ui.Palette
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * The playing surface: vertical lanes, one per note, drawn like a piano roll
 * turned on its side. In Flex mode this is the half lying on the table.
 *
 *  - Strike position sets velocity: near you is loud, near the hinge soft.
 *  - Sliding up/down after the strike is expression (tone / filter / shape,
 *    whatever the instrument maps it to), relative to where you landed.
 *  - Sliding sideways glides into the next lane (retriggers, glissando).
 *  - Ten fingers, any lanes. Two fingers on one lane hold it until both lift.
 */
@Composable
fun LaneKeyboard(
    layout: LaneLayout,
    held: Map<Int, Int>,
    onNoteOn: (note: Int, velocity: Int) -> Unit,
    onNoteOff: (note: Int) -> Unit,
    onExpression: (Float) -> Unit,
    haptics: Boolean,
    modifier: Modifier = Modifier,
    chordZoneBelow: Int? = null,
) {
    val view = LocalView.current
    val currentLayout by rememberUpdatedState(layout)
    val currentHaptics by rememberUpdatedState(haptics)
    val noteOn by rememberUpdatedState(onNoteOn)
    val noteOff by rememberUpdatedState(onNoteOff)
    val expression by rememberUpdatedState(onExpression)
    val measurer = rememberTextMeasurer()

    Box(
        modifier.pointerInput(Unit) {
            class Touch(var note: Int, val velocity: Int, val startY: Float)

            val touches = HashMap<PointerId, Touch>()
            val refCount = HashMap<Int, Int>()
            fun press(note: Int, vel: Int) {
                refCount[note] = (refCount[note] ?: 0) + 1
                noteOn(note, vel)
            }
            fun release(note: Int) {
                val c = (refCount[note] ?: 1) - 1
                if (c <= 0) {
                    refCount.remove(note)
                    noteOff(note)
                } else {
                    refCount[note] = c
                }
            }
            fun tick(kind: Int) {
                if (currentHaptics) view.performHapticFeedback(kind)
            }

            awaitPointerEventScope {
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        val l = currentLayout
                        for (c in event.changes) {
                            val x = c.position.x.coerceIn(0f, w - 1f)
                            when {
                                c.pressed && !c.previousPressed -> {
                                    val note = l.noteAt(x, w)
                                    val vel = (35 + 92 * (c.position.y / h)).toInt().coerceIn(1, 127)
                                    touches[c.id] = Touch(note, vel, c.position.y)
                                    press(note, vel)
                                    tick(HapticFeedbackConstants.KEYBOARD_TAP)
                                }
                                c.pressed -> {
                                    val t = touches[c.id] ?: continue
                                    val note = l.noteAt(x, w)
                                    if (note != t.note) {
                                        release(t.note)
                                        press(note, t.velocity)
                                        t.note = note
                                        tick(HapticFeedbackConstants.CLOCK_TICK)
                                    }
                                    expression(((t.startY - c.position.y) / (h * 0.5f)).coerceIn(-1f, 1f))
                                }
                                c.previousPressed -> {
                                    touches.remove(c.id)?.let { release(it.note) }
                                    if (touches.isEmpty()) expression(0f)
                                }
                            }
                            c.consume()
                        }
                    }
                } finally {
                    // Gesture cancelled or keyboard left the screen: no stuck notes.
                    touches.values.forEach { noteOff(it.note) }
                    touches.clear()
                    refCount.clear()
                    expression(0f)
                }
            }
        },
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawLanes(layout, held, playing = true, chordZoneBelow = chordZoneBelow)
            val notes = layout.notes
            val laneW = size.width / notes.size
            notes.forEachIndexed { i, note ->
                if (note % 12 == layout.root % 12 || note % 12 == 0) {
                    val text = measurer.measure(
                        noteName(note),
                        TextStyle(color = if (isBlackKey(note)) Palette.TextDim else Color(0xFF6F6A62), fontSize = 11.sp),
                    )
                    val tx = i * laneW + (laneW - text.size.width) / 2f
                    if (text.size.width < laneW) drawText(text, topLeft = Offset(tx, size.height - text.size.height - 16.dp.toPx()))
                }
            }
        }
    }
}

/**
 * Lanes as both surfaces draw them. Playing: hardware keys, ivory and black,
 * each with a lip underneath that it sinks onto when held; the chord zone is
 * mint. Roll: dark lanes in the same positions, so the two line up.
 */
fun DrawScope.drawLanes(layout: LaneLayout, held: Map<Int, Int>, playing: Boolean, chordZoneBelow: Int? = null) {
    val notes = layout.notes
    if (notes.isEmpty()) return
    val laneW = size.width / notes.size
    val gap = (laneW * 0.06f).coerceIn(1.5f, 4f)
    val lip = 5.dp.toPx()
    notes.forEachIndexed { i, note ->
        val black = isBlackKey(note)
        val zone = chordZoneBelow != null && note < chordZoneBelow
        val out = !layout.inScale(note)
        val left = i * laneW + gap / 2
        val w = laneW - gap
        val vel = held[note]
        val hot = if (zone) Palette.Green else Palette.Orange
        if (!playing) {
            drawRoundRect(if (black || out) Hw.RollBlack else Hw.RollWhite, Offset(left, 0f), Size(w, size.height), CornerRadius(8f, 8f))
            if (zone) drawRoundRect(Palette.Green.copy(alpha = 0.07f), Offset(left, 0f), Size(w, size.height), CornerRadius(8f, 8f))
            if (layout.isRoot(note)) drawRect(Palette.Orange.copy(alpha = 0.5f), Offset(left, size.height - 3f), Size(w, 3f))
            return@forEachIndexed
        }
        val (face, shadow) = when {
            black -> Hw.BlackKey to Hw.BlackKeyShadow
            zone -> Hw.ZoneIvory to Hw.ZoneShadow
            else -> Hw.Ivory to Hw.IvoryShadow
        }
        val faceH = size.height - lip
        val dy = if (vel != null) lip - 1f else 0f
        val radius = CornerRadius(10f, 10f)
        drawRoundRect(shadow, Offset(left, lip), Size(w, faceH), radius)
        drawRoundRect(if (vel != null) hot else face, Offset(left, dy), Size(w, faceH), radius)
        if (out && vel == null) drawRoundRect(Hw.Body.copy(alpha = 0.45f), Offset(left, dy), Size(w, faceH), radius)
        if (black && vel == null) drawRect(Color.White.copy(alpha = 0.06f), Offset(left + 2f, dy + 2f), Size(w - 4f, 2f))
        if (layout.isRoot(note) && vel == null) {
            drawRoundRect(Palette.Orange, Offset(left + w * 0.3f, dy + faceH - 7.dp.toPx()), Size(w * 0.4f, 3.dp.toPx()), CornerRadius(4f, 4f))
        }
    }
}
