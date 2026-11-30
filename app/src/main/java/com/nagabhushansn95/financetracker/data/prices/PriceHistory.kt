package com.nagabhushansn95.financetracker.data.prices

import com.nagabhushansn95.financetracker.data.db.entity.InstrumentType
import com.nagabhushansn95.financetracker.data.db.entity.Listed
import kotlinx.coroutines.flow.Flow
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Keeps the price histories up to date and reads the position scores off them.
 *
 * A history is fetched whole once, then only added to: a stock's from the daily bars that come with its quote, a
 * fund's from the NAV in AMFI's daily file. The past is fetched again only when it has changed, which for a stock
 * means a split or a bonus (Yahoo rewrites the earlier closes).
 */
class PriceHistory(private val dao: PriceHistoryDao) {
    fun observeSeries(): Flow<List<PriceSeries>> = dao.observeSeries()

    private class Memo(val stamp: Long, val today: LocalDate, val scores: PriceScores)

    private val memo = ConcurrentHashMap<String, Memo>()

    /** The scores of every listed security that has a history, by instrument id. */
    suspend fun scoresFor(
        listed: List<Listed>,
        series: List<PriceSeries>,
        today: LocalDate
    ): Map<Long, PriceScores> {
        val byKey = series.associateBy { it.key }
        memo.keys.retainAll(byKey.keys)
        val out = HashMap<Long, PriceScores>()
        for (l in listed) {
            val s = keysOf(l).firstNotNullOfOrNull { byKey[it] } ?: continue
            out[l.id] = scores(s, today)
        }
        return out
    }

    /** Computed once per write to the series and per day; the list asks again on every price that lands. */
    suspend fun scores(series: PriceSeries, today: LocalDate): PriceScores {
        memo[series.key]?.takeIf { it.stamp == series.stamp && it.today == today }
            ?.let { return it.scores }
        val points =
            dao.points(series.key).map { PricePoint(LocalDate.ofEpochDay(it.day), it.price) }
        val scores =
            if (points.isEmpty() && series.problem != null) PriceScores.unavailable(series.problem)
            else PricePosition.scores(points, today)
        memo[series.key] = Memo(series.stamp, today, scores)
        return scores
    }

    /**
     * What to ask Yahoo for beside the quote of a stock tried under [tickers]: the days since its stored history
     * ends, or all of it.
     */
    suspend fun stockSpan(tickers: List<String>, today: LocalDate): ChartSpan =
        spanFrom(tickers.firstNotNullOfOrNull { dao.lastDay(stockKey(it)) }, today)

    private fun spanFrom(last: Long?, today: LocalDate): ChartSpan {
        val gap = today.toEpochDay() - (last ?: return whole(today))
        return when {
            gap <= 4 -> ChartSpan.Recent("5d")
            gap <= 20 -> ChartSpan.Recent("1mo")
            gap <= 75 -> ChartSpan.Recent("3mo")
            else -> whole(today)
        }
    }

    /**
     * Brings the history of a stock up to date and returns its key. [chart] is the answer to the stock's quote
     * request, asked with [stockSpan]; [tickers] are the listings Yahoo is tried with for it.
     *
     * The history belongs to one listing, start to end. That is the listing the quote came from, unless Yahoo has
     * no daily prices to give for it (on some days it answers for an NSE listing, ETFs above all, with a single
     * bar): then the listing with the most is taken, in practice the BSE one, and it is asked separately from then
     * on. The scores read a price against its own past, so the few paise between two exchanges do not matter, while
     * mixing two listings in one series would. A history under [THIN_BARS] is looked at again every
     * [PROBE_AGAIN_DAYS], and gives way to a longer one from any of the listings.
     */
    suspend fun stockUpdate(
        chart: Chart,
        tickers: List<String>,
        yahoo: YahooQuotes,
        now: Instant,
        today: LocalDate
    ): String {
        val staleBefore = today.minusDays(PriceRefresher.STALE_DAYS)
        val home = tickers.firstOrNull { dao.lastDay(stockKey(it)) != null }
        if (home != null) {
            val own = if (home == chart.ticker) chart
            else yahoo.chart(home, spanFrom(dao.lastDay(stockKey(home)), today))
            val key = extend(own, yahoo, now, today)
            val last = dao.lastDay(key)
            val trading = last != null && last >= staleBefore.toEpochDay()
            if (home == chart.ticker || trading || chart.quote.date.isBefore(staleBefore)) {
                // A short history: now and then, see whether any listing, this one included, has more to give by
                // now. Yahoo's single-bar answers come and go, so the short history may only be what it had to give
                // on the day of the first fetch.
                val series = dao.series(key)
                val count = dao.count(key)
                if (series != null && count < THIN_BARS && today.toEpochDay() - series.probedDay >= PROBE_AGAIN_DAYS) {
                    val longer = longest(tickers, count, yahoo, now, today)
                    if (longer != null) {
                        if (stockKey(longer.first) != key) dao.drop(key)
                        return replace(longer.first, longer.second, today)
                    }
                    dao.upsertSeries(
                        (dao.series(key) ?: series).copy(probedDay = today.toEpochDay())
                    )
                }
                return key
            }
            // The listing that held the history has stopped trading while the quote's goes on: start over.
            dao.drop(key)
        }
        val first = if (chart.span.whole) chart else yahoo.chart(chart.ticker, whole(today))
        val bars = first.closedBars(now)
        val longer = if (bars.size >= THIN_BARS) null else longest(
            tickers - chart.ticker,
            bars.size,
            yahoo,
            now,
            today
        )
        return if (longer != null) replace(
            longer.first,
            longer.second,
            today
        ) else replace(chart.ticker, bars, today)
    }

