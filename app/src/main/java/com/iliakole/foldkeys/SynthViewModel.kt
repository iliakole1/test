package com.iliakole.foldkeys

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.iliakole.foldkeys.audio.InstrumentSpec
import com.iliakole.foldkeys.audio.NativeEngine
import com.iliakole.foldkeys.keys.LaneLayout
import com.iliakole.foldkeys.library.RomLibrary
import com.iliakole.foldkeys.library.RomProgram
import com.iliakole.foldkeys.midi.MidiInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A note on the piano roll: when it started and (once released) ended. */
data class NoteBar(val note: Int, val velocity: Int, val startNanos: Long, val endNanos: Long = 0L)

/**
 * Owns the engine for the life of the app process (it survives folding,
 * unfolding and rotation) and holds the UI state the panels share.
 */
class SynthViewModel(app: Application) : AndroidViewModel(app) {
    val engine = NativeEngine(app.assets)
    val instruments: List<InstrumentSpec> = engine.instruments
    val fxParams = engine.fxParams
    val rhythmParams = engine.rhythmParams
    private val library = RomLibrary(app)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /* MIDI arrives on its own thread: sound first, straight away; the UI state
     * (lane highlight, piano roll) follows on the main thread. */
    private val midi = MidiInput(
        app,
        onNoteOn = { n, v -> engine.noteOn(n, v); main.post { markOn(n, v) } },
        onNoteOff = { n -> engine.noteOff(n); main.post { markOff(n) } },
        onExpression = engine::setExpression,
        onBend = engine::setBend,
    )

    var selected by mutableStateOf(0)
        private set
    var layout by mutableStateOf(LaneLayout())
    var status by mutableStateOf("")
    var romPrograms by mutableStateOf<List<RomProgram>>(emptyList())
        private set
    var currentRomProgram by mutableStateOf<RomProgram?>(null)
        private set
    var userSampleName by mutableStateOf<String?>(null)
        private set

    /** Live values, keyed "instrument:param", so sliders recompose individually. */
    val paramValues = mutableStateMapOf<String, Int>()
    val fxValues = mutableStateMapOf<Int, Int>()
    val rhythmValues = mutableStateMapOf<Int, Int>()

    /** Rhythm section as the UI shows it, polled from the engine. */
    data class RhythmUi(
        val playing: Boolean = false,
        val armed: Boolean = false,
        val step: Int = 0,
        val stepsPerBar: Int = 16,
        val stepsPerBeat: Int = 4,
        val chord: String = "",
    ) {
        val beat: Int get() = step / stepsPerBeat
        val beatsPerBar: Int get() = stepsPerBar / stepsPerBeat
    }
    var rhythm by mutableStateOf(RhythmUi())
        private set

    // ---- V2: screens, numbered tones, macro knobs ---------------------------

    enum class Screen { Play, Sounds, Edit, Seq }
    var screen by mutableStateOf(Screen.Play)
    var haptics by mutableStateOf(true)
    var finish by mutableStateOf(com.iliakole.foldkeys.ui.Finish.Silver)

    /** Wheels: pitch -1..1 (springs back), mod 0..1. Mod adds to the keys' own slide. */
    var pitchWheel by mutableStateOf(0f)
        private set
    var modWheel by mutableStateOf(0f)
        private set
    private var slide = 0f
    fun setPitch(v: Float) { pitchWheel = v; engine.setBend(v * 2f) }
    fun setMod(v: Float) { modWheel = v; engine.setExpression((v + slide).coerceIn(-1f, 1f)) }
    /** Keys locked = they play. Unlocked = drag/pinch arranges them. */
    var keysLocked by mutableStateOf(true)

    val tones: List<Tone> by derivedStateOf { buildTones(instruments, romPrograms, userSampleName) }
    var toneIndex by mutableStateOf(0)
        private set
    val tone: Tone? get() = tones.getOrNull(toneIndex)

