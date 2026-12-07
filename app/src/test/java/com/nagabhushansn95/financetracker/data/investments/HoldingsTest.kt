package com.nagabhushansn95.financetracker.data.investments

import com.nagabhushansn95.financetracker.data.db.entity.HoldingEvent
import com.nagabhushansn95.financetracker.data.db.entity.HoldingEventKind
import com.nagabhushansn95.financetracker.data.db.entity.TransactionEntity
import com.nagabhushansn95.financetracker.data.db.entity.TransactionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class HoldingsTest {
    private val now = LocalDateTime.of(2026, 11, 4, 9, 0)
    private var nextId = 1L
    private fun event(date: String, kind: HoldingEventKind, units: Double) =
        HoldingEvent(
            id = nextId++,
            instrumentId = 1,
            date = LocalDate.parse(date),
            kind = kind,
            units = units
        )

    private fun row(
        date: String,
        kind: TransactionKind,
        amount: Double,
        qty: Double? = null,
        currency: String = "INR",
        fx: Double? = null,
        rate: Double? = null,
    ) =
        TransactionEntity(
            id = nextId++,
            createdTime = now,
            modifiedTime = now,
            date = LocalDate.parse(date),
            kind = kind,
            instrumentId = 1,
            particulars = "x",
            quantity = qty,
            rate = rate,
            amount = amount,
            fxRate = fx
        )

    /** A dividend counts before TDS (units × per unit) in the income and in the cash flows; the row keeps the credit. */
    @Test
    fun countsADividendBeforeTds() {
        val rows = listOf(
            row("2026-06-18", TransactionKind.INVEST, 195534.0, qty = 612.0),
            row(
                "2026-08-19",
                TransactionKind.INCOME,
                3326.2,
                qty = 612.0,
                rate = 5.6
            ),   // 3,427.20 less TDS 101
            row(
                "2026-11-12",
                TransactionKind.INCOME,
                32.22,
                qty = 5.0,
                rate = 6.444
            ),    // paid in full
            row(
                "2026-11-13",
                TransactionKind.INCOME,
                50.0
            ),                              // no units or rate recorded
            row(
                "2026-11-14",
                TransactionKind.INCOME,
                58.3,
                qty = 10.0,
                rate = 5.8
            ),      // rate rounded down: as credited
        )
        val p = Holdings.position(1, rows)
        assertEquals(3427.2 + 32.22 + 50.0 + 58.3, p.income, 1e-6)
        assertEquals(101.0, p.taxDeducted, 1e-6)
        assertEquals(3326.2 + 32.22 + 50.0 + 58.3, p.incomeCredited, 1e-6)
        assertEquals(
            listOf(-195534.0, 3427.2, 32.22, 50.0, 58.3),
            p.cashFlows.map { Math.round(it.amount * 100) / 100.0 })
        // In another currency the rupee value is scaled by the same share.
        val inRupees = Holdings.position(1, rows, amountOf = { it.amount * 90 })
        assertEquals(101.0 * 90, inRupees.taxDeducted, 1e-6)
        // A deposit's interest row is taken as credited, whatever its quantity and rate say.
        val deposit = Holdings.position(1, rows, unitBased = false)
        assertEquals(3326.2 + 32.22 + 50.0 + 58.3, deposit.income, 1e-6)
        assertEquals(0.0, deposit.taxDeducted, 0.0)
    }

    /** A fractional US share: what a sale leaves in the sixth decimal is still held, with its share of the cost. */
    @Test
    fun keepsSixDecimalsOfAFractionalShare() {
        val p = Holdings.position(
            1, listOf(
                row("2026-11-17", TransactionKind.INVEST, 40.0, qty = 0.059451),
                row("2026-11-25", TransactionKind.REDEEM, 39.0, qty = 0.059101),
            )
        )
        assertEquals(0.00035, p.units, 1e-9)
        assertEquals(40.0 * 0.00035 / 0.059451, p.costHeld, 1e-6)
        // Sold to the last unit, nothing is left over from the arithmetic.
        val gone = Holdings.position(
            1, listOf(
                row("2026-11-17", TransactionKind.INVEST, 40.0, qty = 0.059451),
                row("2026-11-18", TransactionKind.INVEST, 20.0, qty = 0.029702),
                row("2026-11-25", TransactionKind.REDEEM, 61.0, qty = 0.089153),
            )
        )
        assertEquals(0.0, gone.units, 0.0)
        assertEquals(0.0, gone.costHeld, 0.0)
    }

    @Test
    fun fifoWithPartialSaleBonusAndDividend() {
        val p = Holdings.position(
            1, listOf(
                row("2025-01-10", TransactionKind.INVEST, 10000.0, qty = 100.0),   // 100 @ 100
                row("2025-03-10", TransactionKind.INVEST, 6000.0, qty = 50.0),     // 50 @ 120
                row("2025-06-01", TransactionKind.INCOME, 330.0),                  // dividend
                row(
                    "2025-09-01",
                    TransactionKind.REDEEM,
                    9000.0,
                    qty = 65.0
                ),     // sells 65 of the first lot @ 100
                row("2025-09-02", TransactionKind.EXPENSE, 20.0),                  // DP charges
            ),
            events = listOf(
                event(
                    "2025-05-01",
                    HoldingEventKind.BONUS,
                    15.0
                )
            ),    // bonus: a lot of 15 at no cost
        )
        assertEquals(100.0, p.units, 1e-9)
        assertEquals(16000.0 - 6500.0, p.costHeld, 1e-6)
        assertEquals(9000.0 - 6500.0 - 20.0, p.realised, 1e-6)
        assertEquals(330.0, p.income, 1e-9)
        assertEquals(16000.0, p.totalInvested, 1e-9)
        assertEquals(9000.0, p.totalRedeemed, 1e-9)
        assertEquals(95.0, p.averageCost!!, 1e-9)
        assertEquals(100.0 * 150.0, p.currentValue(unitPrice = 150.0, totalValue = null), 1e-9)
    }

    @Test
    fun fifoCrossesLotsAndMatchesZerodha() {
        // SILVERBEES-style: cheap early lots, dearer later ones, sales that straddle them.
        val p = Holdings.position(
            1, listOf(
                row("2025-04-01", TransactionKind.INVEST, 900.0, qty = 10.0),      // @ 90
                row("2025-05-01", TransactionKind.INVEST, 1000.0, qty = 10.0),     // @ 100
                row("2025-06-01", TransactionKind.INVEST, 1200.0, qty = 10.0),     // @ 120
                row(
                    "2025-07-01",
                    TransactionKind.REDEEM,
                    2250.0,
                    qty = 15.0
                ),     // 10 @ 90 + 5 @ 100 = 1400
                row(
                    "2025-08-01",
                    TransactionKind.REDEEM,
                    1600.0,
                    qty = 10.0
                ),     // 5 @ 100 + 5 @ 120 = 1100
            )
        )
        assertEquals(5.0, p.units, 1e-9)
        assertEquals(600.0, p.costHeld, 1e-9)
        assertEquals((2250.0 - 1400.0) + (1600.0 - 1100.0), p.realised, 1e-9)
        assertEquals(120.0, p.averageCost!!, 1e-9)
    }

    @Test
    fun splitSpreadsTheOpenLotsButBonusIsItsOwnLot() {
        val split = Holdings.position(
            1, listOf(
                row("2025-01-01", TransactionKind.INVEST, 10000.0, qty = 100.0),
                row(
                    "2025-03-01",
                    TransactionKind.REDEEM,
                    1500.0,
                    qty = 50.0
                ),     // 50 of 500 units at 20 each
            ),
            events = listOf(event("2025-02-01", HoldingEventKind.SPLIT, 400.0)),
        )
        assertEquals(450.0, split.units, 1e-9)
        assertEquals(9000.0, split.costHeld, 1e-9)
        assertEquals(500.0, split.realised, 1e-9)

        val bonus = Holdings.position(
            1, listOf(
                row("2025-01-01", TransactionKind.INVEST, 10000.0, qty = 100.0),
                row(
                    "2025-03-01",
                    TransactionKind.REDEEM,
                    15000.0,
                    qty = 150.0
                ),   // the 100 bought, then 50 free
            ),
            events = listOf(event("2025-02-01", HoldingEventKind.BONUS, 100.0)),
        )
        assertEquals(50.0, bonus.units, 1e-9)
        assertEquals(0.0, bonus.costHeld, 1e-9)
        assertEquals(5000.0, bonus.realised, 1e-9)
    }

    @Test
    fun lotsAreKeptPerAccountAndASaleTakesItsOwnAccountsLotsFirst() {
        val rows = listOf(
            row(
                "2025-01-10",
                TransactionKind.INVEST,
                10000.0,
                qty = 100.0
            ).copy(fromAccountId = 49),   // 100 @ 100, own demat
            row(
                "2025-02-10",
                TransactionKind.INVEST,
                6000.0,
                qty = 50.0
            ).copy(fromAccountId = 70),     // 50 @ 120, Amma's demat
            row(
                "2025-04-01",
                TransactionKind.REDEEM,
                7000.0,
                qty = 100.0
            ).copy(toAccountId = 70),       // Amma's 50 @ 120 + 50 bonus
            row(
                "2025-05-01",
                TransactionKind.REDEEM,
                7000.0,
                qty = 100.0
            ).copy(toAccountId = 70),       // nothing left of hers: the oldest own lot
        )
        val bonus =
            listOf(event("2025-03-01", HoldingEventKind.BONUS, 150.0)) // bonus 1:1, spread 100/50
        val afterBonus = Holdings.position(1, rows.take(2), events = bonus)
        assertEquals(mapOf<Long?, Double>(49L to 200.0, 70L to 100.0), afterBonus.unitsByAccount)
        val afterHers = Holdings.position(1, rows.take(3), events = bonus)
        assertEquals(7000.0 - 6000.0, afterHers.realised, 1e-9)
        assertEquals(mapOf<Long?, Double>(49L to 200.0), afterHers.unitsByAccount)
        val p = Holdings.position(1, rows, events = bonus)
        assertEquals(1000.0 + 7000.0 - 10000.0, p.realised, 1e-9)
        assertEquals(mapOf<Long?, Double>(49L to 100.0), p.unitsByAccount)
        assertEquals(0.0, p.costHeld, 1e-9)
        // The preview agrees with the engine.
        assertEquals(
            7000.0 - 10000.0,
            Holdings.realisedBySelling(
                1,
                rows.take(3),
                100.0,
                7000.0,
                LocalDate.of(2025, 5, 1),
                70,
                events = bonus,
            ),
            1e-9
        )
    }

    @Test
    fun amountOnlyInstrumentsReturnCostFirst() {
        val fd = Holdings.position(
            1, listOf(
                row(
                    "2024-01-01",
                    TransactionKind.INVEST,
                    100000.0,
                    qty = 1.0
                ),   // quantity 1 as the 4.x import wrote it
                row("2025-01-01", TransactionKind.REDEEM, 108000.0, qty = 1.0),
            ), unitBased = false
        )
        assertEquals(0.0, fd.costHeld, 1e-9)
        assertEquals(8000.0, fd.realised, 1e-9)
        assertNull(fd.averageCost)
        assertEquals(0.0, fd.units, 1e-9)

        val sweepIn = Holdings.position(
            1, listOf(
                row("2024-01-01", TransactionKind.INVEST, 50000.0),
                row(
                    "2024-02-01",
                    TransactionKind.REDEEM,
                    20000.0
                ),   // partial: returns cost, no profit yet
            )
        )
        assertEquals(30000.0, sweepIn.costHeld, 1e-9)
        assertEquals(0.0, sweepIn.realised, 1e-9)
        assertEquals(30000.0, sweepIn.currentValue(null, null), 1e-9)
    }

    @Test
    fun foreignCurrencyRowsStayInTheirOwnCurrency() {
        // A US holding is kept in dollars; the summary brings its value to rupees at the latest rate.
        val us = Holdings.position(
            1,
            listOf(
                row(
                    "2025-01-01",
                    TransactionKind.INVEST,
                    100.0,
                    qty = 2.0,
                    currency = "USD",
                    fx = 85.0
                )
            )
        )
        assertEquals(100.0, us.costHeld, 1e-9)
        assertEquals(50.0, us.averageCost!!, 1e-9)
    }

    @Test
    fun xirrMatchesAKnownCase() {
        // 10,000 in, worth 12,100 two years later → 10% a year.
        val r = Holdings.xirr(
            listOf(CashFlow(LocalDate.of(2024, 1, 1), -10000.0)),
            12100.0,
            LocalDate.of(2026, 1, 1)
        )
        assertNotNull(r)
        assertEquals(0.10, r!!, 0.002)
        // Nothing to solve without an outflow.
        assertNull(Holdings.xirr(emptyList(), 500.0, LocalDate.of(2026, 1, 1)))
    }

    @Test
    fun positionsGroupTheLedgerByInstrument() {
        val rows = listOf(
            row("2025-01-01", TransactionKind.INVEST, 100.0, qty = 1.0),
            row("2025-01-02", TransactionKind.INVEST, 200.0, qty = 1.0).copy(instrumentId = 2),
            row("2025-01-03", TransactionKind.EXPENSE, 10.0).copy(instrumentId = null),
        )
        val positions = Holdings.positions(rows)
        assertEquals(setOf(1L, 2L), positions.keys)
        assertEquals(200.0, positions[2]!!.costHeld, 1e-9)
    }

    /** Sold 25 and bought 25 back the same day: an intraday pair that leaves the older lots untouched. */
    @Test
    fun sameDaySellAndBuyBackIsIntraday() {
        val p = Holdings.position(
            1, listOf(
                row("2024-10-04", TransactionKind.INVEST, 3350.0, qty = 5.0),
                row("2024-12-04", TransactionKind.INVEST, 12640.0, qty = 20.0),
                row("2025-01-20", TransactionKind.REDEEM, 12867.5, qty = 25.0),   // sold first…
                row(
                    "2025-01-20",
                    TransactionKind.INVEST,
                    12825.0,
                    qty = 25.0
                ),   // …and bought back later that day
            )
        )
        assertEquals(25.0, p.units, 1e-9)
        assertEquals(12867.5 - 12825.0, p.realised, 1e-6)
        // The October and December lots still carry the cost; the day's own lot was the one sold.
        assertEquals(3350.0 + 12640.0, p.costHeld, 1e-6)
        // A later sale takes the October lot first, as before.
        val later = Holdings.position(
            1, listOf(
                row("2024-10-04", TransactionKind.INVEST, 3350.0, qty = 5.0),
                row("2024-12-04", TransactionKind.INVEST, 12640.0, qty = 20.0),
                row("2025-01-20", TransactionKind.REDEEM, 12867.5, qty = 25.0),
                row("2025-01-20", TransactionKind.INVEST, 12825.0, qty = 25.0),
                row("2025-02-27", TransactionKind.REDEEM, 2980.0, qty = 5.0),
            )
        )
        assertEquals(42.5 + (2980.0 - 3350.0), later.realised, 1e-6)
        assertEquals(12640.0, later.costHeld, 1e-6)
    }
}
