package com.streamvault.feature.settings.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.streamvault.core.ui.design.universe.LocalUniverseAppearance
import com.streamvault.core.ui.design.universe.UniverseAction
import com.streamvault.core.ui.design.universe.UniverseCategory
import com.streamvault.core.ui.design.universe.UniverseModel
import com.streamvault.core.ui.design.universe.UniverseScene
import com.streamvault.domain.model.AppTheme
import com.streamvault.feature.settings.R

/** Returns true only while the native Universe settings landing owns this destination.
 * Advanced settings render the original screen, including its adhan and provider sections.
 * The root calls this before creating its ordinary settings scaffold.
 */
@Composable
internal fun UniverseSettingsOverride(
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    onAddProvider: () -> Unit,
    onBack: () -> Unit,
): Boolean {
    val appearance = LocalUniverseAppearance.current ?: return false
    var advanced by remember { mutableStateOf(false) }
    var prayerSettings by remember { mutableStateOf(false) }
    BackHandler(enabled = advanced) { advanced = false }
    if (advanced) return false
    val themeLabels = listOf(
        AppTheme.UNIVERSE_ROYAL to stringResource(R.string.settings_theme_universe_royal),
        AppTheme.UNIVERSE_PRAYER to stringResource(R.string.settings_theme_universe_prayer),
        AppTheme.UNIVERSE_HARAK to stringResource(R.string.settings_theme_universe_harak),
        AppTheme.UNIVERSE_ATLAS to stringResource(R.string.settings_theme_universe_atlas),
        AppTheme.UNIVERSE_GRAPHITE to stringResource(R.string.settings_theme_universe_graphite),
        AppTheme.UNIVERSE_AURORA to stringResource(R.string.settings_theme_universe_aurora),
    )
    UniverseScene(
        appearance = appearance,
        model = UniverseModel(
            title = stringResource(R.string.settings_title),
            providerName = uiState.providers.firstOrNull { it.id == uiState.activeProviderId }?.name,
            settings = true,
            categories = themeLabels.map { (theme, label) ->
                UniverseCategory(theme.storageValue, label, uiState.appTheme == theme) {
                    viewModel.setAppTheme(theme)
                }
            },
            actions = listOf(
                UniverseCategory("provider", stringResource(R.string.universe_settings_provider)) { onAddProvider() },
                UniverseCategory("advanced", stringResource(R.string.universe_settings_advanced)) { advanced = true },
                UniverseCategory("prayer", stringResource(R.string.universe_settings_prayer)) { prayerSettings = true },
                UniverseCategory("themes", stringResource(R.string.universe_settings_original_themes)) { advanced = true },
            ),
        ),
        onNavigate = { action ->
            when (action) {
                UniverseAction.BACK, UniverseAction.HOME -> onBack()
                UniverseAction.PROVIDERS -> onAddProvider()
                else -> advanced = true
            }
        },
    )
    if (prayerSettings) {
        com.streamvault.core.ui.components.dialogs.PremiumDialog(
            title = stringResource(R.string.adhan_title),
            onDismissRequest = { prayerSettings = false },
            content = { SettingsAdhanSection() },
            footer = {
                com.streamvault.core.ui.components.dialogs.PremiumDialogFooterButton(
                    label = stringResource(R.string.settings_cancel),
                    onClick = { prayerSettings = false },
                )
            },
        )
    }
    return true
}
