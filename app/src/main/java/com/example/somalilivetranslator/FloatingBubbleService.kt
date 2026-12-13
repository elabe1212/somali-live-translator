
package com.example.somalilivetranslator

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

class FloatingBubbleService : Service() {

    private lateinit var windowManager: WindowManager
    private var bubble: TextView? = null

    private var paused = false

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        if (bubble == null) {
            showBubble()
        }

        return START_STICKY
    }

    private fun showBubble() {

        windowManager =
            getSystemService(WINDOW_SERVICE) as WindowManager

        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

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
            type,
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

    override fun onDestroy() {

        bubble?.let {
            windowManager.removeView(it)
        }

        bubble = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
