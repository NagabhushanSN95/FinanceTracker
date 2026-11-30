package com.nagabhushansn95.financetracker.ui.investments

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nagabhushansn95.financetracker.data.db.entity.InstrumentType
import com.nagabhushansn95.financetracker.data.investments.EntryReturn
import com.nagabhushansn95.financetracker.ui.common.MoneyFormat

/**
 * What a buy or a sale in a holding's ledger can show under its amount: what it made, that as a share of what was
 * paid, and the yearly rate that makes it (see EntryReturns). The amount itself always shows.
 */
enum class LedgerFigure(val label: String) {
    PROFIT("P/L"),
    PERCENT("P/L %"),
    XIRR("XIRR");

    companion object {
        /**
         * How many fit: a fund's row is three lines tall (its particulars run to two), so the amount and two more;
         * a stock's is two lines, so the amount and one.
         */
        fun limit(type: InstrumentType): Int = if (type == InstrumentType.MUTUAL_FUND) 2 else 1

        /** A stored pick, in the order above and within the [type]'s limit. */
        fun parse(names: List<String>, type: InstrumentType): List<LedgerFigure> =
            entries.filter { it.name in names }.take(limit(type))
    }
}

/**
 * "Show" beside the ledger's heading: a menu that ticks the figures. With room for one, picking another replaces
 * it; with room for two, the third cannot be picked until one is unticked. Tapping a ticked one always clears it.
 * A holding's own ledger and the combined ledger share the one pick.
 */
@Composable
fun LedgerFiguresChip(
    type: InstrumentType,
    picked: List<LedgerFigure>,
    onChange: (List<LedgerFigure>) -> Unit,
    compact: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    val limit = LedgerFigure.limit(type)
    Box {
        FilterChip(
            selected = false,
            onClick = { open = true },
            // [compact] names the chip alone where it shares its row with a sort chip, which may itself read "P/L".
            label = {
                Text(
                    if (compact || picked.isEmpty()) "Show"
                    else "Show: " + picked.joinToString(", ") { it.label }
                )
            },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                if (limit == 1) "Under the amount: one of" else "Under the amount: up to two of",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
            LedgerFigure.entries.forEach { f ->
                val on = f in picked
                DropdownMenuItem(
                    text = { Text(if (on) "✓ ${f.label}" else f.label) },
                    enabled = on || limit == 1 || picked.size < limit,
                    onClick = {
                        val next = when {
                            on -> picked - f
                            limit == 1 -> listOf(f)
                            else -> LedgerFigure.entries.filter { it in picked || it == f }
                        }
                        onChange(next)
                        // One choice is made in one tap; a pick of two keeps the menu open for the second.
                        if (limit == 1) open = false
                    },
                )
            }
        }
    }
}

/**
 * One figure under a ledger row's amount: green for a gain, red for a loss, a dash when it cannot be told (no price
 * yet, or a rate over a single day). The yearly rate says "p.a." so it does not pass for the plain percentage.
 */
@Composable
fun LedgerFigureText(figure: LedgerFigure, value: EntryReturn?, currency: String) {
    val number = when (figure) {
        LedgerFigure.PROFIT -> value?.profit
        LedgerFigure.PERCENT -> value?.percent
        LedgerFigure.XIRR -> value?.xirr
    }
    val text = when {
        number == null -> "—"
        figure == LedgerFigure.PROFIT -> MoneyFormat.amount(number, currency)
        figure == LedgerFigure.PERCENT -> pct(number)
        else -> pct(number) + " p.a."
    }
    // The sign of the profit colours all three, so a rounded "0.0%" still sides with its amount.
    val sign = value?.profit ?: 0.0
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = when {
            number == null -> MaterialTheme.colorScheme.onSurfaceVariant
            sign <= -0.005 -> MaterialTheme.colorScheme.error
            sign >= 0.005 -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.onSurface
        },
    )
}
