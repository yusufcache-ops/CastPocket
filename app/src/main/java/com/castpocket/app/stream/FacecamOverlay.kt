package com.castpocket.app.stream

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/**
 * Yüz kamerası: ekranın üstünde duran, sürüklenebilen yuvarlak ön kamera penceresi.
 * Ekran yakalandığı için pencere yayında da görünür.
 */
class FacecamOverlay(private val context: Context) : LifecycleOwner {

    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry

    private val wm = context.getSystemService(WindowManager::class.java)
    private var root: FrameLayout? = null
    private var provider: ProcessCameraProvider? = null

    val isShowing: Boolean get() = root != null

    @SuppressLint("ClickableViewAccessibility")
    fun show(sizeDp: Int) {
        if (root != null) return
        val density = context.resources.displayMetrics.density
        val size = (sizeDp * density).toInt()
        val prefs = context.getSharedPreferences("scene", Context.MODE_PRIVATE)

        val preview = PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE // pencere içinde TextureView daha güvenli
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        val frame = FrameLayout(context).apply {
            addView(preview, FrameLayout.LayoutParams(size, size))
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) { outline.setOval(0, 0, view.width, view.height) }
            }
            clipToOutline = true
            elevation = 8 * density
        }
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("facecam_x", (16 * density).toInt())
            y = prefs.getInt("facecam_y", (120 * density).toInt())
        }
        // Parmakla sürükle; bırakınca konumu hatırla.
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        frame.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = startX + (e.rawX - downX).toInt()
                    lp.y = startY + (e.rawY - downY).toInt()
                    wm.updateViewLayout(v, lp)
                }
                MotionEvent.ACTION_UP -> prefs.edit().putInt("facecam_x", lp.x).putInt("facecam_y", lp.y).apply()
            }
            true
        }
        wm.addView(frame, lp)
        root = frame
        registry.currentState = Lifecycle.State.STARTED

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val p = future.get()
            provider = p
            if (root == null) return@addListener
            val usecase = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
            val selector = if (p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) CameraSelector.DEFAULT_FRONT_CAMERA
                           else CameraSelector.DEFAULT_BACK_CAMERA
            runCatching {
                p.unbindAll()
                p.bindToLifecycle(this, selector, usecase)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun hide() {
        provider?.unbindAll()
        if (registry.currentState.isAtLeast(Lifecycle.State.CREATED)) registry.currentState = Lifecycle.State.CREATED
        root?.let { runCatching { wm.removeView(it) } }
        root = null
    }
}
