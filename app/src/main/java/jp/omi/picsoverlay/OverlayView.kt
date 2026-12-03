package jp.omi.picsoverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View

// 他のアプリの上に出す小さな札。
// 上の段：車の青まで（横の歩行者信号が 青→点滅→赤 と進むのを、目盛りで出す）
// 下の段（「詳しく」をONにした時だけ）：受け取った歩行者信号そのもの
class OverlayView(ctx: Context) : View(ctx) {
    enum class Phase { GREEN, BLINK, SOON, GO, UNKNOWN }
    data class Car(val phase: Phase, val remain: Int)

    var scale = 1f
        set(v) { field = v; requestLayout(); invalidate() }
    private var title: String? = null
    private var car = Car(Phase.UNKNOWN, -1)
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
    private val pad get() = u(10f)
    private val titleH get() = if (title.isNullOrEmpty()) 0f else u(18f)
    private val carH get() = u(40f)
    private val rowH get() = u(26f)

    fun set(title: String?, car: Car, rows: List<Pair<Int, Pics.Sig>>, stale: Boolean) {
        val relayout = (this.title.isNullOrEmpty() != title.isNullOrEmpty()) || this.rows.size != rows.size
        this.title = title; this.car = car; this.rows = rows; this.stale = stale
        if (relayout) requestLayout()
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val width = u(236f)
        val height = pad * 2 + titleH + carH + rowH * rows.size
        setMeasuredDimension(width.toInt(), height.toInt())
    }

    private fun gauge(c: Canvas, x0: Float, cy: Float, n: Int, col: Int, sw: Float, sh: Float) {
        val gap = u(3f)
        for (k in 0 until 8) {
            val on = n >= k + 1
            seg.color = if (on) col else Color.argb(60, 255, 255, 255)
            if (on && stale) seg.alpha = 90
            r.set(x0 + k * (sw + gap), cy - sh / 2, x0 + k * (sw + gap) + sw, cy + sh / 2)
            c.drawRoundRect(r, u(2f), u(2f), seg)
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        r.set(0f, 0f, w, h)
        c.drawRoundRect(r, u(12f), u(12f), bg)
        val blinkOn = (SystemClock.uptimeMillis() / 450) % 2 == 0L
        var y = pad
        title?.takeIf { it.isNotEmpty() }?.let {
            sub.textSize = u(11.5f)
            c.drawText(if (stale) "$it（更新なし）" else it, pad, y + u(12f), sub)
            y += titleH
        }

        // 車の青まで
        val green = Color.rgb(0, 214, 110)
        val cy = y + carH / 2
        txt.alpha = if (stale) 120 else 255
        when (car.phase) {
            Phase.GREEN, Phase.BLINK -> {
                // 横の歩行者信号の残り。点滅に入ったらあと少し
                sub.textSize = u(11f)
                c.drawText("車の青まで", pad, cy - u(6f), sub)
                txt.textSize = u(14f)
                c.drawText(if (car.phase == Phase.BLINK) "横が点滅" else "横が青", pad, cy + u(12f), txt)
                val col = if (car.phase == Phase.BLINK) Color.rgb(255, 196, 0) else Color.rgb(120, 170, 255)
                gauge(c, pad + u(78f), cy, car.remain, col, u(14f), u(16f))
            }
            Phase.SOON -> {
                txt.textSize = u(22f)
                txt.color = green
                txt.alpha = if (stale) 120 else if (blinkOn) 255 else 140
                c.drawText("まもなく青", pad, cy + u(8f), txt)
                txt.color = Color.WHITE
            }
            Phase.GO -> {
                txt.textSize = u(22f); txt.color = green
                c.drawText("青です", pad, cy + u(8f), txt)
                txt.color = Color.WHITE
            }
            Phase.UNKNOWN -> {
                sub.textSize = u(13f)
                c.drawText("この交差点は読み取れません", pad, cy + u(5f), sub)
            }
        }
        y += carH

        // 受け取った歩行者信号そのもの（詳しく）
        for ((no, s) in rows) {
            val ry = y + rowH / 2
            sub.textSize = u(11f)
            c.drawText("歩$no", pad, ry + u(4f), sub)
            val col = when (s.state) {
                Pics.St.RED -> Color.rgb(255, 59, 48)
                Pics.St.GREEN, Pics.St.BLINK -> green
                else -> Color.GRAY
            }
            dot.color = col
            dot.alpha = if (stale) 90 else if (s.state == Pics.St.BLINK && !blinkOn) 50 else 255
            c.drawCircle(pad + u(32f), ry, u(7f), dot)
            gauge(c, pad + u(78f), ry, s.remain, col, u(14f), u(9f))
            y += rowH
        }
        if (car.phase == Phase.SOON || rows.any { it.second.state == Pics.St.BLINK }) postInvalidateDelayed(150)
    }
}
