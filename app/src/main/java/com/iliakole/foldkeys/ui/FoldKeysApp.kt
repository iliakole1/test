package com.iliakole.foldkeys.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iliakole.foldkeys.SynthViewModel
import com.iliakole.foldkeys.SynthViewModel.Screen
import com.iliakole.foldkeys.fold.Posture
import com.iliakole.foldkeys.fold.rememberPosture
import com.iliakole.foldkeys.keys.LaneKeyboard
import com.iliakole.foldkeys.keys.NoteWaterfall
import com.iliakole.foldkeys.keys.noteName

/** Where the keys start and end, so the roll and the pattern editor line up with them. */
val CONTROLLER_WIDE = 150.dp
val CONTROLLER_NARROW = 66.dp
val KEYS_END = 18.dp

/**
 * V3: the Fold as an instrument. In Flex mode the upper half stands like a
 * Minimoog's tilted-up panel and the lower half lies flat as the keybed.
 *
 *   ┌─╥────────────────────────────╥─┐
 *   │ ║ metal panel: LCD, knobs…    ║ │   ← stands up
 *   │ ║ nameplate │ roll window     ║ │
 *   ╞═╬═══════════ hinge ══════════╬═╡
 *   │ ║ wheels  │ felt ▔▔▔▔▔▔▔▔▔▔▔  ║ │   ← lies flat
 *   │ ║ REC/SEQ │ keys             ║ │
 *   └─╨────────────────────────────╨─┘
 *     walnut cheeks either side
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

    CompositionLocalProvider(LocalFinish provides vm.finish) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0D0D0F))) {
            val narrow = maxWidth < 600.dp
            val controller = if (narrow) CONTROLLER_NARROW else CONTROLLER_WIDE
            LaunchedEffect(narrow) { vm.layout = vm.layout.copy(visible = if (narrow) 7f else 15f) }

            val panel = @Composable { m: Modifier ->
                val pm = m.windowInsetsPadding(WindowInsets.displayCutout)
                when {
                    vm.screen == Screen.Sounds -> SoundBrowser(
                        vm, { sfzPicker.launch(null) },
                        { wavPicker.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*")) }, pm,
                    )
                    vm.screen == Screen.Edit -> EditPanel(vm, pm)
                    vm.screen == Screen.Seq -> SeqPanel(vm, pm, keysStart = controller)
                    narrow -> CoverPanel(vm, pm)
                    else -> PlayPanel(vm, pm)
                }
            }
            val roll = @Composable { m: Modifier ->
                NoteWaterfall(
                    vm.layout, vm.heldNotes, vm.noteBars, { vm.layout = vm.layout.shifted(it) }, vm::pruneBars,
                    m.clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).background(Color(0xFF0B0C0E)),
                    chordZoneBelow = vm.chordZoneBelow,
                )
            }
            /* The upright half: brushed metal, screws, panel, then nameplate + roll window. */
            val upright = @Composable { m: Modifier, rollHeight: Dp ->
                Box(m.brushedMetal(vm.finish)) {
                    Column(Modifier.fillMaxSize()) {
                        panel(Modifier.fillMaxWidth().weight(1f))
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth().height(rollHeight)) {
                            Nameplate(Modifier.width(controller).fillMaxHeight(), compact = narrow)
                            roll(Modifier.weight(1f).fillMaxHeight().padding(end = KEYS_END))
                        }
                    }
                    Screw(Modifier.align(Alignment.TopStart).padding(6.dp))
                    Screw(Modifier.align(Alignment.TopEnd).padding(6.dp))
                }
            }
            /* The flat half: left-hand controller, then felt and keys. */
            val keybed = @Composable { m: Modifier ->
                Row(m.background(Color(0xFF141416))) {
                    if (narrow) CompactController(vm, Modifier.width(controller).fillMaxHeight())
                    else Controller(vm, Modifier.width(controller).fillMaxHeight())
                    Box(Modifier.weight(1f).fillMaxHeight().padding(end = KEYS_END, bottom = 10.dp)) {
                        LaneKeyboard(
                            vm.layout, vm.heldNotes, vm::noteOn, vm::noteOff, vm::expression, vm.haptics,
                            Modifier.fillMaxSize(), chordZoneBelow = vm.chordZoneBelow,
                            locked = vm.keysLocked, onLayout = { vm.layout = it },
                        )
                        Felt(Modifier.fillMaxWidth().height(10.dp))
                    }
                }
            }
            val cheek = if (narrow) 10.dp else 18.dp

            Row(Modifier.fillMaxSize()) {
                WoodCheek(Modifier.width(cheek).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (val p = posture) {
                        is Posture.Tabletop -> {
                            val top = with(density) { p.hingeTop.toDp() }
                            val gap = with(density) { (p.hingeBottom - p.hingeTop).toDp() }
                            Column(Modifier.fillMaxSize()) {
                                upright(Modifier.fillMaxWidth().height(top), minOf(100.dp, top * 0.24f))
                                KeySlip(Modifier.fillMaxWidth().height(gap.coerceAtLeast(10.dp)))
                                keybed(Modifier.fillMaxWidth().weight(1f))
                            }
                        }
                        is Posture.Book -> {
                            val left = with(density) { p.hingeLeft.toDp() } - cheek
                            val gap = with(density) { (p.hingeRight - p.hingeLeft).toDp() }
                            Row(Modifier.fillMaxSize()) {
                                Box(Modifier.width(left).fillMaxHeight().brushedMetal(vm.finish)) { panel(Modifier.fillMaxSize()) }
                                Box(Modifier.width(gap.coerceAtLeast(6.dp)).fillMaxHeight().background(Color(0xFF111113)))
                                Column(Modifier.weight(1f).fillMaxHeight()) {
                                    roll(Modifier.fillMaxWidth().weight(0.3f).padding(start = controller, end = KEYS_END, top = 10.dp))
                                    KeySlip(Modifier.fillMaxWidth().height(10.dp))
                                    keybed(Modifier.fillMaxWidth().weight(0.7f))
                                }
                            }
                        }
                        Posture.Flat -> Column(Modifier.fillMaxSize()) {
                            upright(Modifier.fillMaxWidth().weight(if (narrow) 0.56f else 0.55f), if (narrow) 52.dp else 90.dp)
                            KeySlip(Modifier.fillMaxWidth().height(12.dp))
                            keybed(Modifier.fillMaxWidth().weight(if (narrow) 0.44f else 0.45f))
                        }
                    }
                }
                WoodCheek(Modifier.width(cheek).fillMaxHeight())
            }
        }
    }
}

