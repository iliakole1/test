package com.iliakole.foldkeys.keys

/** Pitch-class sets for scale lock and lane highlighting. */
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

/**
 * The shared geometry of the playing surface and the piano roll above it.
 * Both draw from the same instance, which is what makes the lanes line up
 * across the hinge in Flex mode.
 *
 * With [scaleLock] on, out-of-scale notes get no lane at all, so every lane is
 * a right note (Linnstrument / Launchpad style). Off, every semitone is a lane
 * and the scale is only drawn as a highlight.
 */
data class LaneLayout(
    val lowNote: Int = 48,
    val laneCount: Int = 25,
    val root: Int = 0,
    val scale: Scale = Scale.Chromatic,
    val scaleLock: Boolean = false,
) {
    val notes: List<Int> by lazy {
        val out = ArrayList<Int>(laneCount)
        var n = lowNote
        while (out.size < laneCount && n <= 127) {
            if (!scaleLock || inScale(n)) out += n
            n++
        }
        out
    }

    fun inScale(note: Int): Boolean = (note - root).mod(12) in scale.steps
    fun isRoot(note: Int): Boolean = (note - root).mod(12) == 0

    fun laneAt(x: Float, width: Float): Int =
        (x / width * notes.size).toInt().coerceIn(0, notes.size - 1)

    fun noteAt(x: Float, width: Float): Int = notes[laneAt(x, width)]

    /** Left edge and width of a note's lane, or null if it has no lane. */
    fun laneBounds(note: Int, width: Float): Pair<Float, Float>? {
        val i = notes.indexOf(note)
        if (i < 0) return null
        val w = width / notes.size
        return i * w to w
    }

    /** Shift by whole lanes, keeping the window inside MIDI range. */
    fun shifted(lanes: Int): LaneLayout {
        if (lanes == 0) return this
        var n = lowNote
        var left = kotlin.math.abs(lanes)
        val step = if (lanes > 0) 1 else -1
        while (left > 0) {
            n += step
            if (!scaleLock || inScale(n)) left--
        }
        return copy(lowNote = n.coerceIn(0, 127 - laneCount))
    }

    fun octave(delta: Int): LaneLayout = copy(lowNote = (lowNote + 12 * delta).coerceIn(0, 127 - laneCount))
}
