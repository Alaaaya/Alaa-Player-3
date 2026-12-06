package com.streamvault.feature.settings.adhan

import org.junit.Assert.*
import org.junit.Test

class AdhanPolicyTest {
    @Test fun midnightIsMaintenanceNeverAudio() {
        assertEquals(AdhanPolicy.Action.RESCHEDULE, AdhanPolicy.action(true, -1))
        assertFalse(AdhanPolicy.mayPlay(true, -1))
    }
    @Test fun allFivePrayerIndicesAllowAudioOnlyWhenEnabled() {
        for (index in 0..4) {
            assertEquals(AdhanPolicy.Action.PLAY, AdhanPolicy.action(true, index))
            assertTrue(AdhanPolicy.mayPlay(true, index))
            assertFalse(AdhanPolicy.mayPlay(false, index))
        }
    }
    @Test fun disabledIgnoresMidnightAndEveryIndex() {
        for (index in listOf(Int.MIN_VALUE, -99, -2, -1, 0, 1, 2, 3, 4, 5, 99, Int.MAX_VALUE))
            assertEquals(AdhanPolicy.Action.IGNORE, AdhanPolicy.action(false, index))
    }
    @Test fun missingAndOutOfRangeIndicesNeverPlay() {
        for (index in listOf(Int.MIN_VALUE, -99, -2, 5, 6, 99, Int.MAX_VALUE)) {
            assertEquals(AdhanPolicy.Action.IGNORE, AdhanPolicy.action(true, index))
            assertFalse(AdhanPolicy.mayPlay(true, index))
        }
    }
    @Test fun fiveOriginalAssetNamesAndSafeVoiceFallback() {
        assertEquals(listOf("adhan.mp3", "adhan_2.mp3", "adhan_3.mp3", "adhan_4.mp3", "adhan_5.mp3"), AdhanVoices.assets)
        assertEquals("adhan.mp3", AdhanVoices.assetAt(-1))
        assertEquals("adhan_5.mp3", AdhanVoices.assetAt(99))
    }
}