/** Dark strip along the hinge: the key slip under the panel's edge. */
@Composable
private fun KeySlip(modifier: Modifier) {
    Box(modifier.background(Brush.verticalGradient(listOf(Color(0xFF1A1A1C), Color(0xFF2B2B2E), Color(0xFF111113)))))
}

/** Red felt where the keys run under the panel. */
@Composable
private fun Felt(modifier: Modifier) {
    Box(
        modifier.drawBehind {
            drawRect(Brush.verticalGradient(listOf(Color(0xFF6E161A), Color(0xFFA3262A))))
            var x = 0f
            var i = 0
            while (x < size.width) {  // fibres
                drawRect(Color.Black.copy(alpha = 0.08f + 0.06f * ((i * 7) % 3)), Offset(x, 0f), Size(1f, size.height))
                x += 3f
                i++
            }
            drawRect(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent), startY = size.height, endY = size.height + 6.dp.toPx()),
                Offset(0f, size.height), Size(size.width, 6.dp.toPx()),
            )
        },
    )
}

@Composable
private fun Nameplate(modifier: Modifier, compact: Boolean) {
    val f = LocalFinish.current
    Column(modifier.padding(start = 18.dp), verticalArrangement = Arrangement.Center) {
        Text(
            if (compact) "FK" else "FOLDKEYS", color = f.ink, fontSize = if (compact) 13.sp else 15.sp,
            fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp,
            style = TextStyle(shadow = Shadow(f.engrave, Offset(0f, 1.5f), 0f)),
        )
        if (!compact) Silk("FK-7 · Flex synth", Modifier.padding(top = 3.dp), size = 8.sp)
    }
}

