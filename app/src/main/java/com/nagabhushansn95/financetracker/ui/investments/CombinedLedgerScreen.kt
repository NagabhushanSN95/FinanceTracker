package com.nagabhushansn95.financetracker.ui.investments

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nagabhushansn95.financetracker.data.db.entity.HoldingEvent
import com.nagabhushansn95.financetracker.data.db.entity.InstrumentType
import com.nagabhushansn95.financetracker.data.db.entity.TransactionEntity
import com.nagabhushansn95.financetracker.data.investments.CombinedLedger
import com.nagabhushansn95.financetracker.data.investments.CombinedSort
import com.nagabhushansn95.financetracker.data.investments.EntryReturn
import com.nagabhushansn95.financetracker.data.investments.EntryReturns
import com.nagabhushansn95.financetracker.data.investments.HoldingEntries
import com.nagabhushansn95.financetracker.data.investments.HoldingEntryKind
import com.nagabhushansn95.financetracker.data.investments.HoldingLine
import com.nagabhushansn95.financetracker.data.investments.HoldingView
import com.nagabhushansn95.financetracker.data.investments.LedgerEntryGroup
import com.nagabhushansn95.financetracker.data.investments.Position
import com.nagabhushansn95.financetracker.ui.common.LoadingOrMessage
import com.nagabhushansn95.financetracker.ui.common.MoneyFormat
import com.nagabhushansn95.financetracker.ui.common.SortChip
import com.nagabhushansn95.financetracker.ui.common.StatCell
import com.nagabhushansn95.financetracker.ui.theme.appTopBarColors
import java.time.LocalDate

private fun holdingsNoun(type: InstrumentType, count: Int) = when {
    type == InstrumentType.MUTUAL_FUND -> if (count == 1) "fund" else "funds"
    else -> if (count == 1) "stock" else "stocks"
}

/** "37 dividends", "1 purchase", or "212 entries" when more than one kind is on show. */
private fun entriesNoun(type: InstrumentType, groups: Set<LedgerEntryGroup>, count: Int): String {
    val one = count == 1
    val fund = type == InstrumentType.MUTUAL_FUND
    return when (groups.singleOrNull()) {
        LedgerEntryGroup.BUYS -> if (fund) (if (one) "purchase" else "purchases") else (if (one) "buy" else "buys")
        LedgerEntryGroup.SELLS -> if (fund) (if (one) "redemption" else "redemptions") else (if (one) "sale" else "sales")
        LedgerEntryGroup.DIVIDENDS -> if (one) "dividend" else "dividends"
        LedgerEntryGroup.OTHERS, null -> if (one) "entry" else "entries"
    }
}

private val LedgerFigure.sort: CombinedSort
    get() = when (this) {
        LedgerFigure.PROFIT -> CombinedSort.PROFIT
        LedgerFigure.PERCENT -> CombinedSort.PERCENT
        LedgerFigure.XIRR -> CombinedSort.XIRR
    }

