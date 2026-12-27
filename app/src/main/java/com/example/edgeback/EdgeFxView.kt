package com.example.edgeback

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * تأثير السحب مثل إيماءة الرجوع بالنظام:
 * فقاعة سودة تطلع من الحافة وبيها سهم يشير للداخل، وتكبر ويا تقدم السحب.
 */
class EdgeFxView(context: Context, private val left: Boolean) : View(context) {

    /** تقدم السحب 0..1 */
    var progress: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    private val dp = resources.displayMetrics.density
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(242, 18, 18, 20)
        style = Paint.Style.FILL
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * dp
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 1f || h <= 1f) return

        // قاعدة الفقاعة على الحافة، وراسها يشير للداخل
        val baseX = if (left) 0f else w
        val tipX = if (left) w else 0f
        fun x(fracFromBase: Float) = baseX + (tipX - baseX) * fracFromBase

        path.reset()
        path.moveTo(baseX, 0f)
        // منحنى علوي مقعّر من الحافة إلى راس الفقاعة
        path.cubicTo(x(0.02f), h * 0.30f, x(0.72f), h * 0.40f, tipX, h * 0.5f)
        // منحنى سفلي متماثل
        path.cubicTo(x(0.72f), h * 0.60f, x(0.02f), h * 0.70f, baseX, h)
        path.close()
        canvas.drawPath(path, blobPaint)

        // السهم يظهر تدريجياً بعد بداية السحب
        val arrowAlpha = ((progress - 0.2f) / 0.8f).coerceIn(0f, 1f)
        if (arrowAlpha <= 0f) return
        arrowPaint.alpha = (255 * arrowAlpha).toInt()

        val dir = if (left) 1f else -1f // اتجاه السهم للداخل
        val cy = h * 0.5f
        val cx = x(0.52f)
        val halfShaft = 14f * dp
        val headLen = 10.5f * dp
        val headAngle = Math.toRadians(42.0)
        val tipAx = cx + dir * halfShaft
        val tailAx = cx - dir * halfShaft

        canvas.drawLine(tailAx, cy, tipAx, cy, arrowPaint)
        // راس السهم
        val back = -dir
        canvas.drawLine(
            tipAx, cy,
            tipAx + back * headLen * cos(headAngle).toFloat(),
            cy - headLen * sin(headAngle).toFloat(),
            arrowPaint
        )
        canvas.drawLine(
            tipAx, cy,
            tipAx + back * headLen * cos(headAngle).toFloat(),
            cy + headLen * sin(headAngle).toFloat(),
            arrowPaint
        )
    }
}