/** Minimoog-style left-hand controller: pitch and mod wheels, then sequencer, octave and lock. */
@Composable
private fun Controller(vm: SynthViewModel, modifier: Modifier) {
    Row(
        modifier.background(Brush.verticalGradient(listOf(Color(0xFF26272B), Color(0xFF1C1D20))))
            .padding(start = 12.dp, end = 10.dp, top = 18.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Wheel("Pitch", vm.pitchWheel, springBack = true, onChange = vm::setPitch, modifier = Modifier.fillMaxHeight())
        Wheel("Mod", vm.modWheel, springBack = false, onChange = vm::setMod, modifier = Modifier.fillMaxHeight())
        ControllerButtons(vm, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun CompactController(vm: SynthViewModel, modifier: Modifier) {
    Box(
        modifier.background(Brush.verticalGradient(listOf(Color(0xFF26272B), Color(0xFF1C1D20))))
            .padding(horizontal = 6.dp, vertical = 14.dp),
    ) {
        ControllerButtons(vm, Modifier.fillMaxSize())
    }
}

@Composable
private fun ControllerButtons(vm: SynthViewModel, modifier: Modifier) {
    val s = vm.seq
    val l = vm.layout
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
        val bm = Modifier.fillMaxWidth().height(30.dp)
        RubberButton(
            vm::seqRecord, bm, color = if (s.recording) RecRed else Hw.Small,
            shadow = if (s.recording) Color(0xFF8A2226) else Hw.SmallShadow, depth = 3.dp, corner = 6.dp,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Led(true, if (s.recording) Color.White else RecRed, 7.dp)
                ButtonLabel("Rec", 10.sp)
            }
        }
        RubberButton(vm::seqPlayStop, bm, color = if (s.playing || s.pending) Hw.RubberSel else Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 6.dp) {
            ButtonLabel(if (s.playing || s.pending) "■" else "▶", 12.sp)
        }
        RubberButton(
            { vm.screen = Screen.Seq }, bm, color = if (vm.screen == Screen.Seq) Hw.RubberSel else Hw.Small,
            shadow = Hw.SmallShadow, depth = 3.dp, corner = 6.dp,
        ) { ButtonLabel("Seq ${"ABCD"[s.pattern]}", 10.sp) }
        // Quantize is optional: off by default, one tap to snap what you play.
        RubberButton(vm::toggleQuantize, bm, color = Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 6.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Led(s.quantize != 0, Palette.Orange, 7.dp)
                ButtonLabel(if (s.quantize == 0) "Q off" else listOf("", "Q 1/8", "Q 1/16", "Q 1/8T", "Q 1/32")[s.quantize], 9.sp)
            }
        }
        Spacer(Modifier.height(2.dp))
        RubberButton({ vm.layout = l.octave(1) }, bm, color = Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 6.dp) { ButtonLabel("Oct +", 10.sp) }
        Box(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF0B0C0E)), contentAlignment = Alignment.Center) {
            Text(noteName(l.lowestNote(1000f)), fontFamily = Hw.Dot, fontSize = 13.sp, color = Color(0xFFFF9A4D))
        }
        RubberButton({ vm.layout = l.octave(-1) }, bm, color = Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 6.dp) { ButtonLabel("Oct −", 10.sp) }
        LockButton(vm.keysLocked, bm) { vm.keysLocked = !vm.keysLocked }
    }
}

/** Padlock toggle: locked = keys play, open = drag and pinch to arrange them. */
@Composable
private fun LockButton(locked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    RubberButton(
        onClick, modifier,
        color = if (locked) Hw.Small else Palette.Orange, shadow = if (locked) Hw.SmallShadow else Hw.OrangeShadow,
        contentColor = if (locked) Palette.Text else Hw.Body, depth = 3.dp, corner = 6.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val ink = if (locked) Palette.Text else Hw.Body
            Canvas(Modifier.size(width = 11.dp, height = 14.dp)) {
                val stroke = 2.dp.toPx()
                val bodyTop = size.height * 0.48f
                drawRoundRect(ink, Offset(0f, bodyTop), Size(size.width, size.height - bodyTop), CornerRadius(2f, 2f))
                val l = size.width * 0.22f
                val r = size.width * 0.78f
                val lift = if (locked) 0f else size.height * 0.16f
                val arcH = bodyTop * 0.9f
                drawArc(ink, 180f, 180f, useCenter = false, topLeft = Offset(l, -lift), size = Size(r - l, arcH), style = Stroke(stroke))
                drawLine(ink, Offset(r, arcH / 2 - lift), Offset(r, bodyTop - lift), stroke)
                if (locked) drawLine(ink, Offset(l, arcH / 2), Offset(l, bodyTop), stroke)
            }
            ButtonLabel(if (locked) "Lock" else "Move", 10.sp)
        }
    }
}

/** Cover screen: the same instrument, stacked for a narrow display. */
@Composable
private fun CoverPanel(vm: SynthViewModel, modifier: Modifier = Modifier) {
    val r = vm.rhythm
    Column(modifier.padding(horizontal = 14.dp).padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MainLcd(vm, Modifier.fillMaxWidth().height(118.dp), compact = true)
        Row(Modifier.fillMaxWidth().height(70.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ArcadeButton(if (r.playing) "Stop" else if (r.armed) "Wait" else "Start", r.playing && r.beat == 0 || r.armed, vm::rhythmStartStop, size = 60.dp)
            RubberButton(vm::rhythmFill, Modifier.weight(1f).height(44.dp)) { ButtonLabel("Fill") }
            RubberButton({ vm.screen = Screen.Sounds }, Modifier.weight(1f).height(44.dp)) { ButtonLabel("Tones") }
            RubberButton({ vm.screen = Screen.Edit }, Modifier.weight(1f).height(44.dp)) { ButtonLabel("Edit") }
        }
        Stepper("Tone", { vm.stepTone(-1) }, { vm.stepTone(1) })
        Stepper("Style", { vm.nudgeRhythm("STYL", -1) }, { vm.nudgeRhythm("STYL", 1) })
    }
}
