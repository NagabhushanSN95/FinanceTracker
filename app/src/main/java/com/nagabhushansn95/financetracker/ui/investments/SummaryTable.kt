package com.nagabhushansn95.financetracker.ui.investments

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nagabhushansn95.financetracker.data.investments.InvestmentSummary
import com.nagabhushansn95.financetracker.data.investments.SummaryLine
import com.nagabhushansn95.financetracker.ui.common.MoneyFormat

/** One figure of a summary line that can be a table column. */
enum class Metric(val label: String) {
    INVESTED("Invested"), CURRENT("Current"), HELD("Held P/L"),
    REALISED("Realised"), TOTAL("Total P/L"), XIRR("XIRR"),
    PCT_INVESTED("% inv"), PCT_CURRENT("% cur"), TARGET("Target");

    /** Text and sign (for colouring) of this metric for [line]. */
    fun cell(line: SummaryLine, s: InvestmentSummary): Pair<String, Double?> = when (this) {
        INVESTED -> short(line.invested) to null
        CURRENT -> short(line.current) to null
        HELD -> short(line.held) to line.held
        REALISED -> short(line.realised) to line.realised
        TOTAL -> short(line.total) to line.total
        XIRR -> pct(line.xirr) to null
        PCT_INVESTED -> pct(s.investedShare(line)) to null
        PCT_CURRENT -> pct(s.currentShare(line)) to null
        TARGET -> {
            val off = line.offTarget(s.total.current)
            (line.targetPct?.let { pct(it) + (if (off) " !" else "") }
                ?: "—") to (if (off) -1.0 else null)
        }
    }
}

/**
 * Which columns the summary tables show: three fixed sets, or the user's own pick of one to four metrics (kept in
 * preferences). The rest of a line sits in its expanded detail.
 */
enum class MetricView(val label: String, val metrics: List<Metric>) {
    VALUE("Value", listOf(Metric.INVESTED, Metric.CURRENT, Metric.HELD)),
    RETURNS("Returns", listOf(Metric.REALISED, Metric.TOTAL, Metric.XIRR)),
    ALLOCATION("Allocation", listOf(Metric.PCT_INVESTED, Metric.PCT_CURRENT, Metric.TARGET)),
    CUSTOM("Custom", emptyList());

    /** The columns shown: [custom] for [CUSTOM] (the Value set until something is picked). */
    fun columns(custom: List<Metric>): List<Metric> =
        if (this == CUSTOM) custom.ifEmpty { VALUE.metrics } else metrics

    companion object {
        const val MAX_CUSTOM = 4
    }
}

fun pct(value: Double?): String =
    value?.let { "%.1f%%".format(if (kotlin.math.abs(it) < 0.00005) 0.0 else it * 100) } ?: "—"
private fun short(value: Double) = MoneyFormat.compact(value)

/**
 * The column-set chips. Tapping Custom when it is already selected, or when nothing has been picked yet, opens the
 * picker.
 */
@Composable
fun MetricViewChips(
    view: MetricView,
    custom: List<Metric>,
    onChange: (MetricView) -> Unit,
    onCustomChange: (List<Metric>) -> Unit,
    modifier: Modifier = Modifier
) {
    var picking by remember { mutableStateOf(false) }
    // Four chips do not fit a narrow phone side by side, so the row scrolls.
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MetricView.entries.forEach { v ->
            FilterChip(
                selected = view == v,
                onClick = {
                    if (v == MetricView.CUSTOM && (view == v || custom.isEmpty())) picking = true
                    onChange(v)
                },
                label = { Text(v.label) })
        }
    }
    if (picking) MetricPickerDialog(
        selected = custom,
        onDismiss = { picking = false },
        onConfirm = { picking = false; onCustomChange(it) },
    )
}

