package com.streamvault.feature.settings.adhan

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.ZoneId

object AdhanSettings {
    internal fun prefs(context: Context) = context.getSharedPreferences("ap3.adhan.v1", Context.MODE_PRIVATE)
    fun enabled(context: Context) = prefs(context).getBoolean("enabled", false)
    fun voice(context: Context) = prefs(context).getInt("voice", 0).coerceIn(0, 4)
    fun setVoice(context: Context, index: Int) { prefs(context).edit().putInt("voice", index.coerceIn(0, 4)).apply() }
    fun mosqueUrl(context: Context) = prefs(context).getString("mosque_url", "https://mawaqit.net/de/m/arrahma-mulheim").orEmpty()
    fun zoneId(context: Context) = prefs(context).getString("zone", "Europe/Berlin")!!
    fun validMosqueUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host == "mawaqit.net" && uri.port == -1 &&
            uri.userInfo == null && uri.query == null && uri.fragment == null &&
            Regex("/[a-z]{2}/m/[a-zA-Z0-9_-]+/?").matches(uri.path.orEmpty())
    }.getOrDefault(false)
    fun configure(context: Context, url: String, zone: String): Boolean {
        if (!validMosqueUrl(url) || runCatching { ZoneId.of(zone) }.isFailure) return false
        setEnabled(context, false)
        prefs(context).edit().remove("config").remove("date").remove("last")
            .putString("mosque_url", url).putString("zone", zone).apply()
        return true
    }
    fun notificationsAllowed(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context,
            Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 26 ||
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .getNotificationChannel("ap3_adhan")?.importance != NotificationManager.IMPORTANCE_NONE)
    fun exactAllowed(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
    fun setEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("enabled", value).apply()
        if (value) AdhanScheduler.schedule(context) else {
            AdhanScheduler.cancel(context)
            context.stopService(Intent(context, AdhanService::class.java))
        }
    }
}

/** App startup hook. Does not request permissions, enable audio, or start a service. */
object AdhanFeature {
    fun initialize(context: Context) {
        val app = context.applicationContext
        if (AdhanSettings.validMosqueUrl(AdhanSettings.mosqueUrl(app))) {
            AdhanScheduler.schedule(app)
            PrayerTimes.refresh(app) {}
        }
    }
}
