package com.example.somalilivetranslator

import android.text.Html
import android.util.Base64
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Two blocking calls. Always call them from a background thread.
 *
 * Uses only classes built into Android (HttpURLConnection, org.json), so no
 * new Gradle dependencies are needed.
 */
class TranslationClient(private val apiKey: String) {

    companion object {
        private const val SPEECH_URL =
            "https://speech.googleapis.com/v1/speech:recognize"
        private const val TRANSLATE_URL =
            "https://translation.googleapis.com/language/translate/v2"
    }

    /** English speech (16 kHz mono PCM16) to English text. Returns "" if nothing was recognized. */
    fun recognizeEnglish(pcm: ShortArray): String {

        val bytes = ByteBuffer.allocate(pcm.size * 2)
            .order(ByteOrder.LITTLE_ENDIAN)
            .also { buf -> pcm.forEach { buf.putShort(it) } }
            .array()

        val body = JSONObject()
            .put(
                "config", JSONObject()
                    .put("encoding", "LINEAR16")
                    .put("sampleRateHertz", 16000)
                    .put("languageCode", "en-US")
            )
            .put(
                "audio", JSONObject()
                    .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
            )
            .toString()

        val response = JSONObject(post(SPEECH_URL, body))
        val results = response.optJSONArray("results") ?: return ""

        val text = StringBuilder()
        for (i in 0 until results.length()) {
            val alternatives = results.getJSONObject(i).optJSONArray("alternatives")
            if (alternatives != null && alternatives.length() > 0) {
                text.append(alternatives.getJSONObject(0).optString("transcript")).append(' ')
            }
        }
        return text.toString().trim()
    }

    /** English text to Somali text. */
    fun translateToSomali(english: String): String {

        val body = JSONObject()
            .put("q", english)
            .put("source", "en")
            .put("target", "so")
            .put("format", "text")
            .toString()

        val response = JSONObject(post(TRANSLATE_URL, body))
        val translated = response
            .getJSONObject("data")
            .getJSONArray("translations")
            .getJSONObject(0)
            .getString("translatedText")

        // The API can return HTML entities such as &#39; even in text mode.
        return Html.fromHtml(translated, Html.FROM_HTML_MODE_LEGACY).toString()
    }

    private fun post(url: String, json: String): String {

        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            // Key goes in a header, not in the URL, so it can't leak into logs.
            conn.setRequestProperty("x-goog-api-key", apiKey)

            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""

            if (code !in 200..299) {
                val message = try {
                    JSONObject(text).getJSONObject("error").getString("message")
                } catch (_: Exception) {
                    text.take(200)
                }
                throw IOException("HTTP $code: $message")
            }
            return text

        } finally {
            conn.disconnect()
        }
    }
}
