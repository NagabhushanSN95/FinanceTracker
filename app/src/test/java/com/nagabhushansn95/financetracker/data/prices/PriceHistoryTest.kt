package com.nagabhushansn95.financetracker.data.prices

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nagabhushansn95.financetracker.data.db.AppDatabase
import com.nagabhushansn95.financetracker.data.db.TestDb
import com.nagabhushansn95.financetracker.data.db.entity.Instrument
import com.nagabhushansn95.financetracker.data.db.entity.InstrumentType
import com.nagabhushansn95.financetracker.data.db.entity.Listed
import com.nagabhushansn95.financetracker.data.db.entity.Security
import com.nagabhushansn95.financetracker.data.db.entity.TransactionEntity
import com.nagabhushansn95.financetracker.data.db.entity.TransactionKind
import com.nagabhushansn95.financetracker.data.db.insertListed
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class PriceHistoryTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private lateinit var db: AppDatabase
    private lateinit var cache: PriceHistoryDatabase
    private lateinit var history: PriceHistory
    private val requests = ArrayList<String>()

    /** What the fake network answers, by a fragment of the URL; anything else fails like a dead connection. */
    private val answers = LinkedHashMap<String, () -> String>()
    private val http = object : HttpClient {
        override suspend fun get(url: String): String {
            requests += url
            return answers.entries.firstOrNull { url.contains(it.key) }?.value?.invoke()
                ?: throw IllegalStateException("No connection")
        }
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = TestDb.inMemory(context)
        cache = PriceHistoryDatabase.inMemory(context)
        history = PriceHistory(cache.dao())
    }

    @After
    fun tearDown() {
        db.close()
        cache.close()
    }

    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d)
    private fun open(date: LocalDate) = date.atTime(9, 15).atZone(ist).toEpochSecond()
    private fun close(date: LocalDate) = date.atTime(15, 30).atZone(ist).toInstant()

    /** A Yahoo chart answer: daily bars (a null close for a day Yahoo has none for), splits, the session's end. */
    private fun chart(
        bars: List<Pair<LocalDate, Double?>>,
        price: Double = bars.last().second ?: 0.0,
        splits: List<LocalDate> = emptyList(),
        session: LocalDate = bars.last().first,
        symbol: String = "ABC.NS",
        shallow: Boolean = false,
    ): String {
        val events = if (splits.isEmpty()) "" else ""","events":{"splits":{${
            splits.joinToString(",") { """"${open(it)}":{"date":${open(it)},"numerator":2,"denominator":1,"splitRatio":"2:1"}""" }
        }}}"""
        return """{"chart":{"result":[{"meta":{"currency":"INR","symbol":"$symbol","exchangeTimezoneName":"Asia/Kolkata",
            "regularMarketTime":${close(session).epochSecond - 50},"regularMarketPrice":$price,
            "validRanges":[${if (shallow) """"1d","5d"""" else """"1d","5d","1mo","5y","max""""}],
            "currentTradingPeriod":{"regular":{"start":${open(session)},"end":${close(session).epochSecond}}}},
            "timestamp":[${bars.joinToString(",") { open(it.first).toString() }}],
            "indicators":{"quote":[{"close":[${bars.joinToString(",") { it.second?.toString() ?: "null" }}]}]}$events}],"error":null}}"""
    }

    private fun mfapi(code: String, navs: List<Pair<LocalDate, String>>) =
        """{"meta":{"fund_house":"X","scheme_code":$code,"scheme_name":"X Fund - Direct Plan - Growth"},"data":[${
            navs.reversed().joinToString(",") { (d, n) ->
                """{"date":"%02d-%02d-%d","nav":"$n"}""".format(d.dayOfMonth, d.monthValue, d.year)
            }
        }],"status":"SUCCESS"}"""

    private suspend fun stored(key: String) =
        cache.dao().points(key).map { LocalDate.ofEpochDay(it.day) to it.price }

    @Test
    fun mfApiReadsNavsOldestFirstAndRefusesAnotherScheme() {
        val json = mfapi(
            "120503",
            listOf(
                day(2026, 11, 25) to "117.81480",
                day(2026, 11, 26) to "0.00000",
                day(2026, 11, 27) to "117.14170"
            )
        )
        assertEquals(
            listOf(
                PricePoint(day(2026, 11, 25), 117.8148),
                PricePoint(day(2026, 11, 27), 117.1417)
            ),
            MfApi.parse(json, "120503")
        )
        assertTrue(runCatching { MfApi.parse(json, "120504") }.isFailure)
        assertEquals(
            emptyList<PricePoint>(),
            MfApi.parse("""{"meta":{},"data":[],"status":"SUCCESS"}""", "1")
        )
        assertEquals(
            "https://api.mfapi.in/mf/120503?startDate=2021-08-19&endDate=2026-11-27",
            MfApi.url("120503", day(2021, 8, 19), day(2026, 11, 27))
        )
    }

    @Test
    fun yahooChartGivesClosingPricesOnly() {
        val mon = day(2026, 11, 23)
        val wed = day(2026, 11, 25)
        val thu = day(2026, 11, 26)
        val fri = day(2026, 11, 27)
        // Tuesday was a holiday; Yahoo has no close for Wednesday; Friday's session is the one described.
        val json = chart(
            listOf(mon to 1351.0, wed to null, thu to 1396.2, fri to 1382.6),
            price = 1390.0,
            splits = listOf(thu)
        )
        val c = YahooQuotes.parseChart(json, "ABC.NS", ChartSpan.Recent("5d"))
        assertEquals(1390.0, c.quote.price, 1e-9)
        assertEquals(listOf(mon, thu, fri), c.bars.map { it.date })
        assertEquals(listOf(thu), c.splits)
        assertEquals(close(fri), c.sessionEnd)

        // While Friday's session runs, and until its closing price has settled, Friday's bar is only the latest
        // trade: the history ends on Thursday.
        assertEquals(
            listOf(mon, thu),
            c.closedBars(fri.atTime(11, 0).atZone(ist).toInstant()).map { it.date })
        assertEquals(
            listOf(mon, thu),
            c.closedBars(close(fri).plusSeconds(29 * 60)).map { it.date })
        assertEquals(
            listOf(mon, thu, fri),
            c.closedBars(close(fri).plusSeconds(30 * 60)).map { it.date })
        assertEquals(
            listOf(mon, thu, fri),
            c.closedBars(fri.plusDays(1).atTime(8, 0).atZone(ist).toInstant()).map { it.date })
        // Without the session's hours, today's bar waits for tomorrow.
        val bare = c.copy(sessionEnd = null)
        assertEquals(
            listOf(mon, thu),
            bare.closedBars(fri.atTime(20, 0).atZone(ist).toInstant()).map { it.date })

        // Yahoo has no close for the latest day yet, though the session is over and the quote has it: the quote
        // stands in, once the session's price has settled and not before.
        val late = YahooQuotes.parseChart(
            chart(listOf(mon to 1351.0, thu to 1396.2, fri to null), price = 1382.6, session = fri),
            "ABC.NS", ChartSpan.Recent("5d")
        )
        assertEquals(listOf(mon, thu), late.bars.map { it.date })
        assertEquals(
            listOf(mon, thu),
            late.closedBars(fri.atTime(15, 45).atZone(ist).toInstant()).map { it.date })
        assertEquals(
            listOf(mon to 1351.0, thu to 1396.2, fri to 1382.6),
            late.closedBars(fri.atTime(20, 0).atZone(ist).toInstant()).map { it.date to it.price }
        )

        assertTrue(
            YahooQuotes.url("ABC.NS", ChartSpan.Recent("5d"))
                .endsWith("ABC.NS?range=5d&interval=1d&events=splits")
        )
        assertTrue(YahooQuotes.url("ABC.NS").endsWith("ABC.NS?range=1d&interval=1d"))
        assertTrue(
            ChartSpan.Since(
                day(2021, 8, 19),
                fri
            ).query.startsWith("period1=1629331200&period2=")
        )
    }

    @Test
    fun aFundHistoryIsKeptOnlyWhenItAgreesWithAmfi() = runTest {
        val today = day(2026, 11, 28)
        val navs = listOf(
            day(2026, 11, 25) to "117.81480",
            day(2026, 11, 26) to "117.85560",
            day(2026, 11, 27) to "117.14170"
        )
        answers["mfapi.in/mf/120503"] = { mfapi("120503", navs) }
        val latest = PricePoint(day(2026, 11, 27), 117.1417)

        // The mirror agrees with AMFI on the day AMFI gave: kept.
        val key = history.fundUpdate("120503", latest, null, MfApi(http), today)
        assertEquals("AMFI:120503", key)
        assertEquals(3, stored(key).size)
        assertNull(cache.dao().series(key)!!.problem)
        assertTrue(
            requests.single().contains("startDate=${PricePosition.fetchFrom(today)}&endDate=$today")
        )

        // It disagrees: nothing is kept, and the scores say why.
        cache.dao().drop(key)
        history.fundUpdate("120503", latest.copy(price = 117.2417), null, MfApi(http), today)
        assertEquals(0, stored(key).size)
        val series = cache.dao().series(key)!!
        assertTrue(series.problem!!.contains("disagrees with AMFI"))
        val scores = history.scores(series, today)
        assertEquals(Score.Unavailable(series.problem!!), scores.bollinger)

        // The mirror is a day behind AMFI: the NAV AMFI gave at the refresh before stands in.
        cache.dao().drop(key)
        val ahead = PricePoint(day(2026, 11, 28), 118.0)
        history.fundUpdate("120503", ahead, null, MfApi(http), today)
        assertTrue(cache.dao().series(key)!!.problem!!.contains("could not be checked"))
        history.fundUpdate("120503", ahead, latest, MfApi(http), today)
        assertNull(cache.dao().series(key)!!.problem)
        assertEquals(4, stored(key).size)
        assertEquals(day(2026, 11, 28) to 118.0, stored(key).last())
    }

    @Test
    fun aFundHistoryGrowsFromAmfiAndAsksTheMirrorOnlyForMissedDays() = runTest {
        val key = "AMFI:120503"
        val thu = day(2026, 11, 19)
        cache.dao().replace(
            PriceSeries(key, thu.toEpochDay(), 1),
            listOf(StoredPoint(key, thu.toEpochDay(), 116.9073))
        )

        // Friday's NAV follows Thursday's: no request at all.
        val fri = day(2026, 11, 20)
        history.fundUpdate("120503", PricePoint(fri, 118.0275), null, MfApi(http), fri.plusDays(1))
        assertEquals(listOf(thu to 116.9073, fri to 118.0275), stored(key))
        // The same NAV again, and Monday's over the weekend: still none.
        history.fundUpdate("120503", PricePoint(fri, 118.0275), null, MfApi(http), fri.plusDays(2))
        val mon = day(2026, 11, 23)
        history.fundUpdate("120503", PricePoint(mon, 116.4062), null, MfApi(http), mon.plusDays(1))
        assertEquals(3, stored(key).size)
        assertEquals(emptyList<String>(), requests)

        // Friday's NAV after Monday's: three weekdays lie between. The mirror is down, so nothing is recorded
        // over the hole.
        val nextFri = day(2026, 11, 27)
        assertTrue(runCatching {
            history.fundUpdate(
                "120503",
                PricePoint(nextFri, 117.1417),
                null,
                MfApi(http),
                nextFri.plusDays(1)
            )
        }.isFailure)
        assertEquals(3, stored(key).size)

        // It is back: the days between come from it (Tuesday was a holiday), the latest from AMFI.
        answers["mfapi.in/mf/120503"] = {
            mfapi(
                "120503",
                listOf(
                    mon to "116.40620",
                    day(2026, 11, 25) to "117.81480",
                    day(2026, 11, 26) to "117.85560",
                    nextFri to "999.00000"
                )
            )
        }
        history.fundUpdate(
            "120503",
            PricePoint(nextFri, 117.1417),
            null,
            MfApi(http),
            nextFri.plusDays(1)
        )
        assertEquals(
            listOf(
                mon to 116.4062,
                day(2026, 11, 25) to 117.8148,
                day(2026, 11, 26) to 117.8556,
                nextFri to 117.1417
            ),
            stored(key).takeLast(4)
        )
        assertTrue(requests.last().contains("startDate=$mon&endDate=$nextFri"))
    }

    @Test
    fun aStockHistoryIsFetchedWholeOnceThenOnlyAddedTo() = runTest {
        val yahoo = YahooQuotes(http)
        val key = "YAHOO:ABC.NS"
        val mon = day(2026, 11, 23)
        val wed = day(2026, 11, 25)
        val thu = day(2026, 11, 26)
        val fri = day(2026, 11, 27)
        val evening = fri.atTime(20, 0).atZone(ist).toInstant()
        val tickers = listOf("ABC.NS")

        // No history: the quote request itself asks for all of it.
        val first = history.stockSpan(listOf("ABC.NS", "ABC-RR.NS"), fri)
        assertTrue(first.whole)
        val whole = YahooQuotes.parseChart(
            chart(listOf(mon to 100.0, wed to 102.0, thu to 104.0)),
            "ABC.NS",
            first
        )
        assertEquals(key, history.stockUpdate(whole, tickers, yahoo, evening, fri))
        assertEquals(listOf(mon to 100.0, wed to 102.0, thu to 104.0), stored(key))
        assertEquals(fri.toEpochDay(), cache.dao().series(key)!!.fullFetchDay)

        // A history that ends yesterday: the last five days are enough, and only the new close is added. During
        // the session nothing is, for the bar is not a close yet.
        val recent = history.stockSpan(listOf("ABC.NS", "ABC-RR.NS"), fri)
        assertEquals("range=5d&interval=1d&events=splits", recent.query)
        val five = YahooQuotes.parseChart(
            chart(listOf(wed to 102.0, thu to 104.0, fri to 103.0)),
            "ABC.NS",
            recent
        )
        history.stockUpdate(five, tickers, yahoo, fri.atTime(12, 0).atZone(ist).toInstant(), fri)
        assertEquals(3, stored(key).size)
        history.stockUpdate(five, tickers, yahoo, evening, fri)
        assertEquals(listOf(mon to 100.0, wed to 102.0, thu to 104.0, fri to 103.0), stored(key))
        assertEquals(emptyList<String>(), requests)

        // The longer the gap, the longer the range; past three months, the whole again.
        assertEquals(
            "range=1mo&interval=1d&events=splits",
            history.stockSpan(listOf("ABC.NS"), fri.plusDays(10)).query
        )
        assertEquals(
            "range=3mo&interval=1d&events=splits",
            history.stockSpan(listOf("ABC.NS"), fri.plusDays(60)).query
        )
        assertTrue(history.stockSpan(listOf("ABC.NS"), fri.plusDays(90)).whole)
    }

    @Test
    fun aSplitFetchesTheStockHistoryAgain() = runTest {
        val yahoo = YahooQuotes(http)
        val key = "YAHOO:ABC.NS"
        val mon = day(2026, 11, 23)
        val wed = day(2026, 11, 25)
        val thu = day(2026, 11, 26)
        val fri = day(2026, 11, 27)
        val nextMon = day(2026, 11, 30)
        val recent = ChartSpan.Recent("5d")
        val tickers = listOf("ABC.NS")
        suspend fun seed() = cache.dao().replace(
            PriceSeries(key, thu.toEpochDay(), 1),
            listOf(mon to 100.0, wed to 102.0, thu to 104.0).map {
                StoredPoint(
                    key,
                    it.first.toEpochDay(),
                    it.second
                )
            }
        )

        val halved = listOf(mon to 50.0, wed to 51.0, thu to 52.0, fri to 51.5)
        answers["period1="] = { chart(halved) }
        val evening = fri.atTime(20, 0).atZone(ist).toInstant()

        // Yahoo has halved the closes the history holds: the past was rewritten, all of it is fetched again.
        seed()
        history.stockUpdate(
            YahooQuotes.parseChart(chart(halved.drop(1)), "ABC.NS", recent),
            tickers,
            yahoo,
            evening,
            fri
        )
        assertEquals(halved, stored(key))
        assertEquals(1, requests.size)
        assertEquals(fri.toEpochDay(), cache.dao().series(key)!!.fullFetchDay)

        // A split event dated after the last whole fetch does the same, before the closes show it.
        seed()
        val announced = chart(listOf(wed to 102.0, thu to 104.0, fri to 52.0), splits = listOf(fri))
        history.stockUpdate(
            YahooQuotes.parseChart(announced, "ABC.NS", recent),
            tickers,
            yahoo,
            evening,
            fri
        )
        assertEquals(halved, stored(key))
        assertEquals(2, requests.size)

        // The same event seen again the next day is behind the whole fetch now: no third request.
        val after = chart(listOf(thu to 52.0, fri to 51.5, nextMon to 53.0), splits = listOf(fri))
        history.stockUpdate(
            YahooQuotes.parseChart(after, "ABC.NS", recent),
            tickers,
            yahoo,
            nextMon.atTime(20, 0).atZone(ist).toInstant(),
            nextMon
        )
        assertEquals(halved + (nextMon to 53.0), stored(key))
        assertEquals(2, requests.size)

        // Bars that do not reach the stored ones leave a hole: the whole is fetched instead.
        seed()
        history.stockUpdate(
            YahooQuotes.parseChart(chart(listOf(fri to 51.5)), "ABC.NS", recent),
            tickers,
            yahoo,
            evening,
            fri
        )
        assertEquals(halved, stored(key))
        assertEquals(3, requests.size)

        // A correction of a paisa is only a correction.
        history.stockUpdate(
            YahooQuotes.parseChart(chart(listOf(thu to 52.01, fri to 51.5)), "ABC.NS", recent),
            tickers,
            yahoo,
            evening,
            fri
        )
        assertEquals(52.01, stored(key).first { it.first == thu }.second, 1e-9)
        assertEquals(3, requests.size)
    }

    @Test
    fun aListingWithoutHistoryBorrowsItsOtherListings() = runTest {
        val yahoo = YahooQuotes(http)
        val tickers = listOf("ETF.NS", "ETF-RR.NS", "ETF.BO")
        val thu = day(2026, 11, 26)
        val fri = day(2026, 11, 27)
        val evening = fri.atTime(20, 0).atZone(ist).toInstant()
        val long = (300 downTo 1).map { fri.minusDays(it.toLong()) to 50.0 + it % 7 }
        // Yahoo answers for the NSE listing with a single bar whatever is asked; the BSE listing has the years.
        answers["ETF.NS"] = { chart(listOf(fri to 105.3), symbol = "ETF.NS", shallow = true) }
        answers["ETF.BO?period1"] = { chart(long + (fri to 105.2), symbol = "ETF.BO") }
        answers["ETF.BO?range=5d"] =
            { chart(listOf(thu to long.last().second, fri to 105.2), symbol = "ETF.BO") }

        val whole = history.stockSpan(tickers, fri)
        val key = history.stockUpdate(yahoo.chart("ETF.NS", whole), tickers, yahoo, evening, fri)
        assertEquals("YAHOO:ETF.BO", key)
        assertEquals(301, stored(key).size)
        assertNull(cache.dao().series("YAHOO:ETF.NS"))
        // The NSE quote, the RR series (unknown to Yahoo) and the BSE history.
        assertEquals(3, requests.size)

        // From then on the quote still comes from the NSE and the history's own listing is asked for its last days.
        requests.clear()
        val next = fri.plusDays(3)
        answers["ETF.BO?range=5d"] =
            { chart(listOf(fri to 105.2, next to 106.0), symbol = "ETF.BO") }
        val span = history.stockSpan(tickers, next)
        assertEquals("range=5d&interval=1d&events=splits", span.query)
        answers["ETF.NS"] = { chart(listOf(next to 106.1), symbol = "ETF.NS", shallow = true) }
        assertEquals(
            key,
            history.stockUpdate(
                yahoo.chart("ETF.NS", span),
                tickers,
                yahoo,
                next.atTime(20, 0).atZone(ist).toInstant(),
                next
            )
        )
        assertEquals(next to 106.0, stored(key).last())
        assertEquals(302, stored(key).size)
        assertEquals(
            listOf("ETF.NS", "ETF.BO"),
            requests.map { it.substringAfter("chart/").substringBefore("?") })
    }

    @Test
    fun aShortHistoryLooksAtEveryListingAgainAfterAWeek() = runTest {
        val yahoo = YahooQuotes(http)
        val tickers = listOf("NEW.NS", "NEW-RR.NS", "NEW.BO")
        val fri = day(2026, 11, 27)

        // The BSE listing's close on a day: the same whenever it is asked for, as a real close is.
        fun bse(d: LocalDate) = d to 10.0 + d.toEpochDay() % 3
        val evening = fri.atTime(20, 0).atZone(ist).toInstant()
        // The first time nothing but the NSE listing answered, with its single bar.
        answers["NEW.NS"] = { chart(listOf(fri to 10.0), symbol = "NEW.NS", shallow = true) }
        val key = history.stockUpdate(
            yahoo.chart("NEW.NS", history.stockSpan(tickers, fri)),
            tickers,
            yahoo,
            evening,
            fri
        )
        assertEquals("YAHOO:NEW.NS", key)
        assertEquals(1, stored(key).size)

        // The days after add to it and ask nobody else, though a bar of one day never reaches the stored ones.
        requests.clear()
        val mon = day(2026, 11, 30)
        answers["NEW.NS"] = { chart(listOf(mon to 11.0), symbol = "NEW.NS", shallow = true) }
        answers["NEW.BO"] =
            { chart((60 downTo 0).map { bse(mon.minusDays(it.toLong())) }, symbol = "NEW.BO") }
        history.stockUpdate(
            yahoo.chart("NEW.NS", history.stockSpan(tickers, mon)),
            tickers,
            yahoo,
            mon.atTime(20, 0).atZone(ist).toInstant(),
            mon
        )
        assertEquals(listOf(fri to 10.0, mon to 11.0), stored(key))
        assertEquals(1, requests.size)

        // A week on it is still short: every listing is looked at, the BSE one has more, and takes over.
        val later = fri.plusDays(8)
        answers["NEW.NS"] = { chart(listOf(later to 12.0), symbol = "NEW.NS", shallow = true) }
        answers["NEW.BO"] =
            { chart((60 downTo 0).map { bse(later.minusDays(it.toLong())) }, symbol = "NEW.BO") }
        val moved = history.stockUpdate(
            yahoo.chart("NEW.NS", history.stockSpan(tickers, later)),
            tickers,
            yahoo,
            later.atTime(20, 0).atZone(ist).toInstant(),
            later
        )
        assertEquals("YAHOO:NEW.BO", moved)
        assertEquals(61, stored(moved).size)
        assertNull(cache.dao().series(key))

        // Another week on the NSE listing has its past back at Yahoo, more of it than the BSE one: back it goes.
        val again = later.plusDays(7)
        requests.clear()
        answers["NEW.NS"] = {
            chart(
                (400 downTo 0).map { again.minusDays(it.toLong()) to 20.0 + it % 5 },
                symbol = "NEW.NS"
            )
        }
        answers["NEW.BO"] =
            { chart((67 downTo 0).map { bse(again.minusDays(it.toLong())) }, symbol = "NEW.BO") }
        val back = history.stockUpdate(
            yahoo.chart("NEW.NS", history.stockSpan(tickers, again)),
            tickers,
            yahoo,
            again.atTime(20, 0).atZone(ist).toInstant(),
            again
        )
        assertEquals("YAHOO:NEW.NS", back)
        assertEquals(401, stored(back).size)
        assertNull(cache.dao().series("YAHOO:NEW.BO"))
        // A long history is left alone: the next week asks for the last days and no more.
        requests.clear()
        val settled = again.plusDays(7)
        history.stockUpdate(
            yahoo.chart("NEW.NS", history.stockSpan(tickers, settled)),
            tickers,
            yahoo,
            settled.atTime(20, 0).atZone(ist).toInstant(),
            settled
        )
        assertEquals(1, requests.size)
    }

    @Test
    fun scoresFollowTheSecurityToItsHistory() = runTest {
        val now = LocalDateTime.of(2026, 11, 28, 9, 0)
        fun listed(id: Long, type: InstrumentType, symbol: String?, exchange: String?) = Listed(
            Instrument(
                id = id,
                name = "I$id",
                instrumentType = type,
                createdTime = now,
                modifiedTime = now
            ),
            Security(instrumentId = id, symbol = symbol, exchange = exchange),
        )

        val fund = listed(1, InstrumentType.MUTUAL_FUND, "120503", "AMFI")
        val unlinked = listed(2, InstrumentType.MUTUAL_FUND, null, null)
        val reit = listed(3, InstrumentType.STOCK, "EMBASSY", "NSE")
        val us = listed(4, InstrumentType.STOCK, "AAPL", "NASDAQ")
        assertEquals(listOf("AMFI:120503"), PriceHistory.keysOf(fund))
        assertEquals(emptyList<String>(), PriceHistory.keysOf(unlinked))
        assertEquals(
            listOf("YAHOO:EMBASSY.NS", "YAHOO:EMBASSY-RR.NS", "YAHOO:EMBASSY.BO"),
            PriceHistory.keysOf(reit)
        )
        assertEquals(listOf("YAHOO:AAPL"), PriceHistory.keysOf(us))

        val today = day(2026, 11, 28)
        suspend fun seed(key: String, days: Int) = cache.dao().replace(
            PriceSeries(key, today.toEpochDay(), key.hashCode().toLong()),
            (0 until days).map {
                StoredPoint(
                    key,
                    today.minusDays(it.toLong() + 1).toEpochDay(),
                    100.0 + it % 5
                )
            }
        )
        seed("AMFI:120503", 30)
        seed("YAHOO:EMBASSY-RR.NS", 400)
        val scores =
            history.scoresFor(listOf(fund, unlinked, reit, us), cache.dao().allSeries(), today)
        assertEquals(setOf(1L, 3L), scores.keys)
        assertTrue(scores.getValue(1).bollinger is Score.Value)
        assertTrue(scores.getValue(1).week52 is Score.Unavailable)
        assertTrue(scores.getValue(3).week52 is Score.Value)
        assertEquals(today.minusDays(1), scores.getValue(3).asOf)

        // A write to a series is seen at the next reading.
        cache.dao().merge(
            cache.dao().series("AMFI:120503")!!.copy(stamp = 7),
            listOf(StoredPoint("AMFI:120503", today.toEpochDay(), 250.0))
        )
        val again = history.scoresFor(listOf(fund), cache.dao().allSeries(), today)
        assertEquals(today, again.getValue(1).asOf)
        assertTrue((again.getValue(1).bollinger as Score.Value).value > 100)
    }

    @Test
    fun theRefreshKeepsTheHistoriesOfWhatIsHeld() = runTest {
        val now = LocalDateTime.of(2026, 11, 27, 20, 0)
        val today = now.toLocalDate()
        suspend fun instrument(
            name: String,
            type: InstrumentType,
            symbol: String?,
            exchange: String?,
            units: Double = 10.0
        ): Long {
            val id = db.insertListed(
                Instrument(
                    name = name,
                    instrumentType = type,
                    createdTime = now,
                    modifiedTime = now
                ),
                Security(symbol = symbol, exchange = exchange)
            )
            if (units > 0) db.transactionDao().insert(
                TransactionEntity(
                    createdTime = now,
                    modifiedTime = now,
                    date = day(2026, 1, 5),
                    kind = TransactionKind.INVEST,
                    instrumentId = id,
                    particulars = "buy",
                    quantity = units,
                    rate = 100.0,
                    amount = units * 100.0
                )
            )
            return id
        }
        instrument("ABC", InstrumentType.STOCK, "ABC", "NSE")
        instrument("Gone", InstrumentType.STOCK, "GONE", "NSE", units = 0.0)
        instrument("Down", InstrumentType.STOCK, "DOWN", "NSE")
        instrument("X Fund", InstrumentType.MUTUAL_FUND, "120503", "AMFI")
        // Histories of a stock since sold and of one Yahoo cannot be reached for today.
        for (key in listOf("YAHOO:GONE.NS", "YAHOO:DOWN.NS")) cache.dao().replace(
            PriceSeries(key, today.toEpochDay(), 1),
            listOf(StoredPoint(key, today.minusDays(1).toEpochDay(), 10.0))
        )
        val thu = day(2026, 11, 26)
        answers["ABC.NS"] = { chart(listOf(thu to 104.0, today to 103.0), session = today) }
        answers["USDINR"] = { chart(listOf(today to 94.7), symbol = "INR=X") }
        answers["NAVAll"] = {
            "Scheme Code;ISIN Div Payout/ ISIN Growth;ISIN Div Reinvestment;Scheme Name;Plan;Option;Net Asset Value;Date\n" +
                    "120503;INF846K01EW2;-;X Fund;Direct Plan;Growth Option;117.1417;27-Nov-2026\n"
        }
        answers["mfapi.in/mf/120503"] = {
            mfapi("120503", listOf(thu to "117.85560", today to "117.14170"))
        }
        val progress = ArrayList<Pair<Int, Int>>()
        val result = PriceRefresher(
            db,
            YahooQuotes(http),
            AmfiNav(http),
            history = history,
            mfApi = MfApi(http)
        )
            .refresh(
                now.atZone(ist).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
            ) { done, total ->
                synchronized(progress) { progress += done to total }
            }
        assertEquals(1, result.stocks)
        assertEquals(1, result.funds)
        assertEquals(listOf("DOWN"), result.failed)

        // Three held securities, counted off one by one.
        assertEquals(0 to 3, progress.first())
        assertEquals(setOf(1 to 3, 2 to 3, 3 to 3), progress.drop(1).toSet())

        // The stock's history came with its quote (one request, asking for everything), the fund's from the mirror.
        assertEquals(1, requests.count { it.contains("ABC.NS") })
        assertTrue(requests.first { it.contains("ABC.NS") }.contains("period1="))
        assertEquals(listOf(thu to 104.0, today to 103.0), stored("YAHOO:ABC.NS"))
        assertEquals(listOf(thu to 117.8556, today to 117.1417), stored("AMFI:120503"))
        // What is no longer held is dropped; what could not be reached keeps what it had.
        assertNull(cache.dao().series("YAHOO:GONE.NS"))
        assertNotNull(cache.dao().series("YAHOO:DOWN.NS"))

        // The next refresh asks only for the last days of the stock, and nothing of the mirror.
        requests.clear()
        PriceRefresher(db, YahooQuotes(http), AmfiNav(http), history = history, mfApi = MfApi(http))
            .refresh(
                now.atZone(ist).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
                    .plusHours(1)
            )
        assertTrue(requests.single { it.contains("ABC.NS") }.contains("range=5d"))
        assertTrue(requests.none { it.contains("mfapi") })
        assertEquals(2, stored("YAHOO:ABC.NS").size)
    }
}
