package com.iliakole.foldkeys

import android.app.Application
import android.net.Uri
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
    }

    fun value(instrument: Int, param: Int): Int =
        paramValues["$instrument:$param"] ?: instruments[instrument].params[param].init

    fun setParam(instrument: Int, param: Int, v: Int) {
        paramValues["$instrument:$param"] = v
        engine.setParam(instrument, param, v)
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
            status = ""
            if (andSelect) select(engine.romplerIndex)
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

    fun expression(x: Float) = engine.setExpression(x)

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
