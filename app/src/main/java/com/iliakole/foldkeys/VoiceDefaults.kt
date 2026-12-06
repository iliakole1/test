package com.iliakole.foldkeys

/**
 * What a voice brings with it when you pick it: its envelope and its room.
 *
 * The preset engines (FM6, PD8, E-Piano, Piano, Organ, PT-20, Pluck, Flute)
 * carry their own envelope per preset; their Attack/Release knobs only ADD
 * time on top. So picking one of those resets the knobs to zero, and the
 * preset's own shape plays. Poly8, Wave and the sample engines have absolute
 * envelopes, so those get real values here (Rompler takes them from the SFZ).
 *
 * reverb and reverbTime are the shimmer reverb's MIX and TIME (0..1023).
 */
data class VoiceDefaults(
    val attackMs: Int = 0,
    val decayMs: Int? = null,
    val sustain: Int? = null,
    val releaseMs: Int = 0,
    val reverb: Int,
    val reverbTime: Int,
)

private fun r(mix: Int, time: Int) = VoiceDefaults(reverb = mix, reverbTime = time)

private val TABLE = mapOf(
    "FM6/Bells" to r(380, 750), "FM6/Marimba" to r(220, 450), "FM6/Vibes" to r(300, 600), "FM6/Bass" to r(60, 300),
    "FM6/Brass" to r(200, 500), "FM6/Strings" to VoiceDefaults(attackMs = 120, releaseMs = 300, reverb = 360, reverbTime = 700),
    "FM6/Harpsi" to r(200, 450), "FM6/Clav" to r(120, 350),
    "PD8/Reso" to r(220, 500), "PD8/Brass" to r(200, 500), "PD8/E-Piano" to r(220, 500), "PD8/Bass" to r(60, 300),
    "PD8/Bell" to r(360, 720), "PD8/Strings" to VoiceDefaults(attackMs = 120, releaseMs = 300, reverb = 360, reverbTime = 700),
    "PD8/Pipe" to r(420, 800), "PD8/Vox" to VoiceDefaults(attackMs = 60, releaseMs = 250, reverb = 380, reverbTime = 720),
    "E-Piano/Rhodes" to r(200, 480), "E-Piano/Wurli" to r(180, 420), "E-Piano/Dyno" to r(180, 450), "E-Piano/Bark" to r(150, 400),
    "Piano/Grand" to r(200, 520), "Piano/Bright" to r(180, 480), "Piano/Mellow" to r(220, 550), "Piano/Honky" to r(150, 400), "Piano/Toy" to r(220, 450),
    "Organ/Jazz" to r(160, 450), "Organ/Rock" to r(140, 420), "Organ/Vox" to r(160, 430), "Organ/Farfisa" to r(160, 420),
    "Organ/Pipe" to r(450, 850), "Organ/Theatre" to r(380, 750),
    "PT-20/Piano" to r(160, 420), "PT-20/Organ" to r(160, 420), "PT-20/Violin" to r(260, 550), "PT-20/Flute" to r(280, 560),
    "PT-20/Horn" to r(200, 480), "PT-20/Fantasy" to r(340, 700), "PT-20/Mellow" to r(300, 600),
    "Pluck/Banjo" to r(120, 380), "Pluck/Guitar" to r(180, 450), "Pluck/Ukulele" to r(150, 400), "Pluck/Mandolin" to r(160, 420),
    "Pluck/Harp" to r(330, 700), "Pluck/Koto" to r(280, 620),
    "Flute/Flute" to r(300, 600), "Flute/Ocarina" to r(300, 620), "Flute/Pan flute" to r(340, 680), "Flute/Recorder" to r(260, 550), "Flute/Piccolo" to r(280, 580),
    "Poly8" to VoiceDefaults(5, 600, 70, 350, 220, 550),
    "Wave" to VoiceDefaults(20, 800, 60, 500, 280, 620),
    "Sampler" to VoiceDefaults(2, 2000, 100, 250, 200, 500),
)

private val DEFAULT = r(220, 520)

/** Defaults for an instrument + preset ("FM6", "Bells"), or a plain instrument. */
fun voiceDefaults(instrument: String, preset: String? = null): VoiceDefaults =
    TABLE[if (preset != null) "$instrument/$preset" else instrument] ?: TABLE[instrument] ?: DEFAULT
