package com.iliakole.foldkeys.keys

import kotlin.math.ceil
import kotlin.math.floor

/** Pitch-class sets for scale lock and highlighting. */
enum class Scale(val label: String, val steps: Set<Int>) {
    Chromatic("Chromatic", (0..11).toSet()),
    Major("Major", setOf(0, 2, 4, 5, 7, 9, 11)),
    Minor("Minor", setOf(0, 2, 3, 5, 7, 8, 10)),
    Dorian("Dorian", setOf(0, 2, 3, 5, 7, 9, 10)),
    Mixolydian("Mixolydian", setOf(0, 2, 4, 5, 7, 9, 10)),
    PentaMajor("Penta maj", setOf(0, 2, 4, 7, 9)),
    PentaMinor("Penta min", setOf(0, 3, 5, 7, 10)),
    Blues("Blues", setOf(0, 3, 5, 6, 7, 10)),
}

private val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

fun noteName(note: Int): String = NAMES[note.mod(12)] + (note / 12 - 1)
fun isBlackKey(note: Int): Boolean = note.mod(12) in setOf(1, 3, 6, 8, 10)

/** One key on screen, in pixels. Black keys are shorter, drawn and hit-tested on top. */
data class KeyRect(val note: Int, val left: Float, val width: Float, val black: Boolean) {
    val right: Float get() = left + width
}

/**
 * Geometry shared by the keyboard and the piano roll above it, so the two line
 * up across the hinge.
 *
 * The keyboard is a row of "slots" you look at through a window:
 *  - normal: a real piano. Slots are the white keys; black keys sit between
 *    them, narrower and shorter.
 *  - scale lock: every slot is an in-scale note at full height and equal width
 *    (no black keys), so every key is a right note.
 *
 * [start] (left edge) and [visible] (slots across the screen) are fractional:
 * dragging and pinching move and zoom smoothly.
 */
data class LaneLayout(
    val start: Float = 28f,
    val visible: Float = 15f,
    val root: Int = 0,
    val scale: Scale = Scale.Chromatic,
    val scaleLock: Boolean = false,
) {
    val piano: Boolean get() = !scaleLock

    /** Note under each slot, over the whole MIDI range. */
    val slotNotes: List<Int> by lazy {
        (0..127).filter { if (piano) !isBlackKey(it) else inScale(it) }
    }

    fun inScale(note: Int): Boolean = (note - root).mod(12) in scale.steps
    fun isRoot(note: Int): Boolean = (note - root).mod(12) == 0

    /** Every key at least partly on screen, white (or lock) keys first, then black. */
    fun keys(width: Float): List<KeyRect> {
        val slotW = width / visible
        val first = floor(start).toInt().coerceAtLeast(0)
        val last = ceil(start + visible).toInt().coerceAtMost(slotNotes.size - 1)
        val out = ArrayList<KeyRect>(64)
        for (s in first..last) out += KeyRect(slotNotes[s], (s - start) * slotW, slotW, false)
        if (piano) {
            val blackW = slotW * 0.62f
            for (s in first..last) {
                val n = slotNotes[s]
                if (n + 1 <= 127 && isBlackKey(n + 1)) {
                    out += KeyRect(n + 1, (s + 1 - start) * slotW - blackW / 2f, blackW, true)
                }
            }
        }
        return out.filter { it.right > 0f && it.left < width }
    }

    /** Visible notes in pitch order. */
    fun notes(width: Float): List<Int> = keys(width).map { it.note }.sorted()

    /** The note under a finger. Black keys win in their top part. */
    fun keyAt(x: Float, y: Float, width: Float, height: Float): KeyRect? {
        val ks = keys(width)
        if (piano && y < height * BLACK_LENGTH) {
            ks.firstOrNull { it.black && x >= it.left && x < it.right }?.let { return it }
        }
        return ks.firstOrNull { !it.black && x >= it.left && x < it.right }
    }

    /** Fraction of the width taken by keys below `split` (the chord zone). */
    fun zoneFraction(split: Int, width: Float): Float {
        val edge = keys(width).filter { !it.black && it.note < split }.maxOfOrNull { it.right } ?: 0f
        return (edge / width).coerceIn(0f, 1f)
    }

    fun lowestNote(width: Float): Int = keys(width).filter { !it.black }.minOfOrNull { it.note } ?: 0

    private val maxStart: Float get() = (slotNotes.size - visible).coerceAtLeast(0f)

    /** Move by slots (positive = higher notes). */
    fun shifted(slots: Float): LaneLayout = copy(start = (start + slots).coerceIn(0f, maxStart))

    /** Zoom around a point given as a fraction of the width (0 = left edge). */
    fun zoomed(factor: Float, focus: Float): LaneLayout {
        val v = (visible / factor).coerceIn(MIN_VISIBLE, MAX_VISIBLE)
        val anchor = start + focus * visible
        val s = (anchor - focus * v).coerceIn(0f, (slotNotes.size - v).coerceAtLeast(0f))
        return copy(start = s, visible = v)
    }

    /** One octave up/down, snapped so the left edge lands on a C (or the root, under lock). */
    fun octave(delta: Int): LaneLayout {
        val perOctave = if (piano) 7 else scale.steps.size
        val anchorNote = if (piano) 0 else root
        val snapped = slotNotes.indices.filter { (slotNotes[it] - anchorNote).mod(12) == 0 }
        val cur = snapped.minByOrNull { kotlin.math.abs(it - start) } ?: start.toInt()
        return copy(start = (cur + delta * perOctave).toFloat().coerceIn(0f, maxStart))
    }

    /** Switch lock on/off while keeping roughly the same notes on screen. */
    fun withScaleLock(lock: Boolean): LaneLayout {
        if (lock == scaleLock) return this
        val lowNote = slotNotes.getOrElse(start.toInt()) { 60 }
        val next = copy(scaleLock = lock)
        val s = next.slotNotes.indexOfFirst { it >= lowNote }.coerceAtLeast(0)
        val v = if (lock) visible * (scale.steps.size / 7f) else visible * (7f / scale.steps.size)
        return next.copy(start = s.toFloat(), visible = v.coerceIn(MIN_VISIBLE, MAX_VISIBLE))
    }

    companion object {
        const val BLACK_LENGTH = 0.62f
        const val MIN_VISIBLE = 5f
        const val MAX_VISIBLE = 40f
    }
}
