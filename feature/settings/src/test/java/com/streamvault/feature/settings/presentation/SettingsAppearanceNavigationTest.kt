package com.streamvault.feature.settings.presentation

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SettingsAppearanceNavigationTest {
    @Test fun `appearance has visible independent sidebar identity and opens its page directly`() {
        val appearance = SettingsCategory.entries.single { it.legacyId == 12 }
        assertEquals(SettingsCategory.APPEARANCE, appearance)
        assertEquals(SettingsPage.APPEARANCE, appearance.directPage)
        assertEquals(listOf(SettingsPage.APPEARANCE), appearance.pages)
        assertFalse(SettingsCategory.APP.pages.contains(SettingsPage.APPEARANCE))
        assertEquals(9, SettingsCategory.APP.legacyId)
        assertEquals(5, SettingsCategory.BACKUP.legacyId)
        assertEquals(SettingsCategory.entries.size, SettingsCategory.entries.map { it.legacyId }.distinct().size)
    }

    @Test fun `production pane and search wire the sidebar category to actual appearance controls`() {
        val root = File("src/main/java/com/streamvault/feature/settings/presentation")
        val pane = File(root, "SettingsContentPane.kt").readText()
        assertTrue(pane.contains("mutableStateOf<SettingsPage?>(category.directPage)"))
        assertTrue(pane.contains("selectedCategory in listOf(2, 8, 9, 12)"))
        val browsing = File(root, "SettingsBrowsingSection.kt").readText()
        assertTrue(browsing.contains("SettingsAppearanceControls("))
        val controls = File(root, "SettingsAppearanceControls.kt").readText()
        assertTrue(controls.contains("SettingsAdhanSection()"))
        assertTrue(controls.contains("AppTheme.entries.forEachIndexed"))
        val search = File(root, "SettingsSearchSurface.kt").readText()
        assertFalse(search.contains("SettingsCategory.APP, SettingsPage.APPEARANCE"))
        assertTrue(search.contains("SettingsCategory.APPEARANCE, SettingsPage.APPEARANCE"))
    }
}
