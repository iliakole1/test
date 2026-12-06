package com.iliakole.foldkeys.audio

import android.content.res.AssetManager

/** One parameter as the native side describes it (see ParamInfo.h). */
data class ParamSpec(
    val index: Int,
    val id: String,
    val label: String,
    val min: Int,
    val max: Int,
    val init: Int,
    val type: String,
    /** Display names for "strings" parameters, when the engine provides them. */
    val options: List<String> = emptyList(),
) {
    companion object {
        fun parse(index: Int, s: String): ParamSpec {
            val p = s.split('|')
            return ParamSpec(index, p[0], p[1], p[2].toInt(), p[3].toInt(), p[4].toInt(), p[5])
        }
    }
}

data class InstrumentSpec(
    val index: Int,
    val name: String,
    val family: String,
    val params: List<ParamSpec>,
    val presetParam: Int,
    val presets: List<String>,
)

/**
 * Kotlin face of the C++ engine (app/src/main/cpp). Every call is cheap and
 * non-blocking except the two load* functions, which decode files and belong
 * on a background dispatcher. Note and parameter calls are safe from any
 * thread: the native side queues them for the audio thread.
 */
class NativeEngine(assets: AssetManager) : AutoCloseable {
    private var handle: Long = nativeCreate(assets)

    fun start(): Boolean = nativeStart(handle)
    fun stop() = nativeStop(handle)
    val latencyMs: Double get() = nativeLatencyMs(handle)

    val instruments: List<InstrumentSpec> by lazy {
        (0 until nativeInstrumentCount(handle)).map { i ->
            InstrumentSpec(
                index = i,
                name = nativeInstrumentName(handle, i),
                family = nativeInstrumentFamily(handle, i),
                params = (0 until nativeParamCount(handle, i)).map { p ->
                    ParamSpec.parse(p, nativeParamInfo(handle, i, p))
                },
                presetParam = nativePresetParam(handle, i),
                presets = nativePresetNames(handle, i).toList(),
            )
        }
    }
    val romplerIndex: Int get() = nativeRomplerIndex(handle)
    val samplerIndex: Int get() = nativeSamplerIndex(handle)

    val fxParams: List<ParamSpec> by lazy {
        (0 until nativeFxParamCount(handle)).map { ParamSpec.parse(it, nativeFxParamInfo(handle, it)) }
    }

    /** The Casio-style rhythm section: style, tempo, accompaniment, volumes. */
    val rhythmParams: List<ParamSpec> by lazy {
        (0 until nativeRhythmParamCount(handle)).map {
            ParamSpec.parse(it, nativeRhythmParamInfo(handle, it))
                .copy(options = nativeRhythmOptions(handle, it).toList())
        }
    }
    fun rhythmParamValue(param: Int): Int = nativeRhythmParamValue(handle, param)
    fun setRhythmParam(param: Int, value: Int) = nativeSetRhythmParam(handle, param, value)
    fun rhythmStartStop() = nativeRhythmCommand(handle, 0)
    fun rhythmFill() = nativeRhythmCommand(handle, 1)
    /** [playing, armed, step, stepsPerBar, stepsPerBeat] */
    fun rhythmState(): IntArray = nativeRhythmState(handle)
    val chordName: String get() = nativeChordName(handle)

    /** Sequencer: commands are Sequencer::Command values (see Sequencer.h). */
    fun seqCommand(cmd: Int, value: Int = 0) = nativeSeqCommand(handle, cmd, value)
    fun seqAddNote(start: Int, note: Int, length: Int, velocity: Int) = nativeSeqAddNote(handle, start, note, length, velocity)
    fun seqRemoveNote(start: Int, note: Int) = nativeSeqRemoveNote(handle, start, note)
    fun seqState(): IntArray = nativeSeqState(handle)
    /** Snapshot the current voice for notes recorded from now on. Returns its slot. */
    fun capturePart(): Int = nativeCapturePart(handle)

    fun paramValue(instrument: Int, param: Int): Int = nativeParamValue(handle, instrument, param)
    fun fxParamValue(param: Int): Int = nativeFxParamValue(handle, param)