/**
 * The ledgers of several funds, or of several stocks, as one: the holdings picked from the list's menu, their totals
 * on a card, and under it every entry of theirs in one order. The rows are a holding's own rows (see
 * HoldingLedgerRows) with the same figures under the amount; the sort, the filter by kind of entry and the pick are
 * all kept for the next time. Press and hold a row to change or delete it; new entries are recorded on the holding's
 * own screen, since here there is no one holding to add to.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CombinedLedgerScreen(
    type: InstrumentType,
    onBack: () -> Unit,
    viewModel: HoldingsViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val prefs by viewModel.combinedLedger(type).collectAsStateWithLifecycle()
    val figures by viewModel.ledgerFigures(type).collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pair<Long, TransactionEntity>?>(null) }
    var editingEvent by remember { mutableStateOf<Pair<Long, HoldingEvent>?>(null) }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); viewModel.messageShown() }
    }
    // The holdings of the pick that still exist, by name.
    val picked = remember(state.views, state.summary, prefs.ids, type) {
        state.views.filter { it.type == type && it.instrument.id in prefs.ids }
            .sortedBy { state.rowFor(it).shownName.lowercase() }
    }
    // The name, the date and the amount, and whichever figures are on show; a key whose figure was taken off falls
    // back to the date.
    val sortOptions =
        listOf(CombinedSort.DATE, CombinedSort.AMOUNT, CombinedSort.NAME) + figures.map { it.sort }
    val sort = sortOptions.firstOrNull { it.name == prefs.sort } ?: CombinedSort.DATE
    val descending = if (sort.name != prefs.sort) sort.defaultDescending else prefs.descending
    val groups = LedgerEntryGroup.parse(prefs.kinds)
    // What each buy and sale made by itself, per holding: nothing is matched across holdings.
    val returns: Map<Long, EntryReturn> = remember(picked, figures.isEmpty()) {
        if (figures.isEmpty()) emptyMap()
        else picked.flatMap { v ->
            EntryReturns.of(v.rows, v.events, v.security.lastPrice, LocalDate.now()).entries
        }.associate { it.key to it.value }
    }
    val lines = remember(picked, groups, sort, descending, returns) {
        CombinedLedger.sorted(
            CombinedLedger.filter(CombinedLedger.lines(picked), groups),
            sort, descending, returns,
        ) { state.rowFor(it).shownName }
    }
    // Trades through more than one account name the account per row, holding by holding.
    val namesAccounts = remember(picked) {
        picked.filter { v ->
            v.rows.filter {
                val k = HoldingEntries.kindOf(it)
                k == HoldingEntryKind.BUY || k == HoldingEntryKind.SELL
            }.mapNotNull { it.fromAccountId ?: it.toAccountId }.toSet().size > 1
        }.map { it.instrument.id }.toSet()
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = appTopBarColors(),
                title = { Text("Combined ledger") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { picking = true }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Change the holdings")
                    }
                },
            )
        },
    ) { padding ->
        if (!state.loaded) {
            LoadingOrMessage(
                false, "", Modifier
                    .fillMaxSize()
                    .padding(padding)
            )
            return@Scaffold
        }
        if (picked.size < 2) {
            // A pick that no longer holds (a holding deleted or merged away since): ask again.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Pick two or more ${holdingsNoun(type, 2)} to read their ledgers as one.")
                Button(onClick = { picking = true }) { Text("Pick") }
            }
            return@Scaffold
        }
        val totals = CombinedLedger.totals(picked.map(state::rowFor), LocalDate.now())
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item(key = "card") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "${picked.size} ${holdingsNoun(type, picked.size)}: " +
                                    picked.joinToString(" · ") { state.rowFor(it).shownName },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { picking = true },
                        )
                        Text(
                            MoneyFormat.amount(totals.current),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Row {
                            StatCell("Invested", MoneyFormat.amount(totals.invested))
                            StatCell(
                                "Held P/L",
                                MoneyFormat.amount(totals.heldProfit),
                                totals.heldProfit
                            )
                            StatCell(
                                "Realised",
                                MoneyFormat.amount(totals.realised),
                                totals.realised
                            )
                        }
                        Row {
                            StatCell(
                                if (type == InstrumentType.STOCK) "Dividends" else "Income",
                                MoneyFormat.amount(totals.income)
                            )
                            StatCell("XIRR", pct(totals.xirr))
                            if (totals.taxDeducted > 0.005) StatCell(
                                "TDS in them",
                                MoneyFormat.amount(totals.taxDeducted)
                            ) else StatCell("", "")
                        }
                    }
                }
            }
            // The controls stay on screen while the entries scroll under them: the order, which kinds of entry show,
            // and the figures under each amount.
            stickyHeader(key = "controls") {
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SortChip(
                            compact = true,
                            options = sortOptions,
                            selected = sort,
                            descending = descending,
                            titleOf = { it.title },
                            onPick = { s ->
                                if (s != sort) viewModel.updateCombined(type) {
                                    it.copy(sort = s.name, descending = s.defaultDescending)
                                }
                            },
                            onFlip = {
                                viewModel.updateCombined(type) {
                                    it.copy(sort = sort.name, descending = !descending)
                                }
                            },
                        )
                        LedgerFilterChip(type, groups) { picked ->
                            viewModel.updateCombined(type) { it.copy(kinds = picked.map { g -> g.name }) }
                        }
                        LedgerFiguresChip(
                            type = type,
                            picked = figures,
                            onChange = { viewModel.setLedgerFigures(type, it) },
                            compact = true,
                        )
                    }
                    // How much is on show, and what it adds up to once the filter is down to one kind.
                    Text(
                        listOfNotNull(
                            "${lines.size} ${entriesNoun(type, groups, lines.size)}",
                            CombinedLedger.shownTotal(lines).takeIf { groups.size == 1 }
                                ?.let { (sum, currency) ->
                                    MoneyFormat.amount(sum, currency)
                                },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                    )
                    HorizontalDivider()
                }
            }
            if (lines.isEmpty()) item(key = "none") {
                Text(
                    "No entries of this kind.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            items(lines, key = { it.key }) { entry ->
                val id = entry.view.instrument.id
                when (val line = entry.line) {
                    is HoldingLine.Units -> LedgerUnitsRow(
                        line.event,
                        holdingName = state.rowFor(entry.view).shownName,
                    ) { editingEvent = id to line.event }

                    is HoldingLine.Cash -> {
                        val t = line.row
                        LedgerCashRow(
                            t = t,
                            currency = entry.view.security.currency,
                            accountName = (t.fromAccountId ?: t.toAccountId)
                                ?.takeIf { id in namesAccounts && HoldingEntries.kindOf(t) != HoldingEntryKind.DIVIDEND }
                                ?.let { state.accountName(it) },
                            figures = figures,
                            result = returns[t.id],
                        ) { editing = id to t }
                    }
                }
            }
        }
    }
    LedgerEntryEditor(
        state = state,
        viewModel = viewModel,
        view = (editing?.first ?: editingEvent?.first)?.let { state.view(it) },
        adding = null,
        editing = editing?.second,
        editingEvent = editingEvent?.second,
        snackbar = snackbar,
        onClose = { editing = null; editingEvent = null },
    )
    if (picking) CombinedLedgerPicker(
        type = type,
        state = state,
        initial = prefs.ids.toSet(),
        onDone = { ids -> picking = false; viewModel.updateCombined(type) { it.copy(ids = ids) } },
        onDismiss = { picking = false },
    )
}

/**
 * Which kinds of entry the combined ledger shows: a menu of ticks that stays open while they are set. None ticked
 * means all, and so does "All" at the top.
 */
