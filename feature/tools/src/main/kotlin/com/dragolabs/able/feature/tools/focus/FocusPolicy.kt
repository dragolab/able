package com.dragolabs.able.feature.tools.focus

/** What Focus shows when a chosen app comes to the foreground. */
enum class FocusDecision { NONE, PAUSE, LIMIT, SCHEDULE }

/** In-app sections Focus can close (FOC-005). Best-effort: apps change their view IDs. */
enum class FocusSection(val packages: Set<String>, val idFragments: List<String>, val classFragments: List<String> = emptyList()) {
    YOUTUBE_SHORTS(setOf("com.google.android.youtube"), listOf(":id/reel_recycler", ":id/reel_player_page_container", ":id/reel_watch_player")),
    INSTAGRAM_REELS(setOf("com.instagram.android"), listOf(":id/clips_viewer_view_pager", ":id/clips_viewer_container", ":id/clips_video_container")),
    FACEBOOK_REELS(setOf("com.facebook.katana"), listOf("reels_viewer", "reel_viewer", "fb_shorts")),
    TIKTOK_FEED(
        setOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        listOf(":id/feed_viewpager", ":id/viewpager_feed"),
        classFragments = listOf("VerticalViewPager"),
    ),
    ;

    companion object {
        fun forPackage(pkg: String): FocusSection? = entries.firstOrNull { pkg in it.packages }

        /** True when a node with [viewId] / [className] belongs to [section]'s short-video viewer. */
        fun matches(section: FocusSection, viewId: String?, className: String?): Boolean =
            (viewId != null && section.idFragments.any { viewId.contains(it) }) ||
                (className != null && section.classFragments.any { className.contains(it) })
    }
}

/** Pure rule evaluation (FOC-001..FOC-004). */
object FocusPolicy {
    /**
     * @param usedMinutes minutes in the foreground today, or null when Usage access is missing
     *   (the daily limit then cannot be checked and is skipped).
     */
    fun decide(rule: FocusRule, isoDay: Int, minute: Int, usedMinutes: Long?): FocusDecision = when {
        rule.schedule?.contains(isoDay, minute) == true -> FocusDecision.SCHEDULE
        rule.limitMinutes > 0 && usedMinutes != null && usedMinutes >= rule.limitMinutes -> FocusDecision.LIMIT
        rule.pause -> FocusDecision.PAUSE
        else -> FocusDecision.NONE
    }
}

/**
 * Foreground state machine behind the pause screen (FOC-001). It decides when a chosen app needs
 * a prompt, keeps the user's "Continue" for the whole visit (no re-prompt loop), re-shows the
 * prompt when the app's own launch covers it, and never leaves a prompt stuck.
 */
class FocusGate(
    private val graceMs: Long = GRACE_MS,
    private val shownTimeoutMs: Long = SHOWN_TIMEOUT_MS,
    private val maxRefronts: Int = MAX_REFRONTS,
) {
    enum class Action { NONE, EVALUATE, REFRONT }

    private class Pending(val pkg: String, val since: Long) {
        var shown = false
        var refronts = 0
    }

    private var pending: Pending? = null

    /** The app the user chose to continue into; cleared when they leave it. */
    var allowed: String? = null
        private set
    private var allowedUntil = Long.MAX_VALUE
    private val passUntil = HashMap<String, Long>()

    val pendingPackage: String? get() = pending?.pkg

    /**
     * @param leaves the window is the launcher or another launchable app (not a dialog, keyboard
     *   or permission sheet of the current app).
     */
    fun onForeground(pkg: String, leaves: Boolean, now: Long): Action {
        val p = pending
        if (p != null) {
            if (!p.shown && now - p.since > shownTimeoutMs) {
                pending = null // The screen never came up: do not stay stuck, evaluate afresh.
            } else if (pkg == p.pkg) {
                // The app's own launch covered the pause screen: bring it back, a few times at most.
                if (p.refronts >= maxRefronts) return Action.NONE
                p.refronts++
                return Action.REFRONT
            } else if (leaves) {
                pending = null
            } else {
                return Action.NONE
            }
        }
        val current = allowed
        if (current != null) {
            if (pkg == current && now < allowedUntil) return Action.NONE
            if (pkg == current || leaves) {
                if (now < allowedUntil) passUntil[current] = minOf(now + graceMs, allowedUntil)
                allowed = null
                allowedUntil = Long.MAX_VALUE
            } else {
                return Action.NONE
            }
        }
        if ((passUntil[pkg] ?: 0L) > now) {
            allowed = pkg
            return Action.NONE
        }
        return Action.EVALUATE
    }

    /** No prompt needed (rule says so): treat the visit as allowed. */
    fun allow(pkg: String, untilMs: Long = Long.MAX_VALUE) {
        pending = null
        allowed = pkg
        allowedUntil = untilMs
    }

    fun onPromptStarted(pkg: String, now: Long) {
        pending = Pending(pkg, now)
    }

    fun onPromptShown(pkg: String) {
        pending?.takeIf { it.pkg == pkg }?.shown = true
    }

    /** Start failed or the screen did not appear in time. */
    fun onPromptFailed(pkg: String) {
        if (pending?.pkg == pkg) pending = null
    }

    fun isStale(now: Long): Boolean = pending?.let { !it.shown && now - it.since > shownTimeoutMs } == true

    fun onContinue(pkg: String, untilMs: Long = Long.MAX_VALUE) = allow(pkg, untilMs)

    fun onNotNow(pkg: String) {
        if (pending?.pkg == pkg) pending = null
        passUntil.remove(pkg)
    }

    fun onScreenOff() {
        pending = null
        allowed = null
        allowedUntil = Long.MAX_VALUE
        passUntil.clear()
    }

    companion object {
        const val GRACE_MS = 60_000L
        const val SHOWN_TIMEOUT_MS = 2_500L
        const val MAX_REFRONTS = 3
    }
}
