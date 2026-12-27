package com.example.edgeback

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

class EdgeService : AccessibilityService() {
    private lateinit var wm: WindowManager
    private val views = mutableListOf<View>()
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> rebuild() }

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        Cfg.sp(this).registerOnSharedPreferenceChangeListener(listener)
        rebuild()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::wm.isInitialized) rebuild()
    }

    private fun rebuild() {
        views.forEach { runCatching { wm.removeView(it) } }
        views.clear()
        if (Cfg.bool(this, "left", true)) addEdge(Gravity.LEFT)
        if (Cfg.bool(this, "right", true)) addEdge(Gravity.RIGHT)
    }

    private fun overlay(w: Int, h: Int, touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT
        )
    }

    private fun addEdge(side: Int) {
        val dm = resources.displayMetrics
        val dp = dm.density
        val screenH = dm.heightPixels
        val left = side == Gravity.LEFT

        // حجم ومكان منطقة السحب (من الإعدادات)
        val w = (Cfg.int(this, "width", 20) * dp).toInt()
        val h = (screenH * Cfg.int(this, "height", 60) / 100f).toInt().coerceAtLeast((40 * dp).toInt())
        val centerY = screenH * Cfg.int(this, "pos", 50) / 100f
        val top = (centerY - h / 2f).toInt().coerceIn(0, maxOf(0, screenH - h))
        val threshold = Cfg.int(this, "dist", 60) * dp

        // تأثير السحب: فقاعة سودة بسهم مثل إيماءة الرجوع بالنظام.
        // النافذة ثابتة بطول الشاشة، والرسم بس يتحدث داخلها ويا حركة الإصبع،
        // بدون إعادة ترتيب النافذة عند النظام حتى ما يتأخر السهم عن الإصبع.
        var fx: EdgeFxView? = null
        val fxMaxW = (62 * dp).toInt()
        if (Cfg.bool(this, "effect", true)) {
            val v = EdgeFxView(this, left)
            val lp = overlay(fxMaxW, screenH, false)
            lp.gravity = side or Gravity.TOP
            wm.addView(v, lp)
            views += v
            fx = v
        }

        // سرعة الرسم ثابتة على مسافة سحب ثابتة، ما تعتمد على إعداد مسافة الرجوع.
        // إعداد "dist" يحدد بس متى يتنفّذ الرجوع، والرسم يمشي بسرعته هو.
        val fxDist = 96f * dp

        fun showFx(d: Float, y: Float) {
            val v = fx ?: return
            v.animate().cancel()
            v.alpha = 1f
            v.centerY = y
            v.progress = (d / fxDist).coerceIn(0f, 1f)
        }

        // اختفاء ناعم: الفقاعة ترجع للحافة بسرعة ثابتة بدل ما تختفي فجأة
        fun hideFx() {
            val v = fx ?: return
            if (v.progress <= 0f) return
            val start = v.progress
            v.animate().cancel()
            v.animate()
                .alpha(1f)
                .setDuration(130)
                .setUpdateListener { anim ->
                    v.progress = start * (1f - anim.animatedFraction)
                }
                .withEndAction { v.progress = 0f }
                .start()
        }

        // من يتنفّذ الرجوع، الرسم يكمل ويختفي تدريجياً بسرعة ثابتة،
        // حتى لو كانت مسافة الرجوع بالإعدادات قصيرة
        fun finishFx() {
            val v = fx ?: return
            val start = v.progress
            v.animate().cancel()
            v.animate()
                .alpha(0f)
                .setDuration(190)
                .setUpdateListener { anim ->
                    val t = anim.animatedFraction
                    v.progress = start + (1f - start) * t
                }
                .withEndAction {
                    v.progress = 0f
                    v.alpha = 1f
                }
                .start()
        }

        // منطقة اللمس
        val zone = View(this)
        if (Cfg.bool(this, "preview", false)) {
            zone.setBackgroundColor(Color.argb(110, 255, 152, 0))
        }
        var startX = 0f
        var fired = false
        fun inward(x: Float): Float = if (left) x - startX else startX - x

        // الرجوع يتنفّذ لحظة اكتمال مسافة السحب، بدون انتظار رفع الإصبع، ومرة وحدة لكل سحبة
        fun fireBack() {
            if (fired) return
            fired = true
            zone.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            performGlobalAction(GLOBAL_ACTION_BACK)
            finishFx()
        }

        zone.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX; fired = false
                    // أحداث اللمس توصل فوراً بدون تجميع، حتى يتبع السهم الإصبع بدون تأخير
                    zone.requestUnbufferedDispatch(e)
                }
                MotionEvent.ACTION_MOVE -> {
                    val d = inward(e.rawX)
                    when {
                        fired -> Unit
                        d >= threshold -> {
                            showFx(d, e.rawY)
                            fireBack()
                        }
                        d > 6 * dp -> showFx(d, e.rawY)
                        else -> hideFx()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    // احتياط إذا وصلت المسافة بدون أحداث حركة كافية
                    if (inward(e.rawX) >= threshold) {
                        showFx(inward(e.rawX), e.rawY)
                        fireBack()
                    } else hideFx()
                }
                MotionEvent.ACTION_CANCEL -> hideFx()
            }
            true
        }
        val zlp = overlay(w, h, true)
        zlp.gravity = side or Gravity.TOP
        zlp.y = top
        wm.addView(zone, zlp)
        views += zone
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        runCatching { Cfg.sp(this).unregisterOnSharedPreferenceChangeListener(listener) }
        views.forEach { runCatching { wm.removeView(it) } }
        views.clear()
        super.onDestroy()
    }
}