@Composable
private fun LedgerFilterChip(
    type: InstrumentType,
    groups: Set<LedgerEntryGroup>,
    onChange: (List<LedgerEntryGroup>) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val all = groups.isEmpty() || groups.size == LedgerEntryGroup.entries.size
    Box {
        FilterChip(
            selected = !all,
            onClick = { open = true },
            label = {
                Text(
                    when {
                        all -> "All"
                        groups.size == 1 -> groups.single().label(type)
                        else -> "${groups.size} kinds"
                    }
                )
            },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(if (all) "✓ All entries" else "All entries") },
                onClick = { onChange(emptyList()); open = false },
            )
            HorizontalDivider()
            LedgerEntryGroup.entries.forEach { g ->
                val on = !all && g in groups
                DropdownMenuItem(
                    text = { Text(if (on) "✓ ${g.label(type)}" else g.label(type)) },
                    onClick = {
                        val next = if (all) setOf(g) else if (on) groups - g else groups + g
                        onChange(LedgerEntryGroup.entries.filter { it in next })
                    },
                )
            }
        }
    }
}

/**
 * Picks the holdings of a combined ledger: what is held under its category headers, then "Sold out" and "Family" as
 * groups of their own with the categories inside them. A header's box ticks everything under it; the two groups fold,
 * and open by themselves when something in them is ticked. Two or more make a combined ledger.
 */
