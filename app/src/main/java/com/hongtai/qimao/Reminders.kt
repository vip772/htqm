package com.hongtai.qimao

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.database.sqlite.transaction
import com.hongtai.qimao.data.ACTIVE_TASKS
import com.hongtai.qimao.data.number

private const val DUE = "com.hongtai.qimao.DUE"

class DueReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            DUE, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> Unit
            else -> return
        }
        val pending = goAsync()
        (context.applicationContext as HongtaiApp).reconcileReminders { pending.finish() }
    }
}

/** At most one inexact, replaceable alarm and one notification. No names or numbers in either. */
object Reminders {
    const val OPEN = "com.hongtai.qimao.FOLLOW_UP"
    private const val CHANNEL = "follow_up"
    private const val NOTICE = 20
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    @Synchronized fun sync(app: HongtaiApp) {
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val event = PendingIntent.getBroadcast(app, 0, Intent(app, DueReceiver::class.java).setAction(DUE), FLAGS)
        if (!app.prefs.getBoolean("remind", false) || !allowed(app)) {
            alarms.cancel(event)
            manager.cancel(NOTICE)
            return
        }
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "跟进提醒", NotificationManager.IMPORTANCE_DEFAULT))
        val now = System.currentTimeMillis()
        val next = app.db.writableDatabase.transaction {
            val pending = "$ACTIVE_TASKS AND t.done IS NULL"
            if (number("SELECT COUNT(*) FROM $pending AND t.notified=0 AND t.due<=?", "$now") > 0L) {
                val open = Intent(app, MainActivity::class.java).setAction(OPEN)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                val notice = Notification.Builder(app, CHANNEL)
                    .setSmallIcon(R.drawable.ic_due)
                    .setContentTitle("宏泰汽贸 · 跟进提醒")
                    .setContentText("有待跟进事项已到时间，点击查看。")
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setContentIntent(PendingIntent.getActivity(app, 0, open, FLAGS))
                    .setAutoCancel(true).build()
                if (Build.VERSION.SDK_INT < 33 || app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                    manager.notify(NOTICE, notice)
                    execSQL("UPDATE tasks SET notified=1 WHERE id IN (SELECT t.id FROM $pending AND t.due<=?)", arrayOf(now))
                }
            } else if (number("SELECT COUNT(*) FROM $pending AND t.due<=?", "$now") == 0L) {
                manager.cancel(NOTICE)
            }
            number("SELECT COALESCE(MIN(t.due),0) FROM $pending AND t.notified=0 AND t.due>?", "$now")
        }
        if (next == 0L) alarms.cancel(event) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, event)
    }
}
