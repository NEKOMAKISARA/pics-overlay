package jp.omi.picsoverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View

// 他のアプリの上に出す小さな札。信号ごとに「番号・色の丸・色の名前・残りの目盛り（8つ）」を1行で描く。
class OverlayView(ctx: Context) : View(ctx) {
    var scale = 1f
        set(v) { field = v; requestLayout(); invalidate() }
    private var title: String? = null
    private var rows: List<Pair<Int, Pics.Sig>> = emptyList()
    private var stale = false

    private val dp = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(215, 18, 22, 28) }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(170, 255, 255, 255) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val seg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    private fun u(v: Float) = v * dp * scale
    private val rowH get() = u(30f)
    private val titleH get() = if (title.isNullOrEmpty()) 0f else u(20f)
    private val pad get() = u(10f)

    fun set(title: String?, rows: List<Pair<Int, Pics.Sig>>, stale: Boolean) {
        val relayout = (this.title.isNullOrEmpty() != title.isNullOrEmpty()) || this.rows.size != rows.size
        this.title = title; this.rows = rows; this.stale = stale
        if (relayout) requestLayout()
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = u(236f)
        val height = pad * 2 + titleH + rowH * maxOf(1, rows.size)
        setMeasuredDimension(width.toInt(), height.toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        r.set(0f, 0f, w, h)
        c.drawRoundRect(r, u(12f), u(12f), bg)
        var y = pad
        title?.takeIf { it.isNotEmpty() }?.let {
            sub.textSize = u(12f)
            c.drawText(if (stale) "$it（更新なし）" else it, pad, y + u(13f), sub)
            y += titleH
        }
        val blinkOn = (SystemClock.uptimeMillis() / 450) % 2 == 0L
        for ((no, s) in rows) {
            val cy = y + rowH / 2
            // 番号
            sub.textSize = u(12f)
            c.drawText("$no", pad, cy + u(4f), sub)
            // 色の丸
            val col = when (s.state) {
                Pics.St.RED -> Color.rgb(255, 59, 48)
                Pics.St.GREEN, Pics.St.BLINK -> Color.rgb(0, 214, 110)
                else -> Color.GRAY
            }
            dot.color = col
            dot.alpha = if (stale) 90 else if (s.state == Pics.St.BLINK && !blinkOn) 50 else 255
            c.drawCircle(pad + u(22f), cy, u(9f), dot)
            // 色の名前
            txt.textSize = u(15f)
            txt.alpha = if (stale) 120 else 255
            val label = when (s.state) { Pics.St.RED -> "赤"; Pics.St.GREEN -> "青"; Pics.St.BLINK -> "点滅"; else -> "－" }
            c.drawText(label, pad + u(38f), cy + u(5.5f), txt)
            // 残りの目盛り（8つ）
            val x0 = pad + u(80f); val sw = u(15f); val gap = u(3f); val sh = u(12f)
            for (k in 0 until 8) {
                val on = s.remain >= k + 1
                seg.color = if (on) col else Color.argb(60, 255, 255, 255)
                if (on && stale) seg.alpha = 90
                r.set(x0 + k * (sw + gap), cy - sh / 2, x0 + k * (sw + gap) + sw, cy + sh / 2)
                c.drawRoundRect(r, u(2f), u(2f), seg)
            }
            y += rowH
        }
        if (rows.any { it.second.state == Pics.St.BLINK }) postInvalidateDelayed(150)
    }
}
