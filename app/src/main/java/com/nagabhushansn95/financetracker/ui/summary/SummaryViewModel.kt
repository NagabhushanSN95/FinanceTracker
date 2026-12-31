package com.nagabhushansn95.financetracker.ui.summary

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nagabhushansn95.financetracker.data.db.AppDatabase
import com.nagabhushansn95.financetracker.data.db.entity.Account
import com.nagabhushansn95.financetracker.data.db.entity.AccountType
import com.nagabhushansn95.financetracker.data.investments.Alert
import com.nagabhushansn95.financetracker.data.investments.Alerts
import com.nagabhushansn95.financetracker.data.investments.FixedDeposits
import com.nagabhushansn95.financetracker.data.investments.Insurance
import com.nagabhushansn95.financetracker.data.investments.InvestmentSummary
import com.nagabhushansn95.financetracker.data.investments.InvestmentSummaryBuilder
import com.nagabhushansn95.financetracker.data.prefs.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

/** One collapsible block on the Home screen. */
data class SummarySection(
    val type: AccountType,
    val title: String,
    val accounts: List<Account>,
    /**
     * Sum of the INR accounts in this section. Foreign-currency accounts are listed but not summed, except under
     * Demat, where they join at the latest exchange rate known ([rupees]).
     */
    val totalInr: Double,
    val collapsed: Boolean,
    /** Demat only: what each foreign-currency account is worth in rupees today, by account id. */
    val rupees: Map<Long, Double> = emptyMap(),
)

data class SummaryUiState(
    /** Wallets, Banks, Credit Cards, Demat. */
    val sections: List<SummarySection> = emptyList(),
    /** Wallets, banks and credit cards, INR. Money lying with the broker is not in it: Demat has its own total. */
    val cashInr: Double = 0.0,
    /** Provident funds, shown under Investments (plan 4.1); instruments join them in milestone C. */
    val providentFunds: List<Account> = emptyList(),
    val providentFundsInr: Double = 0.0,
    val loaded: Boolean = false,
)

class SummaryViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getInstance(application)
    private val prefs = AppPreferences(application)

    private val collapsed = MutableStateFlow(
        AccountType.entries.associateWith { prefs.isSummarySectionCollapsed(it.name) }
    )

    /** The Investments card folds like the account sections; remembered across launches under its own key. */
    private val _investmentsCollapsed =
        MutableStateFlow(prefs.isSummarySectionCollapsed(INVESTMENTS_SECTION))
    val investmentsCollapsed: StateFlow<Boolean> = _investmentsCollapsed

    fun toggleInvestments() {
        val now = !_investmentsCollapsed.value
        prefs.setSummarySectionCollapsed(INVESTMENTS_SECTION, now)
        _investmentsCollapsed.value = now
    }

    val state: StateFlow<SummaryUiState> =
        combine(
            db.accountDao().observeVisible(),
            collapsed,
            db.instrumentDao().observeFxRates(),
        ) { accounts, collapsedMap, fxRates ->
            val sections =
                sectionsOf(accounts, collapsedMap, InvestmentSummaryBuilder.latestFx(fxRates))
            val pf = accounts.filter { it.accountType == AccountType.PROVIDENT_FUND }
            SummaryUiState(
                sections = sections,
                cashInr = cashOf(sections),
                providentFunds = pf,
                providentFundsInr = pf.filter { it.currency == "INR" }.sumOf { it.balance },
                loaded = true,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SummaryUiState())

    /** The Investment Summary, for the Investments card. */
    val investments: StateFlow<InvestmentSummary?> = InvestmentSummaryBuilder.observe(db)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Every bill as the Bills screen sees it, for the alerts. */
    private val bills: kotlinx.coroutines.flow.Flow<List<com.nagabhushansn95.financetracker.data.bills.BillView>> =
        combine(
            db.billDao().observeAll(),
            db.billDao().observePayments(),
            db.transactionDao().observeAll(),
            db.accountDao().observeAll(),
        ) { bills, payments, ledger, accounts ->
            com.nagabhushansn95.financetracker.data.bills.Bills.build(
                bills,
                payments,
                ledger.associateBy { it.id },
                accounts.associateBy { it.id },
                java.time.LocalDate.now(),
                ledger,
            )
        }

    private val investmentAlerts: kotlinx.coroutines.flow.Flow<List<Alert>> = combine(
        combine(
            db.instrumentDao().observeAll(),
            db.instrumentDao().observeFixedDeposits(),
            db.transactionDao().observeWithInstrument(),
            db.holdingEventDao().observeAll(),
            db.vehicleDao().observeVehicles(),
        ) { instruments, terms, ledger, events, vehicles ->
            val today = java.time.LocalDate.now()
            Quad(
                instruments,
                ledger,
                FixedDeposits.build(instruments, terms, ledger, today, events),
                vehicles,
            )
        },
        db.instrumentDao().observeInsurancePolicies(),
        com.nagabhushansn95.financetracker.data.investments.Validity.observeAll(db),
        prefs.alertThresholdsFlow,
    ) { (instruments, ledger, deposits, vehicles), policies, periods, thresholds ->
        val today = java.time.LocalDate.now()
        Alerts.build(
            deposits,
            Insurance.build(instruments, policies, ledger, periods, today, vehicles),
            today,
            thresholds
        )
    }

    /**
     * Home's Alerts card: deposits past maturity, premiums falling due, cover, service and emission tests ending,
     * and bills falling due, within the run-ups set in Settings; and credit score checks from their day onward.
     */
    val alerts: StateFlow<List<Alert>> = combine(
        investmentAlerts,
        bills,
        prefs.alertThresholdsFlow,
        combine(db.billDao().observeAgencies(), db.billDao().observeScores()) { a, s -> a to s },
    ) { investments, billViews, thresholds, (agencies, scores) ->
        val today = java.time.LocalDate.now()
        Alerts.sorted(
            investments + Alerts.forBills(billViews, today, thresholds) +
                    Alerts.forScores(agencies, scores, today)
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun toggleSection(type: AccountType) {
        val now = !(collapsed.value[type] ?: false)
        prefs.setSummarySectionCollapsed(type.name, now)
        collapsed.value = collapsed.value + (type to now)
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    companion object {
        private const val INVESTMENTS_SECTION = "INVESTMENTS"

        /** Picker sections, one per type. */
        val SECTION_ORDER = listOf(
            AccountType.WALLET,
            AccountType.BANK,
            AccountType.CREDIT_CARD,
            AccountType.DEMAT,
            AccountType.PROVIDENT_FUND,
        )

        /**
         * Summary sections, the same as Manage › Accounts shows, so the order set there is the order here; provident
         * funds go to Investments.
         */
        val SUMMARY_SECTIONS = SECTION_ORDER.filter { it != AccountType.PROVIDENT_FUND }

        /**
         * Home's account sections. [fxToInr] is the latest rate per currency into rupees; a foreign demat account
         * with no rate is listed but left out of the total.
         */
        fun sectionsOf(
            accounts: List<Account>,
            collapsed: Map<AccountType, Boolean> = emptyMap(),
            fxToInr: Map<String, Double> = emptyMap(),
        ): List<SummarySection> = SUMMARY_SECTIONS.mapNotNull { type ->
            val ofType = accounts.filter { it.accountType == type }
            if (ofType.isEmpty()) return@mapNotNull null
            val rupees =
                if (type != AccountType.DEMAT) emptyMap()
                else ofType.filter { it.currency != "INR" }.mapNotNull { a ->
                    fxToInr[a.currency]?.let { a.id to a.balance * it }
                }.toMap()
            SummarySection(
                type = type,
                title = titleOf(type),
                accounts = ofType,
                totalInr = ofType.filter { it.currency == "INR" }
                    .sumOf { it.balance } + rupees.values.sum(),
                collapsed = collapsed[type] ?: false,
                rupees = rupees,
            )
        }

        /** The "Cash & bank" figure: wallets and banks less what the credit cards owe. */
        fun cashOf(sections: List<SummarySection>): Double =
            sections.filter { it.type != AccountType.DEMAT }.sumOf { it.totalInr }

        fun titleOf(type: AccountType): String = when (type) {
            AccountType.WALLET -> "Wallets"
            AccountType.BANK -> "Banks"
            AccountType.CREDIT_CARD -> "Credit Cards"
            AccountType.DEMAT -> "Demat"
            AccountType.PROVIDENT_FUND -> "Provident Funds"
        }
    }
}
