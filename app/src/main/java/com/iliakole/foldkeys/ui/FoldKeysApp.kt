package com.iliakole.foldkeys.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iliakole.foldkeys.SynthViewModel
import com.iliakole.foldkeys.SynthViewModel.Screen
import com.iliakole.foldkeys.fold.Posture
import com.iliakole.foldkeys.fold.rememberPosture
import com.iliakole.foldkeys.keys.LaneKeyboard
import com.iliakole.foldkeys.keys.NoteWaterfall
import com.iliakole.foldkeys.keys.noteName

/**
 * V2 layout: an instrument with a panel and keys.
 *
 *   Flex / tabletop          Book                     Flat / cover
 *   ┌──────────────────┐     ┌────────┬────────┐      ┌──────────────┐
 *   │ panel (LCD, …)   │     │        │ roll   │      │ panel        │
 *   │ roll ▲▲▲         │     │ panel  ├────────┤      │ roll         │
 *   ╞══════ hinge ═════╡     │        │ keys   │      │ keys         │
 *   │ keys             │     │        │        │      │              │
 *   └──────────────────┘     └────────┴────────┘      └──────────────┘
 *
 * The panel swaps between Play, Sounds and Edit; the keys never go away.
 */
@Composable
fun FoldKeysApp(vm: SynthViewModel, activity: Activity) {
    val posture = rememberPosture(activity)
    val density = LocalDensity.current
    val sfzPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(vm::importSfzFolder)
    }
    val wavPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importSample(it) }
    }
    BackHandler(enabled = vm.screen != Screen.Play) { vm.screen = Screen.Play }

    BoxWithConstraints(Modifier.fillMaxSize().background(Hw.Body)) {
        val narrow = maxWidth < 600.dp
        LaunchedEffect(narrow) {
            if (narrow && vm.layout.laneCount > 13) vm.layout = vm.layout.copy(laneCount = 13)
            if (!narrow && vm.layout.laneCount == 13) vm.layout = vm.layout.copy(laneCount = 25)
        }

        val panel = @Composable { m: Modifier ->
            val pm = m.windowInsetsPadding(WindowInsets.displayCutout)
            when {
                vm.screen == Screen.Sounds -> SoundBrowser(
                    vm, { sfzPicker.launch(null) },
                    { wavPicker.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*")) }, pm,
                )
                vm.screen == Screen.Edit -> EditPanel(vm, pm)
                narrow -> CoverPanel(vm, pm)
                else -> PlayPanel(vm, pm)
            }
        }
        val roll = @Composable { m: Modifier ->
            NoteWaterfall(
                vm.layout, vm.heldNotes, vm.noteBars, { vm.layout = vm.layout.shifted(it) }, vm::pruneBars,
                m.padding(horizontal = 18.dp), chordZoneBelow = vm.chordZoneBelow,
            )
        }
        val keys = @Composable { m: Modifier ->
            Column(m.padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                KeysHeader(vm)
                LaneKeyboard(
                    vm.layout, vm.heldNotes, vm::noteOn, vm::noteOff, vm::expression, vm.haptics,
                    Modifier.fillMaxWidth().weight(1f), chordZoneBelow = vm.chordZoneBelow,
                )
            }
        }

        when (val p = posture) {
            is Posture.Tabletop -> {
                val top = with(density) { p.hingeTop.toDp() }
                val gap = with(density) { (p.hingeBottom - p.hingeTop).toDp() }
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxWidth().height(top)) {
                        panel(Modifier.fillMaxWidth().weight(1f))
                        Spacer(Modifier.height(10.dp))
                        roll(Modifier.fillMaxWidth().height(minOf(110.dp, top * 0.24f)))
                    }
                    Box(Modifier.fillMaxWidth().height(gap.coerceAtLeast(2.dp)).background(Hw.Bezel))
                    keys(Modifier.fillMaxWidth().weight(1f))
                }
            }
            is Posture.Book -> {
                val left = with(density) { p.hingeLeft.toDp() }
                val gap = with(density) { (p.hingeRight - p.hingeLeft).toDp() }
                Row(Modifier.fillMaxSize()) {
                    panel(Modifier.width(left).fillMaxHeight())
                    Box(Modifier.width(gap.coerceAtLeast(2.dp)).fillMaxHeight().background(Hw.Bezel))
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        roll(Modifier.fillMaxWidth().weight(0.3f).padding(top = 14.dp))
                        keys(Modifier.fillMaxWidth().weight(0.7f))
                    }
                }
            }
            Posture.Flat -> Column(Modifier.fillMaxSize()) {
                panel(Modifier.fillMaxWidth().weight(if (narrow) 0.5f else 0.46f))
                Spacer(Modifier.height(10.dp))
                roll(Modifier.fillMaxWidth().weight(if (narrow) 0.08f else 0.12f))
                keys(Modifier.fillMaxWidth().weight(0.42f))
            }
        }
    }
}

