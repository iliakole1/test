package com.iliakole.foldkeys.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import com.iliakole.foldkeys.TONE_CATEGORIES
import com.iliakole.foldkeys.ToneAction

/**
 * The numbered tone list, by category. The keys stay live underneath, so
 * picking a tone and playing it is one motion.
 */
@Composable
fun SoundBrowser(vm: SynthViewModel, onImportSfz: () -> Unit, onLoadWav: () -> Unit, modifier: Modifier = Modifier) {
    var category by rememberSaveable { mutableStateOf(vm.tone?.category ?: TONE_CATEGORIES.first()) }
    val list = vm.tones.filter { it.category == category }

    Column(modifier.padding(horizontal = 18.dp).padding(top = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Lcd(Modifier.weight(1f).fillMaxHeight()) {
                LcdText("${category.uppercase()} · ${list.count { it.playable }} TONES", 13.sp, dim = true)
                LcdText(vm.tone?.let { "%02d %s".format(it.number, it.name.uppercase()) } ?: "", 26.sp)
            }
            DoneButton { vm.screen = SynthViewModel.Screen.Play }
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.width(160.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                TONE_CATEGORIES.forEach { cat ->
                    RubberButton(
                        { category = cat }, Modifier.fillMaxWidth().weight(1f, fill = true),
                        color = if (cat == category) Hw.RubberSel else Hw.Small, shadow = Hw.SmallShadow, depth = 3.dp, corner = 10.dp,
                    ) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Led(cat == category, Palette.Orange)
                            ButtonLabel(cat, 12.sp)
                        }
                    }
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                modifier = Modifier.weight(1f).fillMaxHeight(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(list, key = { it.number }) { t ->
                    val selected = vm.tone?.number == t.number
                    val isAction = !t.playable
                    RubberButton(
                        onClick = {
                            when (t.action) {
                                ToneAction.ImportSfz -> onImportSfz()
                                ToneAction.LoadWav -> onLoadWav()
                                else -> vm.pickTone(t.number - 1)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(40.dp),
                        color = when { selected -> Palette.Orange; isAction -> Hw.Body; else -> Hw.Small },
                        shadow = if (selected) Hw.OrangeShadow else Hw.SmallShadow,
                        contentColor = if (selected) Hw.Body else if (isAction) Palette.Orange else Palette.Text,
                        depth = 3.dp, corner = 9.dp,
                    ) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (isAction) "+" else "%02d".format(t.number), fontFamily = Hw.Dot, fontSize = 13.sp)
                            Text(t.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DoneButton(onClick: () -> Unit) {
    RubberButton(onClick, Modifier.width(108.dp).fillMaxHeight(), color = Palette.Orange, shadow = Hw.OrangeShadow, contentColor = Hw.Body) {
        ButtonLabel("Done", 14.sp)
    }
}
