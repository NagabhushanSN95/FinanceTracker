package com.nagabhushansn95.financetracker.data.investments

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nagabhushansn95.financetracker.data.db.AppDatabase
import com.nagabhushansn95.financetracker.data.db.TestDb
import com.nagabhushansn95.financetracker.data.db.entity.Account
import com.nagabhushansn95.financetracker.data.db.entity.AccountType
import com.nagabhushansn95.financetracker.data.db.entity.FxRate
import com.nagabhushansn95.financetracker.data.db.entity.Instrument
import com.nagabhushansn95.financetracker.data.db.entity.InstrumentType
import com.nagabhushansn95.financetracker.data.db.entity.PriceSource
import com.nagabhushansn95.financetracker.data.db.entity.Security
import com.nagabhushansn95.financetracker.data.db.entity.TransactionEntity
import com.nagabhushansn95.financetracker.data.db.entity.TransactionKind
import com.nagabhushansn95.financetracker.data.db.insertListed
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
class InvestmentSummaryTest {
    private lateinit var db: AppDatabase
    private val now = LocalDateTime.of(2026, 11, 4, 9, 0)
    private val today = LocalDate.of(2026, 11, 4)

    @Before
    fun setUp() {
        db = TestDb.inMemory(ApplicationProvider.getApplicationContext<Context>())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun seedsTheTreeOnceAndRollsHoldingsUp() = runTest {
        assertTrue(InvestmentCategories.seedIfEmpty(db))
        assertTrue(!InvestmentCategories.seedIfEmpty(db))
        val categories = db.instrumentDao().getAllCategories()
        val reit = categories.first { it.name == "REIT" }
        val stocks = categories.first { it.name == InvestmentCategories.STOCKS }
        assertEquals(stocks.id, reit.parentId)

        val bank = db.accountDao().insert(
            Account(
                name = "Bank",
                accountType = AccountType.BANK,
                displayOrder = 1,
                createdTime = now,
                modifiedTime = now
            )
        )
        val epf = db.accountDao().insert(
            Account(
                name = "EPF",
                accountType = AccountType.PROVIDENT_FUND,
                balance = 3300.0,
                displayOrder = 2,
                createdTime = now,
                modifiedTime = now
            )
        )
        val embassy = db.insertListed(
            Instrument(
                name = "EMBASSY",
                instrumentType = InstrumentType.STOCK,
                categoryId = reit.id,
                createdTime = now,
                modifiedTime = now
            )
        )
        val goldNoCat = db.insertListed(
            Instrument(
                name = "GOLDBEES",
                instrumentType = InstrumentType.STOCK,
                createdTime = now,
                modifiedTime = now
            )
        )
        val fd = db.instrumentDao().insert(
            Instrument(
                name = "FD 1",
                instrumentType = InstrumentType.FIXED_DEPOSIT,
                createdTime = now,
                modifiedTime = now
            )
        )
        val family = db.instrumentDao().insert(
            Instrument(
                name = "Amma FD",
                instrumentType = InstrumentType.FIXED_DEPOSIT,
                owner = "Amma",
                createdTime = now,
                modifiedTime = now
            )
        )
        val loan = db.instrumentDao().insert(
            Instrument(
                name = "Loan to a cousin",
                instrumentType = InstrumentType.OTHER,
                createdTime = now,
                modifiedTime = now
            )
        )

        suspend fun tx(
            date: String,
            kind: TransactionKind,
            amount: Double,
            instrument: Long? = null,
            qty: Double? = null,
            from: Long? = null,
            to: Long? = null,
            contributor: String? = null
        ) =
            db.transactionDao().insert(
                TransactionEntity(
                    createdTime = now,
                    modifiedTime = now,
                    date = LocalDate.parse(date),
                    kind = kind,
                    fromAccountId = from,
                    toAccountId = to,
                    instrumentId = instrument,
                    particulars = "x",
                    quantity = qty,
                    amount = amount,
                    contributor = contributor
                )
            )
        tx("2025-01-01", TransactionKind.INVEST, 10000.0, embassy, 100.0, from = bank)
        tx(
            "2025-06-01",
            TransactionKind.INCOME,
            300.0,
            embassy,
            to = bank
        )                 // dividend
        tx("2025-01-01", TransactionKind.INVEST, 5000.0, goldNoCat, 50.0, from = bank)
        tx(
            "2025-01-01",
            TransactionKind.INVEST,
            100000.0,
            fd,
            qty = 1.0,
            from = bank
        )   // 4.x style: quantity 1 on a deposit
        tx(
            "2025-01-01",
            TransactionKind.INVEST,
            50000.0,
            family
        )                           // owner Amma: excluded
        tx(
            "2025-01-01",
            TransactionKind.INVEST,
            20000.0,
            loan,
            from = bank
        )   // type OTHER: savings, not counted
        tx("2025-02-01", TransactionKind.INCOME, 1000.0, to = epf, contributor = "Employee")
        tx("2025-02-01", TransactionKind.INCOME, 1000.0, to = epf, contributor = "Employer")
        tx(
            "2025-03-31",
            TransactionKind.INCOME,
            1300.0,
            to = epf,
            contributor = "Interest"
        )  // interest: not a contribution
        db.instrumentDao().setPrice(
            embassy,
            120.0,
            today.toString(),
            PriceSource.MANUAL,
            "2026-11-04T09:00:00.000"
        )

        // Targets: FD takes the whole goal corpus; REIT half of the wealth corpus. Goal 50,000 of a 120,300 total.
        val fdCat = categories.first { it.name == InvestmentCategories.FIXED_DEPOSITS }
        db.instrumentDao().updateCategory(
            fdCat.copy(
                targetGoalPct = 0.8,
                targetWealthPct = 0.0,
                tolerancePct = 0.02
            )
        )
        db.instrumentDao().updateCategory(reit.copy(targetWealthPct = 0.5, tolerancePct = 0.03))

        val summary = InvestmentSummaryBuilder.build(
            db.instrumentDao().getAll(),
            db.instrumentDao().getAllCategories(),
            db.transactionDao().getAllWithInstrument(),
            db.instrumentDao().getAllSecurities(),
            db.accountDao().getAll(),
            db.transactionDao().getBetween("2000-01-01", "2099-12-31"),
            db.instrumentDao().getAllRiskLevels(),
            50_000.0,
            today,
            summaryGroups = SummaryGroups.DEFAULTS,
        )

        val stocksLine = summary.categories.first { it.name == InvestmentCategories.STOCKS }
        assertEquals(15000.0, stocksLine.invested, 1e-9)
        assertEquals(
            12000.0 + 5000.0,
            stocksLine.current,
            1e-9
        )   // EMBASSY at price, GOLDBEES at cost
        assertEquals(300.0, stocksLine.income, 1e-9)
        assertEquals(listOf("REIT", "Unassigned"), stocksLine.children.map { it.name })
        val fdLine = summary.categories.first { it.name == InvestmentCategories.FIXED_DEPOSITS }
        assertEquals(100000.0, fdLine.invested, 1e-9)               // the family FD is not there
        val pf = summary.categories.first { it.name == InvestmentCategories.PROVIDENT_FUNDS }
        assertEquals(2000.0, pf.invested, 1e-9)
        assertEquals(3300.0, pf.current, 1e-9)
        assertEquals(1300.0, pf.income, 1e-9)                     // interest
        assertEquals(categories.first { it.name == InvestmentCategories.PROVIDENT_FUNDS }.id, pf.id)
        assertEquals(epf, pf.children.single().accountId)
        // Order follows the category tree: deposits, funds (empty, dropped), stocks, PF.
        assertEquals(
            listOf(
                InvestmentCategories.FIXED_DEPOSITS,
                InvestmentCategories.STOCKS,
                InvestmentCategories.PROVIDENT_FUNDS
            ), summary.categories.map { it.name })
        assertEquals(115000.0 + 2000.0, summary.total.invested, 1e-9)
        assertEquals(17000.0 + 100000.0 + 3300.0, summary.total.current, 1e-9)
        // The loan (type OTHER) has its screen and its Savings column, but no place in the totals or the tables.
        assertEquals(20000.0, summary.byType.getValue(InstrumentType.OTHER).invested, 1e-9)
        assertTrue(summary.categories.none { it.name == InvestmentCategories.OTHERS })
        assertEquals(1, summary.rows.count { it.instrument.id == loan })
        // The default groups: Liquid (deposits, funds, stocks) and In Zerodha (stocks, funds).
        assertEquals(listOf("Liquid", "In Zerodha"), summary.groups.map { it.name })
        assertEquals(115000.0, summary.groups[0].invested, 1e-9)
        assertEquals(15000.0, summary.groups[1].invested, 1e-9)
        assertEquals(2, summary.holdings.size)   // stocks and funds only
        assertEquals(today, summary.latestPriceDate)
        // GOLDBEES has no sub-category: the Stocks group has sub-categories, so its own level does not apply.
        assertEquals(
            InvestmentCategories.DEFAULT_RISK_LEVELS + "No risk level set",
            summary.riskLevels.map { it.name })
        assertEquals(5000.0, summary.riskLevels.last().invested, 1e-9)
        val noRisk = summary.riskLevels.first { it.name == InvestmentCategories.NO_RISK }
        assertEquals(100000.0 + 2000.0, noRisk.invested, 1e-9)       // FD + PF
        val medium = summary.riskLevels.first { it.name == InvestmentCategories.MEDIUM_RISK }
        assertEquals(10000.0, medium.invested, 1e-9)                  // the REIT sub-category
        // A risk level's target is its members' targets added up: here just the REIT sub-category's.
        assertEquals(
            stocksLine.children.first { it.name == "REIT" }.targetPct!!,
            medium.targetPct!!,
            1e-9
        )
        assertEquals(1.0, summary.total.targetPct!!, 1e-9)
        // Liquid holds the deposit (goal 80%) and the stocks (REIT, wealth 50%); In Zerodha only the stocks.
        assertEquals(
            50_000.0 * 0.8 / 120_300.0 + 70_300.0 * 0.5 / 120_300.0,
            summary.groups[0].targetPct!!,
            1e-9
        )
        assertEquals(70_300.0 * 0.5 / 120_300.0, summary.groups[1].targetPct!!, 1e-9)

        // Derived targets: (goal × goal share + (total − goal) × wealth share) / total.
        val total = 120_300.0
        assertEquals(total, summary.total.current, 1e-9)
        assertEquals(50_000.0 * 0.8 / total, fdLine.targetPct!!, 1e-9)
        assertEquals(
            70_300.0 * 0.5 / total,
            stocksLine.children.first { it.name == "REIT" }.targetPct!!,
            1e-9
        )
        assertEquals(0.5, stocksLine.wealthPct!!, 1e-9)                // rolled up from REIT
        assertEquals(70_300.0 * 0.5 / total, stocksLine.targetPct!!, 1e-9)
        assertEquals(null, pf.targetPct)
        assertTrue(fdLine.offTarget(total))                            // 83% held vs 33% target, tolerance 2%
        assertEquals(1.0, summary.total.targetPct!!, 1e-9)
        assertEquals(InvestmentCategories.NO_RISK, fdLine.riskLevel)
        // Tolerance rolls up as the widest among the members: the Stocks parent takes REIT's 3%, the medium-risk
        // line (REIT alone) 3%, Liquid (FD 2% and REIT 3%) 3%, and In Zerodha (REIT) 3%.
        assertEquals(0.03, stocksLine.tolerancePct!!, 1e-9)
        assertEquals(0.03, medium.tolerancePct!!, 1e-9)
        assertEquals(0.02, noRisk.tolerancePct!!, 1e-9)
        assertEquals(0.03, summary.groups[0].tolerancePct!!, 1e-9)
        assertEquals(0.03, summary.groups[1].tolerancePct!!, 1e-9)
        assertTrue(stocksLine.offTarget(total))                        // 14% held vs 29% target, tolerance 3%
    }

    @Test
    fun withoutAGoalTheTargetsFollowTheWealthShares() = runTest {
        InvestmentCategories.seedIfEmpty(db)
        val categories = db.instrumentDao().getAllCategories()
        val fdCat = categories.first { it.name == InvestmentCategories.FIXED_DEPOSITS }
        db.instrumentDao().updateCategory(fdCat.copy(targetGoalPct = 0.8, targetWealthPct = 0.25))
        val fd = db.instrumentDao().insert(
            Instrument(
                name = "FD 1",
                instrumentType = InstrumentType.FIXED_DEPOSIT,
                createdTime = now,
                modifiedTime = now
            )
        )
        db.transactionDao().insert(
            TransactionEntity(
                createdTime = now,
                modifiedTime = now,
                date = LocalDate.parse("2025-01-01"),
                kind = TransactionKind.INVEST,
                instrumentId = fd,
                particulars = "x",
                amount = 1000.0
            )
        )
        val summary = InvestmentSummaryBuilder.build(
            db.instrumentDao().getAll(),
            db.instrumentDao().getAllCategories(),
            db.transactionDao().getAllWithInstrument(),
            emptyList(),
            emptyList(),
            emptyList(),
            db.instrumentDao().getAllRiskLevels(),
            null,
            today,
        )
        assertEquals(0.25, summary.categories.single().targetPct!!, 1e-9)
    }

    /**
     * What the summary tables show under a line: sub-categories, then the instruments still held, and one closed line
     * for what is not. A group or a risk level gets the same tree cut down to its members, without the levels that
     * would hold a single line.
     */
    @Test
    fun opensALineIntoItsSubCategoriesAndInstruments() = runTest {
        InvestmentCategories.seedIfEmpty(db)
        val categories = db.instrumentDao().getAllCategories()
        val reit = categories.first { it.name == "REIT" }
        val equity = categories.first { it.name == "Equity" }
        val flexi = categories.first { it.name == "Flexi Cap" }

        suspend fun instrument(name: String, type: InstrumentType, category: Long? = null): Long {
            val i = Instrument(
                name = name,
                instrumentType = type,
                categoryId = category,
                createdTime = now,
                modifiedTime = now
            )
            return if (type == InstrumentType.FIXED_DEPOSIT) db.instrumentDao()
                .insert(i) else db.insertListed(i)
        }

        suspend fun tx(
            date: String,
            kind: TransactionKind,
            amount: Double,
            instrument: Long,
            qty: Double
        ) =
            db.transactionDao().insert(
                TransactionEntity(
                    createdTime = now,
                    modifiedTime = now,
                    date = LocalDate.parse(date),
                    kind = kind,
                    instrumentId = instrument,
                    particulars = "x",
                    quantity = qty,
                    amount = amount
                )
            )

        val embassy = instrument("EMBASSY", InstrumentType.STOCK, reit.id)
        val mindspace = instrument("MINDSPACE", InstrumentType.STOCK, reit.id)
        val sold = instrument("ITC", InstrumentType.STOCK, equity.id)
        val fund = instrument("Flexi Fund", InstrumentType.MUTUAL_FUND, flexi.id)
        val fd1 = instrument("FD 1", InstrumentType.FIXED_DEPOSIT)
        val fd2 = instrument("FD 2", InstrumentType.FIXED_DEPOSIT)
        tx("2025-01-01", TransactionKind.INVEST, 10000.0, embassy, 100.0)
        tx("2025-01-01", TransactionKind.INVEST, 3000.0, embassy, 30.0)
        tx("2025-01-01", TransactionKind.INVEST, 5000.0, mindspace, 50.0)
        tx(
            "2025-06-01",
            TransactionKind.REDEEM,
            6000.0,
            mindspace,
            50.0
        )     // sold out, 1,000 made
        tx("2025-01-01", TransactionKind.INVEST, 4000.0, sold, 10.0)
        tx("2025-06-01", TransactionKind.REDEEM, 3500.0, sold, 10.0)          // sold out, 500 lost
        tx("2025-01-01", TransactionKind.INVEST, 20000.0, fund, 200.0)
        tx("2025-01-01", TransactionKind.INVEST, 100000.0, fd1, 1.0)
        tx("2025-01-01", TransactionKind.INVEST, 50000.0, fd2, 1.0)
        tx(
            "2025-07-01",
            TransactionKind.REDEEM,
            52000.0,
            fd2,
            1.0
        )           // closed, 2,000 of interest

        val groups = SummaryGroups.DEFAULTS + listOf(
            com.nagabhushansn95.financetracker.data.db.entity.SummaryGroup(
                name = "REITs",
                displayOrder = 3,
                members = SummaryGroups.format(listOf(GroupMember.Category(reit.id)))
            )
        )
        val summary = InvestmentSummaryBuilder.build(
            db.instrumentDao().getAll(),
            db.instrumentDao().getAllCategories(),
            db.transactionDao().getAllWithInstrument(),
            db.instrumentDao().getAllSecurities(),
            emptyList(),
            emptyList(),
            db.instrumentDao().getAllRiskLevels(),
            null,
            today,
            summaryGroups = groups,
        )

        // By category: Stocks opens to the sub-category that still holds something; Equity, sold out, is in the
        // closed line. REIT opens to its stock and its own closed line.
        val stocks = summary.categories.first { it.name == InvestmentCategories.STOCKS }
        assertEquals(listOf("REIT", "Closed (1)"), stocks.parts.map { it.name })
        assertEquals(-500.0, stocks.parts.last().realised, 1e-9)
        assertTrue(stocks.parts.last().closed)
        val reitLine = stocks.parts.first()
        assertEquals(listOf("EMBASSY", "Closed (1)"), reitLine.parts.map { it.name })
        val embassyLine = reitLine.parts.first()
        assertEquals(embassy, embassyLine.instrumentId)
        assertEquals(InstrumentType.STOCK, embassyLine.instrumentType)
        assertEquals(13000.0, embassyLine.invested, 1e-9)
        assertTrue(!embassyLine.expandable)
        assertEquals(1000.0, reitLine.parts.last().realised, 1e-9)
        // A closed line opens to the instruments it adds up.
        assertEquals(listOf("MINDSPACE"), reitLine.parts.last().parts.map { it.name })
        assertEquals(mindspace, reitLine.parts.last().parts.single().instrumentId)
        assertEquals(listOf("ITC"), stocks.parts.last().parts.map { it.name })
        // The parts add up to the line above them.
        assertEquals(stocks.realised, stocks.parts.sumOf { it.realised }, 1e-9)
        assertEquals(stocks.invested, stocks.parts.sumOf { it.invested }, 1e-9)

        // A category without sub-categories opens straight to its instruments.
        val deposits = summary.categories.first { it.name == InvestmentCategories.FIXED_DEPOSITS }
        assertEquals(listOf("FD 1", "Closed (1)"), deposits.parts.map { it.name })
        assertEquals(fd1, deposits.parts.first().instrumentId)
        assertEquals(2000.0, deposits.parts.last().realised, 1e-9)

        // A group inside one sub-category opens straight to the instruments.
        val reits = summary.groups.first { it.name == "REITs" }
        assertEquals(listOf("EMBASSY", "Closed (1)"), reits.parts.map { it.name })

        // A wider group keeps the tree: a category with one sub-category in play is one line, one with a closed
        // line beside it keeps its level.
        val liquid = summary.groups.first { it.name == "Liquid" }
        assertEquals(
            listOf(
                InvestmentCategories.FIXED_DEPOSITS,
                "Mutual Funds › Flexi Cap",
                InvestmentCategories.STOCKS
            ),
            liquid.parts.map { it.name }
        )
        assertEquals(listOf("Flexi Fund"), liquid.parts[1].parts.map { it.name })
        assertEquals(listOf("REIT", "Closed (1)"), liquid.parts[2].parts.map { it.name })
        assertEquals(liquid.realised, liquid.parts.sumOf { it.realised }, 1e-9)
        assertEquals(liquid.current, liquid.parts.sumOf { it.current }, 1e-9)
    }

    /**
     * A dollar ETF bought from a dollar demat account: its cost is the rupees the dollars cost to load, its value the
     * units at the latest price and rate, and the own-currency position keeps the dollar figures.
     */
    @Test
    fun valuesADollarHoldingInRupees() = runTest {
        InvestmentCategories.seedIfEmpty(db)
        val bank = db.accountDao().insert(
            Account(
                name = "Bank",
                accountType = AccountType.BANK,
                displayOrder = 1,
                createdTime = now,
                modifiedTime = now
            )
        )
        val usd = db.accountDao().insert(
            Account(
                name = "Demat USD",
                accountType = AccountType.DEMAT,
                currency = "USD",
                displayOrder = 2,
                createdTime = now,
                modifiedTime = now
            )
        )
        val voo = db.insertListed(
            Instrument(
                name = "Vanguard S&P 500 ETF",
                instrumentType = InstrumentType.STOCK,
                createdTime = now,
                modifiedTime = now
            ),
            Security(
                symbol = "VOO",
                exchange = "NYSE",
                currency = "USD",
                lastPrice = 635.54,
                lastPriceDate = today,
                lastPriceSource = PriceSource.YAHOO
            ),
        )
        // ₹141,952.50 bought $1,500: ₹94.635 a dollar.
        db.transactionDao().insert(
            TransactionEntity(
                createdTime = now,
                modifiedTime = now,
                date = today.minusDays(5),
                kind = TransactionKind.TRANSFER,
                fromAccountId = bank,
                toAccountId = usd,
                particulars = "Loaded USD",
                amount = 141952.5,
                toAmount = 1500.0,
                fxRate = 94.635,
            )
        )
        db.transactionDao().insert(
            TransactionEntity(
                createdTime = now,
                modifiedTime = now,
                date = today.minusDays(4),
                kind = TransactionKind.INVEST,
                fromAccountId = usd,
                instrumentId = voo,
                particulars = "Bought Stocks - VOO",
                quantity = 0.0595,
                rate = 672.95,
                amount = 40.0069,
            )
        )
        db.instrumentDao().upsertFxRate(
            FxRate(
                date = today,
                base = "USD",
                quote = "INR",
                rate = 92.67,
                source = "YAHOO"
            )
        )
        val rates = db.instrumentDao().getAllFxRates()
        val summary = InvestmentSummaryBuilder.build(
            db.instrumentDao().getAll(),
            db.instrumentDao().getAllCategories(),
            db.transactionDao().getAllWithInstrument(),
            db.instrumentDao().getAllSecurities(),
            db.accountDao().getAll(),
            db.transactionDao().getAll(),
            asOf = today,
            fxToInr = InvestmentSummaryBuilder.latestFx(rates),
            fxRates = rates,
        )
        val row = summary.rows.single { it.instrument.id == voo }
        assertEquals(40.0069 * 94.635, row.position.costHeld, 0.01)
        assertEquals(0.0595 * 635.54 * 92.67, row.currentValue, 0.01)
        assertEquals(40.0069, row.native.costHeld, 1e-6)
        assertEquals(40.0069 / 0.0595, row.native.averageCost!!, 1e-6)
        assertEquals(0.0595, row.native.units, 1e-9)
        assertEquals(row.position.costHeld, summary.total.invested, 0.01)
        assertEquals(row.currentValue, summary.total.current, 0.01)
        // The one cash flow behind the XIRR is in rupees too.
        assertEquals(-40.0069 * 94.635, row.position.cashFlows.single().amount, 0.01)
    }

    /** The rupees that bring a line to the edge of its tolerance band and to its target, at today's total. */
    @Test
    fun rupeesToTheBandAndToTheTarget() {
        fun line(current: Double, target: Double? = 0.25, tolerance: Double? = 0.02) = SummaryLine(
            id = null,
            name = "x",
            invested = 0.0,
            current = current,
            realised = 0.0,
            income = 0.0,
            xirr = null,
            targetPct = target,
            tolerancePct = tolerance,
        )

        val total = 1_000.0                       // target 250, band 230 to 270
        // Under the band: put in up to its lower edge, or up to the target.
        assertEquals(130.0, line(100.0).toBand(total)!!, 1e-9)
        assertEquals(150.0, line(100.0).toTarget(total)!!, 1e-9)
        // Over the band: take out down to its upper edge, or down to the target.
        assertEquals(-30.0, line(300.0).toBand(total)!!, 1e-9)
        assertEquals(-50.0, line(300.0).toTarget(total)!!, 1e-9)
        // Inside the band nothing is needed, though the target is still a little away.
        assertEquals(0.0, line(240.0).toBand(total)!!, 0.0)
        assertEquals(10.0, line(240.0).toTarget(total)!!, 1e-9)
        assertEquals(0.0, line(270.0).toBand(total)!!, 0.0)
        // The amount to the target is the drift in rupees, the other way.
        assertEquals(-line(300.0).drift(total)!! * total, line(300.0).toTarget(total)!!, 1e-9)
        // No tolerance: there is no band. No target: neither figure.
        assertEquals(null, line(100.0, tolerance = null).toBand(total))
        assertEquals(150.0, line(100.0, tolerance = null).toTarget(total)!!, 1e-9)
        assertEquals(null, line(100.0, target = null).toBand(total))
        assertEquals(null, line(100.0, target = null).toTarget(total))
    }
}
