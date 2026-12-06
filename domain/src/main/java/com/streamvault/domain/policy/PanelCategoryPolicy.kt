package com.streamvault.domain.policy

import com.streamvault.domain.model.Category
import com.streamvault.domain.model.PanelCategoryOrder
import com.streamvault.domain.model.PanelCategoryPolicy
import com.streamvault.domain.repository.ChannelRepository
import java.text.Normalizer
import java.util.Locale

private val decimalId = Regex("[0-9]{1,64}")
private val generation = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
private val revision = Regex("hc1_[0-9a-f]{64}")
private val mediaKeys = setOf("live", "vod", "series")
private val token = Regex("""[\p{L}\p{N}]+""")

fun panelCategoryPrefix(name: String): String =
    token.find(Normalizer.normalize(name, Normalizer.Form.NFKC))?.value?.uppercase(Locale.ROOT).orEmpty()

private fun validOrder(order: PanelCategoryOrder): Boolean =
    order.prefixes.size <= 128 && order.ids.size <= 10000 &&
        order.prefixes.distinct().size == order.prefixes.size &&
        order.ids.distinct().size == order.ids.size &&
        order.prefixes.all { it.isNotEmpty() && it.length <= 32 && panelCategoryPrefix(it) == it && token.matches(it) } &&
        order.ids.all(decimalId::matches) &&
        when (order.mode) {
            "groups" -> order.ids.isEmpty()
            "manual" -> order.prefixes.isEmpty()
            "server" -> order.prefixes.isEmpty() && order.ids.isEmpty()
            else -> false
        }

/** Fail closed on untrusted configuration; malformed order independently restores server order. */
fun sanitizePanelCategoryPolicy(policy: PanelCategoryPolicy?): PanelCategoryPolicy? = runCatching {
    policy ?: return null
    if (!generation.matches(policy.providerGeneration) || !revision.matches(policy.revision) ||
        !mediaKeys.containsAll(policy.hiddenIds.keys) || !mediaKeys.containsAll(policy.orders.keys) ||
        policy.hiddenIds.values.any { ids -> ids.size > 10000 || ids.any { !decimalId.matches(it) } }) return null
    policy.copy(
        hiddenIds = policy.hiddenIds.mapValues { it.value.toSet() },
        orders = policy.orders.mapValues { (_, order) ->
            if (validOrder(order)) order.copy(prefixes = order.prefixes.toList(), ids = order.ids.toList())
            else PanelCategoryOrder("server", emptyList(), emptyList())
        }
    )
}.getOrNull()

/**
 * Called only on the provider-scoped preference stream. Long database IDs are compared as their
 * exact decimal spelling, so a panel ID "007" intentionally cannot hide or rank database ID 7.
 */
fun applyPanelCategoryPolicy(
    categories: List<Category>,
    policy: PanelCategoryPolicy?,
    media: String
): List<Category> {
    val valid = sanitizePanelCategoryPolicy(policy) ?: return categories
    if (media !in mediaKeys) return categories
    val (personal, provider) = categories.partition { it.isVirtual || it.id == ChannelRepository.ALL_CHANNELS_ID }
    val server = provider.sortedBy { it.providerOrder }
    val order = valid.orders[media]
    val ordered = when (order?.mode) {
        "groups" -> {
            val ranks = order.prefixes.withIndex().associate { it.value to it.index }
            server.sortedBy { ranks[panelCategoryPrefix(it.name)] ?: Int.MAX_VALUE }
        }
        "manual" -> {
            val ranks = order.ids.withIndex().associate { it.value to it.index }
            server.sortedBy { ranks[it.id.toString()] ?: Int.MAX_VALUE }
        }
        else -> server
    }
    val hidden = valid.hiddenIds[media].orEmpty()
    return personal.sortedBy { if (it.id == ChannelRepository.ALL_CHANNELS_ID) 0 else 1 } +
        ordered.mapIndexed { index, category -> category.copy(panelOrder = index) }
            .filterNot { it.id.toString() in hidden }
}
