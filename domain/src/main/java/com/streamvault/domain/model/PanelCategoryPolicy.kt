package com.streamvault.domain.model

/** Sanitized panel configuration only. Never contains URLs, credentials or device tokens. */
data class PanelCategoryOrder(val mode: String, val prefixes: List<String>, val ids: List<String>)

data class PanelCategoryPolicy(
    val providerGeneration: String,
    val revision: String,
    val hiddenIds: Map<String, Set<String>>,
    val orders: Map<String, PanelCategoryOrder>
)
