
package com.example.somalilivetranslator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Log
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

    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)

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

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        try {

            val manager = getSystemService(
                Context.MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager

            projection = manager.getMediaProjection(resultCode, data)

            val config =
                AudioPlaybackCaptureConfiguration.Builder(projection!!)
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

            recorder = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(
                    maxOf(minBuffer, sampleRate)
                )
                .setAudioPlaybackCaptureConfig(config)
                .build()

            if (recorder?.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException(
                    "Audio capture could not be initialized"
                )
            }

            paused.set(false)
            running.set(true)

            recorder?.startRecording()

            thread(name = "AudioCapture") {
                captureLoop()
            }

            Log.i(TAG, "Audio capture started")

        } catch (e: Exception) {

            Log.e(TAG, "Capture failed", e)
            stopCapture()
        }
    }

    private fun captureLoop() {

        val buffer = ShortArray(2048)

        while (running.get()) {

            if (paused.get()) {
                try {
                    Thread.sleep(100)
                } catch (_: InterruptedException) {
                    break
                }
                continue
            }

            val count = recorder?.read(
                buffer,
                0,
                buffer.size
            ) ?: break

            if (count > 0) {

                // Audio is measured locally for testing.
                // AI speech recognition and translation
                // have not yet been connected.

                var energy = 0.0

                for (i in 0 until count) {
                    energy += buffer[i].toDouble() * buffer[i]
                }

                val rms = kotlin.math.sqrt(energy / count)

                Log.v(TAG, "Audio captured; RMS=$rms")
            }
        }

        Log.i(TAG, "Audio capture loop ended")
    }

    private fun stopCapture() {

        running.set(false)
        paused.set(false)

        try {
            recorder?.stop()
        } catch (_: Exception) {
        }

        recorder?.release()
        recorder = null

        projection?.stop()
        projection = null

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

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
