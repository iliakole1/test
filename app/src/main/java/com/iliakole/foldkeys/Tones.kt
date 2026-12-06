package com.iliakole.foldkeys

import com.iliakole.foldkeys.audio.InstrumentSpec
import com.iliakole.foldkeys.library.RomProgram

/**
 * The numbered tone list, the way a home keyboard has one: every instrument ×
 * preset, every Rompler program, and the Sampler, flattened into "01 FM6 Bells",
 * "02 FM6 Marimba"… Stepping ◀ ▶ walks this list; the browser groups it.
 */
sealed interface ToneAction {
    data class Preset(val instrument: Int, val presetParam: Int, val preset: Int) : ToneAction
    data class Plain(val instrument: Int) : ToneAction
    data class Rom(val program: RomProgram) : ToneAction
    data object ImportSfz : ToneAction
    data object LoadWav : ToneAction
    data class UserSample(val instrument: Int) : ToneAction
}

data class Tone(val number: Int, val category: String, val name: String, val action: ToneAction) {
    /** Picking it changes the sound (as opposed to opening a file picker). */
    val playable: Boolean get() = action !is ToneAction.ImportSfz && action !is ToneAction.LoadWav
}

val TONE_CATEGORIES = listOf("FM", "Keys", "Mellotron", "Vintage keys", "Synth", "Physical", "Rompler", "Sampler")

/** "BELL" -> "Bells": the units' 4-character preset names, readable. */
fun prettyPreset(p: String): String = PRETTY[p] ?: p

private val PRETTY = mapOf(
    "BELL" to "Bells", "MRMB" to "Marimba", "VIBE" to "Vibes", "BASS" to "Bass", "BRAS" to "Brass",
    "STRG" to "Strings", "HPSI" to "Harpsi", "CLAV" to "Clav", "RESO" to "Reso", "EPNO" to "E-Piano",
    "PIPE" to "Pipe", "VOX" to "Vox", "PIAN" to "Piano", "ORGN" to "Organ", "VIOL" to "Violin",
    "FLUT" to "Flute", "HORN" to "Horn", "FANT" to "Fantasy", "MELO" to "Mellow",
)

fun buildTones(instruments: List<InstrumentSpec>, roms: List<RomProgram>, sampleName: String?): List<Tone> {
    val raw = mutableListOf<Pair<String, Pair<String, ToneAction>>>()
    for (inst in instruments) {
        when (inst.family) {
            "Rompler" -> {
                roms.forEach { raw += it.category to (it.name to ToneAction.Rom(it)) }
                raw += "Rompler" to ("Import SFZ" to ToneAction.ImportSfz)
            }
            "Sampler" -> {
                sampleName?.let { raw += "Sampler" to (it.substringBeforeLast('.') to ToneAction.UserSample(inst.index)) }
                raw += "Sampler" to ("Load WAV" to ToneAction.LoadWav)
            }
            else -> {
                val short = if (inst.name == "PT-20") "PT" else inst.name
                if (inst.presetParam >= 0 && inst.presets.isNotEmpty()) {
                    inst.presets.forEachIndexed { i, p ->
                        val nice = PRETTY[p] ?: p
                        val name = if (inst.family == "FM" || inst.name == "PT-20") "$short $nice" else nice
                        raw += inst.family to (name to ToneAction.Preset(inst.index, inst.presetParam, i))
                    }
                } else {
                    raw += inst.family to (inst.name to ToneAction.Plain(inst.index))
                }
            }
        }
    }
    val ordered = TONE_CATEGORIES.flatMap { cat -> raw.filter { it.first == cat } }
    return ordered.mapIndexed { i, (cat, nameAction) -> Tone(i + 1, cat, nameAction.first, nameAction.second) }
}
