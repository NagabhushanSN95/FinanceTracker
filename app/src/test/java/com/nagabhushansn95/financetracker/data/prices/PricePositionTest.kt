package com.nagabhushansn95.financetracker.data.prices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.sqrt

class PricePositionTest {
    private val asOf = LocalDate.of(2026, 11, 27)

    /** One price a day ending on [end], oldest first. */
    private fun daily(prices: List<Double>, end: LocalDate = asOf) =
        prices.mapIndexed { i, p -> PricePoint(end.minusDays((prices.size - 1 - i).toLong()), p) }

    private fun value(score: Score): Double = (score as Score.Value).value

    @Test
    fun percentileIsTheMidpointRank() {
        // Two below, two equal, one above: 100 × (2 + 0.5 × 2) / 5.
        assertEquals(60.0, PricePosition.percentile(5.0, listOf(1.0, 2.0, 5.0, 5.0, 9.0))!!, 1e-12)
        assertEquals(0.0, PricePosition.percentile(1.0, listOf(2.0, 3.0))!!, 1e-12)
        assertEquals(100.0, PricePosition.percentile(4.0, listOf(2.0, 3.0))!!, 1e-12)
        assertEquals(50.0, PricePosition.percentile(7.0, listOf(7.0, 7.0, 7.0))!!, 1e-12)
        assertNull(PricePosition.percentile(7.0, emptyList()))
    }

    @Test
    fun bollingerUsesThePopulationDeviationOfTheLastTwenty() {
        // 1..20: mean 10.5, population variance (20² − 1) / 12 = 33.25 (the sample variance would be 35).
        val sd = sqrt(33.25)
        val expected = 100 * (20 - (10.5 - 2 * sd)) / (4 * sd)
        val prices = (1..20).map { it.toDouble() }
        assertEquals(expected, value(PricePosition.bollinger(daily(prices))), 1e-9)
        // Older observations play no part.
        assertEquals(
            expected,
            value(PricePosition.bollinger(daily(listOf(900.0, 0.5, 77.0) + prices))),
            1e-9
        )
    }

    @Test
    fun bollingerIsNotClamped() {
        // Nineteen at 100 and a last one at 200: mean 105, population variance 475.
        val sd = sqrt(475.0)
        val above = value(PricePosition.bollinger(daily(List(19) { 100.0 } + 200.0)))
        assertEquals(100 * (200 - (105 - 2 * sd)) / (4 * sd), above, 1e-9)
        assertTrue(above > 100)
        val below = value(PricePosition.bollinger(daily(List(19) { 100.0 } + 20.0)))
        assertTrue(below < 0)
    }

    @Test
    fun bollingerIsUnavailableWithoutTwentyPricesOrWithoutWidth() {
        assertTrue(PricePosition.bollinger(daily((1..19).map { it.toDouble() })) is Score.Unavailable)
        assertTrue(PricePosition.bollinger(daily(List(20) { 0.1 })) is Score.Unavailable)
        assertTrue(PricePosition.bollinger(daily(List(25) { 43.21 })) is Score.Unavailable)
    }

    @Test
    fun week52RanksTheLatestAgainstTheYearBeforeItAndNotItself() {
        // Rising every day: the latest is above everything it is ranked against. Were it in its own reference
        // set, the midpoint rule would hold it under 100.
        val rising = daily((1..400).map { it.toDouble() })
        assertEquals(100.0, value(PricePosition.week52(rising)), 1e-12)
        assertEquals(0.0, value(PricePosition.week52(daily((1..400).map { 500.0 - it }))), 1e-12)
        assertEquals(50.0, value(PricePosition.week52(daily(List(400) { 10.0 }))), 1e-12)
    }

    @Test
    fun week52LooksNoFurtherBackThanFiftyTwoWeeks() {
        // 364 days back is the first day in the window. Before it the price was far higher; inside it, lower than
        // the latest. Only the window counts, so the latest ranks at the top.
        val old = List(100) { 1000.0 }
        val window = List(364) { 10.0 }
        val series = daily(old + window + 20.0)
        assertEquals(asOf.minusWeeks(52), series[100].date)
        assertEquals(100.0, value(PricePosition.week52(series)), 1e-12)
        // The actual distribution, not a place between the low and the high: 3 of 4 below, none equal.
        val spread = daily(List(361) { 10.0 } + listOf(10.0, 10.0, 100.0) + 20.0)
        assertEquals(100.0 * 363 / 364, value(PricePosition.week52(spread)), 1e-9)
    }

