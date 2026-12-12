package com.cake.screentranslate

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View

/** ปุ่มลอย 訳 ตามดีไซน์ B1: ปกติ / Realtime (วงทองกระพริบ) / กำลังประมวลผล (วงหมุน) */
class BubbleView(ctx: Context) : View(ctx) {

    enum class Mode { NORMAL, REALTIME, BUSY }

    var mode: Mode = Mode.NORMAL
        set(v) {
            field = v
            invalidate()
        }

    private val d = resources.displayMetrics.density
    private val gold = Color.parseColor("#E4A93C")
    private val onGold = Color.parseColor("#1A1408")
    private val darkFill = Color.argb(214, 18, 17, 16)
    private val mutedLine = Color.parseColor("#4A443B")
    private val mutedText = Color.parseColor("#A89F91")

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        textSize = 22f * d
    }
    private val bolt = Path()
    private val arcRect = RectF()

    init {
        contentDescription = "ปุ่มแปล"
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // สายฟ้า 20dp จากไอคอนกริด 24
        val s = 20f * d / 24f
        val ox = w / 2f - 10f * d
        val oy = h / 2f - 10f * d
        val pts = floatArrayOf(13f, 2f, 4f, 14f, 11f, 14f, 10f, 22f, 20f, 9f, 13f, 9f)
        bolt.reset()
        for (i in pts.indices step 2) {
            val x = ox + pts[i] * s
            val y = oy + pts[i + 1] * s
            if (i == 0) bolt.moveTo(x, y) else bolt.lineTo(x, y)
        }
        bolt.close()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = 26f * d - d
        val ty = cy - (text.descent() + text.ascent()) / 2f
        when (mode) {
            Mode.NORMAL -> {
                fill.color = darkFill
                c.drawCircle(cx, cy, r, fill)
                ring.color = gold
                c.drawCircle(cx, cy, r, ring)
                text.color = gold
                c.drawText("訳", cx, ty, text)
            }
            Mode.REALTIME -> {
                val t = (SystemClock.uptimeMillis() % 1600L) / 1600f
                ring.color = gold
                ring.alpha = ((1f - t) * 255).toInt()
                c.drawCircle(cx, cy, r + t * 6f * d, ring)
                ring.alpha = 255
                fill.color = gold
                c.drawCircle(cx, cy, r, fill)
                fill.color = onGold
                c.drawPath(bolt, fill)
                postInvalidateOnAnimation()
            }
            Mode.BUSY -> {
                fill.color = darkFill
                c.drawCircle(cx, cy, r, fill)
                ring.color = mutedLine
                c.drawCircle(cx, cy, r, ring)
                text.color = mutedText
                c.drawText("訳", cx, ty, text)
                val a = (SystemClock.uptimeMillis() % 900L) / 900f * 360f
                ring.color = gold
                arcRect.set(cx - r, cy - r, cx + r, cy + r)
                c.drawArc(arcRect, a, 100f, false, ring)
                postInvalidateOnAnimation()
            }
        }
    }
}
