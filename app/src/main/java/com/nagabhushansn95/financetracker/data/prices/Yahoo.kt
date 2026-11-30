package com.nagabhushansn95.financetracker.data.prices

import com.nagabhushansn95.financetracker.data.db.entity.Security
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** One market quote: price in [currency] as of [date] (the market's trading day). */
data class Quote(
    val symbol: String,
    val price: Double,
    val currency: String,
    val date: LocalDate,
    val name: String?
)

/** What a chart request asks for besides the quote: nothing, the last few daily bars, or the whole history. */
sealed class ChartSpan(val query: String) {
    /** The quote alone. */
    data object Latest : ChartSpan("range=1d&interval=1d")

    /** The daily bars of a Yahoo range ("5d", "1mo", "3mo") with the splits in it. */
    class Recent(range: String) : ChartSpan("range=$range&interval=1d&events=splits")

    /** Every daily bar from [from] on, with the splits: a whole series, fetched once and after a split. */
    class Since(from: LocalDate, to: LocalDate) : ChartSpan(
        "period1=${from.atStartOfDay(ZoneOffset.UTC).toEpochSecond()}" +
                "&period2=${
                    to.plusDays(2).atStartOfDay(ZoneOffset.UTC).toEpochSecond()
                }&interval=1d&events=splits"
    )

    val whole: Boolean get() = this is Since
}

/**
 * A chart response: the quote, the daily closing prices and the split dates in the span asked for. [bars] may end
 * with the running session's bar, whose "close" is only the latest trade; [closedBars] leaves it out.
 */
data class Chart(
    val ticker: String,
    val span: ChartSpan,
    val quote: Quote,
    val bars: List<PricePoint>,
    val splits: List<LocalDate>,
    /** The end of the regular session the response describes, when Yahoo says. */
    val sessionEnd: Instant?,
    val zone: ZoneId,
    /**
     * Whether Yahoo keeps a past for the listing at all. For many NSE listings it does not: whatever span is asked
     * for, the answer is the latest bar alone, and the ranges it offers stop at five days.
     */
    val hasPast: Boolean = true,
) {
    /**
     * The bars that are closing prices. A bar dated before today (on the exchange's clock) always is; today's is
     * one only once its session ended [SETTLE_MINUTES] ago, the exchange's closing price having settled.
     *
     * Yahoo often leaves the latest day's bar without a close for a while after the session, though the quote
     * already carries it; the quote then stands in for that day, under the same rule.
     */
    fun closedBars(now: Instant): List<PricePoint> {
        val today = now.atZone(zone).toLocalDate()
        val closedToday = sessionEnd != null && sessionEnd.atZone(zone).toLocalDate() == today &&
                !now.isBefore(sessionEnd.plusSeconds(SETTLE_MINUTES * 60))

        fun closed(date: LocalDate) = date.isBefore(today) || (date == today && closedToday)
        val closed = bars.filter { closed(it.date) }
        val latest = quote.date
        val missing = closed(latest) && (closed.isEmpty() || closed.last().date.isBefore(latest))
        return if (missing) closed + PricePoint(latest, quote.price) else closed
    }

    companion object {
        const val SETTLE_MINUTES = 30L
    }
}

/**
 * Yahoo Finance's unofficial chart endpoint, used for NSE/BSE and US stocks and the USD/INR rate.
 * NSE symbols take a ".NS" suffix, BSE ".BO", US exchanges none. Stored with source YAHOO and shown "as of".
 */
class YahooQuotes(private val http: HttpClient) {
    /** The Yahoo ticker for a security, or null when it has no symbol. */
    fun ticker(security: Security): String? = tickers(security).firstOrNull()

    fun tickers(security: Security): List<String> = tickersOf(security)

    /**
     * The first fresh quote among [tickers] (one dated after [staleBefore]); when none is fresh, the freshest stale
     * one, so a delisted holding still shows its last price. Throws the last failure when nothing answers at all.
     */
    suspend fun quoteAny(tickers: List<String>, staleBefore: LocalDate): Quote {
        var stale: Quote? = null
        var failure: Throwable? = null
        for (t in tickers) {
            val q = runCatching { quote(t) }.getOrElse { failure = it; null } ?: continue
            if (!q.date.isBefore(staleBefore)) return q
            if (stale == null || q.date.isAfter(stale!!.date)) stale = q
        }
        return stale ?: throw (failure ?: IllegalStateException("No ticker"))
    }

    suspend fun quote(ticker: String): Quote = parse(http.get(url(ticker)))

    /** The quote with the daily bars of [span]. */
    suspend fun chart(ticker: String, span: ChartSpan): Chart =
        parseChart(http.get(url(ticker, span)), ticker, span)

    /** [quoteAny] with the bars: the first ticker with a fresh quote, else the freshest stale one. */
    suspend fun chartAny(tickers: List<String>, staleBefore: LocalDate, span: ChartSpan): Chart {
        var stale: Chart? = null
        var failure: Throwable? = null
        for (t in tickers) {
            val c = runCatching { chart(t, span) }.getOrElse { failure = it; null } ?: continue
            if (!c.quote.date.isBefore(staleBefore)) return c
            if (stale == null || c.quote.date.isAfter(stale!!.quote.date)) stale = c
        }
        return stale ?: throw (failure ?: IllegalStateException("No ticker"))
    }

