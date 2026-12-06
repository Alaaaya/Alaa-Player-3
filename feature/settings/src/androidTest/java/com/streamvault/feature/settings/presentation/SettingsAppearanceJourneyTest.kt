package com.streamvault.feature.settings.presentation

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.streamvault.core.ui.theme.StreamVaultTheme
import com.streamvault.core.ui.design.universe.LocalUniverseAppearance
import com.streamvault.core.ui.design.universe.UniverseAppearance
import java.util.concurrent.atomic.AtomicReference
import com.streamvault.domain.model.AppTheme
import com.streamvault.feature.settings.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Clicks the real sidebar and real appearance controls, without a provider network/Hilt fixture.
 * Production pane routing is additionally guarded by SettingsAppearanceNavigationTest.
 */
@RunWith(AndroidJUnit4::class)
class SettingsAppearanceJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun sidebarOpensThemePickerAndAdhanVoiceControls() {
        var selected by mutableIntStateOf(0)
        var theme by mutableStateOf(AppTheme.CLASSIC_BLUE)
        var picker by mutableStateOf(false)
        val context = compose.activity
        val appliedAppearance = AtomicReference<UniverseAppearance?>()
        fun capture(node: SemanticsNodeInteraction, name: String) {
            val bitmap = node.captureToImage().asAndroidBitmap()
            File(context.getExternalFilesDir(null), "$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        compose.setContent {
            StreamVaultTheme(themeId = theme.storageValue) {
                val appearance = LocalUniverseAppearance.current
                SideEffect { appliedAppearance.set(appearance) }
                Row(Modifier.fillMaxSize()) {
                    SettingsNavigationRail(selected, remember { FocusRequester() }, { selected = it }, compact = false)
                    if (SettingsCategory.fromId(selected).directPage == SettingsPage.APPEARANCE) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            SettingsAppearanceControls(
                                themeLabel = stringResource(theme.labelResId()),
                                onOpenThemes = { picker = true },
                            )
                        }
                    }
                }
                if (picker) SettingsThemePickerDialog(theme, { picker = false }, { theme = it; picker = false })
            }
        }
        compose.onNodeWithText(context.getString(R.string.settings_appearance_adhan))
            .performScrollTo().performClick()
        compose.runOnIdle { assertEquals(12, selected) }
        compose.onNodeWithText(context.getString(R.string.adhan_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.adhan_voice)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.settings_theme)).performClick()
        // Original presets remain, and all six imported presets are present in the actual picker.
        val presets = listOf(AppTheme.CLASSIC_BLUE, AppTheme.LIGHT, AppTheme.AMOLED_BLACK,
            AppTheme.UNIVERSE_ROYAL, AppTheme.UNIVERSE_PRAYER, AppTheme.UNIVERSE_HARAK,
            AppTheme.UNIVERSE_ATLAS, AppTheme.UNIVERSE_GRAPHITE, AppTheme.UNIVERSE_AURORA)
        presets.forEach { preset ->
            compose.onNodeWithText(context.getString(preset.labelResId())).assertExists()
        }
        capture(compose.onNode(isDialog()), "appearance_theme_picker")
        compose.onNodeWithText(context.getString(R.string.settings_theme_universe_aurora))
            .performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(AppTheme.UNIVERSE_AURORA, theme)
            assertEquals(UniverseAppearance.AURORA, appliedAppearance.get())
        }
        capture(compose.onRoot(), "appearance_controls_aurora")
        compose.onNodeWithText(context.getString(R.string.adhan_voice)).performClick()
        compose.onNodeWithText(context.getString(R.string.adhan_voice_number, 5)).assertExists()
        capture(compose.onNode(isDialog()), "appearance_adhan_voice_journey")
    }
}
