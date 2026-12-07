package com.nagabhushansn95.financetracker.ui.investments

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nagabhushansn95.financetracker.data.db.entity.HoldingEvent
import com.nagabhushansn95.financetracker.data.db.entity.TransactionEntity
import com.nagabhushansn95.financetracker.data.investments.EntryReturn
import com.nagabhushansn95.financetracker.data.investments.FdMath
import com.nagabhushansn95.financetracker.data.investments.HoldingEntries
import com.nagabhushansn95.financetracker.data.investments.HoldingEntryKind
import com.nagabhushansn95.financetracker.data.investments.HoldingView
import com.nagabhushansn95.financetracker.ui.common.ConfirmDeleteDialog
import com.nagabhushansn95.financetracker.ui.common.ConfirmDeleteEntryDialog
import com.nagabhushansn95.financetracker.ui.common.MoneyFormat
import com.nagabhushansn95.financetracker.ui.common.SHORT_DATE

/*
 * The rows of a holding's ledger and the sheet that edits them, shared by a holding's own screen and the combined
 * ledger so the two cannot drift apart. A single tap does nothing; press and hold opens the entry.
 */

/**
 * Bonus or split units: no cash moved. [holdingName] leads the title in a combined ledger, where nothing else on the
 * row says which holding the units belong to.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LedgerUnitsRow(
    event: HoldingEvent,
    holdingName: String? = null,
    onLongClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = {}, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                listOfNotNull(holdingName, event.kind.title + (event.ratio?.let { " $it" } ?: ""))
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "${event.date.format(SHORT_DATE)} · +${FdMath.units(event.units ?: 0.0)} units",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            "+${FdMath.units(event.units ?: 0.0)}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.tertiary,
        )
    }
    HorizontalDivider()
}

/**
 * A buy, sale, dividend or charge: the particulars over the date and the detail, the amount on the right in the
 * holding's [currency], and under it the chosen [figures] of a buy or a sale ([result]; a dividend or a charge shows
 * its amount alone). [accountName] is given when the holding trades through more than one account.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LedgerCashRow(
    t: TransactionEntity,
    currency: String,
    accountName: String?,
    figures: List<LedgerFigure>,
    result: EntryReturn?,
    onLongClick: () -> Unit,
) {
    val kind = HoldingEntries.kindOf(t)
    val detail = listOfNotNull(
        t.date.format(SHORT_DATE),
        when (kind) {
            HoldingEntryKind.BUY, HoldingEntryKind.SELL -> t.quantity?.let { q ->
                t.rate?.let { "${FdMath.units(q)} @ %.2f".format(it) } ?: "${FdMath.units(q)} units"
            }

            HoldingEntryKind.DIVIDEND -> listOfNotNull(
                t.exDate?.let { "ex ${it.format(SHORT_DATE)}" },
                t.rate?.takeIf { it > 0 }?.let { r ->
                    t.quantity?.let { q -> "${FdMath.units(q)} × %.2f".format(r) }
                        ?: "%.2f per unit".format(r)
                },
            ).joinToString(" · ").ifEmpty { null }

            HoldingEntryKind.BONUS, HoldingEntryKind.SPLIT, HoldingEntryKind.CHARGES, null -> null
        },
        accountName,
    ).joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = {}, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                HoldingEntries.stripExDate(t.particulars),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(modifier = Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
            Text(
                MoneyFormat.amount(t.amount, currency),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (kind?.incoming == true) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
            )
            // Only a buy or a sale has a result of its own.
            if (kind == HoldingEntryKind.BUY || kind == HoldingEntryKind.SELL) figures.forEach {
                LedgerFigureText(it, result, currency)
            }
        }
    }
    HorizontalDivider()
}

/**
 * The entry sheet for [view], opened to add an entry of kind [adding] or to change [editing] or [editingEvent], with
 * the confirmations its Delete asks for. [onClose] clears whichever of the three the caller holds.
 */
@Composable
internal fun LedgerEntryEditor(
    state: HoldingsState,
    viewModel: HoldingsViewModel,
    view: HoldingView?,
    adding: HoldingEntryKind?,
    editing: TransactionEntity?,
    editingEvent: HoldingEvent?,
    snackbar: SnackbarHostState,
    onClose: () -> Unit,
) {
    var confirmDeleteEntry by remember { mutableStateOf<TransactionEntity?>(null) }
    var confirmDeleteEvent by remember { mutableStateOf<HoldingEvent?>(null) }
    val sheetKind = adding ?: editing?.let { HoldingEntries.kindOf(it) }
    ?: editingEvent?.let { HoldingEntries.kindOf(it) }
    if (view != null && sheetKind != null) HoldingEntrySheet(
        view = view,
        accounts = state.cashAccounts,
        defaultTradeAccount = state.defaultTradeAccount(view),
        defaultDividendAccount = state.defaultDividendAccount(view),
        usualCharge = HoldingEntries.usualCharge(state.views),
        initialKind = sheetKind,
        existing = editing,
        existingEvent = editingEvent,
        onSave = { kind, date, units, rate, amount, account, particulars, exDate, ratio ->
            if (kind.isUnitsOnly) viewModel.saveEvent(view, kind, date, units, ratio, editingEvent)
            else viewModel.saveEntry(
                view,
                kind,
                date,
                units,
                rate,
                amount,
                account,
                particulars,
                exDate,
                editing
            )
            onClose()
        },
        onDelete = editing?.let { row -> { confirmDeleteEntry = row } }
            ?: editingEvent?.let { ev -> { confirmDeleteEvent = ev } },
        onDismiss = onClose,
    )
    confirmDeleteEntry?.let { row ->
        ConfirmDeleteEntryDialog(
            row,
            onConfirm = { viewModel.deleteEntry(row.id); confirmDeleteEntry = null; onClose() },
            onDismiss = { confirmDeleteEntry = null },
        )
    }
    confirmDeleteEvent?.let { ev ->
        ConfirmDeleteDialog(
            title = "Delete this ${ev.kind.name.lowercase()}?",
            text = "${ev.date.format(SHORT_DATE)}\nThe holding's units are recomputed without it.",
            onConfirm = { viewModel.deleteEvent(ev.id); confirmDeleteEvent = null; onClose() },
            onDismiss = { confirmDeleteEvent = null },
        )
    }
    // A row the sheet cannot describe (a transfer tagged with the holding) is left alone rather than edited blind.
    LaunchedEffect(editing) {
        val row = editing ?: return@LaunchedEffect
        if (HoldingEntries.kindOf(row) == null) {
            onClose()
            snackbar.showSnackbar("This row is not an entry the sheet can edit; it stays as it is.")
        }
    }
}