    /** Plays a tone. File-picker entries are handled by the UI, not here. */
    fun pickTone(i: Int) {
        val t = tones.getOrNull(i) ?: return
        when (val a = t.action) {
            is ToneAction.Preset -> {
                if (selected != a.instrument) select(a.instrument)
                setParam(a.instrument, a.presetParam, a.preset)
            }
            is ToneAction.Plain -> select(a.instrument)
            is ToneAction.Rom -> loadRomProgram(a.program)
            is ToneAction.UserSample -> select(a.instrument)
            ToneAction.ImportSfz, ToneAction.LoadWav -> return
        }
        toneIndex = i
        applyVoice(t)
    }

    /** A voice brings its own envelope and room (see VoiceDefaults.kt). */
    private fun applyVoice(t: Tone) {
        val (instIdx, d) = when (val a = t.action) {
            is ToneAction.Preset -> {
                val inst = instruments[a.instrument]
                a.instrument to voiceDefaults(inst.name, prettyPreset(inst.presets[a.preset]))
            }
            is ToneAction.Plain -> a.instrument to voiceDefaults(instruments[a.instrument].name)
            is ToneAction.UserSample -> a.instrument to voiceDefaults("Sampler")
            is ToneAction.Rom -> {
                // The SFZ carries the envelope (the engine applies it); the room comes from its header.
                setRoom(a.program.reverb ?: 220, a.program.reverbTime ?: 520)
                return
            }
            else -> return
        }
        val inst = instruments[instIdx]
        for (p in inst.params) {
            val v = when (p.id) {
                "ATK" -> envValue(p, d.attackMs, 2000f)
                "REL" -> envValue(p, d.releaseMs, 3000f)
                "DEC" -> d.decayMs?.coerceIn(p.min, p.max)
                "SUS" -> d.sustain?.coerceIn(p.min, p.max)
                else -> null
            } ?: continue
            setParam(instIdx, p.index, v)
        }
        setRoom(d.reverb, d.reverbTime)
    }

    /* Absolute envelopes take milliseconds. The preset engines' knobs add
     * k*k*max ms on top of the preset, so invert that. */
    private fun envValue(p: com.iliakole.foldkeys.audio.ParamSpec, ms: Int, addMax: Float): Int =
        if (p.type == "msec") ms.coerceIn(p.min, p.max)
        else (kotlin.math.sqrt(ms / addMax) * p.max).toInt().coerceIn(p.min, p.max)

    private fun setRoom(mix: Int, time: Int) {
        fxParams.lastOrNull { it.id == "MIX" }?.let { setFx(it.index, mix.coerceIn(it.min, it.max)) }
        fxParams.lastOrNull { it.id == "TIME" }?.let { setFx(it.index, time.coerceIn(it.min, it.max)) }
    }

    fun stepTone(delta: Int) {
        val n = tones.size
        if (n == 0) return
        var i = toneIndex
        repeat(n) {
            i = (i + delta + n) % n
            if (tones[i].playable) {
                pickTone(i)
                return
            }
        }
    }

    private fun rhythmParam(id: String) = rhythmParams.first { it.id == id }

    fun nudgeRhythm(id: String, delta: Int) {
        val p = rhythmParam(id)
        val v = rhythmValue(id) + delta
        setRhythm(p.index, if (p.type == "strings") (v + p.max + 1) % (p.max + 1) else v.coerceIn(p.min, p.max))
    }

    fun setRhythmById(id: String, v: Int) = setRhythm(rhythmParam(id).index, v)

    /** The four knobs on the play screen. Same four for every instrument. */
    data class Macro(val label: String, val fraction: Float?, val display: String)

    private val toneIds = listOf("TONE", "DCW", "SHPE", "WAVE", "CUTF")
    private val reverbMix get() = fxParams.lastOrNull { it.id == "MIX" }

