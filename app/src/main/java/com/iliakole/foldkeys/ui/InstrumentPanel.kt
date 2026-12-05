package com.iliakole.foldkeys.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iliakole.foldkeys.SynthViewModel
import com.iliakole.foldkeys.audio.ParamSpec
import com.iliakole.foldkeys.keys.Scale
import com.iliakole.foldkeys.keys.noteName
import kotlin.math.roundToInt

private enum class Tab(val label: String) { Sound("Sound"), Rhythm("Rhythm"), Keys("Keys"), Fx("FX") }

/** Everything that is not the keys: instrument, presets, parameters, layout, effects. */
@Composable
fun InstrumentPanel(
    vm: SynthViewModel,
    haptics: Boolean,
    onHaptics: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Sound) }
    Column(modifier.background(Palette.Panel).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("FoldKeys", fontWeight = FontWeight.Bold, color = Palette.Text, fontSize = 16.sp)
            Spacer(Modifier.width(12.dp))
            Tab.entries.forEach { t -> Pill(t.label, tab == t) { tab = t } }
            Spacer(Modifier.weight(1f))
            RhythmTransport(vm, compact = true)
            Spacer(Modifier.width(10.dp))
            Text(
                vm.status.ifEmpty { vm.instruments[vm.selected].name },
                color = if (vm.status.isEmpty()) Palette.TextDim else Palette.Orange,
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(6.dp))
        when (tab) {
            Tab.Sound -> SoundTab(vm)
            Tab.Rhythm -> RhythmTab(vm)
            Tab.Keys -> KeysTab(vm, haptics, onHaptics)
            Tab.Fx -> ParamGrid(vm.fxParams, { vm.fxValues[it.index] ?: it.init }, { p, v -> vm.setFx(p.index, v) })
        }
    }
}

@Composable
private fun SoundTab(vm: SynthViewModel) {
    val inst = vm.instruments[vm.selected]
    val sfzPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(vm::importSfzFolder)
    }
    val wavPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importSample(it) }
    }

    // Instruments, grouped by family, in one scrolling row.
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        vm.instruments.groupBy { it.family }.forEach { (family, list) ->
            Text(family.uppercase(), color = Palette.TextDim, fontSize = 10.sp, modifier = Modifier.padding(end = 4.dp))
            list.forEach { Pill(it.name, it.index == vm.selected) { vm.select(it.index) } }
            Spacer(Modifier.width(10.dp))
        }
    }

    // Second row: what to load into this instrument.
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        when {
            inst.index == vm.engine.romplerIndex -> {
                vm.romPrograms.forEach { p -> Pill(p.name, p == vm.currentRomProgram) { vm.loadRomProgram(p) } }
                OutlinedButton(onClick = { sfzPicker.launch(null) }) { Text("Import SFZ folder", fontSize = 12.sp) }
            }
            inst.index == vm.engine.samplerIndex -> {
                OutlinedButton(onClick = { wavPicker.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*")) }) {
                    Text("Load WAV", fontSize = 12.sp)
                }
                Spacer(Modifier.width(8.dp))
                Text(vm.userSampleName ?: "No sample loaded", color = Palette.TextDim, fontSize = 12.sp)
            }
            inst.presetParam >= 0 -> inst.presets.forEachIndexed { i, name ->
                Pill(name, vm.value(inst.index, inst.presetParam) == i) { vm.setParam(inst.index, inst.presetParam, i) }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    ParamGrid(
        inst.params.filter { it.index != inst.presetParam },
        { vm.value(inst.index, it.index) },
        { p, v -> vm.setParam(inst.index, p.index, v) },
    )
}

/** Start/Stop (or "Wait" while sync-armed), Fill, beat lights and the current chord. */
@Composable
private fun RhythmTransport(vm: SynthViewModel, compact: Boolean) {
    val r = vm.rhythm
    Row(verticalAlignment = Alignment.CenterVertically) {
        val label = when {
            r.playing -> "Stop"
            r.armed -> "Wait…"
            else -> "Start"
        }
        Pill(label, r.playing || r.armed) { vm.rhythmStartStop() }
        if (!compact || r.playing) Pill("Fill", false) { vm.rhythmFill() }
        Spacer(Modifier.width(4.dp))
        repeat(r.beatsPerBar) { b ->
            val on = r.playing && r.beat == b
            Box(
                Modifier.padding(horizontal = 2.dp).size(if (b == 0) 10.dp else 8.dp)
                    .background(if (on) (if (b == 0) Palette.Orange else Palette.Text) else Palette.Line, CircleShape),
            )
        }
        if (r.chord.isNotEmpty() && vm.chordZoneBelow != null) {
            Spacer(Modifier.width(8.dp))
            Text(r.chord, color = Palette.Green, fontWeight = FontWeight.Bold, fontSize = if (compact) 13.sp else 22.sp)
        }
    }
}

@Composable
private fun RhythmTab(vm: SynthViewModel) {
    val params = vm.rhythmParams
    fun p(id: String) = params.first { it.id == id }
    Row(verticalAlignment = Alignment.CenterVertically) {
        RhythmTransport(vm, compact = false)
        Spacer(Modifier.weight(1f))
        Text("Sync", color = Palette.TextDim, fontSize = 12.sp)
        Switch(vm.rhythmValue("SYNC") != 0, { vm.setRhythm(p("SYNC").index, if (it) 1 else 0) })
    }
    OptionRow(vm, p("STYL"))
    OptionRow(vm, p("ACMP"))
    if (vm.chordZoneBelow != null) {
        Text(
            if (vm.rhythmValue("ACMP") == 1)
                "Green lanes pick the chord. One key = major, add keys to its left: 1 = minor, 2 = 7th, 3 = m7."
            else "Green lanes pick the chord: play it in any inversion.",
            color = Palette.TextDim, fontSize = 11.sp,
        )
        OptionRow(vm, p("CTON"))
    }
    ParamGrid(
        params.filter { it.id in setOf("TMPO", "RVOL", "BVOL", "CVOL", "SPLT", "LOFI") },
        { vm.rhythmValues[it.index] ?: it.init },
        { sp, v -> vm.setRhythm(sp.index, v) },
    )
}

@Composable
private fun OptionRow(vm: SynthViewModel, p: ParamSpec) {
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        Text(p.label.uppercase(), color = Palette.TextDim, fontSize = 10.sp, modifier = Modifier.padding(end = 6.dp))
        val current = vm.rhythmValues[p.index] ?: p.init
        p.options.forEachIndexed { i, name -> Pill(name, current == i) { vm.setRhythm(p.index, i) } }
    }
}

@Composable
private fun KeysTab(vm: SynthViewModel, haptics: Boolean, onHaptics: (Boolean) -> Unit) {
    val l = vm.layout
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { vm.layout = l.octave(-1) }) { Text("Oct −") }
            Spacer(Modifier.width(6.dp))
            OutlinedButton(onClick = { vm.layout = l.octave(1) }) { Text("Oct +") }
            Spacer(Modifier.width(12.dp))
            Text("${noteName(l.notes.first())} – ${noteName(l.notes.last())}", color = Palette.Text, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text("Haptics", color = Palette.TextDim, fontSize = 12.sp)
            Switch(haptics, onHaptics)
        }
        LabeledSlider("Lanes", l.laneCount.toString(), l.laneCount.toFloat(), 8f..48f, 39) {
            vm.layout = l.copy(laneCount = it.roundToInt())
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            Scale.entries.forEach { s -> Pill(s.label, l.scale == s) { vm.layout = l.copy(scale = s) } }
            Spacer(Modifier.width(8.dp))
            Text("Lock", color = Palette.TextDim, fontSize = 12.sp)
            Switch(l.scaleLock, { vm.layout = l.copy(scaleLock = it) })
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            (0..11).forEach { r -> Pill(noteName(r).substringBefore('-'), l.root == r) { vm.layout = l.copy(root = r) } }
        }
    }
}

