package com.example.edgeback

import android.app.Activity
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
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
    private lateinit var bar: ProgressBar
    private lateinit var mainBtn: Button
    private lateinit var stopBtn: Button
    private lateinit var previewSw: Switch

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
        status = TextView(this).apply { textSize = 16f; setPadding(0, pad, 0, pad) }
        root.addView(status)
        root.addView(TextView(this).apply {
            text = "التفعيل مرة وحدة بس، وبعدها السحب من الحافة = رجوع مباشرة.\n" +
                    "الخدمة تنفّذ الرجوع فقط: ما تقرأ الشاشة ولا تجمع بيانات."
            textSize = 15f
            setPadding(0, 0, 0, pad)
        })
        root.addView(Button(this).apply {
            text = "تفعيل Edge Back"
            setOnClickListener { openServiceSettings() }
        })
        root.addView(TextView(this).apply {
            text = "إذا كان زر التفعيل رمادياً (إعدادات مقيدة): افتح معلومات التطبيق ← ⋮ ← «السماح بالإعدادات المقيدة»، وبعدها ارجع فعّل الخدمة."
            textSize = 14f
            setPadding(0, pad, 0, pad / 2)
        })
        root.addView(Button(this).apply {
            text = "فتح معلومات التطبيق"
            setOnClickListener {
                startActivity(Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                ))
            }
        })
        root.addView(Button(this).apply {
            text = "مشاركة التطبيق (إرسال APK)"
            setOnClickListener { shareApp() }
        })

        root.addView(settingsBox())

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, pad, 0, 0)
        }
        updTitle = TextView(this).apply { textSize = 16f }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
        mainBtn = Button(this).apply { setOnClickListener { onMain() } }
        stopBtn = Button(this).apply { text = "إيقاف"; setOnClickListener { onStopClick() } }
        row.addView(mainBtn); row.addView(stopBtn)
        panel.addView(updTitle); panel.addView(bar); panel.addView(row)
        root.addView(panel)
        setContentView(ScrollView(this).apply { addView(root) })
        render()

        // فحص التحديث مع كل دخول للتطبيق
        Thread {
            val r = runCatching { Updater.check() }.getOrNull()
            runOnUiThread {
                if (r != null) {
                    info = r
                    updTitle.text = "يتوفر تحديث جديد: ${r.version}\n${r.notes}"
                    panel.visibility = View.VISIBLE
                    render()
                }
            }
        }.start()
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

    private fun seek(label: String, key: String, lo: Int, hi: Int, def: Int, unit: String): LinearLayout {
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
                    previewSw.isChecked = true   // نعرض المكان بلون أثناء التعديل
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

    private fun settingsBox(): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, pad, 0, 0)
        val title = TextView(this)
        title.text = "الإعدادات"
        title.textSize = 20f
        box.addView(title)
        box.addView(sw("إظهار تأثير السحب", "effect", true))
        box.addView(sw("تفعيل الحافة اليمين", "right", true))
        box.addView(sw("تفعيل الحافة اليسار", "left", true))
        previewSw = sw("إظهار مكان السحب بلون (معاينة)", "preview", false)
        box.addView(previewSw)
        box.addView(seek("مسافة السحب لتنفيذ الرجوع (أقل = أسرع وأحسّ، ما تأثر على سرعة الرسم)", "dist", 10, 120, 60, "dp"))
        box.addView(seek("عرض المنطقة", "width", 10, 80, 20, "dp"))
        box.addView(seek("ارتفاع المنطقة", "height", 10, 100, 60, "%"))
        box.addView(seek("مكان المنطقة (من الأعلى للأسفل)", "pos", 0, 100, 50, "%"))
        val reset = Button(this)
        reset.text = "إعادة الضبط الافتراضي"
        reset.setOnClickListener { Cfg.reset(this); recreate() }
        box.addView(reset)
        return box
    }

    // ---------- الحالة والتحديث ----------
    /** يرسل ملف APK التطبيق نفسه لشخص آخر حتى يثبّته، ويا رابط التنزيل احتياط */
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
                    putExtra(
                        Intent.EXTRA_TEXT,
                        "Edge Back: سحب من حافة الشاشة = زر رجوع\n" +
                                "https://github.com/${BuildConfig.REPO}/releases/latest"
                    )
                    clipData = ClipData.newUri(contentResolver, "EdgeBack", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runOnUiThread {
                    startActivity(Intent.createChooser(intent, "مشاركة Edge Back"))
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
