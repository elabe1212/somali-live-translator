package com.example.somalilivetranslator

import android.util.Log

/**
 * Turns the continuous 16 kHz mono audio stream into phrases.
 *
 * A phrase starts when the volume (RMS) goes above SPEECH_RMS and ends after
 * SILENCE_FRAMES_TO_END quiet frames, or after MAX_FRAMES so that nonstop
 * audio (music, long sentences) still produces output.
 *
 * One frame = 2048 samples = 128 ms at 16 kHz.
 *
 * Tune SPEECH_RMS by watching logcat (tag SomaliTranslator, "rms=" lines):
 * set it a bit above the RMS you see during silence.
 */
class PhraseSegmenter(private val onPhrase: (ShortArray) -> Unit) {

    companion object {
        private const val TAG = "SomaliTranslator"

        const val SPEECH_RMS = 400.0
        const val SILENCE_FRAMES_TO_END = 4   // about 0.5 s of quiet ends a phrase
        const val MIN_SPEECH_FRAMES = 3       // ignore blips shorter than about 0.4 s
        const val MAX_FRAMES = 39             // force a cut at about 5 s
        const val PREROLL_FRAMES = 2          // keep a little audio before speech starts
    }

    private val preRoll = ArrayDeque<ShortArray>()
    private val phrase = ArrayList<ShortArray>()

    private var speaking = false
    private var silentFrames = 0
    private var speechFrames = 0

    fun feed(buffer: ShortArray, count: Int) {

        val frame = buffer.copyOf(count)
        val level = rms(frame)
        val loud = level > SPEECH_RMS

        Log.v(TAG, "rms=${level.toInt()}")

        if (!speaking) {
            if (loud) {
                speaking = true
                silentFrames = 0
                speechFrames = 1
                phrase.addAll(preRoll)
                preRoll.clear()
                phrase.add(frame)
            } else {
                preRoll.addLast(frame)
                while (preRoll.size > PREROLL_FRAMES) {
                    preRoll.removeFirst()
                }
            }
            return
        }

        phrase.add(frame)

        if (loud) {
            silentFrames = 0
            speechFrames++
        } else {
            silentFrames++
        }

        if (silentFrames >= SILENCE_FRAMES_TO_END || phrase.size >= MAX_FRAMES) {
            flush()
        }
    }

    private fun flush() {

        if (speechFrames >= MIN_SPEECH_FRAMES) {
            val total = phrase.sumOf { it.size }
            val out = ShortArray(total)
            var pos = 0
            for (f in phrase) {
                f.copyInto(out, pos)
                pos += f.size
            }
            onPhrase(out)
        }

        phrase.clear()
        speaking = false
        silentFrames = 0
        speechFrames = 0
    }

    private fun rms(samples: ShortArray): Double {
        if (samples.isEmpty()) return 0.0
        var energy = 0.0
        for (s in samples) {
            energy += s.toDouble() * s
        }
        return kotlin.math.sqrt(energy / samples.size)
    }
}
