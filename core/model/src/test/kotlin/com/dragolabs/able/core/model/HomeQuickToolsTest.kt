package com.dragolabs.able.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeQuickToolsTest {

    @Test
    fun `missing value gives the default five tools`() {
        assertEquals(HomeQuickTools.DEFAULT, HomeQuickTools.decode(null))
        assertEquals(5, HomeQuickTools.DEFAULT.size)
    }

    @Test
    fun `blank value is a deliberate empty list`() {
        assertEquals(emptyList<ToolId>(), HomeQuickTools.decode(""))
    }

    @Test
    fun `encode and decode keep the order`() {
        val tools = listOf(ToolId.COMPASS, ToolId.TORCH, ToolId.OBD)
        assertEquals(tools, HomeQuickTools.decode(HomeQuickTools.encode(tools)))
    }

    @Test
    fun `sanitize drops unknown and duplicate keys`() {
        val result = HomeQuickTools.sanitize(listOf("torch", "nope", "gps", "torch", " level "))
        assertEquals(listOf(ToolId.TORCH, ToolId.GPS, ToolId.LEVEL), result.tools)
        assertEquals(2, result.rejected)
    }

    @Test
    fun `sanitize keeps at most eight tools`() {
        val keys = ToolId.entries.map { it.key }
        val result = HomeQuickTools.sanitize(keys)
        assertEquals(HomeQuickTools.MAX, result.tools.size)
        assertEquals(ToolId.entries.take(HomeQuickTools.MAX), result.tools)
        assertEquals(keys.size - HomeQuickTools.MAX, result.rejected)
    }

    @Test
    fun `encode never writes more than eight distinct tools`() {
        val encoded = HomeQuickTools.encode(ToolId.entries + ToolId.TORCH)
        assertEquals(HomeQuickTools.MAX, encoded.split(',').size)
    }

    @Test
    fun `add ignores duplicates and the limit`() {
        val full = ToolId.entries.take(HomeQuickTools.MAX)
        assertEquals(full, HomeQuickTools.add(full, ToolId.entries.last()))
        assertEquals(listOf(ToolId.TORCH), HomeQuickTools.add(listOf(ToolId.TORCH), ToolId.TORCH))
        assertEquals(listOf(ToolId.TORCH, ToolId.GPS), HomeQuickTools.add(listOf(ToolId.TORCH), ToolId.GPS))
    }

    @Test
    fun `movedTo moves an item and clamps the target`() {
        val list = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), list.movedTo(0, 2))
        assertEquals(listOf("d", "a", "b", "c"), list.movedTo(3, -5))
        assertEquals(list, list.movedTo(7, 0))
        assertEquals(list, list.movedTo(1, 1))
    }
}
