package com.streamvault.feature.settings.adhan

import android.content.Context
import org.json.JSONObject
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.Instant
import java.util.Date
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

/** Mawaqit public confData, parsed strictly as JSON, never evaluated as JavaScript.
 * Default public mosque is Masjid Ar-Rahma Mülheim. No account or user identifier.
 */
object PrayerTimes {
    private val executor = Executors.newSingleThreadExecutor()
    private val refreshing = AtomicBoolean(false)
    data class Snapshot(val values: List<String>, val next: Int, val stale: Boolean,
        val mosqueLabel: String, val zoneId: String)
    fun extract(html: String): JSONObject {
        val match = Regex("\\bconfData\\s*=\\s*").find(html) ?: error("No configuration")
        val start = html.indexOf('{', match.range.last + 1)
        require(start >= 0)
        var depth = 0
        var quoted = false
        var escaped = false
        for (i in start until html.length) {
            val c = html[i]
            if (quoted) {
                if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false
            } else if (c == '"') quoted = true
            else if (c == '{') depth++
            else if (c == '}' && --depth == 0) return JSONObject(html.substring(start, i + 1))
        }
        error("Incomplete configuration")
    }
    fun times(config: JSONObject, date: LocalDate, fetched: LocalDate): List<String>? {
        // Never reuse an annual calendar for another year.
        if (date.year != fetched.year) return null
        val today = if (date == fetched) config.optJSONArray("times") else null
        val row = config.optJSONArray("calendar")?.optJSONObject(date.monthValue - 1)
            ?.optJSONArray(date.dayOfMonth.toString())
        // Public pages can cache yesterday's "times"; the dated calendar row is authoritative.
        val values = if (row != null && row.length() >= 6) listOf(0, 2, 3, 4, 5).map { row.optString(it) }
            else if (today != null && today.length() == 5) (0..4).map { today.optString(it) }
            else return null
        return values.takeIf { it.all { time -> Regex("([01]\\d|2[0-3]):[0-5]\\d").matches(time) } &&
            it.zipWithNext().all { (a, b) -> a < b } }
    }
    fun snapshot(context: Context, now: Date = Date()): Snapshot? = runCatching {
        val prefs = AdhanSettings.prefs(context)
        val config = JSONObject(prefs.getString("config", null) ?: return null)
        val fetched = LocalDate.parse(prefs.getString("date", null) ?: return null)
        val zone = ZoneId.of(AdhanSettings.zoneId(context))
        val localNow = now.toInstant().atZone(zone)
        val current = times(config, localNow.toLocalDate(), fetched)
        val values = current ?: times(config, fetched, fetched) ?: return null
        val time = localNow.toLocalTime().withSecond(0).withNano(0)
        val next = if (current == null) -1 else values.indexOfFirst { LocalTime.parse(it) > time }
            .let { if (it < 0) 0 else it }
        Snapshot(values, next, current == null, config.optString("name", ""), zone.id)
    }.getOrNull()

    /** Async bounded network read. Callback runs on worker; post to main for UI. */
    fun refresh(context: Context, done: () -> Unit) {
        if (!refreshing.compareAndSet(false, true)) { done(); return }
        val app = context.applicationContext
        executor.execute {
            try {
                val url = AdhanSettings.mosqueUrl(app)
                require(AdhanSettings.validMosqueUrl(url))
                val conn = URL(url).openConnection() as HttpsURLConnection
                conn.setRequestProperty("User-Agent", "AlaaPlayer3/1.0 (prayer-times)")
                conn.connectTimeout = 2500
                conn.readTimeout = 2500
                conn.instanceFollowRedirects = false
                try {
                    require(conn.responseCode == 200)
                    val deadline = System.nanoTime() + 4_000_000_000L
                    val bytes = conn.inputStream.use { input ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            require(System.nanoTime() < deadline)
                            val count = input.read(buffer)
                            if (count < 0) break
                            require(output.size() + count <= 500_000)
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                    val config = extract(String(bytes, Charsets.UTF_8))
                    val today = Instant.now().atZone(ZoneId.of(AdhanSettings.zoneId(app))).toLocalDate()
                    require(times(config, today, today) != null)
                    // A user changing mosque while a fetch is running must not receive the old cache.
                    if (url == AdhanSettings.mosqueUrl(app)) {
                        AdhanSettings.prefs(app).edit().putString("config", config.toString())
                            .putString("date", today.toString()).apply()
                        AdhanScheduler.schedule(app)
                    }
                } finally { conn.disconnect() }
            } catch (_: Exception) {
                // Preserve last good cache; stale snapshots are display-only.
            } finally { refreshing.set(false); done() }
        }
    }
}
