package com.nagabhushansn95.financetracker.ui.home

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nagabhushansn95.financetracker.data.db.entity.InstrumentType
import com.nagabhushansn95.financetracker.data.db.entity.TransactionKind
import com.nagabhushansn95.financetracker.data.investments.InvestmentGroup
import com.nagabhushansn95.financetracker.data.investments.InvestmentOrder
import com.nagabhushansn95.financetracker.ui.bills.BillRoutes
import com.nagabhushansn95.financetracker.ui.bills.BillScreen
import com.nagabhushansn95.financetracker.ui.bills.BillsScreen
import com.nagabhushansn95.financetracker.ui.bills.CreditScoreScreen
import com.nagabhushansn95.financetracker.ui.common.InvestmentsLock
import com.nagabhushansn95.financetracker.ui.common.LocalOpenDrawer
import com.nagabhushansn95.financetracker.ui.edit.EditDataScreen
import com.nagabhushansn95.financetracker.ui.edit.MANAGE_TABS
import com.nagabhushansn95.financetracker.ui.extras.ExtrasScreen
import com.nagabhushansn95.financetracker.ui.help.AboutScreen
import com.nagabhushansn95.financetracker.ui.help.HelpScreen
import com.nagabhushansn95.financetracker.ui.investments.CombinedLedgerScreen
import com.nagabhushansn95.financetracker.ui.investments.FixedDepositDetailScreen
import com.nagabhushansn95.financetracker.ui.investments.FixedDepositsScreen
import com.nagabhushansn95.financetracker.ui.investments.HoldingScreen
import com.nagabhushansn95.financetracker.ui.investments.HoldingsListScreen
import com.nagabhushansn95.financetracker.ui.investments.InsurancePolicyScreen
import com.nagabhushansn95.financetracker.ui.investments.InsuranceScreen
import com.nagabhushansn95.financetracker.ui.investments.InsuranceTypeScreen
import com.nagabhushansn95.financetracker.ui.investments.InvestmentRoutes
import com.nagabhushansn95.financetracker.ui.investments.InvestmentsScreen
import com.nagabhushansn95.financetracker.ui.investments.OtherScreen
import com.nagabhushansn95.financetracker.ui.investments.OthersScreen
import com.nagabhushansn95.financetracker.ui.investments.ProvidentFundAccountScreen
import com.nagabhushansn95.financetracker.ui.investments.ProvidentFundsScreen
import com.nagabhushansn95.financetracker.ui.investments.SavingsScreen
import com.nagabhushansn95.financetracker.ui.investments.TargetsScreen
import com.nagabhushansn95.financetracker.ui.settings.SettingsScreen
import com.nagabhushansn95.financetracker.ui.statistics.StatisticsScreen
import com.nagabhushansn95.financetracker.ui.summary.SummaryScreen
import com.nagabhushansn95.financetracker.ui.theme.appTopBarColors
import com.nagabhushansn95.financetracker.ui.transaction.TransactionEditorScreen
import com.nagabhushansn95.financetracker.ui.transactions.TransactionsScreen
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Top-level destinations, in drawer order (Investments sits between Transactions and Manage by design). */
enum class Destination(val route: String, val title: String) {
    SUMMARY("home", "Home"),
    TRANSACTIONS("transactions", "Transactions"),
    BILLS("bills", "Bills"),
    INVESTMENTS("investments", "Investments"),
    EDIT("manage", "Manage"),
    STATISTICS("statistics", "Statistics"),
    EXTRAS("extras", "Extras"),
    SETTINGS("settings", "Settings"),
    HELP("help", "Help"),
    ABOUT("about", "About"),
}

/** Manage, with the tab the drawer's sub-entries open. */
private const val ROUTE_MANAGE = "manage?tab={tab}"
private fun manageRoute(tab: Int) = "manage?tab=$tab"

/** Non-drawer routes. */
private const val ROUTE_EDITOR =
    "transaction?id={id}&kind={kind}&account={account}&bill={bill}&period={period}"