    /** The listing among [tickers] with the most closing prices, if it has more than [than] and still trades. */
    private suspend fun longest(
        tickers: List<String>,
        than: Int,
        yahoo: YahooQuotes,
        now: Instant,
        today: LocalDate
    ): Pair<String, List<PricePoint>>? {
        val staleBefore = today.minusDays(PriceRefresher.STALE_DAYS)
        var best: Pair<String, List<PricePoint>>? = null
        for (t in tickers) {
            val bars =
                runCatching { yahoo.chart(t, whole(today)).closedBars(now) }.getOrNull() ?: continue
            if (bars.size > (best?.second?.size
                    ?: than) && !bars.last().date.isBefore(staleBefore)
            ) best = t to bars
        }
        return best
    }

    /**
     * Adds the closing prices in [chart] to the history its listing already has.
     *
     * The whole history is fetched instead when the new bars do not reach the stored ones, or when the past has
     * been rewritten. Two signs of that, both in the response itself: a split dated after the last whole fetch, or
     * a stored close that no longer matches what Yahoo now gives for the same day. (The split and bonus entries
     * the user records are no trigger: they are typed in when the shares are credited, days after the prices
     * changed.)
     *
     * A listing Yahoo keeps no past for is the exception to the first: its history is only what was gathered day by
     * day, so a day the app missed stays missing and the rest is kept.
     */
    private suspend fun extend(
        chart: Chart,
        yahoo: YahooQuotes,
        now: Instant,
        today: LocalDate
    ): String {
        val key = stockKey(chart.ticker)
        val bars = chart.closedBars(now)
        if (chart.span.whole) return replace(chart.ticker, bars, today)
        val series = dao.series(key)
        val stored = dao.points(key).associate { it.day to it.price }
        val overlap = bars.filter { it.date.toEpochDay() in stored }
        val rewritten = overlap.any {
            val old = stored.getValue(it.date.toEpochDay())
            abs(it.price - old) > REWRITE_FRACTION * old
        }
        val split = series != null && chart.splits.any { it.toEpochDay() > series.fullFetchDay }
        val detached = chart.hasPast && bars.isNotEmpty() && overlap.isEmpty()
        if (series == null || stored.isEmpty() || rewritten || split || detached)
            return replace(
                chart.ticker,
                yahoo.chart(chart.ticker, whole(today)).closedBars(now),
                today
            )
        val changed = bars.filter { stored[it.date.toEpochDay()] != it.price }
        if (changed.isNotEmpty()) dao.merge(
            series.copy(stamp = stamp(), problem = null),
            changed.map { StoredPoint(key, it.date.toEpochDay(), it.price) }
        )
        return key
    }

    private suspend fun replace(ticker: String, bars: List<PricePoint>, today: LocalDate): String {
        val key = stockKey(ticker)
        dao.replace(
            PriceSeries(
                key = key,
                fullFetchDay = today.toEpochDay(),
                stamp = stamp(),
                problem = if (bars.isEmpty()) "Yahoo has no daily prices for $ticker." else null,
            ),
            bars.map { StoredPoint(key, it.date.toEpochDay(), it.price) }
        )
        return key
    }

