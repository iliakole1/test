package com.iliakole.foldkeys.keys

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.padding
import com.iliakole.foldkeys.NoteBar
import com.iliakole.foldkeys.ui.Palette

/**
 * A live piano roll: the lanes of the keyboard continue up this strip and
 * every note you play rises out of the hinge as a bar, long notes long.
 * In Flex mode it sits on the standing half, right against the fold, so the
 * lanes read as one surface bent in the middle.
 *
 * Drag sideways here to move the keyboard's range; this half is not for
 * playing, so the gesture is free.
 */
@Composable
fun NoteWaterfall(
    layout: LaneLayout,
    held: Map<Int, Int>,
    bars: List<NoteBar>,
    onShift: (slots: Float) -> Unit,
    onPrune: (olderThanNanos: Long) -> Unit,
    modifier: Modifier = Modifier,
    secondsVisible: Float = 4f,
    chordZoneBelow: Int? = null,
) {
    var now by remember { mutableLongStateOf(System.nanoTime()) }
    LaunchedEffect(Unit) {
        var lastPrune = 0L
        while (true) {
            withFrameNanos { }
            now = System.nanoTime()
            if (now - lastPrune > 1_000_000_000L) {
                onPrune(now - ((secondsVisible + 1f) * 1e9f).toLong())
                lastPrune = now
            }
        }
    }
    val currentLayout by rememberUpdatedState(layout)
    val shift by rememberUpdatedState(onShift)

    Box(
        modifier.clipToBounds().pointerInput(Unit) {
            detectHorizontalDragGestures { change, dx ->
                change.consume()
                val l = currentLayout
                // Drag right = see lower notes, like scrolling a roll.
                shift(-dx / (size.width.toFloat() / l.visible))
            }
        },
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawRollColumns(layout, chordZoneBelow)
            val pxPerNano = size.height / (secondsVisible * 1e9f)
            val byNote = layout.keys(size.width).associateBy { it.note }
            for (bar in bars) {
                val k = byNote[bar.note] ?: continue
                val inset = (k.width * 0.16f).coerceAtLeast(2f)
                val bottom = if (bar.endNanos == 0L) size.height else size.height - (now - bar.endNanos) * pxPerNano
                val top = size.height - (now - bar.startNanos) * pxPerNano
                if (bottom < 0f) continue
                val t = top.coerceAtLeast(0f)
                val hue = if (chordZoneBelow != null && bar.note < chordZoneBelow) Palette.Green else Palette.Orange
                val color = if (bar.endNanos == 0L) hue else hue.copy(alpha = 0.35f + 0.4f * bar.velocity / 127f)
                // Glow, then the bar itself: an LED strip behind dark glass.
                drawRoundRect(hue.copy(alpha = 0.18f), Offset(k.left + inset - 4f, t - 4f), Size(k.width - 2 * inset + 8f, (bottom - t).coerceAtLeast(3f) + 8f), CornerRadius(8f, 8f))
                drawRoundRect(color, Offset(k.left + inset, t), Size(k.width - 2 * inset, (bottom - t).coerceAtLeast(3f)), CornerRadius(5f, 5f))
            }
        }
        Text(
            "drag to scroll",
            color = Palette.TextDim.copy(alpha = 0.6f),
            fontSize = 10.sp,
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
        )
    }
}
