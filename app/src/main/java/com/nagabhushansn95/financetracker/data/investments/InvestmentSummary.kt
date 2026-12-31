package com.nagabhushansn95.financetracker.data.investments

import com.nagabhushansn95.financetracker.data.db.AppDatabase
import com.nagabhushansn95.financetracker.data.db.dao.Settings
import com.nagabhushansn95.financetracker.data.db.entity.Account
import com.nagabhushansn95.financetracker.data.db.entity.AccountType
import com.nagabhushansn95.financetracker.data.db.entity.FixedDeposit
import com.nagabhushansn95.financetracker.data.db.entity.FxRate
import com.nagabhushansn95.financetracker.data.db.entity.HoldingEvent
import com.nagabhushansn95.financetracker.data.db.entity.Instrument
import com.nagabhushansn95.financetracker.data.db.entity.InstrumentType
import com.nagabhushansn95.financetracker.data.db.entity.InsurancePolicy
import com.nagabhushansn95.financetracker.data.db.entity.InvestmentCategory
import com.nagabhushansn95.financetracker.data.db.entity.RiskLevel
import com.nagabhushansn95.financetracker.data.db.entity.Security
import com.nagabhushansn95.financetracker.data.db.entity.SummaryGroup
import com.nagabhushansn95.financetracker.data.db.entity.TransactionEntity
import com.nagabhushansn95.financetracker.data.db.entity.TransactionKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** One instrument with its position, as the lists show it. [security] is set for stocks and funds. */
data class HoldingRow(
    val instrument: Instrument,
    val position: Position,
    val categoryName: String,
    val unitPrice: Double?,
    val priceDate: LocalDate?,
    val currentValue: Double,
    val xirr: Double?,
    val security: Security? = null,
    /**
     * The position in the security's own currency. The same object as [position] for a rupee holding; for a holding
     * bought in dollars, [position] is in rupees (the cost at the rate the dollars were loaded, see [ForeignCurrency])
     * and this one in dollars, for the per-unit figures beside a dollar price.
     */
    val native: Position = position,
) {
    val isDeposit: Boolean get() = instrument.instrumentType == InstrumentType.FIXED_DEPOSIT
    val heldProfit get() = currentValue - position.costHeld

    /** Held profit over the cost of what is held, or null when nothing is held. */
    val heldProfitPct: Double?
        get() = if (position.units > Position.UNIT_EPSILON && position.costHeld > 0) heldProfit / position.costHeld else null

    /** Whether any of it is still held. */
    val held: Boolean get() = position.units > Position.UNIT_EPSILON

    /** Held and realised profit together, as the summary lines count their total. */
    val totalProfit: Double get() = (if (held) heldProfit else 0.0) + position.realised

    /** What the list rows show: the short name when there is one, else the instrument's name. */
    val shownName: String get() = security?.shortName?.takeIf { it.isNotBlank() } ?: instrument.name
}

/**
 * A line of the Investment Summary: a category (with children), a provident-fund account, or a synthetic group such as
 * a risk level. [targetPct] is derived: goal amount × [goalPct] plus the rest of the current total × [wealthPct],
 * as a share of the current total.
 */
