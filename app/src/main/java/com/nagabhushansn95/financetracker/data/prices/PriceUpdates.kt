package com.nagabhushansn95.financetracker.data.prices

import android.content.Context
import com.nagabhushansn95.financetracker.data.db.AppDatabase
import com.nagabhushansn95.financetracker.data.prefs.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Whether a price refresh is running, how far it has got ([done] of [total] stocks and funds), and what the last
 * one did.
 */
data class PriceStatus(
    val refreshing: Boolean = false,
    val message: String? = null,
    val done: Int = 0,
    val total: Int = 0,
)

/**
 * The one price refresh of the app: the Investments hub and the Stocks and Mutual funds lists all start it and
 * all watch it. It runs outside any screen, so the first run, which fetches every holding's price history, goes on
 * when the screen that started it is left.
 */
object PriceUpdates {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow(PriceStatus())
    private var seeded = false

    /** The live status; before the first refresh of this run it carries the last refresh's summary. */
    fun status(context: Context): StateFlow<PriceStatus> {
        if (!seeded) synchronized(this) {
            if (!seeded) {
                _status.value =
                    PriceStatus(message = AppPreferences(context).lastPriceRefreshSummary)
                seeded = true
            }
        }
        return _status
    }

    /** Fetches stock prices, fund NAVs, the USD/INR rate and the price histories now, unless a refresh is running. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        status(app)
        synchronized(this) {
            if (_status.value.refreshing) return
            _status.value = _status.value.copy(refreshing = true, done = 0, total = 0)
        }
        scope.launch {
            val prefs = AppPreferences(app)
            val message = runCatching {
                val http = UrlHttpClient()
                PriceRefresher(
                    AppDatabase.getInstance(app),
                    YahooQuotes(http),
                    AmfiNav(http),
                    history = PriceHistory(PriceHistoryDatabase.getInstance(app).dao()),
                    mfApi = MfApi(http),
                ).refresh { done, total ->
                    _status.value = _status.value.copy(done = done, total = total)
                }.summary()
            }.getOrElse { "Price update failed: ${it.message ?: "no connection"}" }
            prefs.lastPriceRefreshMillis = System.currentTimeMillis()
            prefs.lastPriceRefreshSummary = message
            _status.value = PriceStatus(refreshing = false, message = message)
        }
    }
}
