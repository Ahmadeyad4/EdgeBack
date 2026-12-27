package com.example.edgeback

import android.accessibilityservice.AccessibilityService
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

class EdgeService : AccessibilityService() {
    private lateinit var wm: WindowManager
    private val views = mutableListOf<View>()
    private val cleanups = mutableListOf<() -> Unit>()
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> rebuild() }
    private val handler = Handler(Looper.getMainLooper())

    // فحص تحديث كل 6 ساعات طول ما الخدمة شغالة، ويا إشعار إذا نزل إصدار جديد
    private val updateCheck = object : Runnable {
        override fun run() {
            Thread { runCatching { UpdateNotifier.checkAndNotify(this@EdgeService) } }.start()
            handler.postDelayed(this, 6 * 60 * 60 * 1000L)
        }
    }

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        Cfg.sp(this).registerOnSharedPreferenceChangeListener(listener)
        rebuild()
        handler.removeCallbacks(updateCheck)
        handler.postDelayed(updateCheck, 60 * 1000L)
    }

    /** اهتزاز بقوة من الإعدادات، صفر يعني مطفي */
    private fun vibrate() {
        val strength = Cfg.int(this, "vibrate", 50).coerceIn(0, 100)
        if (strength <= 0) return
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(VIBRATOR_SERVICE) as Vibrator
            }
            if (Build.VERSION.SDK_INT >= 26) {
                vibrator?.vibrate(
                    VibrationEffect.createOneShot(18, (255 * strength / 100).coerceAtLeast(1))
                )
            } else {
                @Suppress("DEPRECATION") vibrator?.vibrate(18)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::wm.isInitialized) rebuild()
    }

    private fun rebuild() {
        cleanups.forEach { runCatching { it() } }
        cleanups.clear()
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
        val fxMaxW = (62 * dp * Cfg.int(this, "fxSize", 100) / 100f).toInt()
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

        // حالة الرسم صريحة: كل إخفاء له رقم جيل ومؤقّت ضمان، حتى لا تبقى
        // الفقاعة معلّقة إذا أُلغي الأنيميشن أو تغيّرت الشاشة بنصّه.
        var fxAnimator: ValueAnimator? = null
        var fxGeneration = 0
        var fxWatchdog: Runnable? = null

        fun forceHideFx() {
            val v = fx ?: return
            fxGeneration++
            fxWatchdog?.let { handler.removeCallbacks(it) }
            fxWatchdog = null
            val animator = fxAnimator
            fxAnimator = null
            animator?.cancel()
            v.animate().cancel()
            v.progress = 0f
            v.alpha = 1f
        }

        fun cancelFxAnimation() {
            fxGeneration++
            fxWatchdog?.let { handler.removeCallbacks(it) }
            fxWatchdog = null
            fxAnimator?.cancel()
            fxAnimator = null
            fx?.animate()?.cancel()
        }

        cleanups += { cancelFxAnimation(); forceHideFx() }

        fun showFx(d: Float, y: Float) {
            val v = fx ?: return
            cancelFxAnimation()
            v.alpha = 1f
            v.centerY = y
            v.progress = (d / fxDist).coerceIn(0f, 1f)
        }

        fun animateFxHide(durationMs: Long, finish: Boolean) {
            val v = fx ?: return
            cancelFxAnimation()
            if (v.progress <= 0f && v.alpha >= 1f) {
                forceHideFx()
                return
            }
            val generation = fxGeneration
            val startProgress = v.progress
            val startAlpha = v.alpha
            val watchdog = Runnable {
                if (generation == fxGeneration) forceHideFx()
            }
            fxWatchdog = watchdog
            // ضمان زمني مستقل عن الأنيميشن: مهما صار، الرسم يختفي.
            handler.postDelayed(watchdog, durationMs + 160L)
            fxAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs
                addUpdateListener { anim ->
                    if (generation != fxGeneration) return@addUpdateListener
                    val t = anim.animatedFraction
                    v.progress = if (finish) {
                        startProgress + (1f - startProgress) * t
                    } else {
                        startProgress * (1f - t)
                    }
                    v.alpha = if (finish) startAlpha * (1f - t) else 1f
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (generation == fxGeneration) forceHideFx()
                    }
                    override fun onAnimationCancel(animation: Animator) {
                        if (generation == fxGeneration) forceHideFx()
                    }
                })
                start()
            }
        }

        // اختفاء ناعم: الفقاعة ترجع للحافة بسرعة ثابتة بدل ما تختفي فجأة
        fun hideFx() = animateFxHide(130L, finish = false)

        // من يتنفّذ الرجوع، الرسم يكمل ويختفي تدريجياً بسرعة ثابتة،
        // حتى لو كانت مسافة الرجوع بالإعدادات قصيرة
        fun finishFx() = animateFxHide(190L, finish = true)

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
            vibrate()
            performGlobalAction(GLOBAL_ACTION_BACK)
            finishFx()
        }

        zone.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX; fired = false
                    // سحبة جديدة تلغي أي اختفاء سابق حتى لا يخفي الرسم الجديد
                    cancelFxAnimation()
                    fx?.alpha = 1f
                    fx?.progress = 0f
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
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    when {
                        // الرجوع تنفّذ أصلاً: لا تعيد إظهار الفقاعة عند رفع الإصبع،
                        // لأن هذا كان يلغي الاختفاء ويخلّيها معلّقة على الشاشة.
                        fired -> finishFx()
                        e.actionMasked == MotionEvent.ACTION_UP &&
                            inward(e.rawX) >= threshold -> {
                            // احتياط إذا وصلت المسافة بدون أحداث حركة كافية
                            showFx(inward(e.rawX), e.rawY)
                            fireBack()
                        }
                        else -> hideFx()
                    }
                }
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
        cleanups.forEach { runCatching { it() } }
        cleanups.clear()
        handler.removeCallbacks(updateCheck)
        runCatching { Cfg.sp(this).unregisterOnSharedPreferenceChangeListener(listener) }
        views.forEach { runCatching { wm.removeView(it) } }
        views.clear()
        super.onDestroy()
    }
}
