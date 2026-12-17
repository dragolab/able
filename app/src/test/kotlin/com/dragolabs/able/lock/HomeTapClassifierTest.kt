package com.dragolabs.able.lock

import com.dragolabs.able.lock.HomeTapClassifier.Result
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeTapClassifierTest {
    private val window = 200

    @Test
    fun twoQuickTouches_areADoubleTapAtTheSecondTouch() {
        val c = HomeTapClassifier()
        assertEquals(Result.None, c.onTouchDown(1_000, window))
        assertEquals(Result.DoubleTap(150), c.onTouchDown(1_150, window))
    }

    @Test
    fun windowIsStrictAndHasNoAllowance() {
        val c = HomeTapClassifier()
        c.onTouchDown(1_000, window)
        assertEquals(Result.TooSlow(200), c.onTouchDown(1_200, window))
    }

    @Test
    fun bounceAtOrBelow80ms_isIgnored() {
        val c = HomeTapClassifier()
        c.onTouchDown(1_000, window)
        assertEquals(Result.None, c.onTouchDown(1_080, window))
    }

    @Test
    fun previousTouchIsAlwaysTheLatest_soTouches2And3CanPair() {
        val c = HomeTapClassifier()
        c.onTouchDown(1_000, window)
        assertEquals(Result.None, c.onTouchDown(1_050, window)) // bounce, but becomes the previous
        assertEquals(Result.DoubleTap(150), c.onTouchDown(1_200, window))
    }

    @Test
    fun busy_rejectsThePairButKeepsTheTouch() {
        val c = HomeTapClassifier()
        c.markBusy(1_300)
        c.onTouchDown(1_000, window)
        assertEquals(Result.Busy(150), c.onTouchDown(1_150, window))
        // After the busy time a new pair is accepted.
        c.onTouchDown(1_400, window)
        assertEquals(Result.DoubleTap(150), c.onTouchDown(1_550, window))
    }

    @Test
    fun rearm_ignoresPairsRightAfterADoubleTap() {
        val c = HomeTapClassifier()
        c.onTouchDown(1_000, window)
        assertEquals(Result.DoubleTap(150), c.onTouchDown(1_150, window))
        assertEquals(Result.None, c.onTouchDown(1_300, window))
    }

    @Test
    fun cancelledTrigger_allowsAnImmediateRetry() {
        val c = HomeTapClassifier()
        c.onTouchDown(1_000, window)
        c.onTouchDown(1_150, window)
        c.cancelTrigger()
        assertEquals(Result.DoubleTap(150), c.onTouchDown(1_300, window))
    }

    @Test
    fun reset_forgetsThePreviousTouch() {
        val c = HomeTapClassifier()
        c.onTouchDown(1_000, window)
        c.reset()
        assertEquals(Result.None, c.onTouchDown(1_150, window))
    }
}
