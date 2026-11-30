package com.nagabhushansn95.financetracker.data.prices

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/** One published price: a stock's closing price or a fund's NAV on [date]. */
data class PricePoint(val date: LocalDate, val price: Double)

/** One of the three readings, or why there is none. */
sealed interface Score {
    /** [since] is set when the reference window is shorter than the full one: the first day it reaches back to. */
    data class Value(val value: Double, val since: LocalDate? = null) : Score
    data class Unavailable(val reason: String) : Score

    val valueOrNull: Double? get() = (this as? Value)?.value
}

/** Where the latest price stands against its own history; [asOf] is the date of that price. */
data class PriceScores(
    val asOf: LocalDate?,
    val bollinger: Score,
    val dma50: Score,
    val week52: Score,
) {
    companion object {
        fun unavailable(reason: String, asOf: LocalDate? = null): PriceScores =
            Score.Unavailable(reason).let { PriceScores(asOf, it, it, it) }
    }
}

/**
 * Three independent readings of a price against its own history; none depends on what was bought or when, and a
 * lower reading means a relatively lower price. Only published observations count: nothing is interpolated or
 * carried forward, and a day without a price is simply absent.
 *
 * - Bollinger %B: where the latest price sits between the 20-observation bands (mean ± 2 population standard
 *   deviations); 0 is the lower band, 100 the upper, and it is not clamped.
 * - 50 DMA: the latest deviation from the 50-observation average, as a percentile among the daily deviations of
 *   the five calendar years before it.
 * - 52 weeks: the latest price as a percentile among the daily prices of the 52 calendar weeks before it.
 *
 * The latest observation is part of its own averages but never of a reference set it is ranked against.
 */
object PricePosition {
    const val BOLLINGER_DAYS = 20
    const val DMA_DAYS = 50
    const val DMA_YEARS = 5L
    const val WEEKS = 52L

    /** A window counts as covered when the history starts within this many days of its start (weekends, holidays). */
    const val EDGE_DAYS = 7L

    /** A fund younger than [DMA_YEARS] is still ranked once its deviations reach back this far. */
    const val MIN_YEARS = 1L

    /** How far back a series must be fetched: the 50 DMA window plus the 49 observations before its first day. */
    fun fetchFrom(today: LocalDate): LocalDate = today.minusYears(DMA_YEARS).minusDays(100)

    private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    /** The three readings for a series in any order; [staleDays] old or more and nothing is said. */
    fun scores(
        series: List<PricePoint>,
        today: LocalDate,
        staleDays: Long = PriceRefresher.STALE_DAYS
    ): PriceScores {
        val points = series.filter { it.price > 0 && it.price.isFinite() }.sortedBy { it.date }
        val last = points.lastOrNull()
            ?: return PriceScores.unavailable("No price history yet. Use Update prices in the menu.")
        if (last.date.isBefore(today.minusDays(staleDays)))
            return PriceScores.unavailable("No price since ${last.date.format(DATE)}.", last.date)
        return PriceScores(last.date, bollinger(points), dmaPercentile(points), week52(points))
    }

    fun bollinger(points: List<PricePoint>): Score {
        if (points.size < BOLLINGER_DAYS)
            return Score.Unavailable("Needs $BOLLINGER_DAYS daily prices; there are ${points.size} so far.")
        val window = points.takeLast(BOLLINGER_DAYS).map { it.price }
        val flat =
            Score.Unavailable("The price has not moved in $BOLLINGER_DAYS days, so the bands have no width.")
        if (window.max() == window.min()) return flat
        val mean = window.sum() / window.size
        val sd = sqrt(window.sumOf { (it - mean) * (it - mean) } / window.size)
        if (sd <= abs(mean) * 1e-12) return flat
        val lower = mean - 2 * sd
        val upper = mean + 2 * sd
        return Score.Value(100 * (window.last() - lower) / (upper - lower))
    }

    fun dmaPercentile(points: List<PricePoint>): Score {
        if (points.size < DMA_DAYS)
            return Score.Unavailable("Needs $DMA_DAYS daily prices; there are ${points.size} so far.")
        val asOf = points.last().date
        // The deviation of every day that has 50 observations ending on it, the latest last.
        val deviations = (DMA_DAYS - 1 until points.size).map { i ->
            var sum = 0.0
            for (j in i - DMA_DAYS + 1..i) sum += points[j].price
            PricePoint(points[i].date, 100 * (points[i].price / (sum / DMA_DAYS) - 1))
        }
        val first = deviations.first().date
        val start = asOf.minusYears(DMA_YEARS)
        val full = !first.isAfter(start.plusDays(EDGE_DAYS))
        if (!full && first.isAfter(asOf.minusYears(MIN_YEARS).plusDays(EDGE_DAYS)))
            return Score.Unavailable(
                "Needs a year of 50-day averages to rank against; they start on ${first.format(DATE)}."
            )
        val reference = deviations.dropLast(1).filter { !it.date.isBefore(start) }.map { it.price }
        val rank = percentile(deviations.last().price, reference)
            ?: return Score.Unavailable("Nothing to rank against yet.")
        return Score.Value(rank, since = if (full) null else first)
    }

    fun week52(points: List<PricePoint>): Score {
        val latest = points.lastOrNull() ?: return Score.Unavailable("No prices yet.")
        val start = latest.date.minusWeeks(WEEKS)
        val first = points.first().date
        if (first.isAfter(start.plusDays(EDGE_DAYS)))
            return Score.Unavailable("Needs 52 weeks of prices; they start on ${first.format(DATE)}.")
        val reference = points.dropLast(1).filter { !it.date.isBefore(start) }.map { it.price }
        val rank = percentile(latest.price, reference)
            ?: return Score.Unavailable("Nothing to rank against yet.")
        return Score.Value(rank)
    }

    /** Midpoint percentile rank of [value] in [reference]: 100 × (below + half of the equal ones) / all. */
    fun percentile(value: Double, reference: List<Double>): Double? {
        if (reference.isEmpty()) return null
        var below = 0
        var equal = 0
        for (r in reference) if (r < value) below++ else if (r == value) equal++
        return 100 * (below + 0.5 * equal) / reference.size
    }
}
