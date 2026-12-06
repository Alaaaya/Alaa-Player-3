package com.streamvault.feature.settings.adhan

/** A midnight maintenance alarm is never an audio event, even when enabled. */
object AdhanPolicy {
    enum class Action { IGNORE, RESCHEDULE, PLAY }
    fun action(enabled: Boolean, prayerIndex: Int): Action = when {
        !enabled -> Action.IGNORE
        prayerIndex == -1 -> Action.RESCHEDULE
        prayerIndex in 0..4 -> Action.PLAY
        else -> Action.IGNORE
    }
    fun mayPlay(enabled: Boolean, prayerIndex: Int) = action(enabled, prayerIndex) == Action.PLAY
}

object AdhanVoices {
    val assets = listOf("adhan.mp3", "adhan_2.mp3", "adhan_3.mp3", "adhan_4.mp3", "adhan_5.mp3")
    fun assetAt(index: Int) = assets[index.coerceIn(0, assets.lastIndex)]
}
