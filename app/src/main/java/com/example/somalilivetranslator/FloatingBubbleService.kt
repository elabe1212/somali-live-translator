package com.example.somalilivetranslator

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

class FloatingBubbleService : Service() {

    private lateinit var windowManager: WindowManager
    private var bubble: TextView? = null
    private var subtitle: TextView? = null

    private val handler = Handler(Looper.getMainLooper())
    private val hideSubtitle = Runnable { subtitle?.visibility = View.GONE }

    private var paused = false

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        if (bubble == null) {
            showBubble()
            showSubtitleOverlay()

            // Receive translated text from AudioCaptureService.
            SubtitleBus.listener = { english, somali ->
                handler.post { showSubtitle(english, somali) }
            }
        }

        return START_STICKY
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun showBubble() {

        windowManager =
            getSystemService(WINDOW_SERVICE) as WindowManager

        val view = TextView(this).apply {

            text = "SO"
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(8, 127, 114))
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(20, 18, 20, 18)

            setOnClickListener {

                if (paused) {

                    val resumeIntent = Intent(
                        this@FloatingBubbleService,
                        AudioCaptureService::class.java
                    ).setAction(AudioCaptureService.ACTION_RESUME)

                    startService(resumeIntent)

                    paused = false
                    text = "SO"
                    setBackgroundColor(Color.rgb(8, 127, 114))

                } else {

                    val pauseIntent = Intent(
                        this@FloatingBubbleService,
                        AudioCaptureService::class.java
                    ).setAction(AudioCaptureService.ACTION_PAUSE)

                    startService(pauseIntent)

                    paused = true
                    text = "PAUSE"
                    setBackgroundColor(Color.rgb(190, 120, 20))
                }
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {

            gravity = Gravity.TOP or Gravity.END
            x = 24
            y = 220
        }

        windowManager.addView(view, params)
        bubble = view
    }

    // Subtitle bar at the bottom of the screen. NOT_TOUCHABLE means taps pass
    // straight through to the video app underneath.
    private fun showSubtitleOverlay() {

        val screenWidth = resources.displayMetrics.widthPixels

        val view = TextView(this).apply {

            setTextColor(Color.WHITE)
            textSize = 18f
            setBackgroundColor(Color.argb(200, 0, 0, 0))
            gravity = Gravity.CENTER
            setPadding(24, 16, 24, 16)
            maxWidth = (screenWidth * 0.92).toInt()
            visibility = View.GONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {

            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 160
        }

        windowManager.addView(view, params)
        subtitle = view
    }

    private fun showSubtitle(english: String, somali: String) {

        val view = subtitle ?: return

        view.text = if (english.isBlank()) {
            somali
        } else {
            "$somali\n($english)"
        }
        view.visibility = View.VISIBLE

        handler.removeCallbacks(hideSubtitle)
        handler.postDelayed(hideSubtitle, 7000)
    }

    override fun onDestroy() {

        SubtitleBus.listener = null
        handler.removeCallbacksAndMessages(null)

        bubble?.let { windowManager.removeView(it) }
        subtitle?.let { windowManager.removeView(it) }

        bubble = null
        subtitle = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
