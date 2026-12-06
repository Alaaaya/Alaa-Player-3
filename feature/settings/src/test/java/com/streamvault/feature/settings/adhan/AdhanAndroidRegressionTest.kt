package com.streamvault.feature.settings.adhan

import android.app.Application
import android.content.Intent
import android.os.Looper
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class AdhanAndroidRegressionTest {
    private lateinit var app: Application
    private var mediaPlayersCreated = 0
    @Before fun reset() {
        app = RuntimeEnvironment.getApplication()
        mediaPlayersCreated = 0
        org.robolectric.shadows.ShadowMediaPlayer.setCreateListener { _, _ -> mediaPlayersCreated++ }
        AdhanSettings.prefs(app).edit().clear().putBoolean("enabled", true).commit()
        while (shadowOf(app).nextStartedService != null) { /* drain previous service intents */ }
    }
    private fun fire(index: Int, enabled: Boolean = true): Boolean {
        AdhanSettings.prefs(app).edit().putBoolean("enabled", enabled).commit()
        var maintenance = false
        val receiver = AdhanReceiver().apply { refresh = { _, done -> maintenance = true; done() } }
        receiver.onReceive(app, Intent(AdhanScheduler.FIRE_ACTION)
            .putExtra(AdhanScheduler.INDEX, index)
            .putExtra("scheduled_at", System.currentTimeMillis()))
        return maintenance
    }
    @Test fun actualMidnightReceiverOnlyRefreshesAndNeverStartsService() {
        assertTrue(fire(-1))
        assertNull(shadowOf(app).nextStartedService)
        assertEquals(0, mediaPlayersCreated)
    }
    @Test fun actualFivePrayerReceiverIndicesStartOnlyAdhanService() {
        for (index in 0..4) {
            assertFalse(fire(index))
            val started = shadowOf(app).nextStartedService
            assertNotNull("Expected foreground playback request for prayer $index", started)
            assertEquals(AdhanService::class.java.name, started!!.component!!.className)
            assertEquals(index, started.getIntExtra(AdhanScheduler.INDEX, -99))
            assertNull(shadowOf(app).nextStartedService)
        }
    }
    @Test fun actualDisabledAndOutOfRangeReceiverNeverStartsService() {
        for (index in listOf(-100, -2, 5, 100, Int.MIN_VALUE)) {
            assertFalse(fire(index))
            assertNull(shadowOf(app).nextStartedService)
        }
        for (index in -1..4) {
            assertFalse(fire(index, enabled = false))
            assertNull(shadowOf(app).nextStartedService)
        }
    }
    @Test fun serviceRejectsMidnightMissingAndInvalidIndexOnMainLooper() {
        assertSame(Looper.getMainLooper(), Looper.myLooper())
        for (index in listOf(-1, -2, 5, Int.MIN_VALUE)) {
            val controller = Robolectric.buildService(AdhanService::class.java).create()
            val service = controller.get()
            val result = service.onStartCommand(Intent(app, AdhanService::class.java)
                .putExtra(AdhanScheduler.INDEX, index), 0, 1)
            assertEquals(android.app.Service.START_NOT_STICKY, result)
            val player = AdhanService::class.java.getDeclaredField("player").apply { isAccessible = true }
            assertNull("Invalid index must never create a MediaPlayer", player.get(service))
            controller.destroy()
            assertEquals(0, mediaPlayersCreated)
        }
    }
    @Test fun notificationDenialNeverStartsService() {
        val manager = app.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        shadowOf(manager).setNotificationsEnabled(false)
        assertFalse(fire(0))
        assertNull(shadowOf(app).nextStartedService)
    }
    @Test @Config(sdk = [31]) fun exactAlarmDenialNeverFallsBackToBackgroundService() {
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertFalse(fire(0))
        assertNull(shadowOf(app).nextStartedService)
    }
    @Test fun defaultIsOffAndStartupNeverRequestsAPlaybackService() {
        AdhanSettings.prefs(app).edit().clear().putString("mosque_url", "").commit()
        assertFalse(AdhanSettings.enabled(app))
        AdhanFeature.initialize(app)
        assertNull(shadowOf(app).nextStartedService)
    }
}