    /**
     * Adds a fund's NAV from AMFI's daily file ([latest]) to its history, and returns the history's key.
     *
     * A fund without a history gets one from [mfApi], kept only when it agrees with AMFI: its NAV for [latest]'s
     * day, or for [previous] (the NAV AMFI gave at the refresh before this one), must be AMFI's. After that the
     * history grows by AMFI's own NAV each day, and [mfApi] is asked only for the days in between when a weekday
     * was missed.
     */
    suspend fun fundUpdate(
        code: String,
        latest: PricePoint,
        previous: PricePoint?,
        mfApi: MfApi,
        today: LocalDate
    ): String {
        val key = fundKey(code)
        val day = latest.date.toEpochDay()
        val last = dao.lastDay(key)
        if (last == null || day - last > WHOLE_AGAIN_DAYS) {
            val fetched = mfApi.history(code, PricePosition.fetchFrom(today), today)
            val byDate = fetched.associateBy { it.date }
            val anchors = listOfNotNull(latest, previous).filter { it.date in byDate }
            val problem = when {
                fetched.isEmpty() -> "The history source has no NAVs for scheme $code."
                anchors.isEmpty() -> "The NAV history could not be checked against AMFI yet. The next price update tries again."
                anchors.any { abs(byDate.getValue(it.date).price - it.price) > NAV_TOLERANCE } ->
                    "The NAV history disagrees with AMFI's own NAV, so it is not used."

                else -> null
            }
            val points =
                if (problem != null) emptyList() else (byDate + (latest.date to latest)).values
            dao.replace(
                PriceSeries(key, today.toEpochDay(), stamp(), problem = problem),
                points.map { StoredPoint(key, it.date.toEpochDay(), it.price) }
            )
        } else if (day > last) {
            val series = dao.series(key) ?: PriceSeries(key, today.toEpochDay(), stamp())
            // A weekday in between may be a NAV the app was not there to see; a failure here leaves the history
            // as it was, to be tried again, rather than recording today's NAV over a hole.
            val missed = if (!weekdayBetween(last, day)) emptyList()
            else mfApi.history(code, LocalDate.ofEpochDay(last), latest.date)
                .filter { it.date.toEpochDay() in (last + 1) until day }
            dao.merge(
                series.copy(stamp = stamp(), problem = null),
                (missed + latest).map { StoredPoint(key, it.date.toEpochDay(), it.price) }
            )
        }
        return key
    }

    /** Drops the histories of securities no longer held (all but [keys]) and the days nothing looks back to. */
    suspend fun retain(keys: Set<String>, today: LocalDate) {
        dao.allSeries().filter { it.key !in keys }.forEach { dao.drop(it.key) }
        dao.deletePointsBefore(PricePosition.fetchFrom(today).minusDays(30).toEpochDay())
    }

    private fun whole(today: LocalDate) = ChartSpan.Since(PricePosition.fetchFrom(today), today)

    companion object {
        /** A stored close this far off Yahoo's (1%) is a rewritten past, not a correction; the smallest bonus moves it 5%. */
        const val REWRITE_FRACTION = 0.01

        /**
         * A history with fewer daily prices than this (about a year) has the stock's other listings looked at as
         * well, in case one of them has more.
         */
        const val THIN_BARS = 250

        /** How often a short history has every listing of the stock looked at again for a longer one. */
        const val PROBE_AGAIN_DAYS = 7L

        /** AMFI publishes NAVs to four decimals. */
        const val NAV_TOLERANCE = 0.00015

        /** A fund's history this many days behind is fetched whole rather than patched. */
        const val WHOLE_AGAIN_DAYS = 100L

        fun stockKey(ticker: String) = "YAHOO:$ticker"
        fun fundKey(code: String) = "AMFI:$code"

        /** The history keys a security may be stored under, best first; a stock has one per ticker Yahoo is tried with. */
        fun keysOf(listed: Listed): List<String> = when (listed.instrument.instrumentType) {
            InstrumentType.MUTUAL_FUND ->
                listOfNotNull(
                    listed.security.symbol?.trim()
                        ?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                        ?.let(::fundKey))

            InstrumentType.STOCK -> YahooQuotes.tickersOf(listed.security).map(::stockKey)
            else -> emptyList()
        }

        private val counter = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        private fun stamp(): Long = counter.incrementAndGet()

        private fun weekdayBetween(from: Long, to: Long): Boolean = (from + 1 until to).any {
            val d = LocalDate.ofEpochDay(it).dayOfWeek
            d != DayOfWeek.SATURDAY && d != DayOfWeek.SUNDAY
        }
    }
}
