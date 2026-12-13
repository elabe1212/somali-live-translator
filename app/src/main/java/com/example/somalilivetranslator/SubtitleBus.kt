package com.example.somalilivetranslator

/**
 * Tiny in-process channel: AudioCaptureService publishes, FloatingBubbleService shows.
 * Both services run in the same process, so a plain object is enough.
 */
object SubtitleBus {

    @Volatile
    var listener: ((english: String, somali: String) -> Unit)? = null

    fun publish(english: String, somali: String) {
        listener?.invoke(english, somali)
    }
}
