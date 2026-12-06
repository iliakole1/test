package com.iliakole.foldkeys.keys

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iliakole.foldkeys.ui.Hw
import com.iliakole.foldkeys.ui.Palette

/**
 * The playing surface: a piano (or, under scale lock, equal in-scale keys).
 *
 * Locked (the default) every touch plays:
 *  - where you strike sets velocity: near you is loud, near the hinge soft;
 *  - sliding up/down after the strike is expression (tone/filter/shape);
 *  - sliding sideways glides into the next key;
 *  - ten fingers, any keys; two fingers on one key hold it until both lift.
 *
 * Unlocked, nothing plays: drag to move the keyboard, pinch to make the keys
 * wider or narrower (Koala-style), then lock again.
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
    locked: Boolean = true,
    onLayout: (LaneLayout) -> Unit = {},
) {
    val view = LocalView.current
    val currentLayout by rememberUpdatedState(layout)
    val currentHaptics by rememberUpdatedState(haptics)
    val noteOn by rememberUpdatedState(onNoteOn)
    val noteOff by rememberUpdatedState(onNoteOff)
    val expression by rememberUpdatedState(onExpression)
    val setLayout by rememberUpdatedState(onLayout)
    val measurer = rememberTextMeasurer()

    val play = Modifier.pointerInput("play") {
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
                        val y = c.position.y.coerceIn(0f, h - 1f)
                        when {
                            c.pressed && !c.previousPressed -> {
                                val key = l.keyAt(x, y, w, h) ?: continue
                                val len = if (key.black) h * LaneLayout.BLACK_LENGTH else h
                                val vel = (35 + 92 * (y / len)).toInt().coerceIn(1, 127)
                                touches[c.id] = Touch(key.note, vel, y)
                                press(key.note, vel)
                                tick(HapticFeedbackConstants.KEYBOARD_TAP)
                            }
                            c.pressed -> {
                                val t = touches[c.id] ?: continue
                                val key = l.keyAt(x, y, w, h)
                                if (key != null && key.note != t.note) {
                                    release(t.note)
                                    press(key.note, t.velocity)
                                    t.note = key.note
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
                touches.values.forEach { noteOff(it.note) }
                touches.clear()
                refCount.clear()
                expression(0f)
            }
        }
    }

    val arrange = Modifier.pointerInput("arrange") {
        detectTransformGestures { centroid, pan, zoom, _ ->
            val w = size.width.toFloat()
            var l = currentLayout
            if (zoom != 1f) l = l.zoomed(zoom, (centroid.x / w).coerceIn(0f, 1f))
            if (pan.x != 0f) l = l.shifted(-pan.x / (w / l.visible))
            setLayout(l)
        }
    }

    Box(modifier.clipToBounds().then(if (locked) play else arrange)) {
        Canvas(Modifier.matchParentSize()) {
            drawKeys(layout, held, chordZoneBelow)
            for (k in layout.keys(size.width)) {
                if (k.black || k.note % 12 != 0) continue
                val text = measurer.measure(
                    noteName(k.note),
                    TextStyle(color = Color(0xFF6F6A62), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                )
                if (text.size.width < k.width) {
                    drawText(text, topLeft = Offset(k.left + (k.width - text.size.width) / 2f, size.height - text.size.height - 16.dp.toPx()))
                }
            }
            if (!locked) drawRect(Hw.Body.copy(alpha = 0.55f))
        }
        if (!locked) {
            Text(
                "DRAG TO MOVE  ·  PINCH TO RESIZE  ·  LOCK TO PLAY",
                color = Palette.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(10.dp)).background(Hw.Bezel)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/** Hardware keys: ivory and black, each on a lip it sinks onto when held. */
private fun DrawScope.drawKeys(layout: LaneLayout, held: Map<Int, Int>, chordZoneBelow: Int?) {
    val keys = layout.keys(size.width)
    if (keys.isEmpty()) return
    val lip = 5.dp.toPx()
    for (k in keys) {
        val zone = chordZoneBelow != null && k.note < chordZoneBelow
        val down = held.containsKey(k.note)
        val hot = if (zone) Palette.Green else Palette.Orange
        val gap = if (k.black) 0f else (k.width * 0.05f).coerceIn(1.5f, 4f)
        val left = k.left + gap / 2
        val w = k.width - gap
        val h = if (k.black) size.height * LaneLayout.BLACK_LENGTH else size.height
        val faceH = h - lip
        val dy = if (down) lip - 1f else 0f
        val (face, shadow) = when {
            k.black -> Hw.BlackKey to Hw.BlackKeyShadow
            zone -> Hw.ZoneIvory to Hw.ZoneShadow
            else -> Hw.Ivory to Hw.IvoryShadow
        }
        val radius = if (k.black) CornerRadius(7f, 7f) else CornerRadius(10f, 10f)
        if (k.black) {
            // A dark surround, as the gap between real keys.
            drawRoundRect(Hw.Body, Offset(left - 2f, -2f), Size(w + 4f, h + 3f), radius)
        }
        drawRoundRect(shadow, Offset(left, lip), Size(w, faceH), radius)
        drawRoundRect(if (down) hot else face, Offset(left, dy), Size(w, faceH), radius)
        if (!layout.inScale(k.note) && !down) drawRoundRect(Hw.Body.copy(alpha = 0.45f), Offset(left, dy), Size(w, faceH), radius)
        if (k.black && !down) drawRect(Color.White.copy(alpha = 0.07f), Offset(left + 3f, dy + 3f), Size(w - 6f, 2f))
        if (layout.isRoot(k.note) && !down) {
            drawRoundRect(
                Palette.Orange, Offset(left + w * 0.3f, dy + faceH - 7.dp.toPx()), Size(w * 0.4f, 3.dp.toPx()), CornerRadius(4f, 4f),
            )
        }
    }
}

/** The piano roll's background: a column per key, matching the keyboard below. */
fun DrawScope.drawRollColumns(layout: LaneLayout, chordZoneBelow: Int?) {
    for (k in layout.keys(size.width)) {
        val zone = chordZoneBelow != null && k.note < chordZoneBelow
        val gap = if (k.black) 0f else 2f
        val color = if (k.black) Hw.RollBlack else Hw.RollWhite
        drawRoundRect(color, Offset(k.left + gap / 2, 0f), Size(k.width - gap, size.height), CornerRadius(6f, 6f))
        if (zone && !k.black) {
            drawRoundRect(Palette.Green.copy(alpha = 0.07f), Offset(k.left + gap / 2, 0f), Size(k.width - gap, size.height), CornerRadius(6f, 6f))
        }
        if (layout.isRoot(k.note) && !k.black) drawRect(Palette.Orange.copy(alpha = 0.5f), Offset(k.left + 1f, size.height - 3f), Size(k.width - 2f, 3f))
    }
}