    private fun macroTarget(i: Int): Pair<Int, com.iliakole.foldkeys.audio.ParamSpec>? {
        val inst = instruments[selected]
        val p = when (i) {
            0 -> toneIds.firstNotNullOfOrNull { id -> inst.params.firstOrNull { it.id == id } }
            1 -> inst.params.firstOrNull { it.id == "ATK" }
            2 -> inst.params.firstOrNull { it.id == "REL" }
            else -> null
        } ?: return null
        return inst.index to p
    }

    fun macro(i: Int): Macro {
        val label = listOf("Tone", "Attack", "Release", "Space")[i]
        if (i == 3) {
            val p = reverbMix ?: return Macro(label, null, "")
            val v = fxValues[p.index] ?: p.init
            return Macro(label, (v - p.min).toFloat() / (p.max - p.min), "${v * 100 / p.max}%")
        }
        val (inst, p) = macroTarget(i) ?: return Macro(label, null, "—")
        val v = value(inst, p.index)
        val shown = if (p.type == "msec") (if (v >= 1000) "%.1fs".format(v / 1000f) else "${v}ms") else "${(v - p.min) * 100 / (p.max - p.min)}%"
        return Macro(label, (v - p.min).toFloat() / (p.max - p.min), shown)
    }

    fun setMacro(i: Int, fraction: Float) {
        val f = fraction.coerceIn(0f, 1f)
        if (i == 3) {
            val p = reverbMix ?: return
            setFx(p.index, (p.min + f * (p.max - p.min)).toInt())
            return
        }
        val (inst, p) = macroTarget(i) ?: return
        // Time knobs feel right on a curve: most of the travel in the short range.
        val shaped = if (p.type == "msec") f * f else f
        setParam(inst, p.index, (p.min + shaped * (p.max - p.min)).toInt())
    }

    fun macroFraction(i: Int): Float? {
        val m = macro(i).fraction ?: return null
        if (i in 1..2) {
            val (_, p) = macroTarget(i) ?: return m
            if (p.type == "msec") return kotlin.math.sqrt(m)
        }
        return m
    }

    // ---- sequencer -----------------------------------------------------------

    data class SeqNoteUi(val start: Int, val length: Int, val note: Int, val velocity: Int, val part: Int)
    data class SeqUi(
        val playing: Boolean = false,
        val recording: Boolean = false,
        val pending: Boolean = false,
        val countIn: Boolean = false,
        val pattern: Int = 0,
        val bars: Int = 2,
        val quantize: Int = 2,
        val beatsPerBar: Int = 4,
        val position: Int = 0,
        val patternTicks: Int = 768,
        val filled: List<Boolean> = listOf(false, false, false, false),
        val version: Int = -1,
        val canUndo: Boolean = false,
    )
    var seq by mutableStateOf(SeqUi())
        private set
    var seqNotes by mutableStateOf<List<SeqNoteUi>>(emptyList())
        private set

    private fun pollSeq() {
        val a = engine.seqState()
        val next = SeqUi(
            a[0] == 1, a[1] == 1, a[2] == 1, a[3] == 1, a[4], a[5], a[6], a[7], a[8], a[9],
            listOf(a[10] == 1, a[11] == 1, a[12] == 1, a[13] == 1), a[14], a[15] == 1,
        )
        if (next.version != seq.version) {
            seqNotes = (16 until a.size - 4 step 5).map { SeqNoteUi(a[it], a[it + 1], a[it + 2], a[it + 3], a[it + 4]) }
        }
        if (next != seq) seq = next
    }

    fun seqPlayStop() = engine.seqCommand(0)
    /* Recording keeps each note's voice: the engine snapshots the current voice
     * into a part. A snapshot is taken when recording starts (if the voice
     * changed since the last one), straight away when you switch instrument,
     * and shortly after you stop turning a knob, while recording. */
    private var voiceDirty = true
    private var captureJob: kotlinx.coroutines.Job? = null

    private fun captureNow() {
        captureJob?.cancel()
        engine.capturePart()
        voiceDirty = false
    }