/** Drawer entries under Investments, one per group, in the order of the categories under Manage. */
private fun investmentScreens(categoryNames: List<String>): List<Pair<String, String>> =
    InvestmentOrder.groups(categoryNames).map { group ->
        when (group) {
            InvestmentGroup.FIXED_DEPOSITS -> "Fixed deposits" to InvestmentRoutes.FIXED_DEPOSITS
            InvestmentGroup.PROVIDENT_FUNDS -> "Provident funds" to InvestmentRoutes.PROVIDENT_FUNDS
            InvestmentGroup.INSURANCE -> "Insurance" to InvestmentRoutes.INSURANCE
            InvestmentGroup.STOCKS -> "Stocks & ETFs" to InvestmentRoutes.STOCKS
            InvestmentGroup.MUTUAL_FUNDS -> "Mutual funds" to InvestmentRoutes.FUNDS
            InvestmentGroup.OTHERS -> "Others" to InvestmentRoutes.type(InstrumentType.OTHER)
        }
    } + listOf(
        "Targets" to InvestmentRoutes.TARGETS,
        "Savings" to InvestmentRoutes.SAVINGS,
    )

/** The drawer's only data need: the top-level investment categories in display order. */
class DrawerViewModel(application: android.app.Application) :
    androidx.lifecycle.AndroidViewModel(application) {
    val categoryNames: kotlinx.coroutines.flow.StateFlow<List<String>> =
        com.nagabhushansn95.financetracker.data.db.AppDatabase.getInstance(application)
            .instrumentDao()
            .observeCategories()
            .map { InvestmentOrder.names(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

/** How long the second back press has to follow the first one for the app to close. */
private const val DOUBLE_BACK_MILLIS = 2_000L

/**
 * A destination drawn on an opaque background. The screens are laid over one another while they slide, and most
 * of them paint nothing behind their lists, so without this the one underneath showed through at a third of the
 * width.
 */
private fun NavGraphBuilder.page(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable (NavBackStackEntry) -> Unit,
) {
    composable(route, arguments) { entry ->
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) { content(entry) }
    }
}

private const val SLIDE_MILLIS = 300

/** The screen for an instrument's own ledger. */
private fun instrumentRoute(type: InstrumentType, id: Long) = when (type) {
    InstrumentType.FIXED_DEPOSIT -> InvestmentRoutes.fixedDeposit(id)
    InstrumentType.INSURANCE, InstrumentType.VEHICLE -> InvestmentRoutes.policy(id)
    InstrumentType.OTHER -> InvestmentRoutes.other(id)
    InstrumentType.STOCK, InstrumentType.MUTUAL_FUND -> InvestmentRoutes.holding(id)
}

private tailrec fun Context.findActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun editorRoute(
    id: Long? = null,
    kind: TransactionKind? = null,
    accountId: Long? = null,
    /** A bill payment to record, for the period starting on [period]. */
    billId: Long? = null,
    period: java.time.LocalDate? = null,
) =
    "transaction?id=${id ?: -1}&kind=${kind?.name ?: ""}&account=${accountId ?: -1}&bill=${billId ?: -1}&period=${period ?: ""}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen() {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val activity = LocalContext.current.findActivity()
    val drawerViewModel: DrawerViewModel = viewModel()
    val categoryNames by drawerViewModel.categoryNames.collectAsStateWithLifecycle()
    val investmentScreens = investmentScreens(categoryNames)
    val investmentsUnlocked = InvestmentsLock.unlocked
    var investmentsExpanded by rememberSaveable { mutableStateOf(false) }
    var manageExpanded by rememberSaveable { mutableStateOf(false) }
    var lastBackPress by remember { mutableStateOf(0L) }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val current = Destination.entries.firstOrNull { d ->
        backStackEntry?.destination?.hierarchy?.any { it.route?.substringBefore('?') == d.route } == true
    } ?: Destination.SUMMARY
    val route = backStackEntry?.destination?.route
    // Screens with their own top bar (editor, the investment sub-screens).
    val inEditor =
        route == ROUTE_EDITOR || InvestmentRoutes.isInvestmentRoute(route) || BillRoutes.isSubRoute(
            route
        )

    fun goTo(destination: Destination) {
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    /** Runs [then] once the investments are unlocked, asking for the phone's unlock when they are not yet. */
    fun withInvestments(then: () -> Unit) {
        if (investmentsUnlocked || activity == null) then() else InvestmentsLock.unlock(
            activity,
            then
        )
    }

    /**
     * Press and hold on Home's "Cash & bank" card or on the drawer's title: shows the investments after the phone's
     * unlock, or hides them. [onUnlocked] runs once they are shown.
     */
    fun toggleInvestments(onUnlocked: () -> Unit = {}) {
        if (investmentsUnlocked) InvestmentsLock.lock()
        else activity?.let { a -> InvestmentsLock.unlock(a, onUnlocked) }
    }

    fun openInvestments(subRoute: String? = null) = withInvestments {
        goTo(Destination.INVESTMENTS)
        if (subRoute != null) navController.navigate(subRoute) { launchSingleTop = true }
    }

    /** An instrument's screen on top of the current one (from the ledger), so back returns to where it was opened. */
    fun openInstrument(route: String) =
        withInvestments { navController.navigate(route) { launchSingleTop = true } }

    // Leaving the app from Home takes two back presses within two seconds, as Finance Manager did.
    val atHome = backStackEntry?.destination?.route == Destination.SUMMARY.route
    BackHandler(enabled = atHome && drawerState.isClosed) {
        val now = System.currentTimeMillis()
        if (now - lastBackPress < DOUBLE_BACK_MILLIS) activity?.finish()
        else {
            lastBackPress = now
            scope.launch { snackbarHostState.showSnackbar("Press back again to exit") }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        // Opens only from the menu button; the swipe closes it (and the swipes are free for tabbed screens).
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            ModalDrawerSheet {
                // Scrolls: with the Investments sub-screens the list is taller than small phones.
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 28.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
                    ) {
                        // Press and hold reveals (or hides) the investments from any screen, not only from Home.
                        Text(
                            "Finance Tracker",
                            modifier = Modifier
                                .weight(1f)
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        toggleInvestments {
                                            investmentsExpanded = true
                                        }
                                    },
                                ),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        IconButton(onClick = { scope.launch { drawerState.close() } }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close menu")
                        }
                    }
                    Destination.entries.forEach { destination ->
                        if (destination == Destination.INVESTMENTS) {
                            // No trace of the investments until they are unlocked from Home.
                            if (investmentsUnlocked) DrawerGroup(
                                title = destination.title,
                                expanded = investmentsExpanded,
                                selected = current == destination && !inEditor,
                                children = investmentScreens,
                                selectedChild = investmentScreens.map { it.second }
                                    .firstOrNull { subRoute -> route == subRoute },
                                onToggleExpanded = { investmentsExpanded = !investmentsExpanded },
                                onOpen = { subRoute ->
                                    scope.launch { drawerState.close() }
                                    openInvestments(subRoute)
                                },
                            )
                        } else if (destination == Destination.EDIT) {
                            val manageTabs = com.nagabhushansn95.financetracker.ui.edit.manageTabs(
                                investmentsUnlocked
                            )
                                .map { title -> title to manageRoute(MANAGE_TABS.indexOf(title)) }
                            val currentTab = backStackEntry?.arguments?.getInt("tab")
                                ?.takeIf { route == ROUTE_MANAGE }
                            DrawerGroup(
                                title = destination.title,
                                expanded = manageExpanded,
                                selected = current == destination && !inEditor,
                                children = manageTabs,
                                selectedChild = currentTab?.let { manageRoute(it) },
                                onToggleExpanded = { manageExpanded = !manageExpanded },
                                onOpen = { subRoute ->
                                    scope.launch { drawerState.close() }
                                    if (subRoute == null) goTo(destination)
                                    else navController.navigate(subRoute) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                    }
                                },
                            )
                        } else NavigationDrawerItem(
                            label = { Text(destination.title) },
                            selected = destination == current && !inEditor,
                            onClick = {
                                scope.launch { drawerState.close() }
                                goTo(destination)
                            },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                        )
                    }
                }
            }
        },
    ) {
        Scaffold(
            // A screen with its own top bar draws that bar under the status bar itself; the outer scaffold must not
            // keep the status-bar strip for a bar it is not showing, or the strip shows the window background.
            contentWindowInsets = if (inEditor) androidx.compose.foundation.layout.WindowInsets(
                0,
                0,
                0,
                0
            )
            else androidx.compose.material3.ScaffoldDefaults.contentWindowInsets,
            topBar = {
                if (!inEditor) TopAppBar(
                    colors = appTopBarColors(),
                    title = { Text(current.title) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Filled.Menu, contentDescription = "Menu")
                        }
                    },
                    actions = {
                        // The most used screen, one tap from Home.
                        if (current == Destination.SUMMARY) TextButton(onClick = { goTo(Destination.TRANSACTIONS) }) {
                            Icon(Icons.AutoMirrored.Filled.List, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Transactions")
                        }
                    },
                )
            },
            // Income, Expense and Transfer at the foot of Home and Transactions, as Finance Manager had them.
            // It slides in and out with the screen change; appearing at once would shrink the content area in one
            // jump while the screens are still sliding, which reads as the screen collapsing.
            bottomBar = {
                AnimatedVisibility(
                    visible = !inEditor && (current == Destination.SUMMARY || current == Destination.TRANSACTIONS),
                    enter = slideInVertically(tween(SLIDE_MILLIS)) { it },
                    exit = slideOutVertically(tween(SLIDE_MILLIS)) { it },
                ) {
                    AddTransactionBar(onAdd = { kind -> navController.navigate(editorRoute(kind = kind)) })
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { padding ->
            CompositionLocalProvider(LocalOpenDrawer provides { scope.launch { drawerState.open() } }) {
            NavHost(
                navController = navController,
                startDestination = Destination.SUMMARY.route,
                modifier = Modifier.padding(padding),
                // Screens slide in from the right and back out to it, so going forward and back feel different.
                // The back gesture follows the same slide: left to its own Material default, it would shrink the
                // screen to 70% instead, so the gesture and the back arrow looked like two different animations.
                enterTransition = { slideInHorizontally(tween(SLIDE_MILLIS)) { it } },
                exitTransition = { slideOutHorizontally(tween(SLIDE_MILLIS)) { -it / 3 } },
                popEnterTransition = { slideInHorizontally(tween(SLIDE_MILLIS)) { -it / 3 } },
                popExitTransition = { slideOutHorizontally(tween(SLIDE_MILLIS)) { it } },
                predictivePopEnterTransition = { _ -> slideInHorizontally(tween(SLIDE_MILLIS)) { -it / 3 } },
                predictivePopExitTransition = { _ -> slideOutHorizontally(tween(SLIDE_MILLIS)) { it } },
            ) {
                page(Destination.SUMMARY.route) {
                    SummaryScreen(
                        onAccountLongPress = { navController.navigate(editorRoute(accountId = it)) },
                        onOpenPfAccount = { openInstrument(InvestmentRoutes.pfAccount(it)) },
                        onOpenInvestments = { openInvestments(it) },
                        onOpenAlert = { type, id -> openInstrument(instrumentRoute(type, id)) },
                        onOpenBill = {
                            navController.navigate(BillRoutes.bill(it)) {
                                launchSingleTop = true
                            }
                        },
                        onOpenScores = {
                            navController.navigate(BillRoutes.CREDIT) { launchSingleTop = true }
                        },
                        investmentsUnlocked = investmentsUnlocked,
                        onToggleInvestments = { toggleInvestments() },
                    )
                }
                page(Destination.TRANSACTIONS.route) {
                    TransactionsScreen(
                        onEdit = { navController.navigate(editorRoute(id = it)) },
                        onOpenPfAccount = { openInstrument(InvestmentRoutes.pfAccount(it)) },
                        onOpenInstrument = { type, id ->
                            openInstrument(
                                instrumentRoute(
                                    type,
                                    id
                                )
                            )
                        },
                        snackbarHostState = snackbarHostState
                    )
                }
                page(Destination.BILLS.route) {
                    BillsScreen(
                        onOpenBill = {
                            navController.navigate(BillRoutes.bill(it)) {
                                launchSingleTop = true
                            }
                        },
                        onOpenCredit = {
                            navController.navigate(BillRoutes.CREDIT) {
                                launchSingleTop = true
                            }
                        },
                        snackbarHostState = snackbarHostState,
                    )
                }
                page(
                    BillRoutes.BILL,
                    arguments = listOf(navArgument("id") { type = NavType.LongType })
                ) { entry ->
                    BillScreen(
                        billId = entry.arguments!!.getLong("id"),
                        onBack = { navController.popBackStack() },
                        onRecordPayment = { billId, period ->
                            navController.navigate(
                                editorRoute(
                                    billId = billId,
                                    period = period
                                )
                            )
                        },
                        onEditTransaction = { navController.navigate(editorRoute(id = it)) },
                    )
                }
                page(BillRoutes.CREDIT) { CreditScoreScreen(onBack = { navController.popBackStack() }) }
                page(Destination.EXTRAS.route) { ExtrasScreen(snackbarHostState) }
                page(
                    ROUTE_MANAGE,
                    arguments = listOf(navArgument("tab") {
                        type = NavType.IntType; defaultValue = 0
                    })
                ) { entry ->
                    EditDataScreen(
                        snackbarHostState,
                        initialTab = entry.arguments?.getInt("tab") ?: 0
                    )
                }
                page(Destination.INVESTMENTS.route) {
                    InvestmentsScreen(onNavigate = {
                        navController.navigate(
                            it
                        )
                    })
                }
                page(InvestmentRoutes.STOCKS) {
                    HoldingsListScreen(
                        type = InstrumentType.STOCK,
                        onBack = { navController.popBackStack() },
                        onOpen = { navController.navigate(InvestmentRoutes.holding(it)) },
                        onCombined = {
                            navController.navigate(
                                InvestmentRoutes.combined(
                                    InstrumentType.STOCK
                                )
                            )
                        })
                }
                page(InvestmentRoutes.FUNDS) {
                    HoldingsListScreen(
                        type = InstrumentType.MUTUAL_FUND,
                        onBack = { navController.popBackStack() },
                        onOpen = { navController.navigate(InvestmentRoutes.holding(it)) },
                        onCombined = {
                            navController.navigate(
                                InvestmentRoutes.combined(
                                    InstrumentType.MUTUAL_FUND
                                )
                            )
                        })
                }
                page(
                    InvestmentRoutes.COMBINED,
                    arguments = listOf(navArgument("type") { type = NavType.StringType })
                ) { entry ->
                    CombinedLedgerScreen(
                        type = InstrumentType.valueOf(entry.arguments!!.getString("type")!!),
                        onBack = { navController.popBackStack() },
                    )
                }
                page(
                    InvestmentRoutes.HOLDING,
                    arguments = listOf(navArgument("id") { type = NavType.LongType })
                ) { entry ->
                    HoldingScreen(
                        instrumentId = entry.arguments!!.getLong("id"),
                        onBack = { navController.popBackStack() },
                    )
                }
                page(InvestmentRoutes.PROVIDENT_FUNDS) {
                    ProvidentFundsScreen(
                        onBack = { navController.popBackStack() },
                        onOpenAccount = { navController.navigate(InvestmentRoutes.pfAccount(it)) })
                }
                page(
                    InvestmentRoutes.PF_ACCOUNT,
                    arguments = listOf(navArgument("id") { type = NavType.LongType })
                ) { entry ->
                    ProvidentFundAccountScreen(
                        accountId = entry.arguments!!.getLong("id"),
                        onBack = { navController.popBackStack() },
                    )
                }
                page(InvestmentRoutes.FIXED_DEPOSITS) {
                    FixedDepositsScreen(
                        onBack = { navController.popBackStack() },
                        onOpenDeposit = { navController.navigate(InvestmentRoutes.fixedDeposit(it)) })
                }
                page(
                    InvestmentRoutes.FIXED_DEPOSIT,
                    arguments = listOf(navArgument("id") { type = NavType.LongType })
                ) { entry ->
                    FixedDepositDetailScreen(
                        instrumentId = entry.arguments!!.getLong("id"),
                        onBack = { navController.popBackStack() },
                        onOpenDeposit = { navController.navigate(InvestmentRoutes.fixedDeposit(it)) },
                        onEditTransaction = { navController.navigate(editorRoute(id = it)) },
                    )
                }
                page(InvestmentRoutes.INSURANCE) {
                    InsuranceScreen(
                        onBack = { navController.popBackStack() },
                        onOpenType = { navController.navigate(InvestmentRoutes.insuranceType(it)) })
                }
                page(
                    InvestmentRoutes.INSURANCE_TYPE,
                    arguments = listOf(navArgument("type") { type = NavType.StringType })
                ) { entry ->
                    InsuranceTypeScreen(
                        type = com.nagabhushansn95.financetracker.data.db.entity.InsuranceType.valueOf(
                            entry.arguments!!.getString("type")!!
                        ),
                        onBack = { navController.popBackStack() },
                        onOpenPolicy = { navController.navigate(InvestmentRoutes.policy(it)) })
                }
                page(
                    InvestmentRoutes.POLICY,
                    arguments = listOf(navArgument("id") { type = NavType.LongType })
                ) { entry ->
                    InsurancePolicyScreen(
                        instrumentId = entry.arguments!!.getLong("id"),
                        onBack = { navController.popBackStack() },
                    )
                }
                page(InvestmentRoutes.OTHERS) {
                    OthersScreen(
                        onBack = { navController.popBackStack() },
                        onOpen = { navController.navigate(InvestmentRoutes.other(it)) })
                }
                page(
                    InvestmentRoutes.OTHER,
                    arguments = listOf(navArgument("id") { type = NavType.LongType })
                ) { entry ->
                    OtherScreen(
                        instrumentId = entry.arguments!!.getLong("id"),
                        onBack = { navController.popBackStack() },
                    )
                }
                page(InvestmentRoutes.SAVINGS) { SavingsScreen(onBack = { navController.popBackStack() }) }
                page(InvestmentRoutes.TARGETS) { TargetsScreen(onBack = { navController.popBackStack() }) }
                page(Destination.STATISTICS.route) { StatisticsScreen() }
                page(Destination.SETTINGS.route) { SettingsScreen() }
                page(Destination.HELP.route) { HelpScreen() }
                page(Destination.ABOUT.route) { AboutScreen() }
                page(
                    ROUTE_EDITOR,
                    arguments = listOf(
                        navArgument("id") { type = NavType.LongType; defaultValue = -1L },
                        navArgument("kind") { type = NavType.StringType; defaultValue = "" },
                        navArgument("account") { type = NavType.LongType; defaultValue = -1L },
                        navArgument("bill") { type = NavType.LongType; defaultValue = -1L },
                        navArgument("period") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { entry ->
                    val id = entry.arguments?.getLong("id")?.takeIf { it > 0 }
                    val kind = entry.arguments?.getString("kind")?.takeIf { it.isNotEmpty() }
                        ?.let { TransactionKind.valueOf(it) }
                    val account = entry.arguments?.getLong("account")?.takeIf { it > 0 }
                    val bill = entry.arguments?.getLong("bill")?.takeIf { it > 0 }
                    val period = entry.arguments?.getString("period")?.takeIf { it.isNotEmpty() }
                        ?.let { java.time.LocalDate.parse(it) }
                    TransactionEditorScreen(
                        id,
                        kind,
                        account,
                        onDone = { navController.popBackStack() },
                        billId = bill,
                        periodStart = period,
                    )
                }
            }
            }
        }
    }
}

/**
 * A drawer entry with screens under it: the row opens the main screen, the chevron shows or hides the children
 * (hidden by default so the drawer stays short).
 */
@Composable
private fun DrawerGroup(
    title: String,
    expanded: Boolean,
    selected: Boolean,
    children: List<Pair<String, String>>,
    selectedChild: String?,
    onToggleExpanded: () -> Unit,
    onOpen: (String?) -> Unit,
) {
    NavigationDrawerItem(
        label = { Text(title) },
        selected = selected && selectedChild == null,
        onClick = { onOpen(null) },
        badge = {
            IconButton(onClick = onToggleExpanded) {
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) "Hide the $title screens" else "Show the $title screens",
                )
            }
        },
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
    if (expanded) children.forEach { (childTitle, subRoute) ->
        NavigationDrawerItem(
            label = { Text(childTitle, style = MaterialTheme.typography.bodyMedium) },
            selected = subRoute == selectedChild,
            onClick = { onOpen(subRoute) },
            modifier = Modifier
                .padding(NavigationDrawerItemDefaults.ItemPadding)
                .padding(start = 24.dp),
        )
    }
}
