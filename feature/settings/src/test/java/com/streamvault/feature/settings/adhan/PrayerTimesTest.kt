package com.streamvault.feature.settings.adhan

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class PrayerTimesTest {
    private val today = LocalDate.of(2026, 12, 6)
    @Test fun extractsNestedJsonWithoutEvaluatingJavaScript() {
        val config = PrayerTimes.extract("""<script>let confData = {"name":"x}x","times":["06:00","12:00","14:00","16:00","18:00"],"nested":{"value":1}};malicious();</script>""")
        assertEquals("x}x", config.getString("name"))
        assertEquals(5, PrayerTimes.times(config, today, today)?.size)
    }
    @Test fun calendarOmitsSunriseAndUsesRequestedDay() {
        val config = JSONObject("""{"calendar":[{},{},{},{},{},{},{},{},{},{},{},{"7":["06:01","07:40","12:01","14:01","16:01","18:01"]}]}""")
        assertEquals(listOf("06:01","12:01","14:01","16:01","18:01"),
            PrayerTimes.times(config, today.plusDays(1), today))
    }
    @Test fun rejectsDifferentYearCalendarMalformedTimesAndUnorderedTimes() {
        val config = JSONObject("""{"times":["06:00","12:00","14:00","16:00","18:00"]}""")
        assertNull(PrayerTimes.times(config, today.plusYears(1), today))
        assertNull(PrayerTimes.times(JSONObject("""{"times":["26:00","12:00","14:00","16:00","18:00"]}"""), today, today))
        assertNull(PrayerTimes.times(JSONObject("""{"times":["12:00","06:00","14:00","16:00","18:00"]}"""), today, today))
    }
    @Test fun datedCalendarOverridesCachedPreviousDayTimes() {
        val config = JSONObject("""{"times":["06:18","12:23","14:08","16:28","18:21"],"calendar":[{},{},{},{},{},{},{},{},{},{},{},{"6":["06:19","08:18","12:23","14:08","16:28","18:21"]}]}""")
        assertEquals("06:19", PrayerTimes.times(config, today, today)?.first())
    }
    @Test fun mosqueHostAndPathAreStrictlyRestricted() {
        assertTrue(AdhanSettings.validMosqueUrl("https://mawaqit.net/de/m/arrahma-mulheim"))
        for (url in listOf("http://mawaqit.net/de/m/arrahma-mulheim",
            "https://mawaqit.net.evil.test/de/m/arrahma-mulheim",
            "https://user@mawaqit.net/de/m/arrahma-mulheim",
            "https://mawaqit.net/de/m/../../x", "https://mawaqit.net/de/m/x?redirect=evil"))
            assertFalse(AdhanSettings.validMosqueUrl(url))
    }
}
