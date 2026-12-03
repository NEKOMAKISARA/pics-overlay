package jp.omi.picsoverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

// 他のアプリの上に出す小さな札：赤い丸と、車の赤の残りの目盛り（8つ）だけ
class OverlayView(ctx: Context) : View(ctx) {
    var scale = 1f
        set(v) { field = v; requestLayout(); invalidate() }
    private var remain = 0
    private var stale = false

    private val dp = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(215, 18, 22, 28) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val seg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val red = Color.rgb(255, 59, 48)

    private fun u(v: Float) = v * dp * scale

    fun set(remain: Int, stale: Boolean) {
        if (this.remain == remain && this.stale == stale) return
        this.remain = remain; this.stale = stale
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(u(200f).toInt(), u(40f).toInt())

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        r.set(0f, 0f, w, h)
        c.drawRoundRect(r, u(10f), u(10f), bg)
        val cy = h / 2
        dot.color = red; dot.alpha = if (stale) 90 else 255
        c.drawCircle(u(20f), cy, u(9f), dot)
        val x0 = u(38f); val sw = u(16f); val gap = u(3f); val sh = u(16f)
        for (k in 0 until 8) {
            val on = remain >= k + 1
            seg.color = if (on) red else Color.argb(60, 255, 255, 255)
            if (on && stale) seg.alpha = 90
            r.set(x0 + k * (sw + gap), cy - sh / 2, x0 + k * (sw + gap) + sw, cy + sh / 2)
            c.drawRoundRect(r, u(2f), u(2f), seg)
        }
    }
}
