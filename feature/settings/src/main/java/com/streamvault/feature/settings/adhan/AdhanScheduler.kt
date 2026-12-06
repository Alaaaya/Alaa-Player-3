package com.streamvault.feature.settings.adhan

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date

object AdhanScheduler {
    const val FIRE_ACTION = "com.alaa.player3.ADHAN_FIRE"
    const val INDEX = "prayer_index"
    private const val BASE = 7540
    private fun alarm(context: Context, index: Int, at: Long = 0): PendingIntent =
        PendingIntent.getBroadcast(context, BASE + index + 1,
            Intent(context, AdhanReceiver::class.java).setAction(FIRE_ACTION)
                .putExtra(INDEX, index).putExtra("scheduled_at", at),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun cancel(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (index in -1..4) { val pi = alarm(context, index); manager.cancel(pi); pi.cancel() }
    }
    /** No inexact prayer fallback on Android 12+, it would not grant background FGS eligibility. */
    fun schedule(context: Context, now: Long = System.currentTimeMillis()): Int {
        cancel(context)
        if (!AdhanSettings.enabled(context)) return 0
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val zone = ZoneId.of(AdhanSettings.zoneId(context))
        val local = Instant.ofEpochMilli(now).atZone(zone)
        val midnight = local.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        // Maintenance never starts foreground playback and needs no exact alarm grant.
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, midnight, alarm(context, -1, midnight))
        if (!AdhanSettings.exactAllowed(context) || !AdhanSettings.notificationsAllowed(context)) return 0
        val snapshot = PrayerTimes.snapshot(context, Date(now)) ?: return 0
        if (snapshot.stale) return 0
        var count = 0
        snapshot.values.forEachIndexed { index, time ->
            val at = local.toLocalDate().atTime(LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()
            if (at > now) {
                try {
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(context, index, at))
                    count++
                } catch (_: SecurityException) { return count }
            }
        }
        return count
    }
}

class AdhanReceiver : BroadcastReceiver() {
    internal var refresh: (Context, () -> Unit) -> Unit = PrayerTimes::refresh
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AdhanScheduler.FIRE_ACTION) {
            // Boot/clock/package/permission events only schedule. Never start media here.
            AdhanScheduler.schedule(context)
            return
        }
        val index = intent.getIntExtra(AdhanScheduler.INDEX, Int.MIN_VALUE)
        when (AdhanPolicy.action(AdhanSettings.enabled(context), index)) {
            AdhanPolicy.Action.IGNORE -> return
            AdhanPolicy.Action.RESCHEDULE -> {
                AdhanScheduler.schedule(context)
                val pending = goAsync()
                refresh(context) { pending?.finish() }
                return
            }
            AdhanPolicy.Action.PLAY -> Unit
        }
        val scheduled = intent.getLongExtra("scheduled_at", 0)
        val delta = System.currentTimeMillis() - scheduled
        if (scheduled <= 0 || delta !in 0..300_000L ||
            !AdhanSettings.exactAllowed(context) || !AdhanSettings.notificationsAllowed(context)) return
        // Start synchronously inside the user-enabled EXACT alarm's exemption window.
        try {
            val service = Intent(context, AdhanService::class.java)
                .putExtra(AdhanScheduler.INDEX, index).putExtra("scheduled_at", scheduled)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(service)
            else context.startService(service)
        } catch (_: IllegalStateException) {
            AdhanSettings.prefs(context).edit().putBoolean("background_blocked", true).apply()
        } catch (_: SecurityException) {
            AdhanSettings.prefs(context).edit().putBoolean("background_blocked", true).apply()
        }
    }
}
