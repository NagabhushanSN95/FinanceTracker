package com.nagabhushansn95.financetracker.ui.investments

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nagabhushansn95.financetracker.data.db.AppDatabase
import com.nagabhushansn95.financetracker.data.investments.InvestmentCategories
import com.nagabhushansn95.financetracker.data.investments.InvestmentSummary
import com.nagabhushansn95.financetracker.data.investments.InvestmentSummaryBuilder
import com.nagabhushansn95.financetracker.data.investments.ProvidentFunds
import com.nagabhushansn95.financetracker.data.prefs.AppPreferences
import com.nagabhushansn95.financetracker.data.prices.PriceStatus
import com.nagabhushansn95.financetracker.data.prices.PriceUpdates
import com.nagabhushansn95.financetracker.data.repository.InstrumentMaintenance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class InvestmentsUiState(val summary: InvestmentSummary? = null, val loaded: Boolean = false)

/** The live Investment Summary for any investments screen. */
open class InvestmentSummaryViewModel(application: Application) : AndroidViewModel(application) {
    protected val db: AppDatabase = AppDatabase.getInstance(application)

    val state: StateFlow<InvestmentsUiState> = InvestmentSummaryBuilder.observe(db)
        .map { InvestmentsUiState(summary = it, loaded = true) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InvestmentsUiState())
}

/** What the Savings tile shows: the net saved this month and this year, from the sheet's Savings tables. */
data class SavingsGlance(val thisMonth: Double, val thisYear: Double)

/** The Investments hub: the summary plus the housekeeping that belongs to opening it. */
class InvestmentsViewModel(application: Application) : InvestmentSummaryViewModel(application) {
    private val prefs = AppPreferences(application)

    val savings: StateFlow<SavingsGlance?> = kotlinx.coroutines.flow.combine(
        db.transactionDao().observeAll(),
        db.instrumentDao().observeAll(),
        db.instrumentDao().observeCategories(),
        db.accountDao().observeAll(),
    ) { ledger, instruments, categories, accounts ->
        val today = java.time.LocalDate.now().toString()
        val month = com.nagabhushansn95.financetracker.data.investments.Savings.build(
            ledger,
            instruments,
            categories,
            accounts,
            monthly = true
        )
            .firstOrNull { it.key == today.take(7) }?.total ?: 0.0
        val year = com.nagabhushansn95.financetracker.data.investments.Savings.build(
            ledger,
            instruments,
            categories,
            accounts,
            monthly = false
        )
            .firstOrNull { it.key == today.take(4) }?.total ?: 0.0
        SavingsGlance(month, year)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The column set the summary tables showed last, and the metrics of the Custom set; both survive restarts. */
    var summaryView: MetricView
        get() = MetricView.entries.firstOrNull { it.name == prefs.summaryView } ?: MetricView.VALUE
        set(value) {
            prefs.summaryView = value.name
        }
    var customColumns: List<Metric>
        get() = prefs.summaryCustomColumns.mapNotNull { n -> Metric.entries.firstOrNull { it.name == n } }
        set(value) {
            prefs.summaryCustomColumns = value.map { it.name }
        }

    val prices: StateFlow<PriceStatus> = PriceUpdates.status(application)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            // The category tree and risk levels on first open; retired holdings after 90 idle days.
            InvestmentCategories.seedIfEmpty(db)
            com.nagabhushansn95.financetracker.data.investments.SummaryGroups.seedIfEmpty(db)
            ProvidentFunds.fileCategories(db)
            com.nagabhushansn95.financetracker.data.investments.Insurance.fileCategories(db)
            InstrumentMaintenance(db).retireIdleHoldings()
            // Live prices at most once a day (or hour), when the setting allows it.
            if (prefs.autoPrices && System.currentTimeMillis() - prefs.lastPriceRefreshMillis > prefs.priceRefreshIntervalMillis) refreshPrices()
        }
    }

    /** Fetches stock prices, fund NAVs and the USD/INR rate now; the hub's "Update prices" button. */
    fun refreshPrices() = PriceUpdates.refresh(getApplication())
}
