package com.nagabhushansn95.financetracker.data.investments

import com.nagabhushansn95.financetracker.data.db.entity.HoldingEvent
import com.nagabhushansn95.financetracker.data.db.entity.TransactionEntity
import com.nagabhushansn95.financetracker.data.db.entity.TransactionKind
import java.time.LocalDate

/**
 * How one buy or sale of a stock or fund did by itself, in the currency of its rows. [percent] and [xirr] are
 * fractions (0.05 = 5%); either is null when it cannot be told (nothing was paid for the units, the buy and the sale
 * fall on one day, or the rate is beyond what the solver looks for).
 */
data class EntryReturn(val profit: Double, val percent: Double?, val xirr: Double?)

/**
 * The per-row figures of a holding's ledger.
 *
 * A purchase answers "how has this money done": what its units fetched where they have been sold, plus what the rest
 * are worth today, less what was paid; its rate is the XIRR of those flows (for a purchase still wholly held, the
 * plain compounded yearly rate from the day it was made). Bonus units count with the purchase whose units earned
 * them, so a purchase made before a bonus does not look like a loss. A sale answers "what did this sale make": the
 * amount less the cost of the lots it took, the same matching and the same figure as [Position.realised] adds up, with
 * the rate running from those lots' dates to the sale's.
 *
 * So the profit of units bought and since sold shows on both rows, and the rows do not add up to the holding's
 * totals. Dividends and charges belong to no purchase and are left out.
 */
object EntryReturns {
    /**
     * By row id, for the buys and sales among [rows] that carry units. A purchase with units still held needs
     * [price] (in the rows' currency) and has no entry without one.
     */
    fun of(
        rows: List<TransactionEntity>,
        events: List<HoldingEvent>,
        price: Double?,
        today: LocalDate,
    ): Map<Long, EntryReturn> {
        val ordered = rows.sortedWith(compareBy({ it.date }, { it.id }))
        val instrumentId = ordered.firstOrNull()?.instrumentId ?: return emptyMap()
        val trace = LotTrace()
        if (!Holdings.position(
                instrumentId,
                ordered,
                events = events,
                trace = trace
            ).hasUnits
        ) return emptyMap()
        val byOrigin = trace.taken.groupBy { it.origin }
        val bySale = trace.taken.groupBy { it.saleId }
        val out = HashMap<Long, EntryReturn>()
        for (t in ordered) when (t.kind) {
            TransactionKind.INVEST -> {
                if ((t.quantity ?: 0.0) <= Position.UNIT_EPSILON || t.amount <= 0.0) continue
                val sold = byOrigin[t.id].orEmpty()
                val left = trace.open[t.id] ?: 0.0
                val held = left > Position.UNIT_EPSILON
                if (held && price == null || !held && sold.isEmpty()) continue
                val value = if (held) left * price!! else 0.0
                val profit = sold.sumOf { it.proceeds } + value - t.amount
                val flows = listOf(CashFlow(t.date, -t.amount)) + sold.map {
                    CashFlow(
                        it.saleDate,
                        it.proceeds
                    )
                }
                val end = if (held) today else sold.maxOf { it.saleDate }
                out[t.id] = EntryReturn(profit, profit / t.amount, rate(flows, value, end))
            }

            TransactionKind.REDEEM -> {
                val pieces = bySale[t.id] ?: continue
                val cost = pieces.sumOf { it.cost }
                val profit = t.amount - cost
                // Units that came free (a bonus) have no day on which money went in.
                val flows = pieces.filter { it.cost > 0.0 }.map { CashFlow(it.lotDate, -it.cost) }
                out[t.id] = EntryReturn(
                    profit,
                    if (cost >= 0.005) profit / cost else null,
                    rate(flows, t.amount, t.date)
                )
            }

            else -> Unit
        }
        return out
    }

    /** A yearly rate needs time to have passed: none for flows that all fall on the day they end. */
    private fun rate(flows: List<CashFlow>, final: Double, end: LocalDate): Double? {
        val first = flows.minOfOrNull { it.date } ?: return null
        return if (end.isAfter(first)) Holdings.xirr(flows, final, end) else null
    }
}
