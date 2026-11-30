package com.nagabhushansn95.financetracker.data.prices

import com.nagabhushansn95.financetracker.data.db.AppDatabase
import com.nagabhushansn95.financetracker.data.db.Converters
import com.nagabhushansn95.financetracker.data.db.entity.FxRate
import com.nagabhushansn95.financetracker.data.db.entity.InstrumentType
import com.nagabhushansn95.financetracker.data.db.entity.Listed
import com.nagabhushansn95.financetracker.data.db.entity.PriceSource
import com.nagabhushansn95.financetracker.data.investments.Holdings
import com.nagabhushansn95.financetracker.data.investments.Position
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDateTime

/** What a refresh did, for the hub and the log line under "Prices as of". */
data class RefreshResult(
    val stocks: Int = 0,
    val funds: Int = 0,
    val usdInr: Double? = null,
    val linked: List<String> = emptyList(),
    val failed: List<String> = emptyList(),
    /** Held holdings whose latest quote or NAV is over [PriceRefresher.STALE_DAYS] old: renamed, merged or delisted. */
    val stale: List<String> = emptyList(),
    val skipped: Boolean = false,
) {
    fun summary(): String {
        if (skipped) return "Prices are less than an hour old"
        val parts = ArrayList<String>()
        parts += "$stocks stock${if (stocks == 1) "" else "s"}"
        parts += "$funds fund${if (funds == 1) "" else "s"}"
        usdInr?.let { parts += "USD/INR %.2f".format(it) }
        val head = "Updated " + parts.joinToString(", ")
        return listOfNotNull(
            head,
            failed.takeIf { it.isNotEmpty() }?.let { "not found: ${it.joinToString(", ")}" },
            stale.takeIf { it.isNotEmpty() }
                ?.let { "no new price for over a week, check the symbol: ${it.joinToString(", ")}" },
        ).joinToString(" · ")
    }
}

/**
 * Pulls today's prices onto the securities (last price, date and source YAHOO / AMFI) and the USD/INR rate into
 * `fx_rates`. Only active, held stocks and funds are fetched. A fund matched by name has its AMFI scheme code
 * (symbol, exchange AMFI) and ISIN written back so the next refresh matches directly.
 *
 * With a [history] the same pass keeps the price histories behind the position scores: a stock's quote request
 * also brings its latest daily closes, a fund's NAV is added from the AMFI file already in hand, and [mfApi] is
 * asked only for a fund's first history or for days missed. A history that fails leaves the price itself alone.
 */
