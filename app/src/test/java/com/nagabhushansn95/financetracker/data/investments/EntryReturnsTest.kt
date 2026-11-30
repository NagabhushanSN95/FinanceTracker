package com.nagabhushansn95.financetracker.data.investments

import com.nagabhushansn95.financetracker.data.db.entity.HoldingEvent
import com.nagabhushansn95.financetracker.data.db.entity.HoldingEventKind
import com.nagabhushansn95.financetracker.data.db.entity.TransactionEntity
import com.nagabhushansn95.financetracker.data.db.entity.TransactionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.pow

class EntryReturnsTest {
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

    private fun row(date: String, kind: TransactionKind, amount: Double, qty: Double? = null) =
        TransactionEntity(
            id = nextId++,
            createdTime = now,
            modifiedTime = now,
            date = LocalDate.parse(date),
            kind = kind,
            instrumentId = 1,
            particulars = "x",
            quantity = qty,
            amount = amount,
        )

    private val today = LocalDate.parse("2026-01-10")

    @Test
    fun aPurchaseStillHeldIsThePlainCompoundedRate() {
        val buy = row("2024-01-10", TransactionKind.INVEST, 10000.0, qty = 100.0)
        val r =
            EntryReturns.of(listOf(buy), emptyList(), price = 121.0, today = today).getValue(buy.id)
        assertEquals(2100.0, r.profit, 1e-9)
        assertEquals(0.21, r.percent!!, 1e-9)
        // 731 days at 21%: (1.21)^(365/731) − 1.
        assertEquals(1.21.pow(365.0 / 731) - 1, r.xirr!!, 1e-6)
    }

    @Test
    fun aPartSoldPurchaseCountsItsProceedsAndASaleItsOwnLots() {
        val first = row("2025-01-10", TransactionKind.INVEST, 10000.0, qty = 100.0)   // 100 @ 100
        val second = row("2025-03-10", TransactionKind.INVEST, 6000.0, qty = 50.0)    // 50 @ 120
        val dividend = row("2025-06-01", TransactionKind.INCOME, 330.0)
        val sale = row(
            "2025-09-01",
            TransactionKind.REDEEM,
            16800.0,
            qty = 120.0
        )    // 120 @ 140: all of the first, 20 of the second
        val charge = row("2025-09-02", TransactionKind.EXPENSE, 20.0)
        val rows = listOf(first, second, dividend, sale, charge)
        val all = EntryReturns.of(rows, emptyList(), price = 150.0, today = today)
        assertEquals(setOf(first.id, second.id, sale.id), all.keys)

        // The first purchase is closed: 100 units fetched 14,000, and its rate runs to the day of the sale.
        val a = all.getValue(first.id)
        assertEquals(4000.0, a.profit, 1e-9)
        assertEquals(0.4, a.percent!!, 1e-9)
        assertEquals(1.4.pow(365.0 / 234) - 1, a.xirr!!, 1e-6)

        // The second: 20 units fetched 2,800 and 30 are worth 4,500 today, against 6,000 paid.
        val b = all.getValue(second.id)
        assertEquals(1300.0, b.profit, 1e-9)
        assertEquals(1300.0 / 6000.0, b.percent!!, 1e-9)
        assertEquals(
            Holdings.xirr(
                listOf(
                    CashFlow(second.date, -6000.0),
                    CashFlow(sale.date, 2800.0)
                ), 4500.0, today
            )!!, b.xirr!!, 1e-9
        )

        // The sale: 16,800 against 10,000 + 20 × 120, the figure the position's realised total is made of.
        val s = all.getValue(sale.id)
        assertEquals(4400.0, s.profit, 1e-9)
        assertEquals(4400.0 / 12400.0, s.percent!!, 1e-9)
        assertEquals(
            Holdings.xirr(
                listOf(
                    CashFlow(first.date, -10000.0),
                    CashFlow(second.date, -2400.0)
                ), 16800.0, sale.date
            )!!, s.xirr!!, 1e-9
        )
        assertEquals(4400.0 - 20.0, Holdings.position(1, rows).realised, 1e-9)
    }

