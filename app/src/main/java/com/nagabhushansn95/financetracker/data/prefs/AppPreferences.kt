package com.nagabhushansn95.financetracker.data.prefs

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Filter and sort state of the Fixed deposits list; enum names as strings so a renamed entry just falls back. */
data class FdListPrefs(
    val filter: String = "",
    val sort: String = "",
    val descending: Boolean = false,
    val banks: Set<String> = emptySet(),
    val holders: Set<String> = emptySet(),
    val branches: Set<String> = emptySet(),
    val owners: Set<String> = emptySet(),
)

/**
 * Grouping, sort and columns of a Stocks or Mutual funds list; the sort and the columns are enum names, blank or
 * empty meaning the default.
 */
data class HoldingListPrefs(
    val grouped: Boolean = true,
    val sort: String = "",
    val descending: Boolean = false,
    val columns: List<String> = emptyList(),
)

/**
 * The combined ledger of the Stocks or of the Mutual funds list as it was last left: the holdings picked (instrument
 * ids), the sort (a CombinedSort's name, empty meaning by date) and the kinds of entry shown (LedgerEntryGroup
 * names, empty meaning all).
 */
data class CombinedLedgerPrefs(
    val ids: List<Long> = emptyList(),
    val sort: String = "",
    val descending: Boolean = true,
    val kinds: List<String> = emptyList(),
)

/**
 * The v5 app's own preferences file. Nothing here is shared with the 4.x app's "AllPreferences" file.
 */