/** Pick one to four of the nine metrics; they show in the table in this fixed order. */
@Composable
private fun MetricPickerDialog(
    selected: List<Metric>,
    onDismiss: () -> Unit,
    onConfirm: (List<Metric>) -> Unit
) {
    var picked by remember { mutableStateOf(selected.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom columns") },
        text = {
            Column {
                Text(
                    "Choose one to ${MetricView.MAX_CUSTOM} columns.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                Metric.entries.forEach { m ->
                    val on = m in picked
                    val full = !on && picked.size >= MetricView.MAX_CUSTOM
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !full) {
                                picked = if (on) picked - m else picked + m
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, onCheckedChange = null, enabled = !full)
                        Text(
                            m.label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (full) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = picked.isNotEmpty(),
                onClick = { onConfirm(Metric.entries.filter { it in picked }) },
            ) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * The summary as a narrow table: a name column and up to four metric [columns] that fit a phone. Tap a row to open
 * what it is made of: sub-categories, then the instruments still held, and a "Closed" line for the rest, which opens
 * to those in turn; a tap on an instrument opens its screen ([onOpen]). Press and hold a row for all its figures. With the Target column the
 * allocation bars show. [panel] keeps this table's open rows apart from another table's rows of the same name.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SummaryTable(
    lines: List<SummaryLine>,
    summary: InvestmentSummary,
    columns: List<Metric>,
    expanded: Set<String>,
    onToggle: (String) -> Unit,
    panel: String,
    onOpen: (SummaryLine) -> Unit,
    footer: SummaryLine? = null,
) {
    var details by remember { mutableStateOf<SummaryLine?>(null) }
    Column {
        Row(modifier = Modifier.padding(vertical = 6.dp)) {
            Box(modifier = Modifier.weight(NAME_WEIGHT))
            columns.forEach {
                Text(
                    it.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        HorizontalDivider()
        lines.forEach { line ->
            LineBlock(
                line,
                summary,
                columns,
                key = "$panel/${line.name}",
                indent = 0.dp,
                bold = true,
                expanded = expanded,
                onToggle = onToggle,
                onOpen = onOpen,
                onDetails = { details = it },
            )
        }
        if (footer != null) {
            HorizontalDivider()
            LineRow(
                footer,
                summary,
                columns,
                bold = true,
                indent = 0.dp,
                marker = null,
                onClick = null,
                onLongClick = { details = footer },
                bar = false
            )
        }
    }
    details?.let { line ->
        ModalBottomSheet(onDismissRequest = { details = null }) {
            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                Text(
                    line.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                LineDetails(line, summary, indent = 0.dp)
            }
        }
    }
}

private const val NAME_WEIGHT = 1.4f

/** How far each level sits in from the one above, and the room kept for the ▸ / ▾ in front of a name. */
private val LEVEL_INDENT = 12.dp
private val MARKER_WIDTH = 14.dp

/** An instrument's name up to this long ("FD #88") stays in the name column; a longer one gets its own line. */
private const val INLINE_NAME_CHARS = 7

@Composable
private fun LineBlock(
    line: SummaryLine,
    s: InvestmentSummary,
    columns: List<Metric>,
    key: String,
    indent: Dp,
    bold: Boolean,
    expanded: Set<String>,
    onToggle: (String) -> Unit,
    onOpen: (SummaryLine) -> Unit,
    onDetails: (SummaryLine) -> Unit,
    stacked: Boolean = false,
) {
    // An instrument and a provident-fund account open their own screens; every other line with something under it
    // folds and unfolds.
    val opens = line.instrumentId != null || line.accountId != null
    val folds = !opens && line.expandable
    val open = folds && key in expanded
    LineRow(
        line,
        s,
        columns,
        bold = bold,
        indent = indent,
        marker = if (!folds) "" else if (open) "▾" else "▸",
        onClick = when {
            opens -> ({ onOpen(line) })
            folds -> ({ onToggle(key) })
            else -> null
        },
        onLongClick = { onDetails(line) },
        stacked = stacked,
    )
    // Among instruments, the closed line is laid out as they are: at that depth "Closed (2)" would wrap.
    val amongInstruments = open && line.parts.any { it.instrumentId != null }
    if (open) line.parts.forEach { child ->
        LineBlock(
            child,
            s,
            columns,
            key = "$key/${child.name}",
            indent = indent + LEVEL_INDENT,
            bold = false,
            expanded = expanded,
            onToggle = onToggle,
            onOpen = onOpen,
            onDetails = onDetails,
            stacked = child.instrumentId != null && child.name.length > INLINE_NAME_CHARS ||
                    child.closed && amongInstruments,
        )
    }
}

/**
 * One line of the table. [marker] is the fold arrow in front of the name: an empty one keeps the name in line with
 * its folding neighbours, null leaves no room for one (the total). [stacked] gives the name a line of its own across
 * the table, the figures under it: an instrument with a long name, since a fund's does not fit the name column.
 */
@Composable
private fun LineRow(
    line: SummaryLine,
    s: InvestmentSummary,
    columns: List<Metric>,
    bold: Boolean,
    indent: Dp,
    marker: String?,
    onClick: (() -> Unit)?,
    onLongClick: () -> Unit,
    bar: Boolean = true,
    stacked: Boolean = false,
) {
    val weight = if (bold) FontWeight.SemiBold else FontWeight.Normal
    val nameColour =
        if (line.closed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    val gutter = if (marker != null) MARKER_WIDTH else 0.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick)
            .padding(vertical = 6.dp)
    ) {
        if (stacked) Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = indent)
        ) {
            if (marker != null) Text(
                marker,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = weight,
                modifier = Modifier.width(MARKER_WIDTH),
            )
            Text(
                line.name,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = weight,
                color = nameColour,
                maxLines = 2,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(NAME_WEIGHT)
                    .padding(start = indent)
            ) {
                if (!stacked) {
                    if (marker != null) Text(
                        marker,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = weight,
                        modifier = Modifier.width(MARKER_WIDTH),
                    )
                    Text(
                        line.name,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = weight,
                        color = nameColour,
                        maxLines = 2,
                    )
                }
            }
            columns.forEach { m ->
                val (text, signed) = m.cell(line, s)
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = weight,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp),
                    color = signedColour(signed),
                )
            }
        }
        if (bar && Metric.TARGET in columns && line.targetPct != null) {
            AllocationBar(
                share = s.currentShare(line),
                target = line.targetPct,
                tolerance = line.tolerancePct,
                modifier = Modifier.padding(start = indent + gutter, top = 3.dp)
            )
        }
    }
}

@Composable
private fun signedColour(signed: Double?) = when {
    signed == null -> MaterialTheme.colorScheme.onSurface
    signed < 0 -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.tertiary
}

/**
 * Current share as a solid bar from the left, the target as a dark tick, and the tolerance as an outlined box around
 * the tick (a faint fill, so it reads as a range and never as a second bar). Scaled to the larger of the share and the
 * top of the band. Without a tolerance there is no box, only the tick.
 */
@Composable
fun AllocationBar(
    share: Double,
    target: Double,
    tolerance: Double?,
    modifier: Modifier = Modifier
) {
    val scale = maxOf(share, target + (tolerance ?: 0.0), 0.01) * 1.1
    val primary = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    val band = tolerance?.takeIf { it > 0 }?.let {
        ((target - it) / scale).coerceIn(0.0, 1.0)
            .toFloat() to ((target + it) / scale).coerceIn(0.0, 1.0).toFloat()
    }

    @Composable
    fun Span(from: Float, to: Float, content: @Composable () -> Unit) = Row(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
    ) {
        if (from > 0f) Box(modifier = Modifier.weight(from)) {}
        Box(
            modifier = Modifier
                .weight((to - from).coerceAtLeast(0.001f))
                .fillMaxHeight()
        ) { content() }
        if (to < 1f) Box(modifier = Modifier.weight(1f - to)) {}
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        // The box's fill sits under the bar; its outline goes over the bar, so the range stays visible across it.
        band?.let { (from, to) ->
            Span(from, to) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(primary.copy(alpha = 0.15f))
                ) {}
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth((share / scale).coerceIn(0.0, 1.0).toFloat())
                .fillMaxHeight()
                .background(primary)
        ) {}
        band?.let { (from, to) ->
            Span(from, to) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .border(1.dp, ink.copy(alpha = 0.6f))
                ) {}
            }
        }
        val t = (target / scale).coerceIn(0.0, 1.0).toFloat()
        Row(modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()) {
            if (t > 0f) Box(modifier = Modifier.weight(t)) {}
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(ink)
            ) {}
            if (t < 1f) Box(modifier = Modifier.weight(1f - t)) {}
        }
    }
}