    suspend fun usdInr(): Quote = quote(USD_INR)

    companion object {
        const val USD_INR = "USDINR=X"
        private val SHALLOW_RANGES = setOf("1d", "5d")
        private val MARKET_ZONE: ZoneId = ZoneId.of("Asia/Kolkata")

        /**
         * The tickers to try for an instrument, best first. An NSE symbol is tried plain, then in the RR series (REITs
         * and InvITs trade there, and Yahoo keeps the plain listing frozen on the day they moved), then on the BSE; a
         * stock known to be in the RR series starts there. A symbol that already carries a suffix is used as it is.
         */
        fun tickersOf(security: Security): List<String> {
            val symbol = security.symbol?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyList()
            if (symbol.contains('.') || symbol.contains('=')) return listOf(symbol)
            return when (security.exchange?.uppercase()) {
                null, "", "NSE" ->
                    if (security.series.equals("RR", ignoreCase = true)) listOf(
                        "$symbol-RR.NS",
                        "$symbol.NS",
                        "$symbol.BO"
                    )
                    else listOf("$symbol.NS", "$symbol-RR.NS", "$symbol.BO")

                "BSE" -> listOf("$symbol.BO")
                else -> listOf(symbol)
            }
        }

        fun url(ticker: String, span: ChartSpan = ChartSpan.Latest) =
            "https://query1.finance.yahoo.com/v8/finance/chart/${
                java.net.URLEncoder.encode(
                    ticker,
                    "UTF-8"
                )
            }?${span.query}"

        /** The first result of a chart response; throws with Yahoo's message when the symbol is unknown. */
        private fun result(json: String): JSONObject {
            val chart = JSONObject(json).getJSONObject("chart")
            val results = chart.optJSONArray("result")
            if (results == null || results.length() == 0) {
                val error = chart.optJSONObject("error")
                throw IllegalStateException(
                    error?.optString("description")?.takeIf { it.isNotEmpty() } ?: "No data")
            }
            return results.getJSONObject(0)
        }

        private fun zoneOf(meta: JSONObject): ZoneId =
            runCatching { ZoneId.of(meta.optString("exchangeTimezoneName", "")) }.getOrDefault(
                MARKET_ZONE
            )

        /**
         * Reads the quote, the daily closes and the splits. A day Yahoo has no close for is left out, never filled
         * in. The closes are split-adjusted and not dividend-adjusted ("close", not "adjclose").
         */
        fun parseChart(json: String, ticker: String, span: ChartSpan): Chart {
            val result = result(json)
            val meta = result.getJSONObject("meta")
            val zone = zoneOf(meta)
            fun dateOf(seconds: Long) = Instant.ofEpochSecond(seconds).atZone(zone).toLocalDate()
            val bars = ArrayList<PricePoint>()
            val stamps = result.optJSONArray("timestamp")
            val closes = result.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)
                ?.optJSONArray("close")
            if (stamps != null && closes != null) for (i in 0 until minOf(
                stamps.length(),
                closes.length()
            )) {
                if (closes.isNull(i)) continue
                val close = closes.optDouble(i, Double.NaN)
                if (close.isNaN() || close <= 0) continue
                bars += PricePoint(dateOf(stamps.getLong(i)), close)
            }
            val splits = ArrayList<LocalDate>()
            result.optJSONObject("events")?.optJSONObject("splits")?.let { events ->
                for (k in events.keys()) {
                    val seconds = events.optJSONObject(k)?.optLong("date", 0L)?.takeIf { it > 0 }
                        ?: k.toLongOrNull() ?: continue
                    splits += dateOf(seconds)
                }
            }
            val end = meta.optJSONObject("currentTradingPeriod")?.optJSONObject("regular")
                ?.optLong("end", 0L)?.takeIf { it > 0 }
            return Chart(
                ticker = ticker,
                span = span,
                quote = parse(json),
                // One bar a day, the later one winning should Yahoo repeat a day.
                bars = bars.associateBy { it.date }.values.sortedBy { it.date },
                splits = splits.sorted(),
                sessionEnd = end?.let { Instant.ofEpochSecond(it) },
                zone = zone,
                hasPast = meta.optJSONArray("validRanges")?.let { ranges ->
                    (0 until ranges.length()).any { ranges.optString(it) !in SHALLOW_RANGES }
                } ?: true,
            )
        }

        /** Reads the price from a chart response; throws with Yahoo's message when the symbol is unknown. */
        fun parse(json: String): Quote {
            val meta = result(json).getJSONObject("meta")
            val price = meta.optDouble("regularMarketPrice", Double.NaN)
            require(!price.isNaN()) { "No price in the response" }
            val time = meta.optLong("regularMarketTime", 0L)
            val zone = zoneOf(meta)
            val date = if (time > 0) Instant.ofEpochSecond(time).atZone(zone)
                .toLocalDate() else LocalDate.now()
            return Quote(
                symbol = meta.optString("symbol"),
                price = price,
                currency = meta.optString("currency", "INR").ifEmpty { "INR" },
                date = date,
                name = meta.optString("longName")
                    .ifEmpty { meta.optString("shortName").ifEmpty { null } },
            )
        }
    }
}
