package com.chiraglabs.meru.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TagTonesTest {

    private val lightSurfaces = listOf(0xFFFFFFFFL, 0xFFECEFF4L, 0xFFFAF4E5L, 0xFFF4F4F5L)
    private val darkSurfaces = listOf(0xFF201D18L, 0xFF2E3440L, 0xFF121214L, 0xFF282828L, 0xFF000000L)

    @Test
    fun `oklch conversion matches the reference red`() {
        assertEquals(0xFFFF0000L, Oklch.toArgb(0.62796, 0.25768, 29.2339))
    }

    @Test
    fun `hash order is stable so auto coloured tags keep their colour`() {
        assertEquals(
            listOf("blue", "emerald", "coral", "amber", "ocean", "lavender", "rose", "slate"),
            TagTones.keys,
        )
    }

    @Test
    fun `every tag dot meets 3 to 1 against every theme surface`() {
        for ((dark, surfaces) in listOf(false to lightSurfaces, true to darkSurfaces)) {
            TagTones.keys.forEach { key ->
                val main = TagTones.tone(key, dark).main
                surfaces.forEach { s ->
                    val c = Oklch.contrast(main, s)
                    assertTrue("$key dark=$dark on ${s.toString(16)}: $c", c >= 3.0)
                }
            }
        }
    }

    /** Theme onSurface ("ink") colours: the fill of a selected tag chip. */
    private val lightInks = listOf(0xFF1B1A17L, 0xFF435155L, 0xFF2E3440L, 0xFF09090BL)
    private val darkInks = listOf(0xFFEDEAE4L, 0xFFEBDBB2L, 0xFFECEFF4L, 0xFFFFFFFFL)

    @Test
    fun `dot on a selected ink chip meets 3 to 1`() {
        for ((dark, inks) in listOf(false to lightInks, true to darkInks)) {
            TagTones.keys.forEach { key ->
                val dot = TagTones.tone(key, dark).inverse
                inks.forEach { ink ->
                    val c = Oklch.contrast(dot, ink)
                    assertTrue("$key dark=$dark on ${ink.toString(16)}: $c", c >= 3.0)
                }
            }
        }
    }

    @Test
    fun `hues carry equal perceived weight`() {
        for (dark in listOf(false, true)) {
            val lightness = TagTones.keys.map { Oklch.lightnessOf(TagTones.tone(it, dark).main) }
            assertTrue("spread ${lightness.max() - lightness.min()}", lightness.max() - lightness.min() < 0.02)
        }
    }
}
