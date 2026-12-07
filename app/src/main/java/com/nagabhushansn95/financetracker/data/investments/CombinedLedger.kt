package com.nagabhushansn95.financetracker.data.investments

import com.nagabhushansn95.financetracker.data.db.entity.InstrumentType
import java.time.LocalDate

/** What a combined ledger can be narrowed to. Bonus shares, splits and charges go together as the rest. */
enum class LedgerEntryGroup {
    BUYS, SELLS, DIVIDENDS, OTHERS;

    /** As the filter names it: funds are purchased and redeemed, stocks bought and sold. */
    fun label(type: InstrumentType): String = when (this) {
        BUYS -> if (type == InstrumentType.MUTUAL_FUND) "Purchases" else "Buys"
        SELLS -> if (type == InstrumentType.MUTUAL_FUND) "Redemptions" else "Sells"
        DIVIDENDS -> "Dividends"
        OTHERS -> "Others"
    }

    companion object {
        fun parse(names: List<String>): Set<LedgerEntryGroup> =
            entries.filter { it.name in names }.toSet()
    }
}

/** What a combined ledger is ordered by. The three figures are on offer only while the rows show them. */
enum class CombinedSort(val title: String, val defaultDescending: Boolean) {
    DATE("Date", true),
    AMOUNT("Amount", true),
    NAME("Name", false),
    PROFIT("P/L", true),
    PERCENT("P/L %", true),
    XIRR("XIRR", true);

    val isFigure: Boolean get() = this == PROFIT || this == PERCENT || this == XIRR
}

/** One line of a combined ledger: an entry and the holding it belongs to. */
data class CombinedLine(val view: HoldingView, val line: HoldingLine) {
    val date: LocalDate get() = line.date

    /** The row id for a cash entry (the key of [EntryReturns]); null for bonus and split units. */
    val rowId: Long? get() = (line as? HoldingLine.Cash)?.row?.id

    val amount: Double? get() = (line as? HoldingLine.Cash)?.row?.amount

    val group: LedgerEntryGroup
        get() = when (val l = line) {
            is HoldingLine.Units -> LedgerEntryGroup.OTHERS
            is HoldingLine.Cash -> when (HoldingEntries.kindOf(l.row)) {
                HoldingEntryKind.BUY -> LedgerEntryGroup.BUYS
                HoldingEntryKind.SELL -> LedgerEntryGroup.SELLS
                HoldingEntryKind.DIVIDEND -> LedgerEntryGroup.DIVIDENDS
                else -> LedgerEntryGroup.OTHERS
            }
        }

    private val idOf: Long
        get() = when (val l = line) {
            is HoldingLine.Cash -> l.row.id
            is HoldingLine.Units -> l.event.id
        }

    /** The row's or the event's own id: later entries of a day have the higher one. */
    val id: Long get() = idOf

    /** Steady across reorderings, for the list's keys and for ties. */
    val key: String
        get() = when (val l = line) {
            is HoldingLine.Cash -> "t:${l.row.id}"
            is HoldingLine.Units -> "e:${l.event.id}"
        }
}

/** The picked holdings as one position, in rupees. */
data class CombinedTotals(
    val invested: Double,
    val current: Double,
    val realised: Double,
    /** Dividends before TDS, as on a holding's own screen; [taxDeducted] is the TDS in them. */
    val income: Double,
    val xirr: Double?,
    val taxDeducted: Double = 0.0,
) {
    val heldProfit: Double get() = current - invested
}

/**
 * The ledgers of several stocks, or of several funds, read as one. Nothing is matched across holdings: every entry
 * keeps the figures of its own holding, and only the order and the totals are shared. An entry's place depends on
 * the sort alone, never on whether its units, or its whole holding, have since been sold.
 */
object CombinedLedger {
    /** Every entry of [views], in no particular order. */
    fun lines(views: List<HoldingView>): List<CombinedLine> =
        views.flatMap { v -> v.ledger.map { CombinedLine(v, it) } }

    /** The entries of the [groups]; none picked, like all four, means everything. */
    fun filter(lines: List<CombinedLine>, groups: Set<LedgerEntryGroup>): List<CombinedLine> =
        if (groups.isEmpty() || groups.size == LedgerEntryGroup.entries.size) lines
        else lines.filter { it.group in groups }

    /**
     * [lines] by [sort]. Entries that tie, and those of one holding under [CombinedSort.NAME], stay newest first.
     * Under a figure or the amount, the entries that have none (a dividend has no P/L, bonus units no amount) go
     * last in either direction. [returns] holds the figures by row id; [nameOf] is the name a holding is shown by.
     */
    fun sorted(
        lines: List<CombinedLine>,
        sort: CombinedSort,
        descending: Boolean,
        returns: Map<Long, EntryReturn> = emptyMap(),
        nameOf: (HoldingView) -> String = { it.displayName },
    ): List<CombinedLine> {
        val newestFirst = compareByDescending<CombinedLine> { it.date }
            .thenBy { nameOf(it.view).lowercase() }
            .thenByDescending { it.line is HoldingLine.Units }
            .thenByDescending { it.id }

        fun byNumber(value: (CombinedLine) -> Double?): Comparator<CombinedLine> {
            val numbers = Comparator<CombinedLine> { a, b ->
                val x = value(a)
                val y = value(b)
                when {
                    x == null && y == null -> 0
                    x == null -> 1
                    y == null -> -1
                    else -> if (descending) y.compareTo(x) else x.compareTo(y)
                }
            }
            return numbers.then(newestFirst)
        }

        val order: Comparator<CombinedLine> = when (sort) {
            CombinedSort.DATE -> if (descending) newestFirst else newestFirst.reversed()
            CombinedSort.NAME -> {
                val names = compareBy<CombinedLine> { nameOf(it.view).lowercase() }
                (if (descending) names.reversed() else names).then(newestFirst)
            }

            CombinedSort.AMOUNT -> byNumber { it.amount }
            CombinedSort.PROFIT -> byNumber { l -> l.rowId?.let { returns[it]?.profit } }
            CombinedSort.PERCENT -> byNumber { l -> l.rowId?.let { returns[it]?.percent } }
            CombinedSort.XIRR -> byNumber { l -> l.rowId?.let { returns[it]?.xirr } }
        }
        return lines.sortedWith(order)
    }

    /**
     * The summary rows of the picked holdings added up; the rate is the XIRR of all their cash flows together, not
     * an average of the holdings' own rates.
     */
    fun totals(rows: List<HoldingRow>, asOf: LocalDate): CombinedTotals {
        val current = rows.sumOf { if (it.held) it.currentValue else 0.0 }
        return CombinedTotals(
            invested = rows.sumOf { it.position.costHeld },
            current = current,
            realised = rows.sumOf { it.position.realised },
            income = rows.sumOf { it.position.income },
            xirr = Holdings.xirr(rows.flatMap { it.position.cashFlows }, current, asOf),
            taxDeducted = rows.sumOf { it.position.taxDeducted },
        )
    }

    /**
     * The sum of the shown entries' amounts, when that says something: all of one kind and in one currency.
     * Returns the sum with its currency, or null.
     */
    fun shownTotal(lines: List<CombinedLine>): Pair<Double, String>? {
        if (lines.isEmpty() || lines.any { it.amount == null }) return null
        val group = lines.first().group
        val currency = lines.first().view.security.currency
        if (group == LedgerEntryGroup.OTHERS) return null
        if (lines.any { it.group != group || it.view.security.currency != currency }) return null
        return lines.sumOf { it.amount!! } to currency
    }
}
