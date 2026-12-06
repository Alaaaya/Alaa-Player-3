package com.streamvault.feature.catalog.presentation

import com.streamvault.core.navigation.AppDestination
import com.streamvault.core.ui.design.universe.UniverseAction
import com.streamvault.domain.model.VirtualCategoryIds

internal fun UniverseAction.catalogDestination(): AppDestination = when(this) {
    UniverseAction.HOME, UniverseAction.BACK -> AppDestination.Home
    UniverseAction.LIVE -> AppDestination.LiveTv()
    UniverseAction.MOVIES -> AppDestination.Movies
    UniverseAction.SERIES -> AppDestination.Series
    UniverseAction.PROVIDERS -> AppDestination.ProviderSetup()
    UniverseAction.SEARCH -> AppDestination.Search()
    UniverseAction.FAVORITES -> AppDestination.LiveTv(VirtualCategoryIds.FAVORITES)
    UniverseAction.RECENT -> AppDestination.LiveTv(VirtualCategoryIds.RECENT)
    UniverseAction.SETTINGS, UniverseAction.REFRESH -> AppDestination.Settings()
}
