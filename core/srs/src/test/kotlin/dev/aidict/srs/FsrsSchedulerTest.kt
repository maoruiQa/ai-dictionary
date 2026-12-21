package dev.aidict.srs

import dev.aidict.srs.FsrsScheduler.Companion.DAY
import dev.aidict.srs.FsrsScheduler.Companion.MINUTE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FsrsSchedulerTest {
    private val fsrs = FsrsScheduler()
    private val t0 = 1_800_000_000_000L

    @Test
    fun newCardGoesThroughLearningSteps() {
        val (c1, _) = fsrs.review(SrsCard(due = t0), Rating.GOOD, t0)
        assertEquals(CardState.LEARNING, c1.state)
        assertEquals(1, c1.step)
        assertEquals(t0 + 10 * MINUTE, c1.due)
        val (c2, _) = fsrs.review(c1, Rating.GOOD, c1.due)
        assertEquals(CardState.REVIEW, c2.state)
        assertNull(c2.step)
        assertTrue(c2.due - c2.lastReview!! >= DAY)
        val (again, _) = fsrs.review(SrsCard(due = t0), Rating.AGAIN, t0)
        assertEquals(t0 + MINUTE, again.due)
    }

    @Test
    fun easyGraduatesImmediately() {
        val (c, _) = fsrs.review(SrsCard(due = t0), Rating.EASY, t0)
        assertEquals(CardState.REVIEW, c.state)
        assertTrue(c.due - t0 >= 7 * DAY, "easy first interval ≈ w[3] days")
    }

    @Test
    fun reviewIntervalsAreOrderedByRating() {
        var card = SrsCard(due = t0)
        card = fsrs.review(card, Rating.GOOD, t0).first
        card = fsrs.review(card, Rating.GOOD, card.due).first
        val now = card.due
        val p = fsrs.preview(card, now)
        assertTrue(p.getValue(Rating.AGAIN) < p.getValue(Rating.HARD))
        assertTrue(p.getValue(Rating.HARD) < p.getValue(Rating.GOOD))
        assertTrue(p.getValue(Rating.GOOD) < p.getValue(Rating.EASY))
        assertEquals(10 * MINUTE, p.getValue(Rating.AGAIN), "lapse enters relearning")
    }

    @Test
    fun successfulReviewsGrowStabilityAndLapsesCount() {
        var card = fsrs.review(SrsCard(due = t0), Rating.EASY, t0).first
        var prevStability = card.stability!!
        repeat(4) {
            card = fsrs.review(card, Rating.GOOD, card.due).first
            assertTrue(card.stability!! > prevStability)
            prevStability = card.stability!!
        }
        val lapsed = fsrs.review(card, Rating.AGAIN, card.due).first
        assertEquals(CardState.RELEARNING, lapsed.state)
        assertEquals(1, lapsed.lapses)
        assertTrue(lapsed.stability!! < card.stability!!)
        val r = fsrs.retrievability(card, card.due)
        assertTrue(r in 0.85..0.95, "due date targets ~90% retention, got $r")
    }
}