    private fun voiceChanged(immediate: Boolean) {
        voiceDirty = true
        if (!seq.recording) return
        captureJob?.cancel()
        if (immediate) captureNow()
        else captureJob = viewModelScope.launch { delay(250); captureNow() }
    }

    fun seqRecord() {
        if (!seq.recording && voiceDirty) captureNow()
        engine.seqCommand(1)
    }

    /** Quantize on/off, remembering the grid you last chose. */
    private var lastGrid = 2
    fun toggleQuantize() {
        if (seq.quantize == 0) seqQuantize(lastGrid) else { lastGrid = seq.quantize; seqQuantize(0) }
    }
    fun seqSnap() = engine.seqCommand(7)
    fun seqPattern(i: Int) = engine.seqCommand(2, i)
    fun seqBars(bars: Int) = engine.seqCommand(3, listOf(1, 2, 4, 8).indexOf(bars).coerceAtLeast(0))
    fun seqQuantize(i: Int) {
        if (i > 0) lastGrid = i
        engine.seqCommand(4, i)
    }
    fun seqUndo() = engine.seqCommand(5)
    fun seqClear() = engine.seqCommand(6)

    /** Tap in the editor: remove the note there, or add one a grid step long. */
    fun seqToggle(tick: Int, note: Int, length: Int) {
        val hit = seqNotes.any { it.note == note && tick >= it.start && tick < it.start + maxOf(it.length, 1) }
        if (hit) engine.seqRemoveNote(tick, note)
        else {
            if (voiceDirty) captureNow()
            engine.seqAddNote(tick, note, length, 100)
        }
    }

    /** Held notes (for lane highlights) and the scrolling piano-roll history. */
    val heldNotes = mutableStateMapOf<Int, Int>()  // note -> velocity
    val noteBars = mutableStateListOf<NoteBar>()

    init {
        instruments.forEach { refreshParams(it.index) }
        fxParams.forEach { fxValues[it.index] = engine.fxParamValue(it.index) }
        rhythmParams.forEach { rhythmValues[it.index] = engine.rhythmParamValue(it.index) }
        engine.selectInstrument(selected)
        midi.open()
        viewModelScope.launch {
            romPrograms = withContext(Dispatchers.IO) { library.scan() }
            romPrograms.firstOrNull()?.let { loadRomProgram(it, andSelect = false) }
        }
        // Beat lights and chord name: 30 updates a second is plenty for the eye.
        viewModelScope.launch {
            while (isActive) {
                val st = engine.rhythmState()
                val next = RhythmUi(st[0] == 1, st[1] == 1, st[2], st[3], st[4], engine.chordName)
                if (next != rhythm) rhythm = next
                pollSeq()
                delay(33)
            }
        }
        // Programs replaced on the audio thread are freed here, never there.
        viewModelScope.launch {
            while (isActive) {
                engine.collectGarbage()
                delay(500)
            }
        }
    }

    fun startAudio() {
        if (!engine.start()) status = "Audio output could not start"
    }

    fun stopAudio() {
        engine.allNotesOff()
        heldNotes.clear()
        engine.stop()
    }

    fun select(index: Int) {
        engine.allNotesOff()
        heldNotes.clear()
        selected = index
        engine.selectInstrument(index)
        voiceChanged(immediate = true)
    }

    fun value(instrument: Int, param: Int): Int =
        paramValues["$instrument:$param"] ?: instruments[instrument].params[param].init

    fun setParam(instrument: Int, param: Int, v: Int) {
        paramValues["$instrument:$param"] = v
        engine.setParam(instrument, param, v)
        if (instrument == selected) voiceChanged(immediate = false)
    }

    fun setFx(param: Int, v: Int) {
        fxValues[param] = v
        engine.setFxParam(param, v)
    }

    fun setRhythm(param: Int, v: Int) {
        rhythmValues[param] = v
        engine.setRhythmParam(param, v)
    }

