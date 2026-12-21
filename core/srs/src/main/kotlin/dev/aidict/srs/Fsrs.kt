package dev.aidict.srs

import kotlinx.serialization.Serializable
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToLong

/** 复习评分。 */
enum class Rating(val value: Int) { AGAIN(1), HARD(2), GOOD(3), EASY(4) }

enum class CardState { LEARNING, REVIEW, RELEARNING }

/** FSRS 记忆卡片状态。时间均为 epoch 毫秒。 */
@Serializable
data class SrsCard(
    val state: CardState = CardState.LEARNING,
    /** 学习/重学阶段的步骤序号；复习阶段为 null。 */
    val step: Int? = 0,
    val stability: Double? = null,
    val difficulty: Double? = null,
    val due: Long = 0,
    val lastReview: Long? = null,
    val reps: Int = 0,
    val lapses: Int = 0,
)

@Serializable
data class ReviewLog(
    val rating: Rating,
    val reviewedAt: Long,
    val elapsedDays: Double,
    val scheduledMillis: Long,
    val stateBefore: CardState,
)

/**
 * FSRS-6 调度器（参考 open-spaced-repetition/py-fsrs 的公开算法实现）。
 * 纯函数：输入卡片和评分，输出新卡片，便于测试和同步。
 */
class FsrsScheduler(
    val parameters: DoubleArray = DEFAULT_PARAMETERS,
    val desiredRetention: Double = 0.9,
    val learningStepsMillis: List<Long> = listOf(MINUTE, 10 * MINUTE),
    val relearningStepsMillis: List<Long> = listOf(10 * MINUTE),
    val maximumIntervalDays: Int = 36500,
) {
    init {
        require(parameters.size == 21) { "FSRS-6 needs 21 parameters" }
        require(desiredRetention in 0.7..0.99)
    }

    private val w = parameters
    private val decay = -w[20]
    private val factor = 0.9.pow(1.0 / decay) - 1.0

    fun retrievability(card: SrsCard, now: Long): Double {
        val s = card.stability ?: return 0.0
        val last = card.lastReview ?: return 0.0
        val days = ((now - last).coerceAtLeast(0)) / DAY.toDouble()
        return (1 + factor * days / s).pow(decay)
    }

    fun nextIntervalDays(stability: Double): Long {
        val raw = stability / factor * (desiredRetention.pow(1.0 / decay) - 1.0)
        return raw.roundToLong().coerceIn(1L, maximumIntervalDays.toLong())
    }

    /** 预览四个评分各自的下一次到期时间（界面上按钮下方显示）。 */
    fun preview(card: SrsCard, now: Long): Map<Rating, Long> =
        Rating.entries.associateWith { review(card, it, now).first.due - now }

    fun review(card: SrsCard, rating: Rating, now: Long): Pair<SrsCard, ReviewLog> {
        val elapsedDays = card.lastReview?.let { (now - it).coerceAtLeast(0) / DAY.toDouble() }
        var s: Double
        var d: Double
        if (card.stability == null || card.difficulty == null) {
            s = initialStability(rating)
            d = initialDifficulty(rating)
        } else if (elapsedDays != null && elapsedDays < 1.0) {
            s = shortTermStability(card.stability, rating)
            d = nextDifficulty(card.difficulty, rating)
        } else {
            val r = retrievability(card, now)
            s = if (rating == Rating.AGAIN) forgetStability(card.difficulty, card.stability, r)
            else recallStability(card.difficulty, card.stability, r, rating)
            d = nextDifficulty(card.difficulty, rating)
        }
        s = s.coerceAtLeast(STABILITY_MIN)

        var state = card.state
        var step = card.step
        val interval: Long
        var lapses = card.lapses
        when (card.state) {
            CardState.LEARNING, CardState.RELEARNING -> {
                val steps = if (card.state == CardState.LEARNING) learningStepsMillis else relearningStepsMillis
                val cur = step ?: 0
                if (steps.isEmpty() || (cur >= steps.size && rating != Rating.AGAIN)) {
                    state = CardState.REVIEW; step = null
                    interval = nextIntervalDays(s) * DAY
                } else when (rating) {
                    Rating.AGAIN -> { step = 0; interval = steps[0] }
                    Rating.HARD -> interval = when {
                        cur == 0 && steps.size == 1 -> (steps[0] * 1.5).toLong()
                        cur == 0 -> (steps[0] + steps[1]) / 2
                        else -> steps[cur.coerceAtMost(steps.size - 1)]
                    }
                    Rating.GOOD -> if (cur + 1 >= steps.size) {
                        state = CardState.REVIEW; step = null
                        interval = nextIntervalDays(s) * DAY
                    } else {
                        step = cur + 1
                        interval = steps[cur + 1]
                    }
                    Rating.EASY -> {
                        state = CardState.REVIEW; step = null
                        interval = nextIntervalDays(s) * DAY
                    }
                }
            }
            CardState.REVIEW -> {
                if (rating == Rating.AGAIN) {
                    lapses++
                    if (relearningStepsMillis.isEmpty()) {
                        interval = nextIntervalDays(s) * DAY
                    } else {
                        state = CardState.RELEARNING; step = 0
                        interval = relearningStepsMillis[0]
                    }
                } else {
                    interval = nextIntervalDays(s) * DAY
                }
            }
        }
        val next = SrsCard(
            state = state, step = step, stability = s, difficulty = d, due = now + interval, lastReview = now,
            reps = card.reps + 1, lapses = lapses,
        )
        return next to ReviewLog(rating, now, elapsedDays ?: 0.0, interval, card.state)
    }

    // ---------------------------------------------------------------- FSRS 公式

    private fun initialStability(r: Rating) = w[r.value - 1].coerceAtLeast(STABILITY_MIN)

    private fun initialDifficulty(r: Rating) = clampD(w[4] - exp(w[5] * (r.value - 1)) + 1)

    private fun nextDifficulty(d: Double, r: Rating): Double {
        val delta = -w[6] * (r.value - 3)
        val dPrime = d + delta * (10.0 - d) / 9.0
        return clampD(w[7] * initialDifficulty(Rating.EASY) + (1 - w[7]) * dPrime)
    }

    private fun shortTermStability(s: Double, r: Rating): Double {
        var inc = exp(w[17] * (r.value - 3 + w[18])) * s.pow(-w[19])
        if (r.value >= Rating.GOOD.value) inc = inc.coerceAtLeast(1.0)
        return s * inc
    }

    private fun recallStability(d: Double, s: Double, r: Double, rating: Rating): Double {
        val hard = if (rating == Rating.HARD) w[15] else 1.0
        val easy = if (rating == Rating.EASY) w[16] else 1.0
        return s * (1 + exp(w[8]) * (11 - d) * s.pow(-w[9]) * (exp((1 - r) * w[10]) - 1) * hard * easy)
    }

    private fun forgetStability(d: Double, s: Double, r: Double): Double {
        val long = w[11] * d.pow(-w[12]) * ((s + 1).pow(w[13]) - 1) * exp((1 - r) * w[14])
        val short = s / exp(w[17] * w[18])
        return minOf(long, short)
    }

    private fun clampD(d: Double) = d.coerceIn(1.0, 10.0)

    companion object {
        const val MINUTE = 60_000L
        const val DAY = 86_400_000L
        const val STABILITY_MIN = 0.001

        /** FSRS-6 默认参数（py-fsrs 6.x）。 */
        val DEFAULT_PARAMETERS = doubleArrayOf(
            0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796,
            1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542,
        )
    }
}
