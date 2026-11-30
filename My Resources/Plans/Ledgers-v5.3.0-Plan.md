# Finance Tracker v5.3.0 Plan: Ledger figures and the combined ledger

Continues from `PricePosition-v5.2.0-Plan.md`. Status: built on 2026-11-30 as 5.3.0 (150); the
sections below describe it as built. No schema change: the main database stays at 16.

## What it is

Two additions to the ledgers of stocks and mutual funds.

1. **Figures per entry.** Under the amount of each buy and each sale, what that entry made by
   itself: P/L, P/L % and XIRR.
2. **Combined ledger.** The ledgers of several funds, or of several stocks, read as one, with
   totals, a sort and a filter. Funds and stocks are never mixed.

## Figures per entry

### What a row shows

| Row                             | P/L                                                                                  | P/L %         | XIRR                                    |
|---------------------------------|--------------------------------------------------------------------------------------|---------------|-----------------------------------------|
| Buy / purchase                  | proceeds of its units already sold + today's value of the rest − amount paid         | ÷ amount paid | from the buy date, sales on their dates |
| Sell / redemption               | amount − cost of the lots it took (first in, first out; the figure Realised adds up) | ÷ that cost   | from those lots' dates to the sale's    |
| Dividend, charges, bonus, split | blank                                                                                | blank         | blank                                   |

For a purchase still wholly held, XIRR is the plain compounded yearly rate from the day it was made.

### Decisions

- **Bonus shares count with the purchase that earned them.** In the position maths a bonus stays a
  zero-cost lot of its own (the tax view), so a purchase made before a 1:1 bonus would read about
  −50%. For the row figures each lot carries the purchase row it goes back to (`Lot.origin`), and
  bonus units inherit the origin of the units that earned them. The Realised total and the matching
  of sales to lots are unchanged; a sale row keeps the tax view (bonus units cost nothing).
- **The rows do not add up.** The profit of units bought and since sold shows on the buy row and on
  the sale row. Each row answers for itself.
- **Young entries show their rate anyway**, as the lists do. Blank ("—") only where it cannot be
  told: no price yet, a buy and a sale on one day, or a rate beyond the solver's 1000%.
- **In the row's currency.** A US stock's figures are in dollars at the dollar price and leave the
  rupee's movement out; the card above keeps the rupee figures.
- **Dividends and charges belong to no purchase**, so a stock's row XIRR can read lower than the
  holding's.

### Controls

The "Ledger" heading on a holding's screen is sticky, with a **Show** chip on its right: a menu
that ticks P/L, P/L % and XIRR. Funds allow two (a fund's row is three lines tall), stocks one. The
pick is kept once for all funds and once for all stocks (`holdings_<type>_ledger`). The amount is
14sp medium; the figures 12sp under it, green for a gain, red for a loss. XIRR reads "12.6% p.a."
so it does not pass for P/L % when both show.

## Combined ledger

### Getting there

"Combined ledger…" in the ⋮ menu of the Mutual funds list and of the Stocks & ETFs list opens the
picker; "Show" (two or more ticked) opens the screen. The pencil on the screen, or a tap on the
names line of its card, reopens the picker.

### The picker

    Stocks › Equity Index ETF        [ ]
        JUNIORBEES                   [ ]
        NIFTYBEES                    [ ]
    ...
    Sold out                     59   ^
    Sold out › Debt ETF              [ ]
        BHARAT Bond ETF April 2030   [ ]
    Sold out › Equity Index ETF      [ ]
    ...
    Family                        3   v

- Held holdings under their category headers, as on the list.
- **Sold out** and **Family** are groups of their own, with their categories inside them as
  sub-groups. Both fold, and open by themselves when something in them is ticked.
- A header's box ticks everything under it (three states: none, some, all).
- Holdings with nothing in their ledger are left out.
- The Mutual funds and Stocks & ETFs lists themselves are unchanged: sold-out holdings stay in
  their own group there.

### The screen

- **Card:** the names of the picked holdings, then rupee totals: current value, invested, held P/L,
  realised, dividends (income for funds) and XIRR. The XIRR is that of all the holdings' cash flows
  together, not an average. No units, average cost or price.
- **Entries:** every entry of the picked holdings in one list. **An entry's place depends on the
  sort alone**: entries of a sold-out holding, and purchases whose units were later sold in full,
  stay where the date (or the chosen sort) puts them. Nothing goes to the bottom for being sold.
- **Rows** are a holding's own rows (one shared implementation). Cash rows already name the fund or
  stock in their particulars; bonus and split rows get the name in front ("HDFC Bank · Bonus
  shares 1:1").
- **Figures** come from each entry's own holding. Nothing is matched across holdings.
- **Press and hold** opens the same entry sheet as on the holding's screen, with the same delete
  confirmation. There is no + here: no one holding to add to.
- Rows of a US stock keep their own currency; the card is in rupees.

### The sticky control row

`[Date v] [arrow]  [All v]  [Show v]` and under it a count line.

- **Sort:** Date (default, newest first), Amount, Name, and the figures on show. Ties, and the
  entries of one holding under Name, stay newest first. Entries without the sorted figure (a
  dividend has no P/L, bonus units no amount) go last in either direction.
- **Filter:** ticks for Purchases/Buys, Redemptions/Sells, Dividends and Others (bonus, split,
  charges). None ticked means all.
- **Show:** the same pick as the single ledgers (one setting per list). Here the chip reads just
  "Show", since the sort chip beside it may itself read "P/L".
- **Count line:** "309 entries"; with the filter down to one kind and the rows in one currency,
  also the total ("45 sales · ₹13,06,729.59").

### What is remembered

Once for funds and once for stocks: the pick (`holdings_<type>_combined_ids`), the sort and its
direction, and the filter. Named sets of holdings were considered and left out.

## Code map

- `data/investments/Holdings.kt`: `Lot.origin`, `LotTrace` (what each sale took, what is still
  held, by purchase row), filled by `Holdings.position(trace = …)`.
- `data/investments/EntryReturns.kt`: `EntryReturn`, `EntryReturns.of(rows, events, price, today)`.
- `data/investments/CombinedLedger.kt`: `CombinedLine`, `LedgerEntryGroup`, `CombinedSort`,
  `CombinedTotals`; `lines`, `filter`, `sorted`, `totals`, `shownTotal`.
- `data/prefs/AppPreferences.kt`: `ledgerFigures`, `CombinedLedgerPrefs`.
- `ui/investments/LedgerFigures.kt`: `LedgerFigure`, the Show chip, the figure text.
- `ui/investments/HoldingLedgerRows.kt`: `LedgerUnitsRow`, `LedgerCashRow`, `LedgerEntryEditor`,
  used by the holding screen and the combined screen.
- `ui/investments/CombinedLedgerScreen.kt`: the screen, the filter chip, the picker.
- `HoldingsViewModel`: the ledger choices live in its companion, one copy for the app, because the
  list, a holding's screen and the combined ledger each get a view model of their own.
- Route `investments/combined/{type}`.

## Tests

- `EntryReturnsTest`: a purchase still held, a part-sold purchase and the sale that took it, bonus
  units, a split, what cannot be told.
- `CombinedLedgerTest`: a sold-out holding's entries keep their place by date, order under Name,
  entries without the figure go last, the filter and the shown total, the totals and combined XIRR.

## Not in 5.3.0

- Sort and filter on a single holding's ledger (only Show is there).
- Named, saved sets of holdings.
- Dividends shared out among purchases.
