package app.simy.study

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.LocalDate
import java.util.Calendar

private const val STREAK_CHANNEL = "simy_streak_reminder"

class StreakReminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val today = LocalDate.now()
        val accounts = LocalAccounts(context)
        val prefs = accounts.profile(accounts.current)
        val studied = prefs.getInt("day:$today", 0)
        if (studied == 0) {
            showReminder(context)
        }
        // Schedule next day's reminder at 8:30 PM.
        schedule(context)
    }

    private fun showReminder(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    STREAK_CHANNEL,
                    "Daily Streak Reminder",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
        val open = PendingIntent.getActivity(
            context,
            801,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val note = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, STREAK_CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }.setSmallIcon(R.drawable.simy)
            .setContentTitle("Keep your study streak alive 🔥")
            .setContentText("You haven't logged study time today. A short focus session counts!")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(801, note) }
    }

    companion object {
        fun schedule(context: Context) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 20)
                set(Calendar.MINUTE, 30)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            val pi = PendingIntent.getBroadcast(
                context,
                801,
                Intent(context, StreakReminder::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            }
        }
    }
}
