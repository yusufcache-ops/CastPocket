package com.castpocket.app.stream

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * Sohbet kutusu: Eggarcade'in "sohbet katmanı" sayfasını ekranın üstünde,
 * saydam bir pencerede gösterir. Ekran yakalandığı için yayında da görünür.
 * Parmakla sürüklenir, konumu hatırlanır.
 */
class ChatOverlay(
    private val context: Context,
    private val key: String = "chat",       // konum kaydı için ad
    private val aspect: Float = 1.6f,        // yükseklik / genişlik
    private val defaultYDp: Int = 320
) {

    private val wm = context.getSystemService(WindowManager::class.java)
    private var root: FrameLayout? = null
    private var web: WebView? = null
    private var shownUrl: String? = null
    private var shownSize = 0

    /** Dokunuşları WebView'a vermeden pencereyi sürüklemek için. */
    private class DragFrame(context: Context) : FrameLayout(context) {
        override fun onInterceptTouchEvent(ev: MotionEvent?) = true
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun show(url: String, widthDp: Int) {
        if (root != null && shownUrl == url && shownSize == widthDp) return
        hide()
        val d = context.resources.displayMetrics.density
        val w = (widthDp * d).toInt()
        val h = (widthDp * aspect * d).toInt()
        val prefs = context.getSharedPreferences("scene", Context.MODE_PRIVATE)

        val webView = WebView(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            loadUrl(url)
        }
        val frame = DragFrame(context).apply { addView(webView, FrameLayout.LayoutParams(w, h)) }
        val lp = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("${key}_x", (16 * d).toInt())
            y = prefs.getInt("${key}_y", (defaultYDp * d).toInt())
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        frame.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = startX + (e.rawX - downX).toInt()
                    lp.y = startY + (e.rawY - downY).toInt()
                    wm.updateViewLayout(v, lp)
                }
                MotionEvent.ACTION_UP -> prefs.edit().putInt("${key}_x", lp.x).putInt("${key}_y", lp.y).apply()
            }
            true
        }
        wm.addView(frame, lp)
        root = frame
        web = webView
        shownUrl = url
        shownSize = widthDp
    }

    fun hide() {
        root?.let { runCatching { wm.removeView(it) } }
        web?.destroy()
        root = null
        web = null
        shownUrl = null
    }
}
