package com.iliakole.foldkeys.ui

import android.app.Activity
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.iliakole.foldkeys.SynthViewModel
import com.iliakole.foldkeys.fold.Posture
import com.iliakole.foldkeys.fold.rememberPosture
import com.iliakole.foldkeys.keys.LaneKeyboard
import com.iliakole.foldkeys.keys.NoteWaterfall

/**
 * Picks a layout from the posture:
 *
 *   Flex / tabletop          Book                     Flat
 *   ┌──────────────────┐     ┌────────┬────────┐      ┌──────────────┐
 *   │ panel            │     │        │ roll   │      │ panel        │
 *   │ piano roll ▲▲▲   │     │ panel  ├────────┤      │ roll         │
 *   ╞══════ hinge ═════╡     │        │ keys   │      │ keys         │
 *   │ keys (lanes)     │     │        │        │      │              │
 *   └──────────────────┘     └────────┴────────┘      └──────────────┘
 *
 * The roll and the keys always share one LaneLayout, so lanes line up.
 */
@Composable
fun FoldKeysApp(vm: SynthViewModel, activity: Activity) {
    val posture = rememberPosture(activity)
    val density = LocalDensity.current
    var haptics by rememberSaveable { mutableStateOf(true) }

    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.Ink)) {
        // First launch on a narrow screen (cover display): fewer, wider lanes.
        LaunchedEffect(Unit) {
            if (maxWidth < 600.dp && vm.layout.laneCount > 15) vm.layout = vm.layout.copy(laneCount = 15)
        }

        val panel = @Composable { m: Modifier ->
            InstrumentPanel(vm, haptics, { haptics = it }, m.windowInsetsPadding(WindowInsets.displayCutout))
        }
        val roll = @Composable { m: Modifier ->
            NoteWaterfall(vm.layout, vm.heldNotes, vm.noteBars, { vm.layout = vm.layout.shifted(it) }, vm::pruneBars, m, chordZoneBelow = vm.chordZoneBelow)
        }
        val keys = @Composable { m: Modifier ->
            LaneKeyboard(vm.layout, vm.heldNotes, vm::noteOn, vm::noteOff, vm::expression, haptics, m, chordZoneBelow = vm.chordZoneBelow)
        }

        when (val p = posture) {
            is Posture.Tabletop -> {
                val top = with(density) { p.hingeTop.toDp() }
                val gap = with(density) { (p.hingeBottom - p.hingeTop).toDp() }
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxWidth().height(top)) {
                        panel(Modifier.fillMaxWidth().weight(1f))
                        roll(Modifier.fillMaxWidth().weight(0.7f))
                    }
                    Spacer(Modifier.height(gap))
                    keys(Modifier.fillMaxWidth().weight(1f))
                }
            }
            is Posture.Book -> {
                val left = with(density) { p.hingeLeft.toDp() }
                val gap = with(density) { (p.hingeRight - p.hingeLeft).toDp() }
                Row(Modifier.fillMaxSize()) {
                    panel(Modifier.width(left).fillMaxHeight())
                    Spacer(Modifier.width(gap))
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        roll(Modifier.fillMaxWidth().weight(0.35f))
                        keys(Modifier.fillMaxWidth().weight(0.65f))
                    }
                }
            }
            Posture.Flat -> Column(Modifier.fillMaxSize()) {
                panel(Modifier.fillMaxWidth().weight(0.42f))
                roll(Modifier.fillMaxWidth().weight(0.18f))
                keys(Modifier.fillMaxWidth().weight(0.40f))
            }
        }
    }
}
