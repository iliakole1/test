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
import androidx.compose.ui.graphics.Brush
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
                    TextStyle(color = Color(0xFF9A9387), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                )
                if (text.size.width < k.width) {
                    drawText(text, topLeft = Offset(k.left + (k.width - text.size.width) / 2f, size.height - text.size.height - 22.dp.toPx()))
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

/**
 * Keys seen from above, as they lie on the flat half: the far ends run under
 * the felt at the hinge, the front edges face you. A held key sinks, so less
 * of its front shows. Light comes from the player's side.
 */
private fun DrawScope.drawKeys(layout: LaneLayout, held: Map<Int, Int>, chordZoneBelow: Int?) {
    val keys = layout.keys(size.width)
    if (keys.isEmpty()) return
    drawRect(Color(0xFF0A0A0B))  // the keybed between the keys
    val r = CornerRadius(7.dp.toPx())
    for (k in keys) {
        val zone = chordZoneBelow != null && k.note < chordZoneBelow
        val down = held.containsKey(k.note)
        val hot = if (zone) Palette.Green else Palette.Orange
        if (k.black) {
            val bh = size.height * LaneLayout.BLACK_LENGTH
            val front = (if (down) 2.dp else 8.dp).toPx()
            // Soft shadow to the right and onto the ivory behind.
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent), startX = k.right, endX = k.right + 6.dp.toPx()),
                Offset(k.right, 0f), Size(6.dp.toPx(), bh),
            )
            drawRoundRect(Color(0xFF050506), Offset(k.left, 0f), Size(k.width, bh), CornerRadius(5.dp.toPx()))
            drawRoundRect(
                Brush.verticalGradient(
                    if (down) listOf(Color(0xFF2A2B2F), Color(0xFF1C1D20))
                    else listOf(Color(0xFF3B3D42), Color(0xFF141517), Color(0xFF0B0B0C)),
                ),
                Offset(k.left + 1f, 0f), Size(k.width - 2f, bh - front), CornerRadius(4.dp.toPx()),
            )
            if (!down) drawRect(Color.White.copy(alpha = 0.16f), Offset(k.left + 3f, bh - front - 2f), Size(k.width - 6f, 1.5f))
            if (down) drawRoundRect(hot.copy(alpha = 0.5f), Offset(k.left + 1f, 0f), Size(k.width - 2f, bh - front), CornerRadius(4.dp.toPx()))
            continue
        }
        val gap = (k.width * 0.04f).coerceIn(1.5f, 3f)
        val left = k.left + gap / 2
        val w = k.width - gap
        val front = (if (down) 3.dp else 11.dp).toPx()
        val top = size.height - front
        val (a, b, c) = if (zone) Triple(Color(0xFFE6EFE7), Color(0xFFF1F7F1), Color(0xFFDDE9DF))
        else Triple(Color(0xFFF3EFE6), Color(0xFFFBF8F1), Color(0xFFEFEAE0))
        // Front face first (full key), then the top surface over it.
        drawRoundRect(if (zone) Color(0xFF9FBBA6) else Color(0xFFBFB7A8), Offset(left, 0f), Size(w, size.height), r)
        drawRoundRect(if (zone) Color(0xFFC7DACB) else Color(0xFFD9D2C4), Offset(left, 0f), Size(w, size.height - 1.dp.toPx()), r)
        drawRect(Brush.verticalGradient(if (down) listOf(Color(0xFFE6DFD0), Color(0xFFDCD4C5)) else listOf(a, b, c)), Offset(left, 0f), Size(w, top))
        if (down) drawRect(hot.copy(alpha = 0.45f), Offset(left, 0f), Size(w, top))
        if (!layout.inScale(k.note)) drawRect(Color(0xFF1D1E22).copy(alpha = 0.35f), Offset(left, 0f), Size(w, size.height))
        if (layout.isRoot(k.note) && !down) {
            drawRoundRect(Palette.Orange, Offset(left + w * 0.3f, top - 7.dp.toPx()), Size(w * 0.4f, 3.dp.toPx()), CornerRadius(4f, 4f))
        }
    }
    // Black keys sit above the whites: draw them last.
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
