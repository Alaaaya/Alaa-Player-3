package com.streamvault.feature.provider.panel

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PanelCategoryPolicyParserTest {
    private fun raw(order: String = "null", generation: String = "11111111-1111-1111-1111-111111111111") =
        """{"category_settings_version":1,"category_provider_generation":"$generation",
            "category_config_revision":"hc1_${"a".repeat(64)}",
            "hidden_category_ids":{"live":["007","3"],"vod":[],"series":[]},"category_order":$order}"""
    private fun parse(order: String = "null") = PanelCategoryPolicyParser.parse(Json.parseToJsonElement(raw(order)).jsonObject)!!
    private fun entry(mode: String = "groups", enabled: String = "true", prefixes: String = "[\"AR\",\"4K\",\"UK\"]", ids: String = "[]", version: String = "0") =
        """{"live":{"enabled":$enabled,"mode":"$mode","prefixes":$prefixes,"ids":$ids,"version":$version}}"""

    @Test fun exactFieldsPreserveOpaqueVisibilityAndExplicitGroups() {
        val policy = parse(entry())
        assertEquals(setOf("007", "3"), policy.hiddenIds["live"])
        assertEquals(listOf("AR", "4K", "UK"), policy.orders["live"]!!.prefixes)
    }
    @Test fun disabledMissingServerAndMalformedOrdersRetainHideAndRestoreServer() {
        for (order in listOf("null", "{}", entry(enabled = "false"), entry(mode = "server"),
            entry(prefixes = "[\"AR\",\"AR\"]"), entry(ids = "[\"7\"]"),
            entry(version = "-1"), entry(version = "9007199254740992"), entry(version = "\"1\""),
            entry(prefixes = "[\"ar\"]"), entry(prefixes = "[\"AR|\"]"))) {
            val p = parse(order)
            assertTrue(p.orders.isEmpty())
            assertEquals(setOf("007", "3"), p.hiddenIds["live"])
        }
    }
    @Test fun manualDoesNotCoerceDecimalSpellingAndMediaRemainSeparate() {
        val p = parse(entry(mode = "manual", prefixes = "[]", ids = "[\"007\",\"9\"]"))
        assertEquals(listOf("007", "9"), p.orders["live"]!!.ids)
        assertNull(p.orders["vod"])
    }
    @Test fun unsupportedOrInvalidVisibilityExtensionIsIgnored() {
        for (json in listOf(raw().replace("\"category_settings_version\":1", "\"category_settings_version\":2"),
            raw().replace("[\"007\",\"3\"]", "[3]"), raw().replace("[\"007\",\"3\"]", "[\"-1\"]"),
            raw(generation = "not-a-generation"), raw().replace("hc1_", "hc2_"))) {
            assertNull(PanelCategoryPolicyParser.parse(Json.parseToJsonElement(json).jsonObject))
        }
    }
    @Test fun settingsChangeDoesNotChangeSourceFingerprint() {
        val first = PanelConfigParser.parse("""{"status":"active","playlists":[${raw(entry()).dropLast(1)},"id":"p","type":"m3u","url":"https://example.invalid/list"}]}""").playlists.single()
        assertNotNull(first.categoryPolicy)
        assertEquals(first.fingerprint(), first.copy(categoryPolicy = null).fingerprint())
    }
}