@Composable
private fun ParamGrid(params: List<ParamSpec>, value: (ParamSpec) -> Int, onChange: (ParamSpec, Int) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(170.dp),
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(params, key = { it.id + it.index }) { p ->
            val v = value(p)
            val range = p.max - p.min
            LabeledSlider(
                p.label, format(p, v), v.toFloat(), p.min.toFloat()..p.max.toFloat(),
                steps = if (range in 1..24) range - 1 else 0,
            ) { onChange(p, it.roundToInt()) }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    Column {
        Row {
            Text(label, color = Palette.TextDim, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Text(valueText, color = Palette.Text, fontSize = 11.sp)
        }
        Slider(
            value = value, onValueChange = onChange, valueRange = range, steps = steps,
            modifier = Modifier.height(28.dp),
            colors = SliderDefaults.colors(
                thumbColor = Palette.Orange, activeTrackColor = Palette.Orange, inactiveTrackColor = Palette.Line,
            ),
        )
    }
}

@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text, fontSize = 12.sp) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = Palette.Orange,
            selectedLabelColor = Palette.Ink,
            labelColor = Palette.Text,
        ),
        modifier = Modifier.padding(end = 4.dp),
    )
}

private val ENUM_NAMES = mapOf(
    "MODE" to listOf("I", "II", "Dual"),
    "PTCH" to listOf("+12", "+7", "+24", "−12"),
)

/** Prints a value the way its unit type suggests. */
private fun format(p: ParamSpec, v: Int): String = when (p.type) {
    "msec" -> if (v >= 1000) "%.2f s".format(v / 1000f) else "$v ms"
    "percent" -> "$v%"
    "permille" -> "%.1f%%".format(v / 10f)
    "cents" -> "$v ct"
    "semi" -> if (v > 0) "+$v st" else "$v st"
    "onoff" -> if (v != 0) "On" else "Off"
    "note" -> noteName(v)
    "strings" -> p.options.getOrNull(v) ?: ENUM_NAMES[p.id]?.getOrNull(v) ?: v.toString()
    "bpm" -> "$v bpm"
    else -> if (p.max == 1023) "${(v * 100f / 1023f).roundToInt()}%" else v.toString()
}
