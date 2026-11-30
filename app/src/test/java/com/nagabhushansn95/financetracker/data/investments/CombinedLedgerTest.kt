package com.nagabhushansn95.financetracker.data.investments

import com.nagabhushansn95.financetracker.data.db.entity.HoldingEvent
import com.nagabhushansn95.financetracker.data.db.entity.HoldingEventKind
import com.nagabhushansn95.financetracker.data.db.entity.Instrument
import com.nagabhushansn95.financetracker.data.db.entity.InstrumentType
import com.nagabhushansn95.financetracker.data.db.entity.Security
import com.nagabhushansn95.financetracker.data.db.entity.TransactionEntity
import com.nagabhushansn95.financetracker.data.db.entity.TransactionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class CombinedLedgerTest {
    private val now = LocalDateTime.of(2026, 11, 4, 9, 0)
    private var nextId = 1L

    private fun row(
        instrument: Long,
        date: String,
        kind: TransactionKind,
        amount: Double,
        qty: Double? = null
    ) =
        TransactionEntity(
            id = nextId++,
            createdTime = now,
            modifiedTime = now,
            date = LocalDate.parse(date),
            kind = kind,
            instrumentId = instrument,
            particulars = "x",
            quantity = qty,
            amount = amount,
        )

    private fun view(
        id: Long,
        name: String,
        rows: List<TransactionEntity>,
        events: List<HoldingEvent> = emptyList(),
        currency: String = "INR",
    ) = HoldingView(
        instrument = Instrument(
            id = id,
            name = name,
            instrumentType = InstrumentType.STOCK,
            createdTime = now,
            modifiedTime = now
        ),
        security = Security(
            instrumentId = id,
            symbol = name,
            exchange = "NSE",
            currency = currency
        ),
        rows = rows,
        position = Holdings.position(id, rows, events = events),
        events = events,
    )

    // NIFTYBEES is still held; SETFNIF50 was bought first and sold out since.
    private val soldBuy = row(2, "2024-01-10", TransactionKind.INVEST, 5000.0, qty = 50.0)
    private val heldBuy = row(1, "2024-06-10", TransactionKind.INVEST, 10000.0, qty = 100.0)
    private val soldDividend = row(2, "2024-08-01", TransactionKind.INCOME, 75.0)
    private val soldSale = row(2, "2025-02-10", TransactionKind.REDEEM, 6000.0, qty = 50.0)
    private val heldBuyLater = row(1, "2025-02-10", TransactionKind.INVEST, 2400.0, qty = 20.0)
    private val heldCharge = row(1, "2025-03-01", TransactionKind.EXPENSE, 15.0)
    private val bonus = HoldingEvent(
        id = 900,
        instrumentId = 1,
        date = LocalDate.parse("2025-02-10"),
        kind = HoldingEventKind.BONUS,
        units = 120.0
    )
    private val held =
        view(1, "NIFTYBEES", listOf(heldBuy, heldBuyLater, heldCharge), listOf(bonus))
    private val sold = view(2, "SETFNIF50", listOf(soldBuy, soldDividend, soldSale))
    private val lines = CombinedLedger.lines(listOf(held, sold))

    private fun ids(lines: List<CombinedLine>) = lines.map { it.key }

    @Test
    fun entriesOfASoldOutHoldingKeepTheirPlaceByDate() {
        val newest = CombinedLedger.sorted(lines, CombinedSort.DATE, descending = true)
        // 10 Feb 2025 has three entries: NIFTYBEES before SETFNIF50, its bonus units before its buy.
        assertEquals(
            listOf(
                "t:${heldCharge.id}", "e:900", "t:${heldBuyLater.id}", "t:${soldSale.id}",
                "t:${soldDividend.id}", "t:${heldBuy.id}", "t:${soldBuy.id}"
            ), ids(newest)
        )
        assertEquals(
            ids(newest).reversed(),
            ids(CombinedLedger.sorted(lines, CombinedSort.DATE, descending = false))
        )
    }

    @Test
    fun byNameEachHoldingStaysNewestFirst() {
        val byName = CombinedLedger.sorted(lines, CombinedSort.NAME, descending = false)
        assertEquals(
            listOf(
                "NIFTYBEES",
                "NIFTYBEES",
                "NIFTYBEES",
                "NIFTYBEES",
                "SETFNIF50",
                "SETFNIF50",
                "SETFNIF50"
            ),
            byName.map { it.view.displayName })
        assertEquals("t:${heldCharge.id}", byName.first().key)
        assertEquals("t:${soldBuy.id}", byName.last().key)
        val reversed = CombinedLedger.sorted(lines, CombinedSort.NAME, descending = true)
        assertEquals("t:${soldSale.id}", reversed.first().key)
        assertEquals("t:${heldBuy.id}", reversed.last().key)
    }

    @Test
    fun entriesWithoutTheFigureGoLastEitherWay() {
        val returns = mapOf(
            heldBuy.id to EntryReturn(500.0, 0.05, 0.02),
            soldBuy.id to EntryReturn(1000.0, 0.2, 0.18),
            soldSale.id to EntryReturn(1000.0, 0.2, 0.18),
            heldBuyLater.id to EntryReturn(-100.0, -0.04, null),
        )
        val best =
            CombinedLedger.sorted(lines, CombinedSort.PROFIT, descending = true, returns = returns)
        // The two at 1,000 tie and stay newest first; the dividend, the charge and the bonus have no P/L.
        assertEquals(
            listOf(
                "t:${soldSale.id}",
                "t:${soldBuy.id}",
                "t:${heldBuy.id}",
                "t:${heldBuyLater.id}"
            ),
            ids(best).take(4)
        )
        val worst =
            CombinedLedger.sorted(lines, CombinedSort.PROFIT, descending = false, returns = returns)
        assertEquals("t:${heldBuyLater.id}", worst.first().key)
        assertEquals(ids(best).drop(4), ids(worst).drop(4))
        // A rate that cannot be told counts as missing too.
        val byRate =
            CombinedLedger.sorted(lines, CombinedSort.XIRR, descending = false, returns = returns)
        assertEquals(
            listOf("t:${heldBuy.id}", "t:${soldSale.id}", "t:${soldBuy.id}"),
            ids(byRate).take(3)
        )
        // By amount, the bonus units (no amount) go last.
        val byAmount = CombinedLedger.sorted(lines, CombinedSort.AMOUNT, descending = true)
        assertEquals("t:${heldBuy.id}", byAmount.first().key)
        assertEquals("e:900", byAmount.last().key)
    }

    @Test
    fun filterAndTheTotalOfWhatIsShown() {
        assertEquals(7, CombinedLedger.filter(lines, emptySet()).size)
        assertEquals(7, CombinedLedger.filter(lines, LedgerEntryGroup.entries.toSet()).size)
        val buys = CombinedLedger.filter(lines, setOf(LedgerEntryGroup.BUYS))
        assertEquals(
            setOf("t:${heldBuy.id}", "t:${heldBuyLater.id}", "t:${soldBuy.id}"),
            ids(buys).toSet()
        )
        assertEquals(17400.0 to "INR", CombinedLedger.shownTotal(buys))
        val others = CombinedLedger.filter(lines, setOf(LedgerEntryGroup.OTHERS))
        assertEquals(setOf("t:${heldCharge.id}", "e:900"), ids(others).toSet())
        assertNull(CombinedLedger.shownTotal(others))
        // Two kinds together, or two currencies, add up to nothing meaningful.
        assertNull(
            CombinedLedger.shownTotal(
                CombinedLedger.filter(
                    lines,
                    setOf(LedgerEntryGroup.BUYS, LedgerEntryGroup.SELLS)
                )
            )
        )
        val dollars = view(
            3,
            "AAPL",
            listOf(row(3, "2025-01-01", TransactionKind.INVEST, 300.0, qty = 2.0)),
            currency = "USD"
        )
        assertNull(
            CombinedLedger.shownTotal(
                CombinedLedger.filter(
                    CombinedLedger.lines(
                        listOf(
                            held,
                            dollars
                        )
                    ), setOf(LedgerEntryGroup.BUYS)
                )
            )
        )
        assertEquals(
            setOf(LedgerEntryGroup.BUYS, LedgerEntryGroup.OTHERS),
            LedgerEntryGroup.parse(listOf("OTHERS", "gone", "BUYS"))
        )
    }

    @Test
    fun totalsAddUpAndTheRateIsOfAllTheFlowsTogether() {
        val asOf = LocalDate.parse("2026-01-10")
        fun rowOf(v: HoldingView, price: Double?) = HoldingRow(
            instrument = v.instrument,
            position = v.position,
            categoryName = "Stocks › Equity Index ETF",
            unitPrice = price,
            priceDate = asOf,
            currentValue = v.position.currentValue(price, null),
            xirr = null,
            security = v.security,
        )

        val rows = listOf(rowOf(held, 60.0), rowOf(sold, 130.0))
        val t = CombinedLedger.totals(rows, asOf)
        assertEquals(12400.0, t.invested, 1e-9)
        assertEquals(
            240 * 60.0,
            t.current,
            1e-9
        )       // the sold-out holding adds nothing, whatever its price
        assertEquals(2000.0, t.heldProfit, 1e-9)
        assertEquals(1000.0 - 15.0, t.realised, 1e-9)
        assertEquals(75.0, t.income, 1e-9)
        assertEquals(
            Holdings.xirr(held.position.cashFlows + sold.position.cashFlows, 14400.0, asOf)!!,
            t.xirr!!,
            1e-12
        )
    }
}
