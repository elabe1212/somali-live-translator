package com.example.somalilivetranslator

import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Sends one spoken phrase to the Gemini API and gets back the English transcript
 * plus the Somali translation in a single request.
 *
 * Blocking call: always run it on a background thread.
 * Uses only classes built into Android, so no new Gradle dependencies are needed.
 */
class TranslationClient(private val apiKey: String) {

    class Result(val english: String, val somali: String)

    companion object {
        // If you get "model not found" or a quota error, open
        // https://aistudio.google.com and pick a model that shows as free there,
        // then change the name below (for example a "flash-lite" model).
        const val MODEL = "gemini-3.7-flash"

        private const val BASE_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/"

        private const val PROMPT =
            "This audio is English speech from a video. " +
                "Transcribe it in English, then translate it into natural Somali " +
                "(Af-Soomaali, Latin script). " +
                "If there is no clear speech (silence, music, noise), return empty " +
                "strings for both fields. " +
                "Reply only as JSON with the keys \"english\" and \"somali\"."
    }

    fun translateSpeech(pcm: ShortArray): Result? {

        val audio = Base64.encodeToString(toWav(pcm, 16000), Base64.NO_WRAP)

        val schema = JSONObject()
            .put("type", "OBJECT")
            .put(
                "properties", JSONObject()
                    .put("english", JSONObject().put("type", "STRING"))
                    .put("somali", JSONObject().put("type", "STRING"))
            )

        val body = JSONObject()
            .put(
                "contents", org.json.JSONArray().put(
                    JSONObject().put(
                        "parts", org.json.JSONArray()
                            .put(JSONObject().put("text", PROMPT))
                            .put(
                                JSONObject().put(
                                    "inline_data", JSONObject()
                                        .put("mime_type", "audio/wav")
                                        .put("data", audio)
                                )
                            )
                    )
                )
            )
            .put(
                "generationConfig", JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("responseSchema", schema)
            )
            .toString()

        val response = JSONObject(post("$BASE_URL$MODEL:generateContent", body))

        val candidates = response.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) return null

        val parts = candidates.getJSONObject(0)
            .optJSONObject("content")
            ?.optJSONArray("parts") ?: return null

        val text = StringBuilder()
        for (i in 0 until parts.length()) {
            text.append(parts.getJSONObject(i).optString("text"))
        }

        // Defensive: strip markdown fences if the model adds them.
        val json = text.toString()
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        if (json.isEmpty()) return null

        val obj = JSONObject(json)
        return Result(
            obj.optString("english").trim(),
            obj.optString("somali").trim()
        )
    }

    /** Wraps raw 16-bit mono PCM in a WAV header so the API can read it. */
    private fun toWav(pcm: ShortArray, sampleRate: Int): ByteArray {

        val dataSize = pcm.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataSize)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)                  // PCM
            putShort(1)                  // mono
            putInt(sampleRate)
            putInt(sampleRate * 2)       // byte rate
            putShort(2)                  // block align
            putShort(16)                 // bits per sample
            put("data".toByteArray())
            putInt(dataSize)
        }.array()

        val data = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
            .also { buf -> pcm.forEach { buf.putShort(it) } }
            .array()

        return ByteArrayOutputStream().apply {
            write(header)
            write(data)
        }.toByteArray()
    }

    private fun post(url: String, json: String): String {

        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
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
