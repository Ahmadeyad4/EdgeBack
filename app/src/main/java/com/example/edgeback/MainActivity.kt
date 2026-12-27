package com.example.edgeback

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import androidx.core.content.FileProvider
import java.io.File

class MainActivity : Activity() {
    private enum class S { IDLE, DOWNLOADING, PAUSED }
    private var state = S.IDLE
    private var info: Updater.Info? = null
    private var dl: Downloader? = null
    private lateinit var apk: File
    private var pad = 0

    private lateinit var status: TextView
    private lateinit var panel: LinearLayout
    private lateinit var updTitle: TextView
    private lateinit var updStatus: TextView
    private lateinit var checkBtn: Button
    private lateinit var bar: ProgressBar
    private lateinit var mainBtn: Button
    private lateinit var stopBtn: Button
    private lateinit var previewSw: Switch
    private lateinit var warnBox: LinearLayout
    private lateinit var homePage: LinearLayout
    private val groupPages = mutableListOf<LinearLayout>()
    private var openGroup = -1

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        apk = File(filesDir, "update.apk")
        pad = (20 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        root.addView(TextView(this).apply { text = "Edge Back"; textSize = 26f })

        homePage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        homePage.addView(TextView(this).apply {
            text = "اختر مجموعة"
            textSize = 16f
            setPadding(0, pad / 2, 0, pad / 2)
        })
        root.addView(homePage)

        // 1) التفعيل
        val activation = groupPage("⚙️", "التفعيل")
        status = TextView(this).apply { textSize = 16f; setPadding(0, pad / 2, 0, pad) }
        activation.addView(status)
        activation.addView(TextView(this).apply {
            text = "التفعيل مرة وحدة بس، وبعدها السحب من الحافة = رجوع مباشرة.\n" +
                    "الخدمة تنفّذ الرجوع فقط: ما تقرأ الشاشة ولا تجمع بيانات."
            textSize = 15f
            setPadding(0, 0, 0, pad)
        })
        activation.addView(Button(this).apply {
            text = "تفعيل Edge Back"
            setOnClickListener { openServiceSettings() }
        })
        activation.addView(TextView(this).apply {
            text = "إذا كان زر التفعيل رمادياً (إعدادات مقيدة): افتح معلومات التطبيق ← ⋮ ← «السماح بالإعدادات المقيدة»، وبعدها ارجع فعّل الخدمة."
            textSize = 14f
            setPadding(0, pad, 0, pad / 2)
        })
        activation.addView(Button(this).apply {
            text = "فتح معلومات التطبيق"
            setOnClickListener {
                startActivity(Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                ))
            }
        })
        activation.addView(guideBox())
        addGroup(root, "⚙️", "التفعيل", "تشغيل الخدمة ودليل الإعدادات المقيدة", activation)

        // 2) السحب
        val swipe = groupPage("👆", "السحب")
        warnBox = gestureWarnBox()
        swipe.addView(warnBox)
        swipe.addView(swipeBox())
        addGroup(root, "👆", "السحب", "الحافة والمسافة وعرض المنطقة وارتفاعها", swipe)

        // 3) الرسم، ومنطقة التجربة تحته مباشرة
        val drawing = groupPage("🎨", "الرسم")
        drawing.addView(drawingBox())
        drawing.addView(testZoneBox())
        addGroup(root, "🎨", "الرسم", "الفقاعة والسهم والاهتزاز ومنطقة التجربة", drawing)

        // 4) التحديثات والمشاركة
        addGroup(root, "🔄", "التحديثات والمشاركة", "فحص التحديث والإشعار ومشاركة التطبيق", updatesBox())
        setContentView(ScrollView(this).apply { addView(root) })
        render()

