package com.castpocket.app.stream

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.castpocket.app.R

/** Yayına bindirilen görseller (Aurora Glass tarzında çizilir). */
object OverlayArt {

    /** Tam ekran sahne kartı ("Ara Verdik", "Kapanış"). */
    fun card(context: Context, text: String, w: Int, h: Int, accent: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.parseColor("#07070D"))
        val r = maxOf(w, h).toFloat()
        glow(c, w * 0.15f, h * 0.2f, r * 0.6f, Color.parseColor("#6D4AFF"), 0.75f)
        glow(c, w * 0.9f, h * 0.85f, r * 0.55f, accent, 0.45f)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = minOf(w, h) * 0.085f
            typeface = ResourcesCompat.getFont(context, R.font.space_grotesk)
            isFakeBoldText = true
        }
        val maxW = (w * 0.8f).toInt()
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, maxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        c.save()
        c.translate((w - maxW) / 2f, (h - layout.height) / 2f)
        layout.draw(c)
        c.restore()
        return bmp
    }

    /** Özel sahne: resim varsa ekranı dolduracak şekilde kırpılıp karartılır, üstüne yazı. */
    fun customCard(context: Context, text: String, w: Int, h: Int, accent: Int, image: Bitmap?): Bitmap {
        if (image == null) return card(context, text, w, h, accent)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val scale = maxOf(w.toFloat() / image.width, h.toFloat() / image.height)
        val dw = image.width * scale; val dh = image.height * scale
        c.drawBitmap(image, null, android.graphics.RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2),
            Paint(Paint.FILTER_BITMAP_FLAG))
        if (text.isNotBlank()) {
            c.drawColor(Color.argb(90, 0, 0, 0))
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = minOf(w, h) * 0.085f
                typeface = ResourcesCompat.getFont(context, R.font.space_grotesk)
                isFakeBoldText = true
                setShadowLayer(12f, 0f, 2f, Color.BLACK)
            }
            val maxW = (w * 0.8f).toInt()
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, maxW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
            c.save()
            c.translate((w - maxW) / 2f, (h - layout.height) / 2f)
            layout.draw(c)
            c.restore()
        }
        return bmp
    }

    /** Sol üstte cam görünümlü yazı bandı. Döner: bitmap. */
    fun banner(context: Context, text: String, streamW: Int, streamH: Int): Bitmap {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = minOf(streamW, streamH) * 0.045f
            typeface = ResourcesCompat.getFont(context, R.font.inter)
            isFakeBoldText = true
        }
        val padX = tp.textSize * 0.8f
        val padY = tp.textSize * 0.5f
        val tw = tp.measureText(text).coerceAtMost(streamW * 0.8f)
        val bw = (tw + padX * 2).toInt().coerceAtLeast(1)
        val bh = (tp.textSize + padY * 2).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rect = RectF(0f, 0f, bw.toFloat(), bh.toFloat())
        val rad = bh * 0.35f
        c.drawRoundRect(rect, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(170, 12, 12, 22) })
        c.drawRoundRect(RectF(0.5f, 0.5f, bw - 0.5f, bh - 0.5f), rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1.5f; color = Color.argb(60, 255, 255, 255)
        })
        val baseline = bh / 2f - (tp.descent() + tp.ascent()) / 2f
        c.drawText(android.text.TextUtils.ellipsize(text, tp, tw, android.text.TextUtils.TruncateAt.END).toString(), padX, baseline, tp)
        return bmp
    }

    private fun glow(c: Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Float) {
        val a = (alpha * 255).toInt()
        val start = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
        val end = Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))
        c.drawCircle(x, y, r, Paint().apply { shader = RadialGradient(x, y, r, start, end, Shader.TileMode.CLAMP) })
    }
}
