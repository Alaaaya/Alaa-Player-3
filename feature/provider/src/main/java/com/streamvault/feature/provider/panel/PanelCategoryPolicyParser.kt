package com.streamvault.feature.provider.panel

import com.streamvault.domain.model.PanelCategoryOrder
import com.streamvault.domain.model.PanelCategoryPolicy
import java.text.Normalizer
import java.util.Locale
import kotlinx.serialization.json.*

/** Optional extension of the version-one category visibility protocol. No credential fields. */
internal object PanelCategoryPolicyParser {
    private val uuid = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
    private val revision = Regex("hc1_[0-9a-f]{64}")
    private val decimal = Regex("[0-9]{1,64}")
    private val token = Regex("^[^\\p{L}\\p{N}]*([\\p{L}\\p{N}]+)")
    private val media = listOf("live", "vod", "series")

    fun parse(playlist: JsonObject): PanelCategoryPolicy? {
        val version = playlist["category_settings_version"] as? JsonPrimitive ?: return null
        if (version.isString || version.intOrNull != 1) return null
        val generation = playlist.string("category_provider_generation") ?: return null
        val rev = playlist.string("category_config_revision") ?: return null
        if (!uuid.matches(generation) || !revision.matches(rev)) return null
        val hidden = playlist["hidden_category_ids"] as? JsonObject ?: return null
        val hiddenIds = mutableMapOf<String, Set<String>>()
        for (type in media) {
            val values = strings(hidden[type], 10000, decimal::matches) ?: return null
            hiddenIds[type] = values.toSet()
        }
        val orders = playlist["category_order"] as? JsonObject
        return PanelCategoryPolicy(generation, rev, hiddenIds,
            media.mapNotNull { type -> order(orders?.get(type))?.let { type to it } }.toMap())
    }

    private fun order(value: JsonElement?): PanelCategoryOrder? {
        val obj = value as? JsonObject ?: return null
        val enabled = obj["enabled"] as? JsonPrimitive ?: return null
        if (enabled.isString || enabled.booleanOrNull != true) return null
        val mode = obj.string("mode")?.takeIf { it == "groups" || it == "manual" } ?: return null
        val version = obj["version"] as? JsonPrimitive ?: return null
        if (version.isString || version.longOrNull?.let { it in 0..9007199254740991L } != true) return null
        val prefixes = strings(obj["prefixes"], 128) { text ->
            text.isNotEmpty() && text.length <= 32 &&
                token.find(Normalizer.normalize(text, Normalizer.Form.NFKC))
                    ?.groupValues?.get(1)?.uppercase(Locale.ROOT) == text
        } ?: return null
        val ids = strings(obj["ids"], 10000, decimal::matches) ?: return null
        if ((mode == "groups" && ids.isNotEmpty()) || (mode == "manual" && prefixes.isNotEmpty())) return null
        return PanelCategoryOrder(mode, prefixes, ids)
    }

    private fun strings(value: JsonElement?, max: Int, valid: (String) -> Boolean): List<String>? {
        val array = value as? JsonArray ?: return null
        if (array.size > max) return null
        val result = array.map { element ->
            val item = element as? JsonPrimitive ?: return null
            if (!item.isString || !valid(item.content)) return null
            item.content
        }
        return result.takeIf { it.distinct().size == it.size }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