    @Test
    fun week52NeedsTheHistoryToReachBackAYear() {
        // The first price may sit up to a week inside the window (a weekend, a holiday), no later.
        val start = asOf.minusWeeks(52)
        fun from(first: LocalDate) =
            generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(asOf) }
                .map { PricePoint(it, 10.0) }.toList()
        assertTrue(PricePosition.week52(from(start.plusDays(7))) is Score.Value)
        assertTrue(PricePosition.week52(from(start.plusDays(8))) is Score.Unavailable)
    }

    @Test
    fun dmaPercentileRanksTheLatestDeviationAgainstTheOthers() {
        val days = 6 * 366
        // A flat price deviates by nothing, every day: the latest ties with all of them.
        assertEquals(50.0, value(PricePosition.dmaPercentile(daily(List(days) { 100.0 }))), 1e-12)
        // The latest above its average, all earlier days on theirs; the latest is not ranked against itself.
        val up = PricePosition.dmaPercentile(daily(List(days) { 100.0 } + 110.0)) as Score.Value
        assertEquals(100.0, up.value, 1e-12)
        assertNull(up.since)
        assertEquals(
            0.0,
            value(PricePosition.dmaPercentile(daily(List(days) { 100.0 } + 90.0))),
            1e-12)
    }

    @Test
    fun dmaPercentileLooksNoFurtherBackThanFiveYears() {
        // Seven years ago the price leapt about; in the last five years and a bit it was flat. Today's small rise
        // tops the five-year window, whatever the wild days before it did.
        val wild = (0 until 500).map { if (it % 7 == 0) 400.0 else 100.0 }
        val flat = List(5 * 366 + 80) { 100.0 }
        val score = PricePosition.dmaPercentile(daily(wild + flat + 101.0)) as Score.Value
        assertEquals(100.0, score.value, 1e-12)
        assertNull(score.since)
    }

    @Test
    fun dmaPercentileOfAYoungFundSaysSinceWhen() {
        // Two years of prices: ranked against what there is, and marked with the first day that has an average.
        val two = daily(List(730) { 100.0 } + 105.0)
        val young = PricePosition.dmaPercentile(two) as Score.Value
        assertEquals(100.0, young.value, 1e-12)
        assertEquals(two[49].date, young.since)
        // Under a year of averages: nothing is said.
        assertTrue(PricePosition.dmaPercentile(daily(List(300) { 100.0 })) is Score.Unavailable)
        assertTrue(PricePosition.dmaPercentile(daily(List(49) { 100.0 })) is Score.Unavailable)
        // A year of averages: the 50th price a year back, give or take the week allowed at the edge.
        assertTrue(PricePosition.dmaPercentile(daily(List(365 + 50 - 7) { 100.0 })) is Score.Value)
        assertTrue(PricePosition.dmaPercentile(daily(List(365 + 50 - 8) { 100.0 })) is Score.Unavailable)
    }

    @Test
    fun theFetchHorizonCoversTheFiveYearWindow() {
        // Weekdays only from the fetch horizon on: the 50th observation still falls before the window starts.
        val today = asOf
        val days = generateSequence(PricePosition.fetchFrom(today)) { it.plusDays(1) }
            .takeWhile { !it.isAfter(today) }
            .filter { it.dayOfWeek.value <= 5 }
            .map { PricePoint(it, 100.0) }.toList()
        val score = PricePosition.dmaPercentile(days) as Score.Value
        assertNull(score.since)
    }

    @Test
    fun scoresAreSilentOnStaleOrMissingHistory() {
        val empty = PricePosition.scores(emptyList(), asOf)
        assertNull(empty.asOf)
        assertTrue(empty.bollinger is Score.Unavailable && empty.dma50 is Score.Unavailable && empty.week52 is Score.Unavailable)

        val series = daily((1..400).map { 100.0 + it % 9 })
        val fresh = PricePosition.scores(series.shuffled(java.util.Random(1)), asOf.plusDays(7))
        assertEquals(asOf, fresh.asOf)
        assertTrue(fresh.bollinger is Score.Value && fresh.week52 is Score.Value)
        // The three are independent: a short history silences the five-year reading only.
        assertTrue(fresh.dma50 is Score.Unavailable)

        val stale = PricePosition.scores(series, asOf.plusDays(8))
        assertEquals(asOf, stale.asOf)
        assertTrue(stale.bollinger is Score.Unavailable && stale.week52 is Score.Unavailable)
        assertTrue((stale.bollinger as Score.Unavailable).reason.contains("27 Nov 2026"))
    }
}
