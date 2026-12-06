package com.streamvault.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.streamvault.core.ui.design.universe.UniversePrayerState
import com.streamvault.feature.settings.adhan.PrayerTimes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Display-only adapter. Scheduling and consent remain exclusively in the Adhan feature. */
@Composable
internal fun rememberUniversePrayerState(enabled:Boolean):UniversePrayerState? {
    val context=LocalContext.current.applicationContext
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val state by produceState<UniversePrayerState?>(null,enabled,lifecycle,context) {
        if(!enabled){value=null;return@produceState}
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
            PrayerTimes.refresh(context){}
            while(isActive){
                value=withContext(Dispatchers.IO){PrayerTimes.snapshot(context)?.let{UniversePrayerState(it.values,it.mosqueLabel,it.next,it.stale)}}
                delay(60_000)
            }
        }
    }
    return state
}
