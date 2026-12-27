package com.example.edgeback

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

object Updater {
    data class Info(val version: String, val apkUrl: String, val notes: String)

    /** نتيجة الفحص: تحديث موجود، أو ماكو تحديث، أو فشل الفحص */
    data class Result(val info: Info?, val error: String?)

    private fun fetch(path: String): String {
        val c = URL("https://api.github.com/repos/${BuildConfig.REPO}/$path")
            .openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 10000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
        return c.inputStream.bufferedReader().readText()
    }

    private fun parseRelease(j: JSONObject): Info? {
        val tag = j.getString("tag_name").removePrefix("v")
        val assets = j.getJSONArray("assets")
        var apk: String? = null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.getString("name").endsWith(".apk")) {
                apk = a.getString("browser_download_url"); break
            }
        }
        return apk?.let { Info(tag, it, j.optString("body")) }
    }

    /** يفحص آخر إصدار ويميز بين "ماكو تحديث" و"فشل الفحص" */
    fun checkResult(): Result = try {
        val info = parseRelease(JSONObject(fetch("releases/latest")))
        if (info != null && isNewer(info.version, BuildConfig.VERSION_NAME))
            Result(info, null)
        else
            Result(null, null)
    } catch (e: Exception) {
        Result(null, e.message ?: "خطأ")
    }

    /** يرجع معلومات التحديث إذا اكو إصدار أحدث، وإلا null */
    fun check(): Info? = checkResult().info

    /** أحدث إصدار أقدم من الحالي، للرجوع إليه إذا خرب تحديث */
    fun previous(): Result = try {
        val arr = JSONArray(fetch("releases?per_page=10"))
        var found: Info? = null
        for (i in 0 until arr.length()) {
            val info = parseRelease(arr.getJSONObject(i)) ?: continue
            if (isNewer(BuildConfig.VERSION_NAME, info.version)) { found = info; break }
        }
        Result(found, null)
    } catch (e: Exception) {
        Result(null, e.message ?: "خطأ")
    }

    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split(".").map { it.toIntOrNull() ?: 0 }
        val l = local.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }
}

/** تحميل يدعم الإيقاف المؤقت والاستئناف (عن طريق Range) */
class Downloader(
    private val url: String,
    private val file: File,
    private val onProgress: (Long, Long) -> Unit,
    private val onDone: () -> Unit,
    private val onError: (String) -> Unit
) {
    @Volatile private var stop = false

    fun start() {
        stop = false
        Thread {
            try {
                val existing = if (file.exists()) file.length() else 0L
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 15000; c.readTimeout = 15000
                if (existing > 0) c.setRequestProperty("Range", "bytes=$existing-")
                val code = c.responseCode
                if (code == 416) { onDone(); return@Thread }   // الملف مكتمل
                val resumed = code == 206
                if (code != 200 && code != 206) { onError("HTTP $code"); return@Thread }
                val start = if (resumed) existing else 0L
                val total = start + c.contentLengthLong
                RandomAccessFile(file, "rw").use { raf ->
                    if (!resumed) raf.setLength(0)
                    raf.seek(start)
                    val buf = ByteArray(32 * 1024)
                    var done = start
                    c.inputStream.use { ins ->
                        while (!stop) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            raf.write(buf, 0, n)
                            done += n
                            onProgress(done, total)
                        }
                    }
                    if (!stop && done >= total) onDone()
                }
            } catch (e: Exception) {
                if (!stop) onError(e.message ?: "خطأ")
            }
        }.start()
    }

    fun pause() { stop = true }
    fun cancel() { stop = true; file.delete() }
}
