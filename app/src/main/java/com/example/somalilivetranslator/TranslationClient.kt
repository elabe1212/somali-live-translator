package com.example.somalilivetranslator

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Gemini version. Blocking calls: use from a background thread only. */
class TranslationClient(private val apiKey: String) {

    companion object {
        private const val MODEL = "gemini-3.5-flash-lite"
        private const val URL_TEXT =
            "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"
    }

    private var lastEnglish = ""
    private var lastSomali = ""

    /** One request returns both English and Somali; Somali is saved for the next call. */
    fun recognizeEnglish(pcm: ShortArray): String {
        val audio = JSONObject().put(
            "inlineData", JSONObject()
                .put("mimeType", "audio/wav")
                .put("data", Base64.encodeToString(toWav(pcm), Base64.NO_WRAP))
        )
        val prompt = JSONObject().put(
            "text",
            "Transcribe the English speech and translate it into Somali. " +
                "Reply only with JSON: {\"english\":\"...\",\"somali\":\"...\"}. " +
                "If there is no clear speech, use empty strings."
        )
        val result = JSONObject(generate(JSONArray().put(prompt).put(audio), true))
        lastEnglish = result.optString("english").trim()
        lastSomali = result.optString("somali").trim()
        return lastEnglish
    }

    fun translateToSomali(english: String): String {
        if (english == lastEnglish && lastSomali.isNotEmpty()) return lastSomali
        val prompt = JSONObject().put(
            "text", "Translate into Somali. Reply with the translation only:\n$english"
        )
        return generate(JSONArray().put(prompt), false)
    }

    private fun toWav(pcm: ShortArray): ByteArray {
        val dataSize = pcm.size * 2
        val b = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        b.putInt(16000).putInt(32000).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(dataSize)
        pcm.forEach { b.putShort(it) }
        return b.array()
    }

    private fun generate(parts: JSONArray, wantJson: Boolean): String {
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
        if (wantJson) {
            body.put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        }

        val conn = URL(URL_TEXT).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("x-goog-api-key", apiKey)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IOException("HTTP $code: ${text.take(200)}")

            val out = JSONObject(text)
                .getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            val answer = StringBuilder()
            for (i in 0 until out.length()) {
                val part = out.getJSONObject(i)
                if (!part.optBoolean("thought")) answer.append(part.optString("text"))
            }
            return answer.toString().trim()
        } finally {
            conn.disconnect()
        }
    }
}
