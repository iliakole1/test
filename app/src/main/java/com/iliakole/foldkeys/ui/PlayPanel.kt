package com.iliakole.foldkeys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iliakole.foldkeys.SynthViewModel
import com.iliakole.foldkeys.SynthViewModel.Screen

/** Play screen, top half: LCD + rhythm, then tone/style, four knobs, accomp. */
@Composable
fun PlayPanel(vm: SynthViewModel, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 18.dp).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MainLcd(vm, Modifier.weight(1.25f).fillMaxHeight())
            RhythmBlock(vm, Modifier.weight(1f).fillMaxHeight())
        }
        Row(
            Modifier.fillMaxWidth().height(104.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Stepper("Tone", { vm.stepTone(-1) }, { vm.stepTone(1) }) {
                    SmallLink("All") { vm.screen = Screen.Sounds }
                }
                Stepper("Style", { vm.nudgeRhythm("STYL", -1) }, { vm.nudgeRhythm("STYL", 1) }) {
                    SmallLink("Edit") { vm.screen = Screen.Edit }
                }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) {
                (0..3).forEach { i ->
                    val m = vm.macro(i)
                    Knob(vm.macroFraction(i), m.label, size = 54.dp) { vm.setMacro(i, it) }
                }
            }
            AccompSelector(vm, Modifier.width(150.dp))
        }
    }
}

@Composable
fun SmallLink(text: String, onClick: () -> Unit) {
    RubberButton(onClick, Modifier.size(width = 56.dp, height = 44.dp), color = Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 10.dp) {
        ButtonLabel(text, 11.sp)
    }
}

@Composable
fun MainLcd(vm: SynthViewModel, modifier: Modifier = Modifier, compact: Boolean = false) {
    val r = vm.rhythm
    val tone = vm.tone
    val accomp = vm.rhythmValue("ACMP")
    val styleNames = vm.rhythmParams.first { it.id == "STYL" }.options
    val style = vm.rhythmValue("STYL")
    Lcd(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            LcdText("TONE %02d".format(tone?.number ?: 0), 13.sp, dim = true)
            LcdText(listOf("ACMP OFF", "CASIO CHORD", "FINGERED")[accomp], 13.sp, dim = true)
            LcdText("♩=${vm.rhythmValue("TMPO")}", 13.sp, dim = true)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LcdText(
                vm.status.ifEmpty { (tone?.name ?: "").uppercase() },
                if (compact) 22.sp else 28.sp, Modifier.weight(1f),
            )
            if (accomp != 0 && r.chord.isNotEmpty()) LcdText(r.chord, if (compact) 28.sp else 38.sp)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            LcdText("R%02d %s".format(style + 1, styleNames.getOrNull(style)?.uppercase() ?: ""), 15.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (r.armed) LcdText("SYNC", 12.sp, dim = true)
                repeat(r.beatsPerBar.coerceAtLeast(1)) { b ->
                    val on = r.playing && r.beat == b
                    Box(
                        Modifier.size(if (b == 0) 13.dp else 10.dp).clip(RoundedCornerShape(2.dp))
                            .background(Hw.LcdInk.copy(alpha = if (on) 1f else 0.18f)),
                    )
                }
            }
        }
    }
}

@Composable
fun RhythmBlock(vm: SynthViewModel, modifier: Modifier = Modifier) {
    val r = vm.rhythm
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Silk("Rhythm")
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RubberButton(
                vm::rhythmStartStop, Modifier.weight(1.4f).fillMaxHeight(),
                color = Palette.Orange, shadow = Hw.OrangeShadow, contentColor = Hw.Body,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Led(r.playing && r.beat == 0 || r.armed, Color.White, 8.dp)
                    ButtonLabel(if (r.playing) "Stop" else if (r.armed) "Wait…" else "Start", 15.sp)
                }
            }
            RubberButton(vm::rhythmFill, Modifier.weight(1f).fillMaxHeight()) { ButtonLabel("Fill", 13.sp) }
            val sync = vm.rhythmValue("SYNC") != 0
            RubberButton({ vm.setRhythmById("SYNC", if (sync) 0 else 1) }, Modifier.weight(1f).fillMaxHeight()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Led(sync)
                    ButtonLabel("Sync", 13.sp)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Silk("Tempo", Modifier.width(52.dp))
            RubberButton({ vm.nudgeRhythm("TMPO", -2) }, Modifier.size(width = 48.dp, height = 40.dp), color = Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 10.dp) { ButtonLabel("−", 18.sp) }
            Box(
                Modifier.weight(1f).height(37.dp).clip(RoundedCornerShape(10.dp)).background(Hw.Bezel),
                contentAlignment = Alignment.Center,
            ) { Text("${vm.rhythmValue("TMPO")}", fontFamily = Hw.Dot, fontSize = 20.sp, color = Color(0xFFFF9A4D)) }
            RubberButton({ vm.nudgeRhythm("TMPO", 2) }, Modifier.size(width = 48.dp, height = 40.dp), color = Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 10.dp) { ButtonLabel("+", 18.sp) }
        }
    }
}

@Composable
fun AccompSelector(vm: SynthViewModel, modifier: Modifier = Modifier) {
    val current = vm.rhythmValue("ACMP")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Silk("Accomp")
        listOf("Off", "Casio Chord", "Fingered").forEachIndexed { i, name ->
            RubberButton(
                { vm.setRhythmById("ACMP", i) }, Modifier.fillMaxWidth().height(26.dp),
                color = if (current == i) Hw.RubberSel else Hw.Small, shadow = Hw.SmallShadow, depth = 2.dp, corner = 8.dp,
            ) {
                Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Led(current == i, if (i == 0) Palette.Text else Palette.Green, 7.dp)
                    Text(name.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, color = Palette.Text, maxLines = 1)
                }
            }
        }
    }
}

