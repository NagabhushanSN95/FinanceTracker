package com.nagabhushansn95.financetracker.ui.investments

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.nagabhushansn95.financetracker.data.db.entity.Instrument
import com.nagabhushansn95.financetracker.data.investments.HoldingRow
import com.nagabhushansn95.financetracker.data.prices.PriceScores
import com.nagabhushansn95.financetracker.data.prices.Score
import com.nagabhushansn95.financetracker.ui.common.MoneyFormat
import com.nagabhushansn95.financetracker.ui.theme.transfer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/**
 * What a row of the Stocks and Mutual funds lists can show, in the order the rows lay them out and the "Columns"
 * picker lists them; any number of them can be picked. [label] names the metric in the picker and the sort chip,
 * [short] in a row, where a third of the width has to hold the name and the figure. [sort] is the key that sorts by
 * the metric. The last three are the position scores (see `PricePosition`).
 */
enum class HoldingMetric(val label: String, val sort: HoldingSort, val short: String = label) {
    INVESTED("Invested", HoldingSort.INVESTED),
    CURRENT("Current", HoldingSort.VALUE),
    XIRR("XIRR", HoldingSort.XIRR),
    PROFIT_PCT("Profit %", HoldingSort.PROFIT_PCT),
    HELD("Held P/L", HoldingSort.PROFIT, short = "Held"),
    REALISED("Realised", HoldingSort.REALISED),
    TOTAL("Total P/L", HoldingSort.TOTAL, short = "Total"),
    BOLLINGER("Boll %B", HoldingSort.BOLLINGER),
    DMA50("50 DMA", HoldingSort.DMA50),
    WEEK52("52 wk", HoldingSort.WEEK52);

    val isScore: Boolean get() = this == BOLLINGER || this == DMA50 || this == WEEK52

    /** What the picker says under the label. */
    val hint: String?
        get() = when (this) {
            PROFIT_PCT -> "Held P/L over the cost of what is held"
            TOTAL -> "Held and realised together"
            BOLLINGER -> "Short term: place in the 20-day Bollinger band"
            DMA50 -> "Medium term: gap to the 50-day average, ranked over 5 years"
            WEEK52 -> "Long term: price ranked among the last 52 weeks"
            else -> null
        }

    companion object {
        val DEFAULT = listOf(INVESTED, CURRENT, XIRR)

        /** The saved pick in row order; nothing saved (or nothing known) is the default. */
        fun parse(names: List<String>): List<HoldingMetric> =
            entries.filter { it.name in names }.ifEmpty { DEFAULT }
    }
}

/** A metric's text for a row; [signed] colours it as profit or loss, [score] as a position score. */
private class MetricValue(val text: String, val signed: Double? = null, val score: Score? = null)

private val NOTE_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** [compact]: Invested and Current in their short form ("₹14.50 L"), for a third of the line; profits stay in full. */
private fun valueOf(
    metric: HoldingMetric,
    h: HoldingRow,
    scores: PriceScores?,
    compact: Boolean
): MetricValue {
    val hasEntries = h.position.firstDate != null
    fun money(x: Double) = MoneyFormat.amount(x)
    fun large(x: Double) = if (compact) MoneyFormat.compact(x) else MoneyFormat.amount(x)
    fun score(s: Score?): MetricValue = when (s) {
        is Score.Value -> MetricValue(
            s.value.roundToLong().toString() + (if (s.since != null) "†" else ""),
            score = s
        )

        is Score.Unavailable -> MetricValue("—", score = s)
        null -> MetricValue(
            "—",
            score = Score.Unavailable(
                if (!h.held) "Scores are kept only for what is still held."
                else if (!h.instrument.active) "This holding is retired, so its prices are not updated."
                else "No price history yet. Update prices fetches it, once a fund is linked to its AMFI scheme or a stock has its symbol."
            )
        )
    }
    return when (metric) {
        HoldingMetric.INVESTED -> MetricValue(if (h.held) large(h.position.costHeld) else "—")
        HoldingMetric.CURRENT -> MetricValue(
            when {
                !h.held -> "—"
                h.unitPrice == null -> "no price"
                else -> large(h.currentValue)
            }
        )

        HoldingMetric.XIRR -> MetricValue(pct(h.xirr))
        HoldingMetric.HELD ->
            if (h.held) MetricValue(
                money(h.heldProfit),
                signed = h.heldProfit
            ) else MetricValue("—")

        HoldingMetric.PROFIT_PCT -> MetricValue(pct(h.heldProfitPct), signed = h.heldProfitPct)
        HoldingMetric.REALISED ->
            if (hasEntries) MetricValue(money(h.position.realised), signed = h.position.realised)
            else MetricValue("—")

        HoldingMetric.TOTAL ->
            if (hasEntries) MetricValue(
                money(h.totalProfit),
                signed = h.totalProfit
            ) else MetricValue("—")

        HoldingMetric.BOLLINGER -> score(scores?.bollinger)
        HoldingMetric.DMA50 -> score(scores?.dma50)
        HoldingMetric.WEEK52 -> score(scores?.week52)
    }
}

/**
 * A stock or fund in its list: the name on a line of its own, then the chosen [metrics] three to a line. In each
 * cell the label sits on the left and the value is right-aligned, so the values run down the list in three straight
 * columns with each metric in the same place in every row; there is no header row. In a third of the line Invested
 * and Current are in their short form ("₹14.50 L"); the profits are in full, and one too long for its cell shrinks
 * rather than being cut.
 *
 * With only one or two metrics picked there is room to spare: they take half the line each, and Invested and
 * Current show the full amount.
 *
 * A tap opens the holding, except on a score that carries a † or reads "—", where it shows the reason instead. The
 * ticker, units, average cost and price are on the holding's own screen.
 */