/** Everything about a line, two metrics per row, with full amounts: what press and hold on a row shows. */
@Composable
fun LineDetails(line: SummaryLine, s: InvestmentSummary, indent: Dp) {
    /** "+₹45,000.00" to put in, "-₹12,000.00" to take out, "₹0.00" when nothing is needed. */
    fun signedAmount(value: Double): String = when {
        kotlin.math.abs(value) < 0.005 -> MoneyFormat.amount(0.0)
        value > 0 -> "+" + MoneyFormat.amount(value)
        else -> MoneyFormat.amount(value)
    }
    val pairs: List<Triple<String, String, Double?>> = listOf(
        Triple("Invested", MoneyFormat.amount(line.invested), null),
        Triple("Current", MoneyFormat.amount(line.current), null),
        Triple("Held P/L", MoneyFormat.amount(line.held), line.held),
        Triple("Realised", MoneyFormat.amount(line.realised), line.realised),
        Triple("Total P/L", MoneyFormat.amount(line.total), line.total),
        Triple("Income", MoneyFormat.amount(line.income), null),
        Triple("XIRR", pct(line.xirr), null),
        Triple("Risk", line.riskLevel ?: "—", null),
        Triple("% of invested", pct(s.investedShare(line)), null),
        Triple("% of current", pct(s.currentShare(line)), null),
        Triple(
            "Target",
            line.targetPct?.let { pct(it) + (line.tolerancePct?.let { t -> " ± " + pct(t) } ?: "") }
                ?: "—",
            if (line.offTarget(s.total.current)) -1.0 else null),
        Triple(
            "Drift",
            line.drift(s.total.current)?.let { (if (it >= 0) "+" else "") + pct(it) } ?: "—",
            line.drift(s.total.current)
                ?.let { if (line.offTarget(s.total.current)) -1.0 else 1.0 }),
        // What to put in (+) or take out (−) at today's total: to the edge of the tolerance band, and to the target.
        Triple("To reach the band", line.toBand(s.total.current)?.let(::signedAmount) ?: "—", null),
        Triple(
            "To reach the target",
            line.toTarget(s.total.current)?.let(::signedAmount) ?: "—",
            null
        ),
        Triple("Goal share", line.goalPct?.let(::pct) ?: "—", null),
        Triple("Wealth share", line.wealthPct?.let(::pct) ?: "—", null),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indent, top = 2.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        pairs.chunked(2).forEach { pair ->
            Row {
                pair.forEach { (label, value, signed) ->
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            value,
                            style = MaterialTheme.typography.bodySmall,
                            color = signedColour(signed)
                        )
                    }
                }
            }
        }
        line.notes?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
