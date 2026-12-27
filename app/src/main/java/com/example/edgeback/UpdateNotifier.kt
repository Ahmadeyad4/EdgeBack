package com.example.edgeback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/** إشعار عند توفر تحديث جديد، مرة وحدة لكل إصدار */
object UpdateNotifier {
    private const val CHANNEL = "updates"
    private const val ID = 1001

    /** يفحص التحديثات بالخلفية وينبّه إذا اكو إصدار جديد ما انبّه عنه قبل */
    fun checkAndNotify(context: Context) {
        if (!Cfg.bool(context, "notifyUpdate", true)) return
        val info = Updater.check() ?: return
        if (Cfg.str(context, "notifiedVersion", "") == info.version) return
        Cfg.putStr(context, "notifiedVersion", info.version)
        notify(context, info)
    }

    private fun notify(context: Context, info: Updater.Info) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "التحديثات", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(context, CHANNEL)
        else
            @Suppress("DEPRECATION") Notification.Builder(context)
        val n = builder
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("يتوفر تحديث جديد لـ Edge Back")
            .setContentText("الإصدار ${info.version} جاهز، اضغط للتحميل")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(ID, n) }
    }
}
