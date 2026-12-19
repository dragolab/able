package com.dragolabs.able.feature.tools.focus

import com.dragolabs.able.feature.tools.focus.FocusGate.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusPolicyTest {
    private val app = "com.example.social"
    private val launcher = "com.example.launcher"

    @Test
    fun schedule_sameDayWindow() {
        val s = FocusSchedule(FocusSchedule.WORK_DAYS, 9 * 60, 17 * 60)
        assertTrue(s.contains(1, 9 * 60))
        assertFalse(s.contains(1, 17 * 60))
        assertFalse(s.contains(6, 10 * 60))
    }

    @Test
    fun schedule_crossesMidnight_belongsToStartDay() {
        val friday = FocusSchedule.dayBit(5)
        val s = FocusSchedule(friday, 22 * 60, 6 * 60)
        assertTrue(s.contains(5, 23 * 60))
        assertTrue(s.contains(6, 2 * 60)) // Saturday early morning, window started Friday
        assertFalse(s.contains(5, 2 * 60)) // Friday early morning: Thursday not chosen
        assertFalse(s.contains(6, 23 * 60))
    }

    @Test
    fun schedule_emptyNeverBlocks() {
        assertFalse(FocusSchedule(0, 0, 60).contains(1, 30))
        assertFalse(FocusSchedule(FocusSchedule.ALL_DAYS, 60, 60).contains(1, 60))
    }

    @Test
    fun decide_order() {
        val rule = FocusRule(app, limitMinutes = 30, schedule = FocusSchedule(FocusSchedule.ALL_DAYS, 0, 60))
        assertEquals(FocusDecision.SCHEDULE, FocusPolicy.decide(rule, 3, 30, 0))
        assertEquals(FocusDecision.LIMIT, FocusPolicy.decide(rule, 3, 120, 30))
        assertEquals(FocusDecision.PAUSE, FocusPolicy.decide(rule, 3, 120, 10))
        assertEquals(FocusDecision.PAUSE, FocusPolicy.decide(rule, 3, 120, null))
        assertEquals(FocusDecision.NONE, FocusPolicy.decide(FocusRule(app, pause = false), 3, 120, 10))
    }

    @Test
    fun codec_roundTripAndLegacy() {
        val rule = FocusRule(app, 45, pause = false, schedule = FocusSchedule(0x60, 1320, 360), blockSections = true)
        assertEquals(rule, FocusRuleCodec.decode(FocusRuleCodec.encode(rule)))
        assertEquals(FocusRule(app, 15), FocusRuleCodec.decode("$app|15"))
        assertNull(FocusRuleCodec.decode("|1"))
        assertNull(FocusRuleCodec.decode("garbage"))
    }

    @Test
    fun gate_continueDoesNotLoop() {
        val g = FocusGate()
        assertEquals(Action.EVALUATE, g.onForeground(app, leaves = true, now = 0))
        g.onPromptStarted(app, 0)
        g.onPromptShown(app)
        g.onContinue(app)
        assertEquals(Action.NONE, g.onForeground(app, leaves = true, now = 100))
        assertEquals(Action.NONE, g.onForeground(app, leaves = true, now = 200))
    }

    @Test
    fun gate_leavingRearmsAfterGrace() {
        val g = FocusGate(graceMs = 1_000)
        g.onForeground(app, true, 0)
        g.onPromptStarted(app, 0)
        g.onPromptShown(app)
        g.onContinue(app)
        assertEquals(Action.EVALUATE, g.onForeground(launcher, true, 100))
        assertEquals(Action.NONE, g.onForeground(app, true, 500)) // within grace
        g.onForeground(launcher, true, 600)
        assertEquals(Action.EVALUATE, g.onForeground(app, true, 5_000))
    }

    @Test
    fun gate_helperWindowKeepsSession() {
        val g = FocusGate()
        g.onContinue(app)
        assertEquals(Action.NONE, g.onForeground("com.android.permissioncontroller", leaves = false, now = 10))
        assertEquals(Action.NONE, g.onForeground(app, true, 20))
    }

    @Test
    fun gate_coveredPromptIsRefrontedThenGivesUp() {
        val g = FocusGate(maxRefronts = 2)
        g.onPromptStarted(app, 0)
        g.onPromptShown(app)
        assertEquals(Action.REFRONT, g.onForeground(app, true, 100))
        assertEquals(Action.REFRONT, g.onForeground(app, true, 200))
        assertEquals(Action.NONE, g.onForeground(app, true, 300))
    }

    @Test
    fun gate_promptNeverShown_isNotStuck() {
        val g = FocusGate(shownTimeoutMs = 1_000)
        g.onPromptStarted(app, 0)
        assertFalse(g.isStale(500))
        assertTrue(g.isStale(1_500))
        assertEquals(Action.EVALUATE, g.onForeground(app, true, 2_000))
    }

    @Test
    fun gate_userLeavesPrompt_cancelsPending() {
        val g = FocusGate()
        g.onPromptStarted(app, 0)
        g.onPromptShown(app)
        assertEquals(Action.EVALUATE, g.onForeground(launcher, true, 100))
        assertNull(g.pendingPackage)
    }

    @Test
    fun gate_bypassExpires() {
        val g = FocusGate()
        g.onContinue(app, untilMs = 1_000)
        assertEquals(Action.NONE, g.onForeground(app, true, 500))
        assertEquals(Action.EVALUATE, g.onForeground(app, true, 1_500))
    }

    @Test
    fun sections_matchKnownIds() {
        assertEquals(FocusSection.YOUTUBE_SHORTS, FocusSection.forPackage("com.google.android.youtube"))
        assertTrue(FocusSection.matches(FocusSection.YOUTUBE_SHORTS, "com.google.android.youtube:id/reel_recycler", null))
        assertFalse(FocusSection.matches(FocusSection.YOUTUBE_SHORTS, "com.google.android.youtube:id/results", null))
        assertNull(FocusSection.forPackage("com.example"))
    }
}

class FocusTodayTest {
    @Test
    fun summarize_countsOpensAndTime() {
        val events = listOf(
            FocusUsageEvent("a", true, 0),
            FocusUsageEvent("a", false, 100),
            FocusUsageEvent("a", true, 150), // another screen of the same app: same visit
            FocusUsageEvent("a", false, 250),
            FocusUsageEvent("b", true, 300),
            FocusUsageEvent("a", true, 500),
            FocusUsageEvent("a", false, 560),
        )
        val result = FocusToday.summarize(events, setOf("a"), nowMs = 600)
        assertEquals(FocusUsage(2, 250 + 60), result["a"])
    }
}
