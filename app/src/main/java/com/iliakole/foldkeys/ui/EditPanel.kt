package com.iliakole.foldkeys.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iliakole.foldkeys.SynthViewModel
import com.iliakole.foldkeys.audio.ParamSpec
import com.iliakole.foldkeys.keys.LaneLayout
import com.iliakole.foldkeys.keys.Scale
import com.iliakole.foldkeys.keys.noteName
import kotlin.math.roundToInt

/** One knob on an edit page, whatever it controls. */
private class EditItem(
    val label: String,
    val fraction: Float,
    val display: String,
    val steps: Int,
    val set: (Float) -> Unit,
)

private enum class Page(val label: String) { Sound("Sound"), Envelope("Envelope"), Effects("Effects"), Rhythm("Rhythm mix"), Keys("Keys") }

private val ENVELOPE = setOf("ATK", "DEC", "SUS", "REL")

/**
 * Everything that is not on the play screen lives here, five pages of big
 * knobs. The LCD shows the knob you are touching.
 */
@Composable
fun EditPanel(vm: SynthViewModel, modifier: Modifier = Modifier) {
    var page by rememberSaveable { mutableStateOf(Page.Sound) }
    var focus by rememberSaveable { mutableIntStateOf(0) }
    val inst = vm.instruments[vm.selected]

    fun ofParam(p: ParamSpec, value: Int, set: (Int) -> Unit): EditItem {
        val range = (p.max - p.min).coerceAtLeast(1)
        val steps = if (p.type == "strings" || p.type == "onoff" || range <= 24) range else 0
        return EditItem(p.label, (value - p.min).toFloat() / range, format(p, value), steps) { f ->
            set((p.min + f * range).roundToInt())
        }
    }

    val items: List<EditItem> = when (page) {
        Page.Sound -> inst.params.filter { it.index != inst.presetParam && it.id !in ENVELOPE }
            .map { p -> ofParam(p, vm.value(inst.index, p.index)) { vm.setParam(inst.index, p.index, it) } }
        Page.Envelope -> inst.params.filter { it.id in ENVELOPE }
            .map { p -> ofParam(p, vm.value(inst.index, p.index)) { vm.setParam(inst.index, p.index, it) } }
        Page.Effects -> vm.fxParams.map { p -> ofParam(p, vm.fxValues[p.index] ?: p.init) { vm.setFx(p.index, it) } }
        Page.Rhythm -> vm.rhythmParams.filter { it.id in setOf("RVOL", "BVOL", "CVOL", "LOFI", "CTON", "SPLT") }
            .map { p -> ofParam(p, vm.rhythmValues[p.index] ?: p.init) { vm.setRhythm(p.index, it) } }
        Page.Keys -> keyItems(vm)
    }
    val focused = items.getOrNull(focus.coerceAtMost(items.size - 1))

    Column(modifier.padding(horizontal = 18.dp).padding(top = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Lcd(Modifier.weight(1f).fillMaxHeight()) {
                LcdText("EDIT · ${page.label.uppercase()} · ${(vm.tone?.name ?: inst.name).uppercase()}", 13.sp, dim = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    LcdText((focused?.label ?: "").uppercase(), 26.sp, Modifier.weight(1f))
                    LcdText(focused?.display ?: "", 30.sp)
                }
            }
            DoneButton { vm.screen = SynthViewModel.Screen.Play }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Page.entries.forEach { p ->
                RubberButton(
                    { page = p; focus = 0 }, Modifier.weight(1f).height(40.dp),
                    color = if (p == page) Hw.RubberSel else Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 10.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Led(p == page, Palette.Orange, 7.dp)
                        ButtonLabel(p.label, 11.sp)
                    }
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(112.dp),
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(items, key = { i, it -> "${page.name}$i${it.label}" }) { i, item ->
                Knob(
                    item.fraction, item.label, Modifier.fillMaxSize().padding(top = 4.dp), size = 66.dp,
                    focused = i == focus, steps = item.steps, onFocus = { focus = i },
                ) { item.set(it) }
            }
        }
    }
}

private fun keyItems(vm: SynthViewModel): List<EditItem> {
    val l = vm.layout
    val scales = Scale.entries
    val span = LaneLayout.MAX_VISIBLE - LaneLayout.MIN_VISIBLE
    return listOf(
        EditItem("Keys on screen", (l.visible - LaneLayout.MIN_VISIBLE) / span, "${l.visible.roundToInt()}", 0) {
            vm.layout = l.zoomed(l.visible / (LaneLayout.MIN_VISIBLE + it * span), 0.5f)
        },
        EditItem("Scale", l.scale.ordinal / (scales.size - 1f), l.scale.label, scales.size - 1) {
            vm.layout = l.copy(scale = scales[(it * (scales.size - 1)).roundToInt()])
        },
        EditItem("Root", l.root / 11f, noteName(l.root).substringBefore('-'), 11) { vm.layout = l.copy(root = (it * 11).roundToInt()) },
        EditItem("Scale lock", if (l.scaleLock) 1f else 0f, if (l.scaleLock) "On" else "Off", 1) { vm.layout = l.withScaleLock(it > 0.5f) },
        EditItem("Haptics", if (vm.haptics) 1f else 0f, if (vm.haptics) "On" else "Off", 1) { vm.haptics = it > 0.5f },
        EditItem("Finish", vm.finish.ordinal / 2f, vm.finish.label, 2) { vm.finish = Finish.entries[(it * 2).roundToInt()] },
    )
}

private val ENUM_NAMES = mapOf(
    "MODE" to listOf("I", "II", "Dual"),
    "SYNC" to listOf("Free", "1/4", "1/8.", "1/8", "1/8T", "1/16"),
)

/** Prints a value the way its unit type suggests. */
fun format(p: ParamSpec, v: Int): String = when (p.type) {
    "msec" -> if (v >= 1000) "%.2fs".format(v / 1000f) else "${v}ms"
    "percent" -> "$v%"
    "permille" -> "%.1f%%".format(v / 10f)
    "cents" -> "${v}ct"
    "semi" -> if (v > 0) "+$v" else "$v"
    "onoff" -> if (v != 0) "On" else "Off"
    "note" -> noteName(v)
    "bpm" -> "$v"
    "strings" -> p.options.getOrNull(v)?.uppercase() ?: ENUM_NAMES[p.id]?.getOrNull(v) ?: v.toString()
    else -> if (p.max == 1023) "${(v * 100f / 1023f).roundToInt()}%" else v.toString()
}
