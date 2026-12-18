package com.dragolabs.able.feature.settings.backup

import com.dragolabs.able.core.model.HomeQuickTools
import com.dragolabs.able.core.model.ToolId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Home quick actions in the `.ablebackup` Home section (HOME-002, 0.11). */
class BackupQuickToolsTest {

    private fun home(quickTools: List<String>?) = HomeAppearanceSectionDto(
        cards = listOf(HomeCardDto("QUICK_ACTIONS", visible = true, order = 0)),
        themeMode = "SYSTEM",
        quickTools = quickTools,
    )

    @Test
    fun quickToolsSurviveTheArchiveRoundTrip() {
        val payload = BackupPayload(homeAppearance = home(listOf("compass", "torch", "obd")))
        val bytes = ByteArrayOutputStream().also { BackupArchive.write(it, payload, "0.11.0", "2026-12-18T10:00:00Z") }.toByteArray()
        val result = BackupArchive.read(ByteArrayInputStream(bytes))
        assertTrue(result is BackupReadResult.Valid)
        val dto = (result as BackupReadResult.Valid).backup.payload.homeAppearance!!
        assertEquals(listOf("compass", "torch", "obd"), dto.quickTools)
        assertEquals(listOf(ToolId.COMPASS, ToolId.TORCH, ToolId.OBD), BackupSanitizer.homeAppearance(dto).quickTools)
    }

    @Test
    fun unknownDuplicateAndExtraToolsAreRejected() {
        val keys = listOf("torch", "teleporter", "torch") + ToolId.entries.map { it.key }
        val s = BackupSanitizer.homeAppearance(home(keys))
        val tools = s.quickTools!!
        assertEquals(HomeQuickTools.MAX, tools.size)
        assertEquals(ToolId.TORCH, tools.first())
        assertEquals(tools.distinct(), tools)
        // "teleporter", the repeated "torch" twice, and the tools beyond the limit.
        assertEquals(keys.size - HomeQuickTools.MAX, s.rejected)
    }

    @Test
    fun olderArchivesWithoutQuickToolsKeepTheCurrentOnes() {
        val s = BackupSanitizer.homeAppearance(home(null))
        assertNull(s.quickTools)
        assertEquals(0, s.rejected)
    }

    @Test
    fun anEmptyListIsKeptAsAChoice() {
        val s = BackupSanitizer.homeAppearance(home(emptyList()))
        assertEquals(emptyList<ToolId>(), s.quickTools)
    }
}
