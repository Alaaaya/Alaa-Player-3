package com.streamvault.core.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** Palette contrast for the Alaa panel activation card (text on its 92% surface, QR plate). */
class PanelActivationContrastTest {
    private val ids = listOf(
        AppPalette.CLASSIC_BLUE_ID, AppPalette.M3_PURPLE_ID, AppPalette.LIGHT_ID,
        AppPalette.FOREST_ID, AppPalette.SUNSET_ID, AppPalette.OCEAN_ID,
        AppPalette.ROSE_ID, AppPalette.AMOLED_BLACK_ID, AppPalette.VINTAGE_ID,
    )

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    @Test
    fun panelCardTextReadableInEveryTheme() {
        ids.forEach { id ->
            val p = AppPalette.forTheme(id).forBrowsing()
            val card = p.surface.copy(alpha = 0.92f).compositeOver(p.canvas)
            mapOf("TextPrimary" to p.textPrimary, "TextSecondary" to p.textSecondary).forEach { (n, ink) ->
                val r = contrast(ink, card)
                println("PANEL $id $n/Card=$r")
                assertTrue("$id $n/Card $r", r >= 4.5f)
            }
            val plate = contrast(Color.Black, Color.White)
            assertTrue("QR plate $plate", plate >= 4.5f)
            val ring = contrast(p.focus, card)
            assertTrue("$id focus/Card $ring", ring >= 3f)
            val cta = contrast(p.onPrimary, p.brand)
            assertTrue("$id CTA $cta", cta >= 4.5f)
        }
    }
}