class PriceRefresher(
    private val db: AppDatabase,
    private val yahoo: YahooQuotes,
    private val amfi: AmfiNav,
    private val parallel: Int = 4,
    private val history: PriceHistory? = null,
    private val mfApi: MfApi? = null,
) {
    /** [onProgress] is told how many of the stocks and funds are done, out of how many. */
    suspend fun refresh(
        now: LocalDateTime = LocalDateTime.now(),
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): RefreshResult = coroutineScope {
        val instruments = db.instrumentDao().getListed().filter { it.instrument.active }
        val ledger = db.transactionDao().getAllWithInstrument()
        val positions = Holdings.positions(ledger, events = db.holdingEventDao().getAll())
        fun held(i: Listed) = (positions[i.id]?.units ?: 0.0) > Position.UNIT_EPSILON
        val stocks = instruments.filter {
            it.instrument.instrumentType == InstrumentType.STOCK && held(it) && yahoo.tickers(it.security)
                .isNotEmpty()
        }
        val funds =
            instruments.filter {
                it.instrument.instrumentType == InstrumentType.MUTUAL_FUND && held(
                    it
                )
            }
        val failed = ArrayList<String>()
        val linked = ArrayList<String>()
        val stale = ArrayList<String>()
        val today = now.toLocalDate()
        val staleBefore = today.minusDays(STALE_DAYS)
        val gate = Semaphore(parallel)
        val instant = now.atZone(java.time.ZoneId.systemDefault()).toInstant()
        // The histories to keep: those of what is held. A security that could not be reached keeps what it has.
        val keep = java.util.Collections.synchronizedSet(HashSet<String>())
        val total = stocks.size + funds.size
        val done = java.util.concurrent.atomic.AtomicInteger()
        fun tick() = onProgress(done.incrementAndGet(), total)
        onProgress(0, total)

        val stockJobs = stocks.map { instrument ->
            async {
                gate.withPermit {
                    val tickers = yahoo.tickers(instrument.security)
                    // The quote request doubles as the history's: it asks for the days since the history ends.
                    val span =
                        history?.let { runCatching { it.stockSpan(tickers, today) }.getOrNull() }
                            ?: ChartSpan.Latest
                    runCatching { yahoo.chartAny(tickers, staleBefore, span) }
                        .onSuccess { chart ->
                            val q = chart.quote
                            store(instrument.id, q.price, q.date, PriceSource.YAHOO, now)
                            if (q.date.isBefore(staleBefore)) synchronized(stale) { stale += "${instrument.security.symbol ?: instrument.name} (${q.date})" }
                            history?.let { h ->
                                runCatching { h.stockUpdate(chart, tickers, yahoo, instant, today) }
                                    .onSuccess { keep += it }
                                    .onFailure {
                                        android.util.Log.w(
                                            "PriceRefresher",
                                            "History failed for ${chart.ticker}: ${it.message}"
                                        )
                                        keep += tickers.map(PriceHistory::stockKey)
                                    }
                            }
                        }
                        .onFailure {
                            android.util.Log.w(
                                "PriceRefresher",
                                "Quote failed for ${instrument.security.symbol}: ${it.message}"
                            )
                            synchronized(failed) {
                                failed += instrument.security.symbol ?: instrument.name
                            }
                            keep += tickers.map(PriceHistory::stockKey)
                        }
                        .isSuccess
                        .also { tick() }
                }
            }
        }
        val fxJob = async {
            gate.withPermit {
                runCatching { yahoo.usdInr() }
                    .onSuccess { q ->
                        db.instrumentDao().upsertFxRate(
                            FxRate(
                                date = q.date,
                                base = "USD",
                                quote = "INR",
                                rate = q.price,
                                source = "YAHOO"
                            )
                        )
                    }
                    .onFailure { synchronized(failed) { failed += "USD/INR" } }
                    .getOrNull()?.price
            }
        }
        var fundCount = 0
        val fundHistories = ArrayList<kotlinx.coroutines.Deferred<Unit>>()
        if (funds.isNotEmpty()) {
            val schemes = runCatching { amfi.fetchAll() }.getOrElse {
                android.util.Log.w("PriceRefresher", "AMFI NAV download failed", it)
                synchronized(failed) { failed += "AMFI" }; emptyList()
            }
            if (schemes.isEmpty()) funds.forEach {
                keep += PriceHistory.keysOf(it)
                tick()
            }
            else for (instrument in funds) {
                val scheme = AmfiNav.match(instrument, schemes)
                if (scheme == null) {
                    synchronized(failed) { failed += instrument.name }
                    keep += PriceHistory.keysOf(instrument)
                    tick()
                    continue
                }
                // The link first (it rewrites the row), then the price.
                val s = instrument.security
                val isin = s.isin ?: scheme.isinGrowth ?: scheme.isinReinvestment
                if (s.symbol != scheme.code || s.exchange != AmfiNav.EXCHANGE || s.isin != isin) {
                    db.instrumentDao().upsertSecurity(
                        s.copy(
                            symbol = scheme.code,
                            exchange = AmfiNav.EXCHANGE,
                            isin = isin
                        )
                    )
                    linked += instrument.name
                }
                store(instrument.id, scheme.nav, scheme.date, PriceSource.AMFI, now)
                if (scheme.date.isBefore(staleBefore)) synchronized(stale) { stale += "${instrument.name} (${scheme.date})" }
                fundCount++
                keep += PriceHistory.fundKey(scheme.code)
                // The NAV AMFI gave last time: a second day on which a fetched history can be checked against AMFI.
                val previous =
                    s.lastPrice?.takeIf { s.lastPriceSource == PriceSource.AMFI && s.symbol == scheme.code }
                        ?.let { price -> s.lastPriceDate?.let { PricePoint(it, price) } }
                if (history == null || mfApi == null) tick()
                else fundHistories += async {
                    gate.withPermit {
                        runCatching {
                            history.fundUpdate(
                                scheme.code,
                                PricePoint(scheme.date, scheme.nav),
                                previous,
                                mfApi,
                                today
                            )
                        }.onFailure {
                            android.util.Log.w(
                                "PriceRefresher",
                                "History failed for scheme ${scheme.code}: ${it.message}"
                            )
                        }
                        tick()
                    }
                }
            }
        }
        val stockCount = stockJobs.count { it.await() }
        fundHistories.forEach { it.await() }
        history?.let { h -> runCatching { h.retain(keep.toSet(), today) } }
        RefreshResult(
            stocks = stockCount,
            funds = fundCount,
            usdInr = fxJob.await(),
            linked = linked,
            failed = failed.sorted(),
            stale = stale.sorted(),
        )
    }

    companion object {
        /**
         * A held holding whose newest price is older than this is reported, so a symbol renamed on the exchange
         * (SETFNIF50 became SBINIFTY50) or a merged fund does not sit on an old price unnoticed. A week clears the
         * longest run of market holidays.
         */
        const val STALE_DAYS = 7L
    }

    /** The security's last price, date and source. */
    private suspend fun store(
        instrumentId: Long,
        price: Double,
        date: java.time.LocalDate,
        source: PriceSource,
        now: LocalDateTime
    ) {
        val c = Converters()
        db.instrumentDao().setPrice(
            instrumentId,
            price,
            c.localDateToString(date)!!,
            source,
            c.localDateTimeToString(now)!!
        )
    }
}
