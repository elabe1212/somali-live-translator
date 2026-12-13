package com.example.somalilivetranslator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class AudioCaptureService : Service() {

    companion object {
        const val ACTION_START = "translator.START"
        const val ACTION_STOP = "translator.STOP"
        const val ACTION_PAUSE = "translator.PAUSE"
        const val ACTION_RESUME = "translator.RESUME"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        private const val CHANNEL_ID = "translator_capture"
        private const val NOTIFICATION_ID = 701
        private const val TAG = "SomaliTranslator"
    }

    private var projection: MediaProjection? = null
    private var recorder: AudioRecord? = null
    private var captureThread: Thread? = null

    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)

    private val client = TranslationClient(ApiConfig.GOOGLE_API_KEY)

    // One worker keeps phrases in order. If the network is slow and more than
    // 5 phrases queue up, the oldest are dropped so subtitles stay current.
    private val worker = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(5),
        ThreadPoolExecutor.DiscardOldestPolicy()
    )

    @Volatile
    private var lastErrorAt = 0L

    // FIX: if the user revokes screen sharing from the system UI, shut down cleanly.
    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system")
            stopCapture()
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        when (intent?.action) {

            ACTION_START -> {
                val resultCode =
                    intent.getIntExtra(EXTRA_RESULT_CODE, 0)

                val data = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(
                        EXTRA_RESULT_DATA,
                        Intent::class.java
                    )
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (data != null) {
                    startCapture(resultCode, data)
                } else {
                    // We were started with startForegroundService(), so we must not
                    // just return without calling startForeground().
                    stopSelf()
                }
            }

            ACTION_PAUSE -> {
                if (running.get()) {
                    paused.set(true)
                    Log.i(TAG, "Audio capture paused")
                }
            }

            ACTION_RESUME -> {
                if (running.get()) {
                    paused.set(false)
                    Log.i(TAG, "Audio capture resumed")
                }
            }

            ACTION_STOP -> {
                stopCapture()
            }
        }

        return START_NOT_STICKY
    }

    private fun startCapture(resultCode: Int, data: Intent) {

        if (running.get()) return

        try {
            createNotificationChannel()

            // FIX: declare the foreground service types explicitly, and keep this
            // inside the try block so a SecurityException is caught and logged.
            // Order matters: startForeground() must run BEFORE getMediaProjection().
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            }

            val manager = getSystemService(
                Context.MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager

            val mp = manager.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("MediaProjection was null")
            mp.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
            projection = mp

            val config =
                AudioPlaybackCaptureConfiguration.Builder(mp)
                    .addMatchingUsage(
                        android.media.AudioAttributes.USAGE_MEDIA
                    )
                    .addMatchingUsage(
                        android.media.AudioAttributes.USAGE_GAME
                    )
                    .addMatchingUsage(
                        android.media.AudioAttributes.USAGE_UNKNOWN
                    )
                    .build()

            val sampleRate = 16000

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()

            val minBuffer = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            val rec = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(
                    maxOf(minBuffer, sampleRate)
                )
                .setAudioPlaybackCaptureConfig(config)
                .build()
            recorder = rec

            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException(
                    "Audio capture could not be initialized"
                )
            }

            paused.set(false)
            running.set(true)

            rec.startRecording()

            captureThread = thread(name = "AudioCapture") {
                captureLoop(rec)
            }

            Log.i(TAG, "Audio capture started")

        } catch (e: Exception) {

            Log.e(TAG, "Capture failed", e)
            stopCapture()
        }
    }

    private fun captureLoop(rec: AudioRecord) {

        val buffer = ShortArray(2048)
        val segmenter = PhraseSegmenter { phrase -> submit(phrase) }

        while (running.get()) {

            if (paused.get()) {
                try {
                    Thread.sleep(100)
                } catch (_: InterruptedException) {
                    break
                }
                continue
            }

            val count = rec.read(buffer, 0, buffer.size)

            when {
                // FIX: a negative value is an error code (e.g. ERROR_DEAD_OBJECT).
                // The old loop retried forever at full speed.
                count < 0 -> {
                    Log.e(TAG, "AudioRecord.read error: $count")
                    break
                }

                count == 0 -> {
                    try {
                        Thread.sleep(10)
                    } catch (_: InterruptedException) {
                        break
                    }
                }

                else -> segmenter.feed(buffer, count)
            }
        }

        Log.i(TAG, "Audio capture loop ended")
    }

    // Runs on the worker thread, never on the audio thread, so a slow network
    // can't make the recorder drop audio.
    private fun submit(pcm: ShortArray) {

        worker.execute {
            try {
                val result = client.translateSpeech(pcm) ?: return@execute
                if (result.english.isBlank() && result.somali.isBlank()) {
                    return@execute
                }

                Log.i(TAG, "EN: ${result.english} | SO: ${result.somali}")

                SubtitleBus.publish(result.english, result.somali)

            } catch (e: Exception) {

                Log.e(TAG, "Recognize/translate failed", e)

                // Show errors on screen (at most one per 10 s) so setup
                // problems such as a wrong API key are visible without logcat.
                val now = System.currentTimeMillis()
                if (now - lastErrorAt > 10_000) {
                    lastErrorAt = now
                    SubtitleBus.publish("", "Error: ${e.message}")
                }
            }
        }
    }

    private fun stopCapture() {

        running.set(false)
        worker.queue.clear()
        paused.set(false)

        // FIX: stop the recorder first (this unblocks read()), wait for the
        // capture thread to finish, and only then release the recorder.
        try {
            recorder?.stop()
        } catch (_: Exception) {
        }

        val t = captureThread
        captureThread = null
        if (t != null && t !== Thread.currentThread()) {
            try {
                t.join(500)
            } catch (_: InterruptedException) {
            }
        }

        recorder?.release()
        recorder = null

        // Unregister first so stop() doesn't call back into stopCapture().
        val mp = projection
        projection = null
        if (mp != null) {
            try {
                mp.unregisterCallback(projectionCallback)
                mp.stop()
            } catch (_: Exception) {
            }
        }

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()

        Log.i(TAG, "Audio capture stopped")
    }

    private fun createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= 26) {

            val channel = NotificationChannel(
                CHANNEL_ID,
                "Live translation",
                NotificationManager.IMPORTANCE_LOW
            )

            getSystemService(
                NotificationManager::class.java
            ).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or
                PendingIntent.FLAG_UPDATE_CURRENT
        )

        return if (Build.VERSION.SDK_INT >= 26) {

            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Somali Live Translator")
                .setContentText("Audio capture session active")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(openApp)
                .setOngoing(true)
                .build()

        } else {

            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Somali Live Translator")
                .setContentText("Audio capture session active")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .build()
        }
    }

    override fun onDestroy() {

        if (running.get()) {
            stopCapture()
        }

        worker.shutdownNow()

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