@Composable
internal fun HoldingListRow(
    h: HoldingRow,
    metrics: List<HoldingMetric>,
    scores: PriceScores?,
    dateNote: String?,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // The short name when there is one; the holding's own screen shows the full name.
        Text(h.shownName, style = MaterialTheme.typography.bodyLarge)
        val note = listOfNotNull(
            h.instrument.owner.takeIf { it != Instrument.OWNER_SELF }?.let { "owner $it" },
            dateNote,
            "No entries yet".takeIf { h.position.firstDate == null },
        ).joinToString(" · ")
        if (note.isNotEmpty()) Text(
            note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val thirds = metrics.size >= 3
        val perLine = if (thirds) 3 else 2
        metrics.chunked(perLine).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(if (thirds) 12.dp else 24.dp)) {
                line.forEach {
                    MetricCell(
                        it,
                        valueOf(it, h, scores, compact = thirds),
                        compact = thirds,
                        Modifier.weight(1f)
                    )
                }
                repeat(perLine - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    HorizontalDivider()
}

/** One metric of a row: [compact] in a third of the line (the short label, a tighter gap), else in half of it. */
@Composable
private fun MetricCell(
    metric: HoldingMetric,
    value: MetricValue,
    compact: Boolean,
    modifier: Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val score = value.score
    val color: Color = when {
        // Below 20 red, above 80 green, between them blue: the ledger's three colours.
        score is Score.Value -> when {
            score.value < 20 -> scheme.error
            score.value > 80 -> scheme.tertiary
            else -> scheme.transfer
        }

        // A profit green, a loss red; nothing either way (no sale yet, so nothing realised) stays plain.
        value.signed != null && value.signed < 0 -> scheme.error
        value.signed != null && value.signed > 0 -> scheme.tertiary
        else -> scheme.onSurface
    }
    val note = when {
        score is Score.Unavailable -> score.reason
        score is Score.Value && score.since != null ->
            "Ranked against the 50-day averages since ${score.since.format(NOTE_DATE)}, not the full five years: there is no earlier history."

        else -> null
    }
    val cell: @Composable (Modifier) -> Unit = { m ->
        Row(modifier = m, verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (compact) metric.short else metric.label,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                value.text,
                style = MaterialTheme.typography.bodyMedium,
                color = color,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (compact) 4.dp else 8.dp),
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                // An amount too long for its cell, paise and all, shrinks a little rather than losing digits.
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 9.sp,
                    maxFontSize = 14.sp,
                    stepSize = 0.5.sp
                ),
            )
        }
    }
    if (note == null) cell(modifier) else NoteAnchor(
        note,
        modifier
    ) { cell(Modifier.fillMaxWidth()) }
}

/** [content] with a floating note that a tap on it opens just below; a tap anywhere else closes it. */
@Composable
private fun NoteAnchor(note: String, modifier: Modifier, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier = modifier.clickable { open = true }) {
        content()
        if (open) Popup(
            alignment = Alignment.TopEnd,
            offset = IntOffset(0, with(LocalDensity.current) { 24.dp.roundToPx() }),
            onDismissRequest = { open = false },
            properties = PopupProperties(focusable = true),
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.inverseSurface,
                shadowElevation = 4.dp,
            ) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier
                        .widthIn(max = 260.dp)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/**
 * Under a list that shows a position score: the date the scores stand on, and which holdings are on an earlier
 * one (a US stock in the Indian evening, a fund whose NAV comes a day late). [asOf]: name and date per scored
 * holding.
 */
@Composable
internal fun ScoresFootnote(asOf: List<Pair<String, LocalDate>>) {
    val newest = asOf.maxOfOrNull { it.second }
    val text =
        if (newest == null) "No position scores yet. Update prices in the menu fetches the price histories they need; the first time takes a while."
        else {
            val behind = asOf.filter { it.second < newest }.sortedBy { it.first }
            val names =
                behind.take(3).joinToString(", ") { "${it.first} ${it.second.format(DAY)}" } +
                        (if (behind.size > 3) " and ${behind.size - 3} more" else "")
            "Boll %B, 50 DMA and 52 wk stand on closing prices up to ${newest.format(NOTE_DATE)}" +
                    (if (behind.isEmpty()) "" else " ($names)") +
                    ". Lower means the price is low against its own past. Tap a † or a — to see why."
        }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** The "Columns" picker: any of the ten metrics, at least one. The rows keep the order shown here. */
@Composable
internal fun HoldingColumnsDialog(
    selected: List<HoldingMetric>,
    onDone: (List<HoldingMetric>) -> Unit,
    onDismiss: () -> Unit,
) {
    var picked by remember { mutableStateOf(selected.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Columns") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                HoldingMetric.entries.forEach { m ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { picked = if (m in picked) picked - m else picked + m }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = m in picked, onCheckedChange = null)
                        Column(modifier = Modifier.padding(start = 12.dp)) {
                            Text(m.label, style = MaterialTheme.typography.bodyLarge)
                            m.hint?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = picked.isNotEmpty(),
                onClick = { onDone(HoldingMetric.entries.filter { it in picked }) },
            ) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
