package com.streamvault.core.ui.design.universe

internal object UniverseTitles {
    fun badgeFor(entry: UniverseEntry): String? = Regex("(?i)\\b(4K|UHD|FHD|1080p|720p|HD)\\b").find(entry.name)?.value?.uppercase()
}
