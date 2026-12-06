package com.streamvault.feature.settings.presentation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.streamvault.feature.settings.R

/** Shared by the direct Appearance destination and its navigation regression journey. */
@Composable
internal fun SettingsAppearanceControls(
    themeLabel: String,
    onOpenThemes: () -> Unit,
    themeModifier: Modifier = Modifier,
) {
    ClickableSettingsRow(
        label = stringResource(R.string.settings_theme),
        value = themeLabel,
        onClick = onOpenThemes,
        modifier = themeModifier,
    )
    SettingsAdhanSection()
}

@Composable
internal fun SettingsThemePickerDialog(
    selectedTheme: com.streamvault.domain.model.AppTheme,
    onDismiss: () -> Unit,
    onSelect: (com.streamvault.domain.model.AppTheme) -> Unit,
) {
    PremiumSelectionDialog(
        title = stringResource(R.string.settings_select_theme),
        onDismiss = onDismiss,
    ) {
        com.streamvault.domain.model.AppTheme.entries.forEachIndexed { index, theme ->
            LevelOption(
                level = index,
                text = stringResource(theme.labelResId()),
                currentLevel = if (selectedTheme == theme) index else -1,
                onSelect = { onSelect(theme) },
            )
        }
    }
}
