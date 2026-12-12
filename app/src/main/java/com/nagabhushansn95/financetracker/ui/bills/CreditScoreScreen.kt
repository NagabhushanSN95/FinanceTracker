package com.nagabhushansn95.financetracker.ui.bills

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nagabhushansn95.financetracker.data.bills.ScoreChecks
import com.nagabhushansn95.financetracker.data.db.entity.BillSchedule
import com.nagabhushansn95.financetracker.data.db.entity.CreditAgency
import com.nagabhushansn95.financetracker.data.db.entity.CreditScore
import com.nagabhushansn95.financetracker.data.db.entity.ValidityUnit
import com.nagabhushansn95.financetracker.data.investments.Alerts
import com.nagabhushansn95.financetracker.ui.common.ConfirmDeleteDialog
import com.nagabhushansn95.financetracker.ui.common.DateField
import com.nagabhushansn95.financetracker.ui.common.FormSheet
import com.nagabhushansn95.financetracker.ui.common.SHORT_DATE
import com.nagabhushansn95.financetracker.ui.theme.appTopBarColors
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Credit scores by agency: the readings newest first under each, with a line of the readings when there are a few.
 * + records a reading; "Add agency" in the top bar adds a bureau. Press and hold a reading to change or delete it,
 * or an agency's title to rename it, set its reminder or delete it (its readings go with it). Under the title is
 * the reminder and when the next reading is due, which is what Home's alert goes by.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CreditScoreScreen(onBack: () -> Unit, viewModel: BillsViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CreditScore?>(null) }
    var addingAgency by remember { mutableStateOf(false) }
    var editingAgency by remember { mutableStateOf<CreditAgency?>(null) }
    var confirmDeleteScore by remember { mutableStateOf<CreditScore?>(null) }
    var confirmDeleteAgency by remember { mutableStateOf<CreditAgency?>(null) }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); viewModel.messageShown() }
    }
    val today = remember { LocalDate.now() }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = appTopBarColors(),
                title = { Text("Credit score") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { TextButton(onClick = { addingAgency = true }) { Text("Add agency") } },
            )
        },
        floatingActionButton = {
            if (state.agencies.isNotEmpty()) FloatingActionButton(onClick = { adding = true }) {
                Icon(Icons.Filled.Add, contentDescription = "Record a score")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            item {
                Text(
                    "Not money, but close to it: the score each bureau gives, as and when you check it. CIBIL comes first; add the others as they come up. Press and hold an agency to rename it or set a reminder for the next check.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (state.loaded && state.agencies.isEmpty()) item {
                Text("No agency yet. Add one from the top bar.", modifier = Modifier.padding(16.dp))
            }
            state.agencies.forEach { agency ->
                val scores = state.scores.filter { it.agencyId == agency.id }
                    .sortedWith(compareBy({ it.date }, { it.id }))
                val due = ScoreChecks.nextDue(agency, scores.map { it.date }, today)
                val dueNow = due != null && !due.isAfter(today)
                item(key = "a${agency.id}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {},
                                onLongClick = { editingAgency = agency })
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                agency.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                ScoreChecks.scheduleText(agency) + when {
                                    due == null -> ""
                                    dueNow -> " · check ${
                                        Alerts.phrase(
                                            ChronoUnit.DAYS.between(
                                                today,
                                                due
                                            )
                                        )
                                    }"

                                    else -> " · next check ${due.format(SHORT_DATE)}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (dueNow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        scores.lastOrNull()?.let {
                            Text(
                                it.score.toString(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (scores.size >= 2) ScoreLine(scores, Modifier.padding(horizontal = 16.dp))
                    HorizontalDivider()
                    if (scores.isEmpty()) Text(
                        "No reading yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                items(scores.asReversed(), key = { "s${it.id}" }) { s ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(onClick = {}, onLongClick = { editing = s })
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                s.date.format(SHORT_DATE),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            s.notes?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            s.score.toString(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    if (adding || editing != null) ScoreSheet(
        existing = editing,
        agencies = state.agencies,
        onSave = { agencyId, date, score, notes ->
            val e = editing
            if (e == null) viewModel.addScore(agencyId, date, score, notes)
            else viewModel.updateScore(
                e.copy(
                    agencyId = agencyId,
                    date = date,
                    score = score,
                    notes = notes
                )
            )
            adding = false; editing = null
        },
        onDelete = editing?.let { s -> { confirmDeleteScore = s } },
        onDismiss = { adding = false; editing = null },
    )
    if (addingAgency || editingAgency != null) AgencySheet(
        existing = editingAgency,
        nextDue = editingAgency?.let { a -> ScoreChecks.nextDueOf(a, state.scores, today) },
        onSave = { draft ->
            if (editingAgency == null) viewModel.addAgency(draft) else viewModel.updateAgency(draft)
            addingAgency = false; editingAgency = null
        },
        onDelete = editingAgency?.let { a -> { confirmDeleteAgency = a } },
        onDismiss = { addingAgency = false; editingAgency = null },
    )
    confirmDeleteScore?.let { s ->
        ConfirmDeleteDialog(
            title = "Delete this reading?",
            text = "${s.date.format(SHORT_DATE)} · ${s.score}",
            onConfirm = { confirmDeleteScore = null; editing = null; viewModel.deleteScore(s.id) },
            onDismiss = { confirmDeleteScore = null },
        )
    }
    confirmDeleteAgency?.let { a ->
        val n = state.scores.count { it.agencyId == a.id }
        ConfirmDeleteDialog(
            title = "Delete ${a.name}?",
            text = if (n == 0) "It has no readings." else "Its $n reading${if (n == 1) "" else "s"} go too. This cannot be undone.",
            onConfirm = {
                confirmDeleteAgency = null; editingAgency = null; viewModel.deleteAgency(a.id)
            },
            onDismiss = { confirmDeleteAgency = null },
        )
    }
}

/** The readings joined by a line, oldest to newest, scaled to their own range. */
@Composable
private fun ScoreLine(scores: List<CreditScore>, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val faint = MaterialTheme.colorScheme.outlineVariant
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(72.dp)
            .padding(vertical = 8.dp)
    ) {
        val min = scores.minOf { it.score }.toFloat()
        val max = scores.maxOf { it.score }.toFloat()
        val span = (max - min).coerceAtLeast(10f)
        val first = scores.first().date.toEpochDay().toFloat()
        val last = scores.last().date.toEpochDay().toFloat()
        val width = (last - first).coerceAtLeast(1f)
        fun point(s: CreditScore) = Offset(
            x = (s.date.toEpochDay() - first) / width * size.width,
            y = size.height - (s.score - min) / span * size.height,
        )
        drawLine(
            faint,
            Offset(0f, size.height),
            Offset(size.width, size.height),
            strokeWidth = 1.dp.toPx()
        )
        val path = Path()
        scores.forEachIndexed { i, s ->
            val p = point(s); if (i == 0) path.moveTo(
            p.x,
            p.y
        ) else path.lineTo(p.x, p.y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
        scores.forEach { drawCircle(color, radius = 3.dp.toPx(), center = point(it)) }
        drawCircle(Color.Transparent, radius = 0f)
    }
}

/** One reading: the agency, the date it was checked, the score, a note. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScoreSheet(
    existing: CreditScore?,
    agencies: List<CreditAgency>,
    onSave: (Long, LocalDate, Int, String?) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var agencyId by remember { mutableStateOf(existing?.agencyId ?: agencies.firstOrNull()?.id) }
    var date by remember { mutableStateOf<LocalDate?>(existing?.date ?: LocalDate.now()) }
    var score by remember { mutableStateOf(existing?.score?.toString() ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var open by remember { mutableStateOf(false) }
    val value = score.trim().toIntOrNull()
    val valid = agencyId != null && date != null && value != null && value in 1..2000
    FormSheet(
        title = if (existing == null) "Record a score" else "Edit the reading",
        onDismiss = onDismiss
    ) {
        ExposedDropdownMenuBox(
            expanded = open,
            onExpandedChange = { open = it },
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = agencies.firstOrNull { it.id == agencyId }?.name ?: "",
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                label = { Text("Agency") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                agencies.forEach { a ->
                    DropdownMenuItem(
                        text = { Text(a.name) },
                        onClick = { agencyId = a.id; open = false })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateField("Checked on", date, { date = it }, Modifier.weight(1f))
            OutlinedTextField(
                value = score,
                onValueChange = { score = it.filter { c -> c.isDigit() }.take(4) },
                label = { Text("Score") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it },
            label = { Text("Notes (optional)") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = valid,
            modifier = Modifier.fillMaxWidth(),
            onClick = { onSave(agencyId!!, date!!, value!!, notes.trim().ifBlank { null }) },
        ) { Text(if (existing == null) "Record" else "Save") }
        if (onDelete != null) OutlinedButton(
            onClick = onDelete,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Delete reading", color = MaterialTheme.colorScheme.error)
        }
    }
}

/**
 * An agency: its name and when Home reminds about the next reading. By the calendar the checks fall every so many
 * months on the day of the date picked; by validity the next one falls due so long after the latest reading.
 * [nextDue] is the check the agency's present reminder is waiting for, shown as the date to start from.
 */
@Composable
private fun AgencySheet(
    existing: CreditAgency?,
    nextDue: LocalDate?,
    onSave: (CreditAgency) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var schedule by remember { mutableStateOf(existing?.schedule) }
    val shownDue = remember { nextDue ?: LocalDate.now() }
    var due by remember { mutableStateOf<LocalDate?>(shownDue) }
    var everyMonths by remember { mutableStateOf((existing?.everyMonths ?: 1).toString()) }
    var validity by remember {
        mutableStateOf((existing?.validity ?: ScoreChecks.DEFAULT_VALIDITY_DAYS).toString())
    }
    var validityUnit by remember { mutableStateOf(existing?.validityUnit ?: ValidityUnit.DAYS) }
    val months = everyMonths.trim().toIntOrNull()
    val validityCount = validity.trim().toIntOrNull()
    val problem = when {
        name.isBlank() -> "Enter the name"
        schedule == BillSchedule.CALENDAR && due == null -> "Pick the date of the next check"
        schedule == BillSchedule.CALENDAR && (months == null || months < 1) -> "Enter the months between checks"
        schedule == BillSchedule.DURATION && (validityCount == null || validityCount < 1) -> "Enter the validity"
        else -> null
    }
    FormSheet(
        title = if (existing == null) "Add agency" else "Edit agency",
        onDismiss = onDismiss
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name") },
            placeholder = { Text("Experian") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Remind me to check", style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf(
                null to "Never",
                BillSchedule.CALENDAR to "By the calendar",
                BillSchedule.DURATION to "By validity",
            ).forEachIndexed { i, (s, label) ->
                SegmentedButton(
                    selected = schedule == s,
                    onClick = { schedule = s },
                    shape = SegmentedButtonDefaults.itemShape(i, 3),
                    label = { Text(label) },
                )
            }
        }
        when (schedule) {
            null -> Text(
                "No alert on Home; the readings are kept all the same.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            BillSchedule.CALENDAR -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField("Next check", due, { due = it }, Modifier.weight(1f))
                    OutlinedTextField(
                        value = everyMonths,
                        onValueChange = { everyMonths = it.filter { c -> c.isDigit() }.take(3) },
                        label = { Text("Every (months)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    "Due on that day every ${months ?: "…"} month(s). A reading counts for the check nearest its date, so one taken a little early or late does not shift the rest.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            BillSchedule.DURATION -> {
                OutlinedTextField(
                    value = validity,
                    onValueChange = { validity = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text("Validity") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ValidityUnit.entries.forEachIndexed { i, u ->
                        SegmentedButton(
                            selected = validityUnit == u,
                            onClick = { validityUnit = u },
                            shape = SegmentedButtonDefaults.itemShape(i, ValidityUnit.entries.size),
                            label = { Text(u.title()) },
                        )
                    }
                }
                Text(
                    "The next check falls due this long after the latest reading; with no reading yet, it is due now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            "The alert shows on Home from the day the check is due until a reading is recorded.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            enabled = problem == null,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val base = existing ?: CreditAgency(name = "", displayOrder = 0)
                // A calendar reminder whose date was left alone keeps counting from where it did.
                val unchanged = existing?.schedule == BillSchedule.CALENDAR && due == shownDue
                onSave(
                    base.copy(
                        name = name.trim(),
                        schedule = schedule,
                        everyMonths = months ?: 1,
                        firstDue = if (unchanged) existing?.firstDue else due,
                        validity = validityCount,
                        validityUnit = validityUnit,
                    )
                )
            },
        ) { Text(problem ?: if (existing == null) "Add" else "Save") }
        if (onDelete != null) OutlinedButton(
            onClick = onDelete,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Delete agency", color = MaterialTheme.colorScheme.error)
        }
    }
}