@Composable
internal fun CombinedLedgerPicker(
    type: InstrumentType,
    state: HoldingsState,
    initial: Set<Long>,
    onDone: (List<Long>) -> Unit,
    onDismiss: () -> Unit,
) {
    // Only holdings with something in their ledger; one that was added and never bought has nothing to show.
    val all = remember(state.views, type) {
        state.views.filter { it.type == type && (it.rows.isNotEmpty() || it.events.isNotEmpty()) }
    }

    fun byCategory(views: List<HoldingView>): List<Pair<String, List<HoldingView>>> =
        views.groupBy { state.rowFor(it).categoryName }.toSortedMap().map { (category, list) ->
            category to list.sortedBy { state.rowFor(it).shownName.lowercase() }
        }

    val held = all.filter { it.own && it.position.units > Position.UNIT_EPSILON }
    val soldOut = all.filter { it.own && it.position.units <= Position.UNIT_EPSILON }
    val family = all.filter { !it.own }
    var picked by remember {
        mutableStateOf(initial.filter { id -> all.any { it.instrument.id == id } }.toSet())
    }
    var soldOpen by remember { mutableStateOf(soldOut.any { it.instrument.id in picked }) }
    var familyOpen by remember { mutableStateOf(family.any { it.instrument.id in picked }) }

    fun ids(views: List<HoldingView>) = views.map { it.instrument.id }.toSet()
    fun stateOf(views: List<HoldingView>): ToggleableState {
        val n = views.count { it.instrument.id in picked }
        return when (n) {
            0 -> ToggleableState.Off
            views.size -> ToggleableState.On
            else -> ToggleableState.Indeterminate
        }
    }

    // A header's box: everything under it on, or, when it all is already, everything off.
    fun toggle(views: List<HoldingView>) {
        picked =
            if (stateOf(views) == ToggleableState.On) picked - ids(views) else picked + ids(views)
    }

    // The boxes carry no touch target of their own (the rows do), so the list stays as tight as the Columns picker.
    @Composable
    fun Header(
        title: String,
        views: List<HoldingView>,
        open: Boolean? = null,
        onFold: (() -> Unit)? = null
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // A plain header ticks from anywhere on its line; one that folds ticks from its box and folds from the rest.
            Box(
                modifier = Modifier
                    .clickable { toggle(views) }
                    .padding(top = 8.dp, bottom = 8.dp, end = 12.dp)
            ) { TriStateCheckbox(state = stateOf(views), onClick = null) }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable { if (onFold != null) onFold() else toggle(views) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (open != null) {
                    Text(
                        views.size.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Icon(
                        if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (open) "Fold $title" else "Open $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    @Composable
    fun Holdings(views: List<HoldingView>) = views.forEach { v ->
        val id = v.instrument.id
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { picked = if (id in picked) picked - id else picked + id }
                .padding(start = 20.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = id in picked, onCheckedChange = null)
            Text(
                state.rowFor(v).shownName,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }

    // A group of its own ("Sold out"), with its categories inside it as "Sold out › Index ETFs".
    @Composable
    fun Group(title: String, views: List<HoldingView>, open: Boolean, onFold: () -> Unit) {
        if (views.isEmpty()) return
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Header(title, views, open, onFold)
        if (open) byCategory(views).forEach { (category, list) ->
            Header("$title › ${category.substringAfterLast(" › ")}", list)
            Holdings(list)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Combined ledger") },
        text = {
            Column {
                // The count stays in view while the holdings scroll under it.
                Text(
                    if (picked.size < 2) "Pick two or more ${holdingsNoun(type, 2)}."
                    else "${picked.size} ${holdingsNoun(type, picked.size)} picked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    byCategory(held).forEach { (category, list) ->
                        Header(category, list)
                        Holdings(list)
                    }
                    Group("Sold out", soldOut, soldOpen) { soldOpen = !soldOpen }
                    Group("Family", family, familyOpen) { familyOpen = !familyOpen }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = picked.size >= 2,
                onClick = { onDone(picked.toList().sorted()) },
            ) { Text("Show") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