data class SummaryLine(
    val id: Long?,                  // category id; null for synthetic lines and PF accounts
    val name: String,
    val invested: Double,
    val current: Double,
    val realised: Double,
    val income: Double,
    val xirr: Double?,
    val goalPct: Double? = null,
    val wealthPct: Double? = null,
    val targetPct: Double? = null,
    val tolerancePct: Double? = null,
    val riskLevel: String? = null,
    val notes: String? = null,
    val children: List<SummaryLine> = emptyList(),
    val cashFlows: List<CashFlow> = emptyList(),
    /** Set on provident-fund lines: the account behind the line. */
    val accountId: Long? = null,
    /** Set on a line that is one instrument (a fund, a stock, a deposit, a policy): what a tap on it opens. */
    val instrumentId: Long? = null,
    val instrumentType: InstrumentType? = null,
    /** The roll-up of what is no longer held under a line: "Closed (5)". It opens to those instruments. */
    val closed: Boolean = false,
    /**
     * What the line is made of, for the summary tables: sub-categories, then the instruments still held, with one
     * closed line for the rest. Worked out when the line is opened, never for the summary itself; null where
     * [children] say it all (the provident funds' accounts) or there is nothing under the line.
     */
    val breakdown: (() -> List<SummaryLine>)? = null,
) {
    /** The lines the summary tables show under this one. */
    val parts: List<SummaryLine> by lazy { breakdown?.invoke() ?: children }
    val expandable: Boolean get() = breakdown != null || children.isNotEmpty()

    val held get() = current - invested
    val total get() = held + realised
    fun shareOf(total: Double) = if (total > 0) current / total else 0.0

    /** Current share minus target; null when there is no target. */
    fun drift(totalCurrent: Double): Double? = targetPct?.let { shareOf(totalCurrent) - it }
    fun offTarget(totalCurrent: Double): Boolean {
        val d = drift(totalCurrent) ?: return false
        val tolerance = tolerancePct ?: return false
        return kotlin.math.abs(d) > tolerance
    }

    /**
     * The rupees to put into the line (+) or take out of it (−) for it to sit on its target share of
     * [totalCurrent], the total staying as it is: money moved from or to the rest of the portfolio. It is the drift
     * in rupees with the sign turned. Null when there is no target.
     */
    fun toTarget(totalCurrent: Double): Double? = targetPct?.let { it * totalCurrent - current }

    /**
     * The same to the nearer edge of the tolerance band around the target, the least that brings the line back in;
     * zero while it is inside the band. Null when there is no target or no tolerance.
     */
    fun toBand(totalCurrent: Double): Double? {
        val target = targetPct ?: return null
        val tolerance = tolerancePct ?: return null
        if (!offTarget(totalCurrent)) return 0.0
        val edge = if (shareOf(totalCurrent) < target) target - tolerance else target + tolerance
        return edge * totalCurrent - current
    }
}

data class InvestmentSummary(
    val asOf: LocalDate,
    /** Top-level categories with children, in display order; provident funds included; empty categories left out. */
    val categories: List<SummaryLine>,
    val riskLevels: List<SummaryLine>,
    /** The user's own groups (Liquid, In Zerodha, ...), as set up under Manage › Summary groups. */
    val groups: List<SummaryLine>,
    val total: SummaryLine,
    /** Stocks and funds (own, active or still holding units): the Holdings screen. */
    val holdings: List<HoldingRow>,
    /** Every instrument with a position, own and family, for the per-type screens. */
    val rows: List<HoldingRow>,
    /** Own instruments rolled up by type (deposits, policies, ...), type OTHER included although it is not in [total]. */
    val byType: Map<InstrumentType, SummaryLine>,
    val providentFunds: SummaryLine?,
    val goalAmount: Double?,
    val latestPriceDate: LocalDate?,
) {
    fun investedShare(line: SummaryLine) =
        if (total.invested > 0) line.invested / total.invested else 0.0

    fun currentShare(line: SummaryLine) = line.shareOf(total.current)
}

/** A sub-category's share of a line being broken down; [category] is null for the holdings with none ("Unassigned"). */
private class SubCategory(
    val category: InvestmentCategory?,
    val rows: List<HoldingRow>,
    /** Whether [rows] are all the sub-category holds, so the summary's own line (and its targets) stands for it. */
    val whole: Boolean,
)

object InvestmentSummaryBuilder {