    fun rhythmValue(id: String): Int {
        val p = rhythmParams.first { it.id == id }
        return rhythmValues[p.index] ?: p.init
    }

    fun rhythmStartStop() = engine.rhythmStartStop()
    fun rhythmFill() = engine.rhythmFill()

    /** Lowest note that still goes to the instrument, or null when the whole keyboard does. */
    val chordZoneBelow: Int?
        get() = if (rhythmValue("ACMP") == 0) null else rhythmValue("SPLT")

    /** Re-read values the engine may have changed itself (a program's envelope). */
    private fun refreshParams(instrument: Int) {
        instruments[instrument].params.forEach {
            paramValues["$instrument:${it.index}"] = engine.paramValue(instrument, it.index)
        }
    }

    private fun refreshSoon(instrument: Int) = viewModelScope.launch {
        delay(80)  // the swap lands on the next audio callback
        refreshParams(instrument)
    }

    fun loadRomProgram(p: RomProgram, andSelect: Boolean = true) = viewModelScope.launch {
        status = "Loading ${p.name}…"
        val err = withContext(Dispatchers.IO) { engine.loadRomplerProgram(p.path) }
        if (err == null) {
            currentRomProgram = p
            if (andSelect) tones.indexOfFirst { (it.action as? ToneAction.Rom)?.program == p }.takeIf { it >= 0 }?.let { toneIndex = it }
            status = ""
            if (andSelect) select(engine.romplerIndex) else voiceChanged(immediate = false)
            refreshSoon(engine.romplerIndex)
        } else {
            status = err
        }
    }

    fun importSfzFolder(tree: Uri) = viewModelScope.launch {
        status = "Importing…"
        val added = withContext(Dispatchers.IO) { library.importFolder(tree) }
        romPrograms = withContext(Dispatchers.IO) { library.scan() }
        status = if (added.isEmpty()) "No .sfz files found in that folder" else "Imported ${added.size} program(s)"
        added.firstOrNull()?.let { loadRomProgram(it) }
    }

    fun importSample(uri: Uri, rootKey: Int = 60) = viewModelScope.launch {
        status = "Loading sample…"
        val result = withContext(Dispatchers.IO) {
            val file = library.importSample(uri) ?: return@withContext "Could not read that file"
            engine.loadUserSample(file.absolutePath, rootKey)?.let { return@withContext it }
            userSampleName = file.name
            null
        }
        status = result ?: ""
        if (result == null) {
            tones.indexOfFirst { it.action is ToneAction.UserSample }.takeIf { it >= 0 }?.let { toneIndex = it }
            select(engine.samplerIndex)
            refreshSoon(engine.samplerIndex)
        }
    }

    // ---- notes -------------------------------------------------------------

    fun noteOn(note: Int, velocity: Int) {
        engine.noteOn(note, velocity)
        markOn(note, velocity)
    }

    fun noteOff(note: Int) {
        engine.noteOff(note)
        markOff(note)
    }

    private fun markOn(note: Int, velocity: Int) {
        heldNotes[note] = velocity
        noteBars += NoteBar(note, velocity, System.nanoTime())
    }

    private fun markOff(note: Int) {
        heldNotes.remove(note)
        val now = System.nanoTime()
        noteBars.lastOrNull { it.note == note && it.endNanos == 0L }?.let { bar ->
            val i = noteBars.indexOf(bar)
            if (i >= 0) noteBars[i] = bar.copy(endNanos = now)
        }
    }

    fun expression(x: Float) { slide = x; engine.setExpression((modWheel + x).coerceIn(-1f, 1f)) }

    /** Drops piano-roll bars that have scrolled off the top. */
    fun pruneBars(olderThanNanos: Long) {
        noteBars.removeAll { it.endNanos != 0L && it.endNanos < olderThanNanos }
    }

    override fun onCleared() {
        midi.close()
        engine.stop()
        engine.close()
    }
}