class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    /** True once the user has imported a 4.x database or chosen to start fresh. */
    var setupComplete: Boolean
        get() = prefs.getBoolean(KEY_SETUP_COMPLETE, false)
        set(value) = prefs.edit().putBoolean(KEY_SETUP_COMPLETE, value).apply()

    /** Human-readable report of the last 4.x import, kept so it can be shown again from Extras. */
    var lastImportSummary: String?
        get() = prefs.getString(KEY_LAST_IMPORT_SUMMARY, null)
        set(value) = prefs.edit().putString(KEY_LAST_IMPORT_SUMMARY, value).apply()

    /** Where the last database-file backup was written, e.g. "Documents/Finance Tracker/Backups/…db". */
    var lastBackupDescription: String?
        get() = prefs.getString(KEY_LAST_BACKUP, null)
        set(value) = prefs.edit().putString(KEY_LAST_BACKUP, value).apply()

    fun isSummarySectionCollapsed(section: String): Boolean =
        prefs.getBoolean(KEY_SUMMARY_COLLAPSED_PREFIX + section, false)

    fun setSummarySectionCollapsed(section: String, collapsed: Boolean) =
        prefs.edit().putBoolean(KEY_SUMMARY_COLLAPSED_PREFIX + section, collapsed).apply()

    /** SYSTEM, LIGHT, DARK or CLASSIC (the 4.x look: white screens, dark bars, Holo blue). */
    var themeMode: String
        get() = prefs.getString(KEY_THEME, THEME_SYSTEM) ?: THEME_SYSTEM
        set(value) = prefs.edit().putString(KEY_THEME, value).apply()

    /** Emits the theme mode now and whenever it changes. */
    val themeModeFlow: Flow<String> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_THEME) trySend(themeMode)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(themeMode)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    var dailyBackupEnabled: Boolean
        get() = prefs.getBoolean(KEY_DAILY_BACKUP, true)
        set(value) = prefs.edit().putBoolean(KEY_DAILY_BACKUP, value).apply()

    /** ISO date of the last automatic backup, e.g. "2026-11-04". */
    var lastAutoBackupDate: String?
        get() = prefs.getString(KEY_LAST_AUTO_BACKUP, null)
        set(value) = prefs.edit().putString(KEY_LAST_AUTO_BACKUP, value).apply()

    /** Most recently used ids for a picker (newest first), e.g. "account_from", "category", "instrument". */
    /** Report of the last Zerodha statement import, shown under Extras. */
    var lastZerodhaImportSummary: String?
        get() = prefs.getString(KEY_LAST_ZERODHA_IMPORT, null)
        set(value) = prefs.edit().putString(KEY_LAST_ZERODHA_IMPORT, value).apply()

    /** Accounts chosen for the last Zerodha import; -1 = none chosen yet. */
    var zerodhaDematAccountId: Long
        get() = prefs.getLong(KEY_ZERODHA_DEMAT, -1L)
        set(value) = prefs.edit().putLong(KEY_ZERODHA_DEMAT, value).apply()
    var zerodhaBankAccountId: Long
        get() = prefs.getLong(KEY_ZERODHA_BANK, -1L)
        set(value) = prefs.edit().putLong(KEY_ZERODHA_BANK, value).apply()

    /** URI of the last Zerodha statement picked, so the file picker opens in the same folder next time. */
    var lastZerodhaStatementUri: String?
        get() = prefs.getString(KEY_ZERODHA_STATEMENT_URI, null)
        set(value) = prefs.edit().putString(KEY_ZERODHA_STATEMENT_URI, value).apply()

    /** URI of the last backup file picked for a restore, so Extras › Restore data opens in that folder next time. */
    var lastRestoreUri: String?
        get() = prefs.getString(KEY_RESTORE_URI, null)
        set(value) = prefs.edit().putString(KEY_RESTORE_URI, value).apply()

    /** Upload the daily backup to Google Drive. */
    var driveUploadEnabled: Boolean
        get() = prefs.getBoolean(KEY_DRIVE_UPLOAD, false)
        set(value) = prefs.edit().putBoolean(KEY_DRIVE_UPLOAD, value).apply()

    /** Folder path inside My Drive, levels separated by "/". */
    var driveFolderPath: String
        get() = prefs.getString(KEY_DRIVE_FOLDER, DEFAULT_DRIVE_FOLDER) ?: DEFAULT_DRIVE_FOLDER
        set(value) = prefs.edit().putString(KEY_DRIVE_FOLDER, value).apply()
    var lastDriveUpload: String?
        get() = prefs.getString(KEY_LAST_DRIVE_UPLOAD, null)
        set(value) = prefs.edit().putString(KEY_LAST_DRIVE_UPLOAD, value).apply()

    var lastExportDescription: String?
        get() = prefs.getString(KEY_LAST_EXPORT, null)
        set(value) = prefs.edit().putString(KEY_LAST_EXPORT, value).apply()

    /** How many days before a due date Home's Alerts card starts listing it, by how often the thing recurs. */
    var alertThresholds: com.nagabhushansn95.financetracker.data.investments.AlertThresholds
        get() = com.nagabhushansn95.financetracker.data.investments.AlertThresholds(
            monthly = prefs.getInt(
                KEY_ALERT_MONTHLY,
                com.nagabhushansn95.financetracker.data.investments.AlertThresholds.DEFAULT_MONTHLY
            ),
            withinYear = prefs.getInt(
                KEY_ALERT_WITHIN_YEAR,
                com.nagabhushansn95.financetracker.data.investments.AlertThresholds.DEFAULT_WITHIN_YEAR
            ),
            beyondYear = prefs.getInt(
                KEY_ALERT_BEYOND_YEAR,
                com.nagabhushansn95.financetracker.data.investments.AlertThresholds.DEFAULT_BEYOND_YEAR
            ),
            bills = prefs.getInt(
                KEY_ALERT_BILLS,
                com.nagabhushansn95.financetracker.data.investments.AlertThresholds.DEFAULT_BILLS
            ),
        )
        set(value) = prefs.edit()
            .putInt(KEY_ALERT_MONTHLY, value.monthly)
            .putInt(KEY_ALERT_WITHIN_YEAR, value.withinYear)
            .putInt(KEY_ALERT_BEYOND_YEAR, value.beyondYear)
            .putInt(KEY_ALERT_BILLS, value.bills)
            .apply()

    /** How the Bills list was last sorted. */
    var billsSort: String
        get() = prefs.getString(KEY_BILLS_SORT, "") ?: ""
        set(value) = prefs.edit().putString(KEY_BILLS_SORT, value).apply()
    var billsSortDescending: Boolean
        get() = prefs.getBoolean(KEY_BILLS_SORT_DESC, false)
        set(value) = prefs.edit().putBoolean(KEY_BILLS_SORT_DESC, value).apply()

    /** Emits the alert thresholds now and whenever they change. */
    val alertThresholdsFlow: Flow<com.nagabhushansn95.financetracker.data.investments.AlertThresholds> =
        callbackFlow {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == KEY_ALERT_MONTHLY || key == KEY_ALERT_WITHIN_YEAR || key == KEY_ALERT_BEYOND_YEAR || key == KEY_ALERT_BILLS) trySend(
                    alertThresholds
                )
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            trySend(alertThresholds)
            awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }

    /** Fetch prices when Investments opens, at most every [priceRefreshInterval]. */
    var autoPrices: Boolean
        get() = prefs.getBoolean(KEY_AUTO_PRICES, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_PRICES, value).apply()

    /** [PRICES_DAILY] (default) or [PRICES_HOURLY]. */
    var priceRefreshInterval: String
        get() = prefs.getString(KEY_PRICE_INTERVAL, PRICES_DAILY) ?: PRICES_DAILY
        set(value) = prefs.edit().putString(KEY_PRICE_INTERVAL, value).apply()
    val priceRefreshIntervalMillis: Long
        get() = if (priceRefreshInterval == PRICES_HOURLY) 60L * 60 * 1000 else 24L * 60 * 60 * 1000
    var lastPriceRefreshMillis: Long
        get() = prefs.getLong(KEY_LAST_PRICE_REFRESH, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_PRICE_REFRESH, value).apply()
    var lastPriceRefreshSummary: String?
        get() = prefs.getString(KEY_LAST_PRICE_SUMMARY, null)
        set(value) = prefs.edit().putString(KEY_LAST_PRICE_SUMMARY, value).apply()

    /**
     * The preferences worth carrying to another phone, as type-tagged strings ("b:true", "s:…", "l:…", "i:…"), for
     * the settings table of a backup: the alert run-ups, the theme, the price and backup options. Device and session
     * state (paths, URIs, last-run summaries, list filters, folded sections) stays on the phone.
     */
    fun export(): Map<String, String> = prefs.all.filterKeys { it in EXPORTED_KEYS }
        .mapNotNull { (key, value) ->
            when (value) {
                is Boolean -> key to "b:$value"
                is String -> key to "s:$value"
                is Long -> key to "l:$value"
                is Int -> key to "i:$value"
                is Float -> key to "f:$value"
                else -> null
            }
        }.toMap()

    /** Writes the values of [export] back; unknown tags are skipped. Keys not in [values] are left as they are. */
    fun import(values: Map<String, String>) {
        val editor = prefs.edit()
        values.forEach { (key, tagged) ->
            val body = tagged.drop(2)
            when (tagged.take(2)) {
                "b:" -> editor.putBoolean(key, body.toBoolean())
                "s:" -> editor.putString(key, body)
                "l:" -> body.toLongOrNull()?.let { editor.putLong(key, it) }
                "i:" -> body.toIntOrNull()?.let { editor.putInt(key, it) }
                "f:" -> body.toFloatOrNull()?.let { editor.putFloat(key, it) }
            }
        }
        editor.apply()
    }

    /** How the Fixed deposits list was last filtered and sorted; restored whenever the screen opens. */
    var fdList: FdListPrefs
        get() = FdListPrefs(
            filter = prefs.getString(KEY_FD_FILTER, "") ?: "",
            sort = prefs.getString(KEY_FD_SORT, "") ?: "",
            descending = prefs.getBoolean(KEY_FD_SORT_DESC, false),
            banks = set(KEY_FD_BANKS),
            holders = set(KEY_FD_HOLDERS),
            branches = set(KEY_FD_BRANCHES),
            owners = set(KEY_FD_OWNERS),
        )
        set(value) = prefs.edit()
            .putString(KEY_FD_FILTER, value.filter)
            .putString(KEY_FD_SORT, value.sort)
            .putBoolean(KEY_FD_SORT_DESC, value.descending)
            .putString(KEY_FD_BANKS, value.banks.joinToString(SET_SEPARATOR))
            .putString(KEY_FD_HOLDERS, value.holders.joinToString(SET_SEPARATOR))
            .putString(KEY_FD_BRANCHES, value.branches.joinToString(SET_SEPARATOR))
            .putString(KEY_FD_OWNERS, value.owners.joinToString(SET_SEPARATOR))
            .apply()

    /** The Investment Summary's column set (a MetricView name; blank = the default) and the Custom set's metrics. */
    var summaryView: String
        get() = prefs.getString(KEY_SUMMARY_VIEW, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SUMMARY_VIEW, value).apply()
    var summaryCustomColumns: List<String>
        get() = prefs.getString(KEY_SUMMARY_COLUMNS, null)?.split(",")?.filter { it.isNotBlank() }
            ?: emptyList()
        set(value) = prefs.edit().putString(KEY_SUMMARY_COLUMNS, value.joinToString(",")).apply()

    /** How the Stocks or Mutual funds list ([type]: the instrument type's name) was last grouped, sorted and laid out. */
    fun holdingList(type: String): HoldingListPrefs = HoldingListPrefs(
        grouped = prefs.getBoolean(KEY_HOLDING_PREFIX + type + "_grouped", true),
        sort = prefs.getString(KEY_HOLDING_PREFIX + type + "_sort", "") ?: "",
        descending = prefs.getBoolean(KEY_HOLDING_PREFIX + type + "_sort_desc", false),
        columns = prefs.getString(KEY_HOLDING_PREFIX + type + "_columns", null)?.split(",")
            ?.filter { it.isNotBlank() } ?: emptyList(),
    )

    fun setHoldingList(type: String, value: HoldingListPrefs) = prefs.edit()
        .putBoolean(KEY_HOLDING_PREFIX + type + "_grouped", value.grouped)
        .putString(KEY_HOLDING_PREFIX + type + "_sort", value.sort)
        .putBoolean(KEY_HOLDING_PREFIX + type + "_sort_desc", value.descending)
        .putString(KEY_HOLDING_PREFIX + type + "_columns", value.columns.joinToString(","))
        .apply()

    /**
     * Which figures a ledger row of a stock or of a fund shows under its amount (names of LedgerFigure); one choice
     * for every holding of the [type].
     */
    fun ledgerFigures(type: String): List<String> =
        prefs.getString(KEY_HOLDING_PREFIX + type + "_ledger", null)?.split(",")
            ?.filter { it.isNotBlank() } ?: emptyList()

    fun setLedgerFigures(type: String, value: List<String>) = prefs.edit()
        .putString(KEY_HOLDING_PREFIX + type + "_ledger", value.joinToString(",")).apply()

    fun combinedLedger(type: String): CombinedLedgerPrefs = CombinedLedgerPrefs(
        ids = prefs.getString(KEY_HOLDING_PREFIX + type + "_combined_ids", null)?.split(",")
            ?.mapNotNull { it.toLongOrNull() } ?: emptyList(),
        sort = prefs.getString(KEY_HOLDING_PREFIX + type + "_combined_sort", "") ?: "",
        descending = prefs.getBoolean(KEY_HOLDING_PREFIX + type + "_combined_sort_desc", true),
        kinds = prefs.getString(KEY_HOLDING_PREFIX + type + "_combined_kinds", null)?.split(",")
            ?.filter { it.isNotBlank() } ?: emptyList(),
    )

    fun setCombinedLedger(type: String, value: CombinedLedgerPrefs) = prefs.edit()
        .putString(KEY_HOLDING_PREFIX + type + "_combined_ids", value.ids.joinToString(","))
        .putString(KEY_HOLDING_PREFIX + type + "_combined_sort", value.sort)
        .putBoolean(KEY_HOLDING_PREFIX + type + "_combined_sort_desc", value.descending)
        .putString(KEY_HOLDING_PREFIX + type + "_combined_kinds", value.kinds.joinToString(","))
        .apply()

    private fun set(key: String): Set<String> =
        prefs.getString(key, null)?.split(SET_SEPARATOR)?.filter { it.isNotEmpty() }?.toSet()
            ?: emptySet()

    fun recentIds(picker: String): List<Long> =
        prefs.getString(KEY_RECENT_PREFIX + picker, null)?.split(',')
            ?.mapNotNull { it.toLongOrNull() } ?: emptyList()

    fun pushRecentId(picker: String, id: Long, keep: Int = 5) {
        val updated = (listOf(id) + recentIds(picker).filter { it != id }).take(keep)
        prefs.edit().putString(KEY_RECENT_PREFIX + picker, updated.joinToString(",")).apply()
    }

    companion object {
        private const val KEY_FD_FILTER = "fd_filter"
        private const val KEY_FD_SORT = "fd_sort"
        private const val KEY_FD_SORT_DESC = "fd_sort_desc"
        private const val KEY_FD_BANKS = "fd_banks"
        private const val KEY_FD_HOLDERS = "fd_holders"
        private const val KEY_FD_BRANCHES = "fd_branches"
        private const val KEY_FD_OWNERS = "fd_owners"
        private const val KEY_HOLDING_PREFIX = "holdings_"
        private const val KEY_SUMMARY_VIEW = "summary_view"
        private const val KEY_SUMMARY_COLUMNS = "summary_columns"

        /** Sets are stored joined by a character no bank or holder name contains, so [export] keeps them as strings. */
        private const val SET_SEPARATOR = "\u001F"
        private const val KEY_RECENT_PREFIX = "recent_"
        private const val KEY_LAST_ZERODHA_IMPORT = "last_zerodha_import"
        private const val KEY_ZERODHA_DEMAT = "zerodha_demat_account"
        private const val KEY_ZERODHA_BANK = "zerodha_bank_account"
        private const val KEY_ZERODHA_STATEMENT_URI = "zerodha_statement_uri"
        private const val KEY_RESTORE_URI = "restore_uri"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_AUTO_PRICES = "auto_prices"
        private const val KEY_ALERT_MONTHLY = "alert_days_monthly"
        private const val KEY_ALERT_WITHIN_YEAR = "alert_days_within_year"
        private const val KEY_ALERT_BEYOND_YEAR = "alert_days_beyond_year"
        private const val KEY_ALERT_BILLS = "alert_days_bills"
        private const val KEY_BILLS_SORT = "bills_sort"
        private const val KEY_BILLS_SORT_DESC = "bills_sort_desc"
        private const val KEY_PRICE_INTERVAL = "price_refresh_interval"
        const val PRICES_HOURLY = "HOURLY"
        const val PRICES_DAILY = "DAILY"
        private const val KEY_LAST_EXPORT = "last_export"
        private const val KEY_DRIVE_UPLOAD = "drive_upload_enabled"
        private const val KEY_DRIVE_FOLDER = "drive_folder_path"
        const val DEFAULT_DRIVE_FOLDER = "Backups/Apps/Finance Tracker"
        private const val KEY_LAST_DRIVE_UPLOAD = "last_drive_upload"
        private const val KEY_LAST_PRICE_REFRESH = "last_price_refresh"
        private const val KEY_LAST_PRICE_SUMMARY = "last_price_summary"
        private const val KEY_DAILY_BACKUP = "daily_backup_enabled"
        private const val KEY_LAST_AUTO_BACKUP = "last_auto_backup_date"
        const val THEME_SYSTEM = "SYSTEM"
        const val THEME_LIGHT = "LIGHT"
        const val THEME_DARK = "DARK"
        const val THEME_CLASSIC = "CLASSIC"
        const val FILE_NAME = "finance_tracker_prefs"
        private const val KEY_SETUP_COMPLETE = "setup_complete"

        /** The keys a backup carries; everything else is this phone's own business. */
        val EXPORTED_KEYS = setOf(
            KEY_ALERT_MONTHLY,
            KEY_ALERT_WITHIN_YEAR,
            KEY_ALERT_BEYOND_YEAR,
            KEY_ALERT_BILLS,
            KEY_THEME,
            KEY_AUTO_PRICES,
            KEY_PRICE_INTERVAL,
            KEY_DAILY_BACKUP,
            KEY_DRIVE_UPLOAD,
            KEY_DRIVE_FOLDER,
        )
        private const val KEY_LAST_IMPORT_SUMMARY = "last_import_summary"
        private const val KEY_LAST_BACKUP = "last_backup"
        private const val KEY_SUMMARY_COLLAPSED_PREFIX = "summary_collapsed_"
    }
}