/** Silkscreen over the keys: the chord-zone bracket, and octave − +. */
@Composable
private fun KeysHeader(vm: SynthViewModel) {
    val l = vm.layout
    val split = vm.chordZoneBelow
    val zoneLanes = if (split == null) 0 else l.notes.count { it < split }
    Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.Top) {
        if (zoneLanes > 0) {
            Column(Modifier.weight(zoneLanes.toFloat())) {
                Box(Modifier.fillMaxWidth().height(2.dp).background(Palette.Green))
                Silk("Chord", Modifier.padding(top = 6.dp), color = Palette.Green)
            }
            Spacer(Modifier.width(2.dp))
        }
        Column(Modifier.weight((l.notes.size - zoneLanes).coerceAtLeast(1).toFloat())) {
            Box(Modifier.fillMaxWidth().height(2.dp).background(Hw.Rubber))
            Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Silk("Oct", Modifier.padding(end = 6.dp))
                RubberButton({ vm.layout = l.octave(-1) }, Modifier.width(44.dp).height(27.dp), color = Hw.Small, shadow = Hw.SmallShadow, depth = 2.dp, corner = 7.dp) { ButtonLabel("−", 15.sp) }
                Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
                    Text(noteName(l.notes.first()), fontFamily = Hw.Dot, fontSize = 14.sp, color = Palette.Text)
                }
                RubberButton({ vm.layout = l.octave(1) }, Modifier.width(44.dp).height(27.dp), color = Hw.Small, shadow = Hw.SmallShadow, depth = 2.dp, corner = 7.dp) { ButtonLabel("+", 15.sp) }
            }
        }
    }
}

/** Cover screen: the same instrument, stacked for a narrow display. */
@Composable
private fun CoverPanel(vm: SynthViewModel, modifier: Modifier = Modifier) {
    val r = vm.rhythm
    Column(modifier.padding(horizontal = 14.dp).padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MainLcd(vm, Modifier.fillMaxWidth().height(118.dp), compact = true)
        Row(Modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RubberButton(vm::rhythmStartStop, Modifier.weight(1.4f).fillMaxHeight(), color = Palette.Orange, shadow = Hw.OrangeShadow, contentColor = Hw.Body) {
                ButtonLabel(if (r.playing) "Stop" else if (r.armed) "Wait…" else "Start", 14.sp)
            }
            RubberButton(vm::rhythmFill, Modifier.weight(1f).fillMaxHeight()) { ButtonLabel("Fill") }
            RubberButton({ vm.screen = Screen.Sounds }, Modifier.weight(1f).fillMaxHeight()) { ButtonLabel("Tones") }
            RubberButton({ vm.screen = Screen.Edit }, Modifier.weight(1f).fillMaxHeight()) { ButtonLabel("Edit") }
        }
        Stepper("Tone", { vm.stepTone(-1) }, { vm.stepTone(1) })
        Stepper("Style", { vm.nudgeRhythm("STYL", -1) }, { vm.nudgeRhythm("STYL", 1) })
    }
}
