package com.iliakole.foldkeys.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iliakole.foldkeys.SynthViewModel
import com.iliakole.foldkeys.keys.drawRollColumns

val RecRed = Color(0xFFE5484D)

private val PART_COLORS = listOf(
    Color(0xFFFF7A1A), Color(0xFF3DBE7A), Color(0xFF4EA8FF), Color(0xFFE9C46A),
    Color(0xFFC77DFF), Color(0xFFFF6B8B), Color(0xFF2EC4B6), Color(0xFFB5E48C),
)
fun partColor(part: Int): Color = if (part !in 0..254) PART_COLORS[0] else PART_COLORS[part % PART_COLORS.size]
private val Q_LABELS = listOf("Q off", "Q 1/8", "Q 1/16", "Q 1/8T", "Q 1/32")
private val Q_TICKS = listOf(0, 48, 24, 32, 12)

/**
 * Pattern editor: a piano roll whose columns are the keys below, time running
 * up from the bottom. Tap an empty spot to add a note, tap a note to remove it.
 */
@Composable
fun SeqPanel(vm: SynthViewModel, modifier: Modifier = Modifier, keysStart: androidx.compose.ui.unit.Dp = 18.dp) {
    val s = vm.seq
    Column(modifier.padding(horizontal = 18.dp).padding(top = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(66.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Lcd(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Bottom) {
                    LcdText("SEQ ${"ABCD"[s.pattern]}  ${s.bars} BAR${if (s.bars > 1) "S" else ""}  ${Q_LABELS[s.quantize].uppercase()}", 22.sp, Modifier.weight(1f))
                    val beat = s.position / 96
                    LcdText(
                        when {
                            s.countIn -> "COUNT-IN"
                            s.pending -> "WAIT"
                            s.recording && s.playing -> "REC ${beat / s.beatsPerBar + 1}.${beat % s.beatsPerBar + 1}"
                            s.playing -> "${beat / s.beatsPerBar + 1}.${beat % s.beatsPerBar + 1}"
                            else -> "STOP"
                        },
                        16.sp, dim = !s.playing,
                    )
                }
            }
            DoneButton { vm.screen = SynthViewModel.Screen.Play }
        }

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            (0..3).forEach { i ->
                RubberButton(
                    { vm.seqPattern(i) }, Modifier.height(42.dp).width(58.dp),
                    color = if (s.pattern == i) Hw.RubberSel else Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 10.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Led(s.filled[i], Palette.Orange, 7.dp)
                        ButtonLabel("${"ABCD"[i]}", 13.sp)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            listOf(1, 2, 4, 8).forEach { b ->
                RubberButton(
                    { vm.seqBars(b) }, Modifier.height(42.dp).width(46.dp),
                    color = if (s.bars == b) Hw.RubberSel else Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 10.dp,
                ) { ButtonLabel("$b", 13.sp) }
            }
            Silk("Bars", Modifier.padding(horizontal = 4.dp))
            RubberButton(
                { vm.seqQuantize((s.quantize + 1) % Q_LABELS.size) }, Modifier.height(42.dp),
                color = Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 10.dp,
            ) { Row(Modifier.padding(horizontal = 12.dp)) { ButtonLabel(Q_LABELS[s.quantize], 11.sp) } }
            RubberButton(
                vm::seqUndo, Modifier.height(42.dp), color = Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 10.dp, enabled = s.canUndo,
            ) { Row(Modifier.padding(horizontal = 12.dp)) { ButtonLabel("Undo", 11.sp) } }
            RubberButton(
                vm::seqSnap, Modifier.height(42.dp), color = Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 10.dp,
            ) { Row(Modifier.padding(horizontal = 12.dp)) { ButtonLabel("Snap", 11.sp) } }
            RubberButton(
                vm::seqClear, Modifier.height(42.dp), color = Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 10.dp,
            ) { Row(Modifier.padding(horizontal = 12.dp)) { ButtonLabel("Clear", 11.sp) } }
        }

        // Columns line up with the keys below, which start after the left-hand controller.
        PatternGrid(vm, Modifier.fillMaxWidth().weight(1f).padding(start = (keysStart - 18.dp).coerceAtLeast(0.dp)))
    }
}

@Composable
private fun PatternGrid(vm: SynthViewModel, modifier: Modifier) {
    val s = vm.seq
    val notes = vm.seqNotes
    val layout = vm.layout
    val current by rememberUpdatedState(Triple(layout, s, notes))
    BoxWithConstraints(modifier.clipToBounds()) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures { p ->
                    val (l, st, _) = current
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val key = l.keyAt(p.x, 0f, w, h) ?: return@detectTapGestures
                    val grid = Q_TICKS[st.quantize].takeIf { it > 0 } ?: 24
                    val raw = ((h - p.y) / h * st.patternTicks).toInt().coerceIn(0, st.patternTicks - 1)
                    val existing = current.third.any { it.note == key.note && raw >= it.start && raw < it.start + maxOf(it.length, 1) }
                    // Removing hits the note anywhere along it; adding snaps to the grid.
                    vm.seqToggle(if (existing) raw else (raw / grid) * grid, key.note, grid)
                }
            },
        ) {
            drawRollColumns(layout, vm.chordZoneBelow)
            val len = s.patternTicks.coerceAtLeast(1).toFloat()
            fun y(t: Int) = size.height - t / len * size.height
            // Beat and bar lines.
            val beats = (len / 96).toInt()
            for (b in 0..beats) {
                val bar = b % s.beatsPerBar == 0
                drawRect(
                    if (bar) Hw.Silk.copy(alpha = 0.35f) else Hw.Line,
                    Offset(0f, y(b * 96) - if (bar) 1f else 0.5f), Size(size.width, if (bar) 2f else 1f),
                )
            }
            val byNote = layout.keys(size.width).associateBy { it.note }
            for (n in notes) {
                val k = byNote[n.note] ?: continue
                val top = y(n.start + maxOf(n.length, 6))
                val bottom = y(n.start)
                val inset = (k.width * 0.14f).coerceAtLeast(2f)
                // Each recorded voice gets its own colour, so you can see what plays what.
                drawRoundRect(
                    partColor(n.part).copy(alpha = 0.55f + 0.45f * n.velocity / 127f),
                    Offset(k.left + inset, top), Size(k.width - 2 * inset, (bottom - top).coerceAtLeast(4f)), CornerRadius(5f, 5f),
                )
            }
            if (s.playing) {
                val py = y(s.position)
                drawRect(if (s.recording) RecRed else Palette.Text, Offset(0f, py - 1.5f), Size(size.width, 3f))
            }
        }
    }
}
