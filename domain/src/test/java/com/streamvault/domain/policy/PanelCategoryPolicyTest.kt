package com.streamvault.domain.policy

import com.streamvault.domain.model.*
import com.streamvault.domain.repository.ChannelRepository
import org.junit.Assert.*
import org.junit.Test

class PanelCategoryPolicyTest {
    private val rows = listOf(
        Category(7, name = "DE | News", providerOrder = 2),
        Category(3, name = "[AR] Sport", providerOrder = 0),
        Category(4, name = "ART Docs", providerOrder = 1),
        Category(9, name = "AR Films", providerOrder = 3)
    )
    private fun policy(order: PanelCategoryOrder? = null, hidden: Map<String, Set<String>> = emptyMap()) =
        PanelCategoryPolicy("11111111-1111-1111-1111-111111111111", "hc1_" + "a".repeat(64),
            hidden, order?.let { mapOf("live" to it) }.orEmpty())
    private fun ids(p: PanelCategoryPolicy?, media: String = "live", input: List<Category> = rows) =
        applyPanelCategoryPolicy(input, p, media).map { it.id }

    @Test fun absentPolicyDoesNotTouchOtherProviders() {
        assertEquals(listOf(7L, 3L, 4L, 9L), ids(null))
        assertTrue(applyPanelCategoryPolicy(rows, null, "live").all { it.panelOrder == null })
    }
    @Test fun groupsAreStableExactAndExplicit() {
        assertEquals(listOf(3L, 9L, 7L, 4L),
            ids(policy(PanelCategoryOrder("groups", listOf("AR", "DE"), emptyList()))))
        assertEquals(listOf(7L, 3L, 9L, 4L),
            ids(policy(PanelCategoryOrder("groups", listOf("DE", "AR"), emptyList()))))
    }
    @Test fun serverMissingDisabledAndMalformedRestoreOriginalOrder() {
        val expected = listOf(3L, 4L, 7L, 9L)
        assertEquals(expected, ids(policy()))
        for (order in listOf(
            PanelCategoryOrder("server", emptyList(), emptyList()),
            PanelCategoryOrder("unknown", listOf("AR"), emptyList()),
            PanelCategoryOrder("groups", listOf("AR", "AR"), emptyList()),
            PanelCategoryOrder("manual", emptyList(), listOf("3", "3")),
            PanelCategoryOrder("groups", listOf("AR"), listOf("3"))
        )) assertEquals(expected, ids(policy(order)))
    }
    @Test fun manualKnownUniqueIdsThenNewServerOrderAndOpaqueIds() {
        assertEquals(listOf(9L, 3L, 4L, 7L),
            ids(policy(PanelCategoryOrder("manual", emptyList(), listOf("007", "999", "9", "3")))))
        assertEquals(listOf(3L, 4L, 7L, 9L), ids(policy(hidden = mapOf("live" to setOf("007")))))
        assertEquals(listOf(3L, 4L, 9L), ids(policy(hidden = mapOf("live" to setOf("7")))))
    }
    @Test fun unicodeNfkcAndTokenExtraction() {
        assertEquals("AR", panelCategoryPrefix("［ＡＲ］ News"))
        assertEquals("4K", panelCategoryPrefix("4K|News"))
        assertEquals("8K", panelCategoryPrefix("8K|News"))
        assertEquals("UK", panelCategoryPrefix("UK|News"))
        assertEquals("العربية", panelCategoryPrefix("★ العربية | خبر"))
        assertEquals("STRASSE", panelCategoryPrefix("straße | News"))
        assertEquals("", panelCategoryPrefix("☆ | "))
        val supplementaryLetter = String(Character.toChars(0x10428))
        assertEquals(supplementaryLetter.uppercase(java.util.Locale.ROOT), panelCategoryPrefix("[" + supplementaryLetter + "]"))
    }
    @Test fun mediaVisibilityAndOrdersAreIndependent() {
        val p = policy(PanelCategoryOrder("manual", emptyList(), listOf("9")),
            mapOf("vod" to setOf("3"), "series" to setOf("4"), "live" to setOf("7")))
        assertEquals(listOf(9L, 3L, 4L), ids(p))
        assertEquals(listOf(4L, 7L, 9L), ids(p, "vod"))
        assertEquals(listOf(3L, 7L, 9L), ids(p, "series"))
    }
    @Test fun virtualRowsNeverHiddenAndAllRemainsFirst() {
        val virtual = Category(-55, name = "Local", isVirtual = true)
        val all = Category(ChannelRepository.ALL_CHANNELS_ID, name = "All")
        val out = applyPanelCategoryPolicy(listOf(virtual) + rows + all,
            policy(hidden = mapOf("live" to setOf("7"))), "live")
        assertEquals(listOf(all.id, virtual.id, 3L, 4L, 9L), out.map { it.id })
        assertNull(out.first().panelOrder)
    }
    @Test fun panelOrderSurvivesLocalSortButLocalHidingStillApplies() {
        val managed = applyPanelCategoryPolicy(rows,
            policy(PanelCategoryOrder("manual", emptyList(), listOf("9", "7"))), "live")
        for (sort in CategorySortMode.entries) {
            assertEquals(listOf(9L, 7L, 4L),
                applyProviderCategoryDisplayPreferences(managed, setOf(3), sort, listOf(4, 7, 9)).map { it.id })
        }
        assertEquals(listOf(3L, 4L, 7L, 9L),
            applyPanelCategoryPolicy(rows, policy(), "live").map { it.id })
    }
    @Test fun replacementNeverRetainsPreviousGenerationLeaves() {
        val old = policy(PanelCategoryOrder("manual", emptyList(), listOf("9")), mapOf("live" to setOf("7")))
        val replacement = policy().copy(providerGeneration = "22222222-2222-2222-2222-222222222222")
        assertEquals(listOf(9L, 3L, 4L), ids(old))
        assertEquals(listOf(3L, 4L, 7L, 9L), ids(replacement))
        assertNull(sanitizePanelCategoryPolicy(old.copy(providerGeneration = "credential")))
        assertNull(sanitizePanelCategoryPolicy(old.copy(revision = "secret")))
        assertNull(sanitizePanelCategoryPolicy(old.copy(hiddenIds = mapOf("live" to setOf("https://secret")))))
    }
}