    fun selectInstrument(i: Int) = nativeSelectInstrument(handle, i)
    fun setParam(instrument: Int, param: Int, value: Int) = nativeSetParam(handle, instrument, param, value)
    fun setFxParam(param: Int, value: Int) = nativeSetFxParam(handle, param, value)
    fun noteOn(note: Int, velocity: Int) = nativeNoteOn(handle, note, velocity)
    fun noteOff(note: Int) = nativeNoteOff(handle, note)
    fun allNotesOff() = nativeAllNotesOff(handle)
    fun setExpression(x: Float) = nativeSetExpression(handle, x)
    fun setBend(semitones: Float) = nativeSetBend(handle, semitones)
    fun setMasterGain(gain: Float) = nativeSetMasterGain(handle, gain)
    val activeVoices: Int get() = nativeActiveVoices(handle)

    /** Blocking. Returns null on success, else an error message. */
    fun loadRomplerProgram(sfzPath: String): String? = nativeLoadRomplerProgram(handle, sfzPath)
    fun loadUserSample(wavPath: String, rootKey: Int): String? = nativeLoadUserSample(handle, wavPath, rootKey)
    fun collectGarbage() = nativeCollectGarbage(handle)

    override fun close() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    private external fun nativeCreate(assets: AssetManager): Long
    private external fun nativeDestroy(h: Long)
    private external fun nativeStart(h: Long): Boolean
    private external fun nativeStop(h: Long)
    private external fun nativeLatencyMs(h: Long): Double
    private external fun nativeInstrumentCount(h: Long): Int
    private external fun nativeInstrumentName(h: Long, i: Int): String
    private external fun nativeInstrumentFamily(h: Long, i: Int): String
    private external fun nativeParamCount(h: Long, i: Int): Int
    private external fun nativeParamInfo(h: Long, i: Int, p: Int): String
    private external fun nativeParamValue(h: Long, i: Int, p: Int): Int
    private external fun nativePresetParam(h: Long, i: Int): Int
    private external fun nativePresetNames(h: Long, i: Int): Array<String>
    private external fun nativeRomplerIndex(h: Long): Int
    private external fun nativeSamplerIndex(h: Long): Int
    private external fun nativeFxParamCount(h: Long): Int
    private external fun nativeFxParamInfo(h: Long, p: Int): String
    private external fun nativeFxParamValue(h: Long, p: Int): Int
    private external fun nativeSetFxParam(h: Long, p: Int, v: Int)
    private external fun nativeSelectInstrument(h: Long, i: Int)
    private external fun nativeSetParam(h: Long, i: Int, p: Int, v: Int)
    private external fun nativeNoteOn(h: Long, note: Int, vel: Int)
    private external fun nativeNoteOff(h: Long, note: Int)
    private external fun nativeAllNotesOff(h: Long)
    private external fun nativeSetExpression(h: Long, x: Float)
    private external fun nativeSetBend(h: Long, s: Float)
    private external fun nativeSetMasterGain(h: Long, g: Float)
    private external fun nativeActiveVoices(h: Long): Int
    private external fun nativeRhythmParamCount(h: Long): Int
    private external fun nativeRhythmParamInfo(h: Long, p: Int): String
    private external fun nativeRhythmParamValue(h: Long, p: Int): Int
    private external fun nativeRhythmOptions(h: Long, p: Int): Array<String>
    private external fun nativeSetRhythmParam(h: Long, p: Int, v: Int)
    private external fun nativeRhythmCommand(h: Long, c: Int)
    private external fun nativeRhythmState(h: Long): IntArray
    private external fun nativeChordName(h: Long): String
    private external fun nativeSeqCommand(h: Long, cmd: Int, value: Int)
    private external fun nativeSeqAddNote(h: Long, start: Int, note: Int, len: Int, vel: Int)
    private external fun nativeSeqRemoveNote(h: Long, start: Int, note: Int)
    private external fun nativeSeqState(h: Long): IntArray
    private external fun nativeCapturePart(h: Long): Int
    private external fun nativeLoadRomplerProgram(h: Long, path: String): String?
    private external fun nativeLoadUserSample(h: Long, path: String, root: Int): String?
    private external fun nativeCollectGarbage(h: Long)

    companion object {
        init {
            System.loadLibrary("foldkeys")
        }
    }
}