    /** The summary, live: recomputed whenever instruments, categories, the ledger, prices, accounts or settings change. */
    fun observe(
        db: AppDatabase,
        asOf: () -> LocalDate = { LocalDate.now() }
    ): Flow<InvestmentSummary> {
        val data = combine(
            db.instrumentDao().observeAll(),
            db.instrumentDao().observeCategories(),
            db.transactionDao().observeAll(),
            combine(
                db.instrumentDao().observeSecurities(),
                db.holdingEventDao().observeAll()
            ) { s, e -> s to e }
        ) { i, c, t, v -> Quad(i, c, t, v) }
        val more = combine(
            db.accountDao().observeAll(),
            db.instrumentDao().observeRiskLevels(),
            db.settingsDao().observe(Settings.GOAL_AMOUNT),
            combine(
                db.instrumentDao().observeFixedDeposits(),
                db.instrumentDao().observeFxRates(),
                db.instrumentDao().observeInsurancePolicies(),
                db.summaryGroupDao().observeAll(),
            ) { f, x, p, g -> Quad(f, x, p, g) },
        ) { a, r, g, fx -> Quad(a, r, g, fx) }
        // Only the latest inputs matter: while one summary is being built, newer inputs replace each other rather
        // than queue up. A price refresh writes one security after another, and without this every one of those
        // writes would be summed up in turn, the screens trailing far behind the refresh.
        return combine(data, more) { d, m -> d to m }.conflate().map { (d, m) ->
            val (instruments, categories, transactions, securitiesAndEvents) = d
            val (accounts, riskLevels, goal, fdFxPolicies) = m
            val (fixedDeposits, fxRates, policies, groups) = fdFxPolicies
            build(
                instruments,
                categories,
                transactions.filter { it.instrumentId != null },
                securitiesAndEvents.first,
                accounts,
                transactions,
                riskLevels,
                goal?.toDoubleOrNull(),
                asOf(),
                fixedDeposits,
                latestFx(fxRates),
                policies,
                groups,
                securitiesAndEvents.second,
                fxRates,
            )
        }.flowOn(Dispatchers.Default)
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    /** Latest rate per base currency into INR, e.g. USD -> 84.2. */
    fun latestFx(rates: List<FxRate>): Map<String, Double> =
        rates.filter { it.quote == "INR" }.groupBy { it.base }
            .mapValues { (_, r) -> r.maxWith(compareBy({ it.date }, { it.id })).rate }

    /**
     * Rolls the ledger up into the Investment Summary. Family-owned instruments and instruments of type OTHER (money
     * parked elsewhere, loans: savings rather than investments) are excluded from the totals; the latter still appear
     * in [InvestmentSummary.byType] for their own screen. Term, health and motor insurance (vehicles) is protection,
     * not an investment: those instruments (and their premiums) are left out altogether. Provident funds come from
     * the accounts: invested = contributions in minus transfers out, current = balance.
     */
    fun build(
        allInstruments: List<Instrument>,
        categories: List<InvestmentCategory>,
        ledgerWithInstrument: List<TransactionEntity>,
        securities: List<Security>,
        accounts: List<Account>,
        allTransactions: List<TransactionEntity>,
        riskLevels: List<RiskLevel> = emptyList(),
        goalAmount: Double? = null,
        asOf: LocalDate = LocalDate.now(),
        fixedDeposits: List<FixedDeposit> = emptyList(),
        fxToInr: Map<String, Double> = emptyMap(),
        insurancePolicies: List<InsurancePolicy> = emptyList(),
        summaryGroups: List<SummaryGroup> = emptyList(),
        holdingEvents: List<HoldingEvent> = emptyList(),
        /** Every stored rate; dates the rupee cost of a foreign holding's rows that no load prices. */
        fxRates: List<FxRate> = emptyList(),
    ): InvestmentSummary {
        val protection =
            insurancePolicies.filter { !it.insuranceType.investment }.map { it.instrumentId }
                .toSet()
        val instruments =
            allInstruments.filter { it.id !in protection && it.instrumentType != InstrumentType.VEHICLE }
        val fdTerms = fixedDeposits.associateBy { it.instrumentId }
        val unitBasedIds =
            instruments.filter { it.instrumentType == InstrumentType.STOCK || it.instrumentType == InstrumentType.MUTUAL_FUND }
                .map { it.id }.toSet()
        val securityById = securities.associateBy { it.instrumentId }
        // A holding in another currency is carried in rupees: a buy from a dollar account costs what those dollars
        // cost to load (the account's pool, as the statistics value any spend from it); a row the pool cannot price
        // takes its own pinned rate, else the stored rate nearest its date. The holding's own-currency position is
        // kept beside it for the per-unit figures.
        val foreignIds = securities.filter { it.currency != "INR" }.map { it.instrumentId }.toSet()
        val rupees = if (foreignIds.isEmpty()) emptyMap()
        else ForeignCurrency.rupeeValues(accounts, allTransactions, fxRates)
        val accountCurrency = accounts.associate { it.id to it.currency }
        fun rupeesOf(t: TransactionEntity): Double {
            val id = t.instrumentId
            if (id == null || id !in foreignIds) return t.amount
            rupees[t.id]?.let { return it }
            val account = t.fromAccountId ?: t.toAccountId
            // Paid through a rupee account: the amount is already rupees.
            if (account != null && (accountCurrency[account] ?: "INR") == "INR") return t.amount
            val currency = securityById.getValue(id).currency
            val rate =
                t.fxRate ?: ForeignCurrency.rateOn(fxRates, currency, t.date) ?: fxToInr[currency]
                ?: 1.0
            return t.amount * rate
        }

        val positions =
            Holdings.positions(
                ledgerWithInstrument,
                { it in unitBasedIds },
                holdingEvents,
                ::rupeesOf
            )
        val nativePositions = if (foreignIds.isEmpty()) positions
        else Holdings.positions(
            ledgerWithInstrument.filter { it.instrumentId in foreignIds },
            { it in unitBasedIds },
            holdingEvents
        )
        val byId = categories.associateBy { it.id }
        val byName = categories.filter { it.parentId == null }.associateBy { it.name }
        val riskName = riskLevels.associate { it.id to it.name }

        val rows = instruments.mapNotNull { instrument ->
            val position = positions[instrument.id] ?: return@mapNotNull null
            val security = securityById[instrument.id]
            val category = instrument.categoryId?.let { byId[it] }
            val categoryName = category?.let { c ->
                c.parentId?.let { byId[it]?.name }?.let { "$it › ${c.name}" } ?: c.name
            }
                ?: InvestmentCategories.defaultCategoryName(instrument.instrumentType)
            // Deposits with terms accrue by the bank formula unless a manual value is fresher than a week.
            val fd = fdTerms[instrument.id]
            val depositDate = position.firstDate
            val formula =
                if (fd != null && depositDate != null && position.costHeld > Position.UNIT_EPSILON)
                    FdMath.estimate(fd, position.costHeld, depositDate, asOf) else null
            // The price is in the security's currency; a foreign holding's value is brought to rupees at the latest rate,
            // its cost already is (see above), so the held profit carries the currency's move as well as the price's.
            val currency = security?.currency ?: "INR"
            val native = nativePositions[instrument.id] ?: position
            val fx = if (currency == "INR") 1.0 else fxToInr[currency] ?: 1.0
            val price = security?.lastPrice
            val current = when {
                formula != null -> formula
                native.hasUnits && price != null -> native.units * price * fx
                else -> position.costHeld
            }
            HoldingRow(
                instrument = instrument,
                position = position,
                categoryName = categoryName,
                unitPrice = security?.lastPrice,
                priceDate = security?.lastPriceDate,
                currentValue = current,
                xirr = Holdings.xirr(position.cashFlows, current, asOf),
                security = security,
                native = native,
            )
        }
        val own = rows.filter { it.instrument.owner == Instrument.OWNER_SELF }
        // Money parked elsewhere and loans (type OTHER) are savings, not investments: they have their own screen and
        // count in the Savings tables, but stay out of the totals, the categories and the risk table.
        val counted = own.filter { it.instrument.instrumentType != InstrumentType.OTHER }

        // Which top-level category each holding belongs to, and which child (if any).
        fun topOf(h: HoldingRow): InvestmentCategory? {
            val c = h.instrument.categoryId?.let { byId[it] }
                ?: return byName[InvestmentCategories.defaultCategoryName(h.instrument.instrumentType)]
            return c.parentId?.let { byId[it] } ?: c
        }

        fun childOf(h: HoldingRow): InvestmentCategory? =
            h.instrument.categoryId?.let { byId[it] }?.takeIf { it.parentId != null }

        // A group's own risk level counts only when it has no sub-categories; otherwise the sub-category decides.
        val hasChildren = categories.filter { it.parentId != null }.map { it.parentId }.toSet()
        fun riskOf(h: HoldingRow): Long? =
            childOf(h)?.riskLevelId ?: topOf(h)?.takeIf { it.id !in hasChildren }?.riskLevelId

        fun lineFor(
            id: Long?,
            name: String,
            rows: List<HoldingRow>,
            cat: InvestmentCategory?,
            children: List<SummaryLine> = emptyList()
        ): SummaryLine {
            val flows = rows.flatMap { it.position.cashFlows }
            val current = rows.sumOf { it.currentValue }
            return SummaryLine(
                id = id,
                name = name,
                invested = rows.sumOf { it.position.costHeld },
                current = current,
                // A deposit's interest is realised whether it came inside the payout or as its own credit rows.
                realised = rows.sumOf { it.position.realised + if (it.isDeposit) it.position.income else 0.0 },
                income = rows.sumOf { if (it.isDeposit) 0.0 else it.position.income },
                xirr = Holdings.xirr(flows, current, asOf),
                goalPct = cat?.targetGoalPct,
                wealthPct = cat?.targetWealthPct,
                tolerancePct = cat?.tolerancePct,
                riskLevel = cat?.riskLevelId?.let { riskName[it] },
                notes = cat?.rebalanceNotes,
                children = children,
                cashFlows = flows,
            )
        }

        fun group(
            name: String,
            lines: List<SummaryLine>,
            cat: InvestmentCategory? = null,
            id: Long? = null
        ) = SummaryLine(
            id = id,
            name = name,
            invested = lines.sumOf { it.invested },
            current = lines.sumOf { it.current },
            realised = lines.sumOf { it.realised },
            income = lines.sumOf { it.income },
            xirr = Holdings.xirr(lines.flatMap { it.cashFlows }, lines.sumOf { it.current }, asOf),
            goalPct = cat?.targetGoalPct,
            wealthPct = cat?.targetWealthPct,
            tolerancePct = cat?.tolerancePct,
            riskLevel = cat?.riskLevelId?.let { riskName[it] },
            notes = cat?.rebalanceNotes,
            children = lines,
            cashFlows = lines.flatMap { it.cashFlows },
        )

        // Provident funds, from the accounts.
        val pfAccounts =
            accounts.filter { it.accountType == AccountType.PROVIDENT_FUND && !it.deleted }
        val pfLines = pfAccounts.map { pf ->
            val rows =
                allTransactions.filter { it.toAccountId == pf.id || it.fromAccountId == pf.id }
            val contributions =
                rows.filter { it.toAccountId == pf.id && it.kind == TransactionKind.INCOME && it.contributor != "Interest" }
                    .sumOf { it.amount } +
                        rows.filter { it.toAccountId == pf.id && it.kind == TransactionKind.TRANSFER }
                            .sumOf { it.arriving } -
                        rows.filter { it.fromAccountId == pf.id && it.kind == TransactionKind.TRANSFER }
                            .sumOf { it.amount }
            val interest =
                rows.filter { it.toAccountId == pf.id && it.kind == TransactionKind.INCOME && it.contributor == "Interest" }
                    .sumOf { it.amount }
            val flows = rows.mapNotNull { t ->
                when {
                    t.toAccountId == pf.id && (t.kind == TransactionKind.INCOME && t.contributor != "Interest" || t.kind == TransactionKind.TRANSFER) -> CashFlow(
                        t.date,
                        -t.arriving
                    )

                    t.fromAccountId == pf.id && t.kind == TransactionKind.TRANSFER -> CashFlow(
                        t.date,
                        t.amount
                    )

                    else -> null
                }
            }
            SummaryLine(
                id = null,
                name = pf.name,
                invested = contributions,
                current = pf.balance,
                realised = 0.0,
                income = interest,
                xirr = Holdings.xirr(flows, pf.balance, asOf),
                cashFlows = flows,
                accountId = pf.id
            )
        }
        val pfCategory = byName[InvestmentCategories.PROVIDENT_FUNDS]
        val pfLine = if (pfLines.isEmpty()) null else group(
            InvestmentCategories.PROVIDENT_FUNDS,
            pfLines,
            pfCategory,
            pfCategory?.id
        )

        val topLevel = categories.filter { it.parentId == null }
        val categoryLines = ArrayList<SummaryLine>()
        for (top in topLevel) {
            if (top.id == pfCategory?.id) {
                pfLine?.let { categoryLines += it }; continue
            }
            val rows = counted.filter { topOf(it)?.id == top.id }
            val childLines = categories.filter { it.parentId == top.id }.map { child ->
                lineFor(child.id, child.name, rows.filter { childOf(it)?.id == child.id }, child)
            }
                .filter { it.invested != 0.0 || it.current != 0.0 || it.realised != 0.0 || it.goalPct != null || it.wealthPct != null }
            val uncategorised = rows.filter { childOf(it) == null }
            val children = if (childLines.isNotEmpty() && uncategorised.isNotEmpty())
                childLines + lineFor(null, "Unassigned", uncategorised, null) else childLines
            // Targets entered on the children roll up to the parent (shares added, the tolerance the widest of
            // theirs); a childless parent carries its own.
            val line = lineFor(top.id, top.name, rows, top, children).let { l ->
                val typed = childLines.filter { it.id != null }
                if (typed.any { it.goalPct != null || it.wealthPct != null })
                    l.copy(
                        goalPct = typed.sumOf { it.goalPct ?: 0.0 },
                        wealthPct = typed.sumOf { it.wealthPct ?: 0.0 },
                        tolerancePct = typed.mapNotNull { it.tolerancePct }.maxOrNull()
                            ?: l.tolerancePct,
                    ) else l
            }
            if (line.invested != 0.0 || line.current != 0.0 || line.realised != 0.0) categoryLines += line
        }
        if (pfLine != null && pfCategory == null) categoryLines += pfLine
        // Instruments whose category tree is missing entirely (no seed): one line per type.
        val orphanRows = counted.filter { topOf(it) == null }
        orphanRows.groupBy { it.instrument.instrumentType }.forEach { (type, rows) ->
            categoryLines += lineFor(
                null,
                InvestmentCategories.defaultCategoryName(type),
                rows,
                null
            )
        }

        val totalRaw = group("Total", categoryLines)
        val totalCurrent = totalRaw.current
        val goal = goalAmount?.coerceIn(0.0, totalCurrent.coerceAtLeast(0.0)) ?: 0.0
        val wealth = totalCurrent - goal
        fun withTargets(line: SummaryLine): SummaryLine {
            val target =
                if (line.goalPct == null && line.wealthPct == null || totalCurrent <= 0) null
                else (goal * (line.goalPct ?: 0.0) + wealth * (line.wealthPct
                    ?: 0.0)) / totalCurrent
            return line.copy(targetPct = target, children = line.children.map(::withTargets))
        }

        val finalCategories = categoryLines.map(::withTargets)
        val total =
            totalRaw.copy(targetPct = if (totalCurrent > 0) 1.0 else null, children = emptyList())

        // Targets for a line made of parts of several categories (a risk level, a group): each leaf category's goal
        // and wealth shares count by the share of its value the line holds; the provident funds count whole. The
        // line's tolerance is the widest among the leaves that contribute.
        class Leaf(
            val ids: Set<Long>,
            val current: Double,
            val goalPct: Double?,
            val wealthPct: Double?,
            val tolerancePct: Double?,
            val pf: Boolean = false
        )

        val leaves = ArrayList<Leaf>()
        for (top in topLevel) {
            if (top.id == pfCategory?.id) continue
            val kids = categories.filter { it.parentId == top.id }
            if (kids.isEmpty()) {
                val rows = counted.filter { topOf(it)?.id == top.id }
                leaves += Leaf(
                    rows.map { it.instrument.id }.toSet(),
                    rows.sumOf { it.currentValue },
                    top.targetGoalPct,
                    top.targetWealthPct,
                    top.tolerancePct,
                )
            } else kids.forEach { child ->
                val rows = counted.filter { childOf(it)?.id == child.id }
                leaves += Leaf(
                    rows.map { it.instrument.id }.toSet(),
                    rows.sumOf { it.currentValue },
                    child.targetGoalPct,
                    child.targetWealthPct,
                    child.tolerancePct,
                )
            }
        }
        if (pfLine != null) leaves += Leaf(
            emptySet(),
            pfLine.current,
            pfCategory?.targetGoalPct,
            pfCategory?.targetWealthPct,
            pfCategory?.tolerancePct,
            pf = true
        )
        fun targetsOf(
            rows: List<HoldingRow>,
            includesPf: Boolean
        ): Triple<Double?, Double?, Double?> {
            val ids = rows.map { it.instrument.id }.toSet()
            var goalSum = 0.0
            var wealthSum = 0.0
            var tolerance: Double? = null
            var any = false
            for (leaf in leaves) {
                if (leaf.goalPct == null && leaf.wealthPct == null) continue
                val share = when {
                    leaf.pf -> if (includesPf) 1.0 else 0.0
                    leaf.ids.isEmpty() -> 0.0
                    leaf.current > 0 -> rows.filter { it.instrument.id in leaf.ids }
                        .sumOf { it.currentValue } / leaf.current

                    else -> leaf.ids.count { it in ids }.toDouble() / leaf.ids.size
                }
                if (share <= 0) continue
                any = true
                goalSum += share * (leaf.goalPct ?: 0.0)
                wealthSum += share * (leaf.wealthPct ?: 0.0)
                leaf.tolerancePct?.let { tolerance = maxOf(tolerance ?: 0.0, it) }
            }
            return if (any) Triple(goalSum, wealthSum, tolerance) else Triple(null, null, null)
        }

        // What the summary tables show under a line: sub-categories, then the instruments still held, largest first,
        // and one "Closed (n)" line for whatever is not held any more, so the lines add up to the one above them.
        val topLines = finalCategories.filter { it.id != null }.associateBy { it.id }
        val childLines =
            finalCategories.flatMap { it.children }.filter { it.id != null }.associateBy { it.id }
        val kidsOf = categories.filter { it.parentId != null }.groupBy { it.parentId }
        val countedByTop = counted.groupBy { topOf(it)?.id }
        val countedByChild = counted.groupBy { childOf(it)?.id }
        fun isHeld(h: HoldingRow) = h.held || kotlin.math.abs(h.position.costHeld) > 0.005 ||
                kotlin.math.abs(h.currentValue) > 0.005

        // A share to reach; a target of zero asks for nothing.
        fun hasTarget(c: InvestmentCategory) =
            (c.targetGoalPct ?: 0.0) > 0 || (c.targetWealthPct ?: 0.0) > 0

        fun holdingLine(h: HoldingRow) = SummaryLine(
            id = null,
            name = h.shownName,
            invested = h.position.costHeld,
            current = h.currentValue,
            realised = h.position.realised + if (h.isDeposit) h.position.income else 0.0,
            income = if (h.isDeposit) 0.0 else h.position.income,
            xirr = h.xirr,
            riskLevel = riskOf(h)?.let { riskName[it] },
            cashFlows = h.position.cashFlows,
            instrumentId = h.instrument.id,
            instrumentType = h.instrument.instrumentType,
        )

        // What is no longer held, as one line; it opens to the instruments themselves, the last one closed first.
        fun closedLine(rows: List<HoldingRow>): SummaryLine? =
            if (rows.isEmpty()) null
            else lineFor(null, "Closed (${rows.size})", rows, null).copy(
                closed = true,
                breakdown = {
                    rows.sortedWith(
                        compareByDescending<HoldingRow> { it.position.lastDate ?: LocalDate.MIN }
                            .thenBy { it.shownName.lowercase() }
                    ).map(::holdingLine)
                },
            )

        fun instrumentLines(rows: List<HoldingRow>): List<SummaryLine> {
            val (held, gone) = rows.partition(::isHeld)
            return held.sortedWith(
                compareByDescending<HoldingRow> { it.currentValue }.thenBy { it.shownName.lowercase() }
            ).map(::holdingLine) + listOfNotNull(closedLine(gone))
        }

        // A category's line over [rows]: the summary's own line, targets and all, when they are all it holds.
        fun categoryLine(
            c: InvestmentCategory,
            rows: List<HoldingRow>,
            whole: Boolean
        ): SummaryLine {
            val known =
                if (!whole) null else if (c.parentId == null) topLines[c.id] else childLines[c.id]
            return (known ?: lineFor(c.id, c.name, rows, null)
                .copy(riskLevel = c.riskLevelId?.let { riskName[it] })).copy(children = emptyList())
        }

        // The sub-categories of [top] that still hold something of [rows], and the rest of [rows]. A sub-category
        // with a target of its own stays listed with nothing held, for its drift; one with no holdings at all only
        // where [emptyTargets] says so (By category).
        fun split(
            top: InvestmentCategory,
            rows: List<HoldingRow>,
            emptyTargets: Boolean
        ): Pair<List<SubCategory>, List<HoldingRow>> {
            val subs = ArrayList<SubCategory>()
            val gone = ArrayList<HoldingRow>()
            for (kid in kidsOf[top.id].orEmpty()) {
                val own = rows.filter { childOf(it)?.id == kid.id }
                val whole = own.size == countedByChild[kid.id].orEmpty().size
                val keptForTarget = whole && hasTarget(kid) && (emptyTargets || own.isNotEmpty())
                if (own.any(::isHeld) || keptForTarget) subs += SubCategory(
                    kid,
                    own,
                    whole
                ) else gone += own
            }
            val loose = rows.filter { childOf(it) == null }
            if (loose.any(::isHeld)) subs += SubCategory(null, loose, false) else gone += loose
            return subs to gone
        }

        fun subLine(top: InvestmentCategory, sub: SubCategory, prefixed: Boolean): SummaryLine {
            val base = if (sub.category == null) lineFor(null, "Unassigned", sub.rows, null)
            else categoryLine(sub.category, sub.rows, sub.whole)
            return base.copy(
                name = if (prefixed) "${top.name} › ${base.name}" else base.name,
                breakdown = if (sub.rows.isEmpty()) null else ({ instrumentLines(sub.rows) }),
            )
        }

        // By category: sub-categories under a category that has them, instruments under one that has none. The
        // provident funds keep their accounts as children.
        val topById = topLevel.associateBy { it.id }
        val shownCategories = finalCategories.map { line ->
            val top = line.id?.let { topById[it] }
            val rows = top?.let { countedByTop[it.id] }.orEmpty()
            when {
                top == null || top.id == pfCategory?.id -> line
                kidsOf[top.id].isNullOrEmpty() ->
                    if (rows.isEmpty()) line else line.copy(breakdown = { instrumentLines(rows) })

                else -> line.copy(breakdown = {
                    val (subs, gone) = split(top, rows, emptyTargets = true)
                    subs.map {
                        subLine(
                            top,
                            it,
                            prefixed = false
                        )
                    } + listOfNotNull(closedLine(gone))
                })
            }
        }

        // A risk level or a group, made of [rows] from anywhere in the tree: the same tree cut down to them, with the
        // needless levels left out. A category with one sub-category in play is one line ("Stocks › Equity"), and
        // when everything sits under one line, that line's own parts show instead of it.
        fun under(rows: List<HoldingRow>, pf: SummaryLine?): List<SummaryLine> {
            val nodes = ArrayList<SummaryLine>()
            val gone = ArrayList<HoldingRow>()
            val byTop = rows.groupBy { topOf(it)?.id }
            for (top in topLevel) {
                if (top.id == pfCategory?.id) {
                    pf?.let { nodes += withTargets(it) }; continue
                }
                val own = byTop[top.id] ?: continue
                val whole = own.size == countedByTop[top.id].orEmpty().size
                if (kidsOf[top.id].isNullOrEmpty()) {
                    if (own.none(::isHeld)) gone += own
                    else nodes += categoryLine(top, own, whole).copy(breakdown = {
                        instrumentLines(
                            own
                        )
                    })
                    continue
                }
                val (subs, goneHere) = split(top, own, emptyTargets = false)
                when {
                    subs.isEmpty() -> gone += own
                    subs.size == 1 && goneHere.isEmpty() -> nodes += subLine(
                        top,
                        subs[0],
                        prefixed = true
                    )

                    else -> nodes += categoryLine(top, own, whole).copy(breakdown = {
                        subs.map { subLine(top, it, prefixed = false) } + listOfNotNull(
                            closedLine(
                                goneHere
                            )
                        )
                    })
                }
            }
            if (pf != null && pfCategory == null) nodes += withTargets(pf)
            // Holdings with no category tree behind them at all: listed as they are.
            val orphans = byTop[null].orEmpty()
            val loose = orphans.filter(::isHeld).map(::holdingLine)
            gone += orphans.filterNot(::isHeld)
            val closed = closedLine(gone)
            return if (nodes.size == 1 && loose.isEmpty() && closed == null) nodes[0].parts
            else nodes + loose + listOfNotNull(closed)
        }

        fun composite(name: String, rows: List<HoldingRow>, pf: SummaryLine?): SummaryLine {
            val parts = listOfNotNull(
                lineFor(
                    null,
                    name,
                    rows,
                    null
                ).takeIf { rows.isNotEmpty() || pf == null }, pf
            )
            val (goalPct, wealthPct, tolerancePct) = targetsOf(rows, pf != null)
            return withTargets(
                group(name, parts).copy(
                    goalPct = goalPct,
                    wealthPct = wealthPct,
                    tolerancePct = tolerancePct,
                )
            ).copy(
                children = emptyList(),
                breakdown = if (rows.isEmpty() && pf == null) null else ({ under(rows, pf) }),
            )
        }

        // Risk levels: by the finest category that has one; PF by its category.
        val riskLines = ArrayList<SummaryLine>()
        for (level in riskLevels) {
            riskLines += composite(
                level.name,
                counted.filter { riskOf(it) == level.id },
                pfLine?.takeIf { pfCategory?.riskLevelId == level.id })
        }
        val unrated = counted.filter { riskOf(it) == null }
        val pfUnrated = pfLine?.takeIf { pfCategory?.riskLevelId == null }
        if (unrated.isNotEmpty() || pfUnrated != null) riskLines += composite(
            "No risk level set",
            unrated,
            pfUnrated
        )

        // The user's groups: any mix of kinds and categories; they overlap by design.
        val groupLines =
            summaryGroups.sortedWith(compareBy({ it.displayOrder }, { it.id })).map { g ->
                composite(
                    g.name,
                    counted.filter { SummaryGroups.includes(g, it, byId) },
                    pfLine?.takeIf { SummaryGroups.includesPf(g) })
        }

        val byType = InstrumentType.entries.associateWith { type ->
            lineFor(
                null,
                InvestmentCategories.defaultCategoryName(type),
                own.filter { it.instrument.instrumentType == type },
                null
            )
        }

        return InvestmentSummary(
            asOf = asOf,
            categories = shownCategories,
            riskLevels = riskLines,
            groups = groupLines,
            total = total,
            // The Holdings list is stocks and funds; deposits, policies and others have their own screens.
            holdings = own.filter { it.instrument.id in unitBasedIds && (it.instrument.active || it.position.units != 0.0) }
                .sortedWith(
                    compareBy(
                        { it.instrument.instrumentType },
                        { it.categoryName },
                        { it.instrument.name.lowercase() })
                ),
            rows = rows,
            byType = byType,
            providentFunds = pfLine?.let(::withTargets),
            goalAmount = goalAmount,
            latestPriceDate = securities.mapNotNull { it.lastPriceDate }.maxOrNull(),
        )
    }
}