    @Test
    fun bonusUnitsCountWithThePurchaseThatEarnedThem() {
        val early = row("2025-01-10", TransactionKind.INVEST, 10000.0, qty = 100.0)   // 100 @ 100
        val late = row(
            "2025-08-10",
            TransactionKind.INVEST,
            5500.0,
            qty = 100.0
        )     // 100 @ 55, after the bonus
        val bonus = listOf(
            event(
                "2025-05-01",
                HoldingEventKind.BONUS,
                100.0
            )
        )         // 1:1, all earned by the first
        val all = EntryReturns.of(listOf(early, late), bonus, price = 60.0, today = today)
        // 200 units at 60 against 10,000, not 100 units and a loss of 4,000.
        assertEquals(2000.0, all.getValue(early.id).profit, 1e-9)
        assertEquals(500.0, all.getValue(late.id).profit, 1e-9)

        // Selling 150 takes the first lot and half the bonus lot. The sale keeps the tax view (bonus units cost
        // nothing); the first purchase is credited with all 150 units' proceeds and the 50 bonus units still held.
        val sale = row("2025-12-10", TransactionKind.REDEEM, 9000.0, qty = 150.0)
        val after = EntryReturns.of(listOf(early, late, sale), bonus, price = 60.0, today = today)
        assertEquals(9000.0 + 50 * 60.0 - 10000.0, after.getValue(early.id).profit, 1e-9)
        assertEquals(500.0, after.getValue(late.id).profit, 1e-9)
        assertEquals(9000.0 - 10000.0, after.getValue(sale.id).profit, 1e-9)
    }

    @Test
    fun aSplitKeepsThePurchaseWhole() {
        val buy = row("2025-01-10", TransactionKind.INVEST, 10000.0, qty = 100.0)
        val split = listOf(event("2025-05-01", HoldingEventKind.SPLIT, 400.0))         // 1:5
        val r = EntryReturns.of(listOf(buy), split, price = 22.0, today = today).getValue(buy.id)
        assertEquals(1000.0, r.profit, 1e-9)
    }

    @Test
    fun whatCannotBeToldIsLeftOut() {
        val buy = row("2025-01-10", TransactionKind.INVEST, 10000.0, qty = 100.0)
        // Units still held and no price: nothing for the purchase.
        assertTrue(EntryReturns.of(listOf(buy), emptyList(), price = null, today = today).isEmpty())
        // Bought today: a profit, but no yearly rate.
        val fresh = row(today.toString(), TransactionKind.INVEST, 1000.0, qty = 10.0)
        val f = EntryReturns.of(listOf(fresh), emptyList(), price = 101.0, today = today)
            .getValue(fresh.id)
        assertEquals(10.0, f.profit, 1e-9)
        assertNull(f.xirr)
        // Bought and sold on one day (intraday): the same on both rows.
        val day = row("2025-06-02", TransactionKind.INVEST, 1000.0, qty = 10.0)
        val out = row("2025-06-02", TransactionKind.REDEEM, 1000.0, qty = 10.0)
        val both = EntryReturns.of(listOf(buy, day, out), emptyList(), price = 120.0, today = today)
        assertEquals(0.0, both.getValue(day.id).profit, 1e-9)
        assertNull(both.getValue(day.id).xirr)
        assertNull(both.getValue(out.id).xirr)
        assertEquals(2000.0, both.getValue(buy.id).profit, 1e-9)
        // A holding kept without units has no lots to speak of.
        val plain = row("2025-01-10", TransactionKind.INVEST, 10000.0)
        assertTrue(
            EntryReturns.of(listOf(plain), emptyList(), price = 120.0, today = today).isEmpty()
        )
        // Selling nothing but bonus units: a profit, and neither a percentage nor a rate.
        val gift = listOf(event("2025-05-01", HoldingEventKind.BONUS, 100.0))
        val small = row("2025-01-05", TransactionKind.INVEST, 100.0, qty = 1.0)
        val sold = row("2025-01-06", TransactionKind.REDEEM, 110.0, qty = 1.0)
        val freebie = row("2025-07-01", TransactionKind.REDEEM, 500.0, qty = 100.0)
        val g = EntryReturns.of(listOf(small, sold, freebie), gift, price = 5.0, today = today)
        assertEquals(500.0, g.getValue(freebie.id).profit, 1e-9)
        assertNull(g.getValue(freebie.id).percent)
        assertNull(g.getValue(freebie.id).xirr)
    }
}
