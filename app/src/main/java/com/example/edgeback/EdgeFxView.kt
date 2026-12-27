package com.example.edgeback

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * تأثير السحب مثل إيماءة الرجوع بالنظام:
 * فقاعة سودة تطلع من الحافة وبيها سهم يشير للداخل، وتكبر ويا تقدم السحب.
 *
 * النافذة ثابتة الحجم والمكان طوال السحبة، والرسم بس يتحدث داخلها،
 * حتى ما يصير تأخير من إعادة ترتيب النافذة عند النظام ويا كل حركة إصبع.
 */
class EdgeFxView(context: Context, private val left: Boolean) : View(context) {

    /** تقدم السحب 0..1 */
    var progress: Float = 0f
        set(value) {
            val v = value.coerceIn(0f, 1f)
            if (v != field) {
                field = v
                invalidate()
            }
        }

    /** مكان إصبع المستخدم عمودياً، الفقاعة تتبعه */
    var centerY: Float = 0f
        set(value) {
            if (value != field) {
                field = value
                if (progress > 0f) invalidate()
            }
        }

    private val dp = resources.displayMetrics.density

    // تخصيص الرسم من الإعدادات: اللون والحجم والشفافية والسهم
    private var scale = 1f
    private var showArrow = true
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    /** يعيد قراءة تخصيص الرسم من الإعدادات */
    fun refresh() {
        scale = Cfg.int(context, "fxSize", 100) / 100f
        showArrow = Cfg.bool(context, "fxArrow", true)
        val colors = intArrayOf(
            Color.rgb(18, 18, 20),    // أسود
            Color.rgb(25, 90, 220),   // أزرق
            Color.rgb(0, 160, 80),    // أخضر
            Color.rgb(210, 40, 50),   // أحمر
            Color.rgb(120, 60, 200),  // بنفسجي
            Color.rgb(245, 245, 245)  // أبيض
        )
        val idx = Cfg.int(context, "fxColor", 0).coerceIn(0, colors.lastIndex)
        val opacity = Cfg.int(context, "fxOpacity", 95).coerceIn(10, 100)
        blobPaint.color = colors[idx]
        blobPaint.alpha = 255 * opacity / 100
        arrowPaint.color = if (idx == colors.lastIndex) Color.BLACK else Color.WHITE
        invalidate()
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * dp
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    init { refresh() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (progress <= 0f || width <= 1 || height <= 1) return

        // الفقاعة تطلع بسرعة بالبداية وبعدين تتباطأ، مثل إيماءة النظام
        val w = minOf(width.toFloat(), 62f * dp * scale) * sqrt(progress)
        val h = minOf(210f * dp * scale, height.toFloat())
        val top = (centerY - h / 2f).coerceIn(0f, maxOf(0f, height - h))

        // قاعدة الفقاعة على الحافة، وراسها يشير للداخل
        val baseX = if (left) 0f else width.toFloat()
        val tipX = if (left) w else width - w
        fun x(fracFromBase: Float) = baseX + (tipX - baseX) * fracFromBase

        path.reset()
        path.moveTo(baseX, top)
        // منحنى علوي مقعّر من الحافة إلى راس الفقاعة
        path.cubicTo(x(0.02f), top + h * 0.30f, x(0.72f), top + h * 0.40f, tipX, top + h * 0.5f)
        // منحنى سفلي متماثل
        path.cubicTo(x(0.72f), top + h * 0.60f, x(0.02f), top + h * 0.70f, baseX, top + h)
        path.close()
        canvas.drawPath(path, blobPaint)

        if (!showArrow) return
        // السهم يظهر من بداية السحب تقريباً
        val arrowAlpha = ((progress - 0.05f) / 0.6f).coerceIn(0f, 1f)
        if (arrowAlpha <= 0f) return
        arrowPaint.alpha = (255 * arrowAlpha).toInt()

        val dir = if (left) 1f else -1f // اتجاه السهم للداخل
        val cy = top + h * 0.5f
        val cx = x(0.52f)
        val halfShaft = 14f * dp * scale
        val headLen = 10.5f * dp * scale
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
