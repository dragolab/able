package com.dragolabs.able.feature.settings.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateNotifyPolicyTest {

    @Test
    fun defaultIsOnOnlyWithAutoCheckAndNotificationsAllowed() {
        assertTrue(UpdateNotifyPolicy.isEnabled(stored = null, autoCheck = true, notificationsAllowed = true))
        assertFalse(UpdateNotifyPolicy.isEnabled(stored = null, autoCheck = true, notificationsAllowed = false))
        assertFalse(UpdateNotifyPolicy.isEnabled(stored = null, autoCheck = false, notificationsAllowed = true))
    }

    @Test
    fun userChoiceWinsButNeedsPermissionAndAutoCheck() {
        assertFalse(UpdateNotifyPolicy.isEnabled(stored = false, autoCheck = true, notificationsAllowed = true))
        assertTrue(UpdateNotifyPolicy.isEnabled(stored = true, autoCheck = true, notificationsAllowed = true))
        assertFalse(UpdateNotifyPolicy.isEnabled(stored = true, autoCheck = true, notificationsAllowed = false))
        assertFalse(UpdateNotifyPolicy.isEnabled(stored = true, autoCheck = false, notificationsAllowed = true))
    }

    @Test
    fun eachVersionIsNotifiedOnce() {
        assertTrue(UpdateNotifyPolicy.shouldNotify(null, true, true, "0.12.0-beta", null))
        assertTrue(UpdateNotifyPolicy.shouldNotify(null, true, true, "0.12.0-beta", "0.11.0-beta"))
        assertFalse(UpdateNotifyPolicy.shouldNotify(null, true, true, "0.12.0-beta", "0.12.0-beta"))
        assertFalse(UpdateNotifyPolicy.shouldNotify(null, true, true, null, null))
    }

    @Test
    fun noNotificationWhenDisabled() {
        assertFalse(UpdateNotifyPolicy.shouldNotify(false, true, true, "0.12.0-beta", null))
        assertFalse(UpdateNotifyPolicy.shouldNotify(true, true, false, "0.12.0-beta", null))
        assertFalse(UpdateNotifyPolicy.shouldNotify(true, false, true, "0.12.0-beta", null))
    }

    @Test
    fun homeNoticeShowsANewerVersionUntilHidden() {
        assertEquals("0.12.0-beta", UpdateNotifyPolicy.homeNoticeVersion("0.11.0-beta", "0.12.0-beta", null))
        assertNull(UpdateNotifyPolicy.homeNoticeVersion("0.11.0-beta", "0.12.0-beta", "0.12.0-beta"))
        // "Later" on 0.12 does not hide 0.13.
        assertEquals("0.13.0-beta", UpdateNotifyPolicy.homeNoticeVersion("0.11.0-beta", "0.13.0-beta", "0.12.0-beta"))
        assertNull(UpdateNotifyPolicy.homeNoticeVersion("0.12.0-beta", "0.12.0-beta", null))
        assertNull(UpdateNotifyPolicy.homeNoticeVersion("0.12.0-beta", null, null))
        assertNull(UpdateNotifyPolicy.homeNoticeVersion("0.11.0-beta-debug", "0.11.0-beta", null))
    }

    @Test
    fun backgroundCheckSkipsWhenTheAppStartCheckIsRecent() {
        val hour = 60 * 60 * 1000L
        val now = 100 * hour
        assertFalse(AppUpdater.isAutoCheckDue(true, true, now - 2 * hour, now, UpdateNotifyPolicy.BACKGROUND_MIN_INTERVAL_MS))
        assertTrue(AppUpdater.isAutoCheckDue(true, true, now - 21 * hour, now, UpdateNotifyPolicy.BACKGROUND_MIN_INTERVAL_MS))
        assertFalse(AppUpdater.isAutoCheckDue(true, true, now - 21 * hour, now))
    }

    @Test
    fun excerptKeepsTheFirstLinesWithoutMarkdown() {
        val notes = """
            ## What's new

            - **Home**: drag cards to reorder them
            * Quick actions are [customisable](https://example.com)
            1. Update notifications with `WorkManager`
            - Fourth line
        """.trimIndent()
        assertEquals(
            "Home: drag cards to reorder them\nQuick actions are customisable\nUpdate notifications with WorkManager",
            UpdateNotifyPolicy.notesExcerpt(notes),
        )
        assertNull(UpdateNotifyPolicy.notesExcerpt("## Only a heading\n\n---"))
        val long = UpdateNotifyPolicy.notesExcerpt("x".repeat(500))!!
        assertEquals(280, long.length)
        assertTrue(long.endsWith("…"))
    }
}
