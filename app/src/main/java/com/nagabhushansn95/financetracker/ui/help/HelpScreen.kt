package com.nagabhushansn95.financetracker.ui.help

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val SECTIONS = listOf(
    "Five kinds of transaction" to """
        Income adds to an account; Expense takes from one and needs a category; Transfer moves money between two accounts.
        Invest pays from an account into an instrument (stock, fund, deposit, policy); Redeem brings money back from one.
        The + button on Home or Transactions opens the editor for the three cash kinds; press and hold an account on Home to start with it chosen.
        Invest and Redeem are recorded on the instrument's own screen under Investments (the + on a stock, a fund, a deposit, a policy, a provident fund, a loan or an account under Others),
        and any row on an instrument in the ledger opens that screen when pressed and held. The + on a stock or fund offers Buy, Sell, Dividend, Bonus shares, Stock split and Charges.
        A dividend's row shows what the bank credited. The Dividends figure of the holding and its XIRR count the dividend before TDS (units × per unit), since the tax deducted is yours to claim; the TDS is named under the figures.
    """,
    "Accounts and instruments" to """
        Accounts hold cash: wallets, banks, credit cards (negative balance = outstanding), demat and provident funds. They are added and edited under Manage › Accounts.
        On Home, "Cash & bank" is wallets plus banks less what the credit cards owe. Demat accounts have a section of their own; its total adds a foreign currency account at the latest exchange rate fetched with the prices.
        Instruments are what you invest in; they never hold cash themselves. Each kind lives on its own screen under Investments:
        the + there adds one (a deposit, a policy, a stock, a fund, a loan), the pencil on its screen edits it, and its screen is where it is deleted.
        Provident funds are accounts, so they come from Manage › Accounts and show under Investments once added.
    """,
    "Provident funds" to """
        Record employee and employer contributions as Income into EPF with the contributor chip; PPF deposits as a Transfer from your bank;
        interest as Income with contributor "Interest". None of these count as income in Statistics; contributions count as savings, interest as growth.
    """,
    "Editing and deleting" to """
        A single tap on a list row does nothing, so stray touches are harmless. Press and hold a transaction, account, category
        or template to edit or delete it; press and hold an entry on an instrument's screen to do the same there. Deleting an account
        or category hides it; its transactions stay and it can be restored. Deleting an instrument from its screen removes it with its entries.
    """,
    "Statistics" to """
        Expenses, income, savings and withdrawals per month or year, straight from the ledger, plus a breakdown by category.
        Tick "Exclude from statistics" on a transaction to leave it out of the totals.
    """,
    "Backups and your data" to """
        Everything is stored on this phone only. Extras › Back up data writes one database file, with the settings inside, to
        Documents/Finance Tracker/Backups; Settings can do this automatically once a day and upload it to Google Drive. The file opens in any
        SQLite tool. Extras › Restore data brings a backup back (the current data is backed up first); the welcome screen of a fresh install can too.
        Clearing the app's storage or uninstalling deletes the live database, so keep backups.
    """,
    "Investments stay hidden" to """
        Nothing about investments shows until you press and hold the "Cash & bank" card on Home and pass the phone's own unlock
        (fingerprint, pattern or PIN). The Investments card and the menu entry then appear, and stay while the app is in use and for five
        minutes after it goes to the background. Press and hold the card again to hide them.
    """,
    "Investment summary" to """
        The three tables under Investments (by category, by risk, and your own groups) open on a tap: a row shows what it is made of,
        down to the funds, stocks, deposits and policies still held, largest first. What is no longer held is added up in one Closed line,
        so the rows add up to the row above them; it opens to those instruments, the last one closed first. A group or a risk level made of one sub-category opens straight to its instruments.
        A tap on an instrument opens its screen. Press and hold any row for all its figures in full.
        For a row with a target, To reach the target is the money to put in (+) or take out (−) for it to hold exactly its target share, and To reach the band the least that brings it back inside its tolerance (zero when it already is).
        Both are worked out at today's total, as money moved from or to your other investments; fresh money raises the total, and the targets with it.
    """,
    "Price position" to """
        The Mutual funds and Stocks & ETFs lists can show three scores that place today's price (or NAV) against the security's own history.
        Columns on either list picks them, along with the other figures a row shows; the sort chip then sorts by any figure on show.
        Boll %B (short term) is the place inside the 20-day Bollinger band: 0 at the lower band, 100 at the upper, and it can go beyond either.
        50 DMA (medium term) ranks today's gap to the 50-day average among the gaps of the last five years.
        52 wk (long term) ranks today's price among the prices of the last 52 weeks.
        A lower score means the price is low against its own past: under 20 shows red, over 80 green, the rest blue.
        The scores know nothing of what you bought or when, and they are three separate readings, not one verdict.
        They use closing prices only, kept on the phone for what you hold and brought up to date by Update prices (on the Investments screen or in either list's menu).
        The first update fetches five years of history and takes longer. Fund histories come from mfapi.in and are kept only when they agree with AMFI's own NAV.
        A † marks a 50 DMA score ranked against less than five years, because the fund or stock is younger; a — means there is no score. Tap either to see why.
        Funds whose NAV only climbs (arbitrage, liquid, debt) read near 100 on the two rankings; that is expected.
    """,
    "What each buy and sale made" to """
        On a fund's or a stock's own screen, Show (beside the Ledger heading) puts up to two figures under a row's amount for funds, one for stocks: P/L, P/L % and XIRR, the yearly rate that makes that profit. The pick holds for every fund, or every stock.
        A purchase counts what its units fetched where they have been sold, plus what the rest are worth today, against what was paid. Bonus shares count with the purchase that earned them.
        A sale counts its amount against the cost of the units it sold, oldest first; these are the figures Realised adds up.
        So the profit of units bought and later sold shows on both rows, and the rows do not add up to the totals above them. Dividends and charges are not shared out among the purchases.
        The figures are in the currency of the row. XIRR on a purchase of a few days ago swings widely; a — means the figure cannot be told (no price yet, bought and sold on one day, or a rate beyond 1000%).
    """,
    "Combined ledger" to """
        Combined ledger… in the menu of the Mutual funds list, or of the Stocks & ETFs list, reads the ledgers of several holdings as one. Tick two or more; a header's box ticks everything under it, and Sold out and Family open as groups of their own.
        The card adds the picked holdings up, and its XIRR is that of all their cash flows together. Under it every entry of theirs is in one order: an entry keeps its place by the sort alone, whether or not its units, or its whole holding, have since been sold.
        The chips sort by date, amount, name or a figure on show, narrow the entries to purchases, sales, dividends or the rest, and pick the figures under the amount (the same pick as on a holding's own ledger). With one kind on show, the line under the chips adds the amounts up.
        Each entry's figures are its own holding's; nothing is matched across holdings. Press and hold an entry to change or delete it; new entries are recorded on the holding's own screen. The pencil changes the pick, which is kept along with the sort and the filter.
    """,
    "Disclaimer" to """
        The app does not connect to any bank or broker; prices come from Yahoo Finance, AMFI and mfapi.in, which are told only the symbol or scheme code. Your data is yours; anyone with access to the phone can see it, so protect the phone.
        The developer is not responsible for losses arising from use of the app or from lost data.
    """,
)

@Composable
fun HelpScreen() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SECTIONS.forEach { (title, body) ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        body.trimIndent().replace("\n", " ").replace("  ", " ").trim(),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
