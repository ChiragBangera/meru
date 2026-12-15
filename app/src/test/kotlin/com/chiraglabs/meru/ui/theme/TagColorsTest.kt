package com.chiraglabs.meru.ui.theme

import com.chiraglabs.meru.data.TagEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagColorsTest {

    @Test
    fun `tag colors resolve all 8 preset keys for light and dark themes`() {
        val keys = TagAccentPalette.keys
        assertEquals(8, keys.size)

        for (key in keys) {
            val lightAccent = TagAccentPalette.resolve(colorKey = key, id = 1L, name = "Test", darkTheme = false)
            val darkAccent = TagAccentPalette.resolve(colorKey = key, id = 1L, name = "Test", darkTheme = true)

            assertEquals(key, lightAccent.key)
            assertEquals(key, darkAccent.key)
            assertNotNull(lightAccent.main)
            assertEquals(darkAccent.main, lightAccent.inverseMain)
            assertNotNull(darkAccent.main)
            assertEquals(lightAccent.main, darkAccent.inverseMain)
        }
    }

    @Test
    fun `auto colorKey falls back to deterministic hash index`() {
        val tag1 = TagEntity(id = 1L, name = "Coding", normalizedName = "coding", colorKey = null)
        val tag2 = TagEntity(id = 2L, name = "Reading", normalizedName = "reading", colorKey = "auto")

        val accent1 = TagAccentPalette.resolve(tag1, darkTheme = false)
        val accent2 = TagAccentPalette.resolve(tag2, darkTheme = false)

        assertTrue(accent1.key in TagAccentPalette.keys)
        assertTrue(accent2.key in TagAccentPalette.keys)
    }

    @Test
    fun `explicit colorKey overrides deterministic hash`() {
        val tag = TagEntity(id = 1L, name = "Coding", normalizedName = "coding", colorKey = "coral")
        val accent = TagAccentPalette.resolve(tag, darkTheme = false)

        assertEquals("coral", accent.key)
        assertEquals("Coral", accent.name)
    }

    @Test
    fun `tag icon palette maps options and emojis correctly`() {
        assertEquals(20, TagIconPalette.options.size)
        val codeOpt = TagIconPalette.find("code")
        assertNotNull(codeOpt)
        assertEquals("💻", codeOpt?.emoji)

        val emojiMatch = TagIconPalette.find("📚")
        assertNotNull(emojiMatch)
        assertEquals("book", emojiMatch?.key)

        val nullMatch = TagIconPalette.find(null)
        assertEquals(null, nullMatch)
    }
}