        // إذن الإشعارات حتى يوصلك تنبيه التحديث والتطبيق مسدود
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        // فحص التحديث مع كل دخول للتطبيق
        checkUpdates()
    }

    /** صفحة مجموعة: زر رجوع لقائمة المجموعات وعنوانها بأيقونتها */
    private fun backRow(icon: String, title: String): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        row.addView(Button(this).apply {
            text = "رجوع"
            setOnClickListener { showHome() }
        })
        row.addView(TextView(this).apply {
            text = "  $icon  $title"
            textSize = 21f
        })
        return row
    }

    private fun groupPage(icon: String, title: String): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(0, pad / 2, 0, pad / 2)
        }
        box.addView(backRow(icon, title))
        return box
    }

    /** أيقونة مجموعة بالشاشة الرئيسية: ضغطها يفتح محتواها فقط */
    private fun addGroup(root: LinearLayout, icon: String, title: String, desc: String, page: LinearLayout) {
        val index = groupPages.size
        page.visibility = View.GONE
        groupPages.add(page)
        root.addView(page)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.rgb(238, 238, 242))
            isClickable = true
            isFocusable = true
            setOnClickListener { showGroup(index) }
        }
        card.addView(TextView(this).apply { text = icon; textSize = 34f })
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(pad, 0, 0, 0)
        }
        texts.addView(TextView(this).apply { text = title; textSize = 20f })
        texts.addView(TextView(this).apply { text = desc; textSize = 14f })
        card.addView(texts)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, pad / 3, 0, pad / 3)
        }
        wrap.addView(card)
        homePage.addView(wrap)
    }

    private fun showGroup(index: Int) {
        openGroup = index
        homePage.visibility = View.GONE
        groupPages.forEachIndexed { i, page -> page.visibility = if (i == index) View.VISIBLE else View.GONE }
    }

    private fun showHome() {
        openGroup = -1
        groupPages.forEach { it.visibility = View.GONE }
        homePage.visibility = View.VISIBLE
    }

    /** زر رجوع الهاتف داخل مجموعة يرجع لقائمة المجموعات أولاً */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (openGroup >= 0) showHome() else super.onBackPressed()
    }

    // ---------- خانة التحديثات ----------
    private fun updatesBox(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, pad, 0, 0)
        }
        box.addView(backRow("🔄", "التحديثات والمشاركة"))
        updStatus = TextView(this).apply {
            text = "الإصدار الحالي: ${BuildConfig.VERSION_NAME}"
            textSize = 15f
            setPadding(0, pad / 2, 0, pad / 2)
        }
        box.addView(updStatus)
        checkBtn = Button(this).apply {
            text = "التحقق من التحديثات"
            setOnClickListener { checkUpdates() }
        }
        box.addView(checkBtn)
        box.addView(sw("إشعار عند توفر تحديث جديد", "notifyUpdate", true))

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, pad / 2, 0, 0)
        }
        updTitle = TextView(this).apply { textSize = 15f }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
        mainBtn = Button(this).apply { setOnClickListener { onMain() } }
        stopBtn = Button(this).apply { text = "إيقاف"; setOnClickListener { onStopClick() } }
        row.addView(mainBtn); row.addView(stopBtn)
        panel.addView(updTitle); panel.addView(bar); panel.addView(row)
        box.addView(panel)

        box.addView(Button(this).apply {
            text = "الرجوع للإصدار السابق"
            setOnClickListener { confirmPrevious() }
        })
        box.addView(Button(this).apply {
            text = "مشاركة التطبيق (إرسال APK)"
            setOnClickListener { shareApp() }
        })
        return box
    }

    /** يفحص التحديثات ويعرض النتيجة بخانة التحديثات */
    private fun checkUpdates() {
        checkBtn.isEnabled = false
        updStatus.text = "الإصدار الحالي: ${BuildConfig.VERSION_NAME}\nجاري التحقق من التحديثات…"
        Thread {
            val r = Updater.checkResult()
            runOnUiThread {
                checkBtn.isEnabled = true
                when {
                    r.error != null -> {
                        updStatus.text = "الإصدار الحالي: ${BuildConfig.VERSION_NAME}\n" +
                                "ما كدرت أتحقق من التحديثات، تأكد من النت وحاول مرة ثانية"
                        panel.visibility = View.GONE
                    }
                    r.info != null -> {
                        info = r.info
                        updStatus.text = "الإصدار الحالي: ${BuildConfig.VERSION_NAME}\n" +
                                "اكو تحديث جديد: ${r.info.version}، حمّله من الزر جوه"
                        updTitle.text = "شنو تغيّر بالإصدار ${r.info.version}:\n${cleanNotes(r.info.notes)}"
                        panel.visibility = View.VISIBLE
                        render()
                    }
                    else -> {
                        updStatus.text = "الإصدار الحالي: ${BuildConfig.VERSION_NAME}\n" +
                                "أنت على آخر إصدار ✓ ماكو تحديث"
                        panel.visibility = View.GONE
                    }
                }
            }
        }.start()
    }

    private fun cleanNotes(notes: String): String =
        notes.replace(Regex("\\*\\*Full Changelog\\*\\*:.*"), "")
            .replace(Regex("https?://\\S+"), "")
            .trim()
            .ifEmpty { "تحسينات وإصلاحات" }

    /** الرجوع لأحدث إصدار أقدم من الحالي */
    private fun confirmPrevious() {
        AlertDialog.Builder(this)
            .setTitle("الرجوع للإصدار السابق")
            .setMessage(
                "راح ينزّل الإصدار اللي قبل الحالي ويثبّته.\n" +
                        "إذا رفض النظام التثبيت لأن الإصدار أقدم، احذف التطبيق أولاً وبعدين ثبّت الملف المنزّل، وراح تحتاج تفعّل الخدمة من جديد."
            )
            .setPositiveButton("نزّل الإصدار السابق") { _, _ ->
                updStatus.text = "جاري البحث عن الإصدار السابق…"
                Thread {
                    val r = Updater.previous()
                    runOnUiThread {
                        when {
                            r.error != null ->
                                updStatus.text = "ما كدرت أوصل للإصدارات، تأكد من النت وحاول مرة ثانية"
                            r.info != null -> {
                                info = r.info
                                updStatus.text = "الإصدار السابق: ${r.info.version}، حمّله من الزر جوه"
                                updTitle.text = "الرجوع للإصدار ${r.info.version}"
                                panel.visibility = View.VISIBLE
                                state = S.IDLE
                                render()
                            }
                            else -> updStatus.text = "ماكو إصدار أقدم من الحالي"
                        }
                    }
                }.start()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    // ---------- الإعدادات ----------
    private fun sw(label: String, key: String, def: Boolean): Switch {
        val s = Switch(this)
        s.text = label
        s.isChecked = Cfg.bool(this, key, def)
        s.setPadding(0, pad / 2, 0, pad / 2)
        s.setOnCheckedChangeListener { _, c -> Cfg.putBool(this, key, c) }
        return s
    }

    private fun seek(
        label: String, key: String, lo: Int, hi: Int, def: Int, unit: String,
        preview: Boolean = true
    ): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, pad / 2, 0, 0)
        val cur = Cfg.int(this, key, def)
        val t = TextView(this)
        t.text = "$label: $cur$unit"
        val sb = SeekBar(this)
        sb.max = hi - lo
        sb.progress = cur - lo
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val v = p + lo
                t.text = "$label: $v$unit"
                if (fromUser) {
                    Cfg.putInt(this@MainActivity, key, v)
                    if (preview) previewSw.isChecked = true   // نعرض المكان بلون أثناء التعديل
                }
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        box.addView(t)
        box.addView(sb, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return box
    }

    /** اختيار لون الفقاعة */
    private fun colorRow(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, pad / 2, 0, pad / 2)
        }
        row.addView(TextView(this).apply { text = "لون الفقاعة: "; textSize = 16f })
        val names = arrayOf("أسود", "أزرق", "أخضر", "أحمر", "بنفسجي", "أبيض")
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        spinner.setSelection(Cfg.int(this, "fxColor", 0).coerceIn(0, names.lastIndex))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                Cfg.putInt(this@MainActivity, "fxColor", pos)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        row.addView(spinner)
        return row
    }

    /** منطقة تجربة: اسحب من حافتها وشوف الرسم ومسافة الرجوع مباشرة */
    private fun testZoneBox(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, pad, 0, 0)
        }
        box.addView(TextView(this).apply { text = "منطقة التجربة"; textSize = 18f })
        val label = TextView(this).apply {
            text = "اسحب من حافة المربع للداخل"
            textSize = 15f
            gravity = Gravity.CENTER
        }
        val dp = resources.displayMetrics.density
        val frame = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(238, 238, 242))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (190 * dp).toInt()
            )
        }
        val fxLeft = EdgeFxView(this, true)
        val fxRight = EdgeFxView(this, false)
        val fxW = (90 * dp).toInt()
        frame.addView(fxLeft, FrameLayout.LayoutParams(
            fxW, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.LEFT))
        frame.addView(fxRight, FrameLayout.LayoutParams(
            fxW, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.RIGHT))
        frame.addView(label, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER))

        var startX = 0f
        var fromLeft = true
        var active = false
        var fired = false
        frame.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val edge = 36 * dp
                    active = e.x < edge || e.x > v.width - edge
                    fromLeft = e.x < v.width / 2f
                    startX = e.x
                    fired = false
                    fxLeft.refresh(); fxRight.refresh()
                    label.text = "اسحب من حافة المربع للداخل"
                    v.parent?.requestDisallowInterceptTouchEvent(active)
                }
                MotionEvent.ACTION_MOVE -> if (active && !fired) {
                    val d = if (fromLeft) e.x - startX else startX - e.x
                    val fx = if (fromLeft) fxLeft else fxRight
                    fx.centerY = e.y
                    fx.progress = (d / (96f * dp)).coerceIn(0f, 1f)
                    if (d >= Cfg.int(this, "dist", 60) * dp) {
                        fired = true
                        label.text = "تنفّذ الرجوع ✓"
                        val start = fx.progress
                        fx.animate().cancel()
                        fx.animate().alpha(0f).setDuration(190)
                            .setUpdateListener { a ->
                                fx.progress = start + (1f - start) * a.animatedFraction
                            }
                            .withEndAction { fx.progress = 0f; fx.alpha = 1f }
                            .start()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!fired) {
                        fxLeft.progress = 0f
                        fxRight.progress = 0f
                    }
                    active = false
                }
            }
            true
        }
        box.addView(frame)
        return box
    }

    /** شرح التفعيل خطوة بخطوة، خصوصاً للي يستلم التطبيق من شخص */
    private fun guideBox(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, pad, 0, 0)
        }
        box.addView(TextView(this).apply { text = "دليل التفعيل"; textSize = 18f })
        box.addView(TextView(this).apply {
            textSize = 15f
            setPadding(0, pad / 2, 0, 0)
            text = "1. اضغط «تفعيل Edge Back» فوق، وشغّل الخدمة. هاي مرة وحدة بس.\n" +
                    "2. إذا زر التشغيل رمادي وطلع «إعدادات مقيدة»: افتح «معلومات التطبيق» ← ⋮ ← «السماح بالإعدادات المقيدة» وأكّد بالبصمة أو الرمز، وبعدها ارجع شغّل الخدمة.\n" +
                    "3. روح لأي تطبيق واسحب من حافة الشاشة للداخل، راح ترجع مثل زر الرجوع.\n" +
                    "4. عدّل مسافة السحب وحجم المنطقة من قسم «السحب»، وشكل الفقاعة من قسم «الرسم»، وجرّب بمنطقة التجربة.\n" +
                    "الخدمة تنفّذ الرجوع فقط: ما تقرأ الشاشة ولا تجمع بيانات."
        })
        return box
    }

    /** تحذير إذا إيماءات النظام الجانبية مفعّلة حتى ما يصير رجوع مزدوج */
    private fun gestureWarnBox(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, pad, 0, 0)
            visibility = View.GONE
        }
        box.addView(TextView(this).apply {
            text = "⚠️ إيماءات النظام الجانبية مفعّلة عندك، فالسحب من الحافة قد ينفّذ الرجوع مرتين. " +
                    "اقترح تطفي جهة وحدة من Edge Back، أو تطفي إيماءات النظام من إعدادات الشاشة ← شريط التنقل."
            textSize = 15f
        })
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
        row.addView(Button(this).apply {
            text = "إطفاء الحافة اليمين"
            setOnClickListener { Cfg.putBool(this@MainActivity, "right", false); recreate() }
        })
        row.addView(Button(this).apply {
            text = "إطفاء الحافة اليسار"
            setOnClickListener { Cfg.putBool(this@MainActivity, "left", false); recreate() }
        })
        box.addView(row)
        return box
    }

    private fun systemSideGesturesOn(): Boolean {
        // إيماءات النظام الجانبية تترك منطقة إيماءة على الحافتين
        if (Build.VERSION.SDK_INT >= 29) {
            val insets = window.decorView.rootWindowInsets
            if (insets != null) {
                val g = insets.systemGestureInsets
                if (g.left > 0 || g.right > 0) return true
            }
        }
        val mode = runCatching {
            Settings.Secure.getInt(contentResolver, "navigation_mode")
        }.getOrNull()
        if (mode == 2) return true
        val samsung = runCatching {
            Settings.Global.getInt(contentResolver, "navigation_bar_gesture_while_hidden")
        }.getOrNull()
        return samsung == 1
    }

    private fun swipeBox(): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(sw("تفعيل الحافة اليمين", "right", true))
        box.addView(sw("تفعيل الحافة اليسار", "left", true))
        box.addView(seek("مسافة السحب لتنفيذ الرجوع (أقل = أسرع وأحسّ، ما تأثر على سرعة الرسم)", "dist", 10, 120, 60, "dp"))
        box.addView(seek("عرض المنطقة", "width", 10, 80, 20, "dp"))
        box.addView(seek("ارتفاع المنطقة", "height", 10, 100, 60, "%"))
        box.addView(seek("مكان المنطقة (من الأعلى للأسفل)", "pos", 0, 100, 50, "%"))
        previewSw = sw("إظهار مكان السحب بلون (معاينة)", "preview", false)
        box.addView(previewSw)
        return box
    }

    private fun drawingBox(): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(sw("إظهار تأثير السحب", "effect", true))
        box.addView(colorRow())
        box.addView(seek("حجم الفقاعة", "fxSize", 70, 140, 100, "%", preview = false))
        box.addView(seek("شفافية الفقاعة (أقل = أشفّ)", "fxOpacity", 30, 100, 95, "%", preview = false))
        box.addView(sw("إظهار السهم", "fxArrow", true))
        box.addView(seek("قوة الاهتزاز (صفر = مطفي)", "vibrate", 0, 100, 50, "%", preview = false))
        val reset = Button(this)
        reset.text = "إعادة الضبط الافتراضي"
        reset.setOnClickListener { Cfg.reset(this); recreate() }
        box.addView(reset)
        return box
    }

    // ---------- الحالة والتحديث ----------
    /** يرسل ملف APK التطبيق نفسه فقط لشخص آخر حتى يثبّته، بدون أي رابط أو نص مرافق */
    private fun shareApp() {
        Toast.makeText(this, "جاري تجهيز الملف…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val src = File(applicationInfo.sourceDir)
                val dir = File(cacheDir, "share").apply { mkdirs() }
                val dst = File(dir, "EdgeBack-${BuildConfig.VERSION_NAME}.apk")
                src.inputStream().use { input ->
                    dst.outputStream().use { output -> input.copyTo(output) }
                }
                val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", dst)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/vnd.android.package-archive"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newUri(contentResolver, "EdgeBack", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runOnUiThread {
                    try {
                        startActivity(Intent.createChooser(intent, "مشاركة Edge Back"))
                    } catch (e: Exception) {
                        Toast.makeText(
                            this,
                            "ما لكيت تطبيق يقبل ملف APK للمشاركة. جرّب تطبيق مراسلة ثاني يسمح بإرسال الملفات.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "ما كدرت أجهّز الملف: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    /** يفتح صفحة خدمة Edge Back نفسها مباشرة، وإذا رفض النظام يفتح قائمة إمكانية الوصول */
    private fun openServiceSettings() {
        val cn = ComponentName(this, EdgeService::class.java)
        val direct = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .putExtra(Intent.EXTRA_COMPONENT_NAME, cn.flattenToString())
        try {
            startActivity(direct)
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(
                this,
                "اختار «Edge Back» من القائمة وفعّلها",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val mine = ComponentName(this, EdgeService::class.java)
        return enabled.split(':').any {
            ComponentName.unflattenFromString(it) == mine
        }
    }

    override fun onResume() {
        super.onResume()
        window.decorView.post {
            warnBox.visibility = if (systemSideGesturesOn()) View.VISIBLE else View.GONE
        }
        val on = isServiceEnabled()
        status.text = (if (on) "الخدمة شغالة ✅ اسحب من الحافة للرجوع"
                       else "الخدمة مو مفعلة ❌ فعّلها مرة وحدة من الزر جوه") +
                "\nالإصدار: ${BuildConfig.VERSION_NAME}"
    }

    private fun onMain() {
        val i = info ?: return
        when (state) {
            S.IDLE, S.PAUSED -> {
                state = S.DOWNLOADING
                dl = Downloader(i.apkUrl, apk,
                    { d, t -> runOnUiThread { bar.progress = if (t > 0) (d * 100 / t).toInt() else 0 } },
                    { runOnUiThread { state = S.IDLE; install() } },
                    { m -> runOnUiThread { state = S.PAUSED; render(); Toast.makeText(this, "فشل: $m", Toast.LENGTH_LONG).show() } }
                ).also { it.start() }
            }
            S.DOWNLOADING -> { dl?.pause(); state = S.PAUSED }
        }
        render()
    }

    private fun onStopClick() {
        dl?.cancel(); dl = null
        apk.delete(); bar.progress = 0; state = S.IDLE; render()
    }

    private fun render() {
        mainBtn.text = when (state) {
            S.IDLE -> "تحميل التحديث"
            S.DOWNLOADING -> "إيقاف مؤقت"
            S.PAUSED -> "استئناف"
        }
        stopBtn.isEnabled = state != S.IDLE
    }

    private fun install() {
        if (android.os.Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            Toast.makeText(this, "فعّل السماح بالتثبيت ثم اضغط تحميل مرة ثانية", Toast.LENGTH_LONG).show()
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apk)
        startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }
}
