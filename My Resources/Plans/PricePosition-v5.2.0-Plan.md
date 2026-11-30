# Finance Tracker v5.2.0 Plan: Price position

Continues from `Bills-v5.1.0-Plan.md`. Status: built on 2026-11-28 as 5.2.0 (149); the sections
below describe it as
built, including what the first runs against real data changed (see "Found while building").

## What it is

Three scores per held stock, ETF and mutual fund that say where today's price (NAV) stands against
its own history. They do not depend on what was bought or when. Lower means the price is relatively
low. They are three separate readings; there is no combined score.

| Column  | Horizon | Meaning                                                                  |
|---------|---------|--------------------------------------------------------------------------|
| Boll %B | Short   | Position inside the 20-day Bollinger band, 0 = lower band, 100 = upper   |
| 50 DMA  | Medium  | Percentile of today's deviation from the 50-day average, over five years |
| 52 wk   | Long    | Percentile of today's price among the daily prices of the last 52 weeks  |

## Where it shows

Only on the **Mutual funds** and **Stocks & ETFs** lists. Not in the Investment summary (the scores
are per security and are not aggregated) and not on a holding's own screen.

### The list rows

The three-line rows go (ticker, units, average cost, price, the profit line); those details stay on
the holding's own screen. A row is now:

    Parag Parikh Flexi Cap Fund Direct Growth
    Invested ₹14.50 L   Current ₹15.10 L   XIRR         4.8%
    Profit %     4.1%   Held  ₹60,106.28   Realised    ₹0.00
    Total  ₹60,106.28   Boll %B       76   50 DMA         95
    52 wk         100

- Line one is the name, full width, so a long fund name is never squeezed.
- The chosen metrics follow, three to a line, in three equal cells. In each cell the label is on the
  left in grey and the value is right-aligned, so the values form three straight columns down the
  list
  and the same metric sits in the same place in every row. There is no header row.
- In a third of the line Invested and Current are in the short form ("₹14.50 L",
  `MoneyFormat.compact`).
  The profits are in full, with paise, labelled "Held" and "Total" as the old profit line had them;
  one
  too long for its cell shrinks to fit (`TextAutoSize`) and is never cut.
- With only one or two metrics picked they take half the line each, and Invested and Current show
  the
  full amount:

      Invested   ₹14,50,000.00    Current   ₹15,10,106.28

- Held, Realised and Total P/L and Profit % are green for a profit and red for a loss.

Ten metrics, any number of them (at least one), in this order, in the rows and in the picker:
Invested,
Current, XIRR, Profit %, Held P/L, Realised, Total P/L, Boll %B, 50 DMA, 52 wk. Money metrics use
the
Investment summary's definitions. The first run shows Invested, Current and XIRR.

### The control row

One row, pinned while the list scrolls (it scrolls sideways if it does not fit):

- **Sort chip with its arrow.** It shows the key alone ("50 DMA", without "Sort:") so the three
  controls fit a
  phone's width. Keys: Name, Date, then whichever metrics are showing. A metric that
  is unticked while it is the sort key hands the sort back to Name. Rows without the figure sort
  last either way. Numbers in the rows are not tappable for sorting.
- **Group** (by category), as before, with the collapsible category headers.
- **Columns.** Opens a list of the ten metrics with check boxes; Done is disabled with none ticked.

The pick and the sort are remembered, separately for the two lists. There are no preset chips.

The lists' menus gain "Update prices", the same action as the hub's button.

### How a score reads

- A whole number, not clamped for %B (it can read below 0 or above 100).
- Colour: below 20 red, above 80 green, in between blue (the ledger's three colours).
- **†** after the number: the 50 DMA percentile was ranked against less than five years because
  the fund or stock is younger. Tapping the cell shows a floating note: "Ranked against history
  since 12 Mar 2024, not the full five years."
- **—**: unavailable. Tapping it shows why (see below).
- Only marked cells (†, —) take the tap; anywhere else on the row opens the holding as now.
- A line under the list gives the date the scores stand on, and names any holding that is behind (
  "up to 27 Nov 2026 (Mindspace REIT 26 Nov)").

## Calculation

`PricePosition`, a pure Kotlin object: a date-ordered series of published prices in, three results
out, each either a value (with its working and an optional "since" date) or unavailable with a
reason. Doubles throughout; rounding only on display. Only published observations are used: no
interpolation, no forward fill, and a missing day is simply absent.

- **Boll %B.** The latest 20 observations, the latest included. Mean and population standard
  deviation (divide by 20). Bands at mean ± 2 SD. Score = 100 × (price − lower) / (upper − lower).
  Unavailable with fewer than 20 observations or when the bands have zero width.
- **50 DMA.** For every day with 50 observations ending on it, D = 100 × (price / SMA50 − 1).
  The latest D is ranked against the D of every earlier day within the five calendar years before
  the latest date; the latest D itself is not in that set.
    - Younger than five years: computed on what there is once the reference set spans at least one
      year, and marked †. Under a year: unavailable.
- **52 wk.** The latest price ranked against every daily price within the 52 calendar weeks before
  the latest date, the latest excluded. Unavailable until the history reaches back 52 weeks.
- **Rank.** Midpoint percentile: 100 × (below + 0.5 × equal) / total.
- **Window edges.** A window counts as covered when the first observation falls within seven days
  of its start, so a weekend or holiday at the edge does not make it "short".
- **Stale.** When the latest observation is more than seven days old (`PriceRefresher.STALE_DAYS`)
  all three are unavailable: "No price since 12 Nov".
- Prices are in the security's own currency; a US stock is scored on its dollar price.

Arbitrage, liquid and debt funds are scored like the rest. Their NAV only rises, so they will read
near 100 on the two percentiles; that is expected.

## Price history

### Where it is kept

A second, small Room database, `price_history.db`, apart from `finance_tracker.db`. It is a cache
that can be fetched again, so it is not part of the backup or restore, and the main schema stays at

16. Destructive migration is fine for it.

- `series`: key, day of the last whole fetch, a stamp that changes with every write (readers
  recompute on
  it), the day the stock's other listings were last looked at, and a problem text when there is no
  history.
- `points`: key, date, price; primary key (key, date).
- The key is the source and its code, `AMFI:<scheme code>` or `YAHOO:<ticker>`, never the
  instrument id. A fund is therefore always the exact scheme and plan it is linked to, and the
  cache still fits after a restore. A changed link or ticker is a new series.

About 1,300 points per security (five years plus 49 trading days, fetched as five years and 100
calendar days). The scores are computed when the list loads, not stored.

### Which securities

The set the price refresh already uses: active and held. Sold-out and retired holdings show "—".
A series whose security is no longer held is dropped at the next refresh; buying again fetches it
afresh.

### Mutual funds

- **Backfill, once per fund**: `https://api.mfapi.in/mf/<scheme code>?startDate=…&endDate=…`, an
  unofficial mirror of AMFI's published NAVs keyed by the AMFI scheme code. Checked on 2026-11-28:
  the date range works, history goes back to 2013, and the latest NAV matched AMFI's own file.
- **Guard**: a backfill is stored only if its NAV for the date in AMFI's daily file equals AMFI's
  NAV. Otherwise nothing is stored and the scores read "—" with that reason.
- **Daily**: the NAV from AMFI's `NAVAll.txt`, which the refresh downloads anyway, is appended. No
  extra request.
- **Gap**: when a weekday lies between the last stored date and the new one, that span is asked of
  mfapi (a holiday returns nothing, which is right).
- Only the scheme code leaves the phone, as with AMFI and Yahoo today.

### Stocks and ETFs

- **Closing prices only.** The series is built from Yahoo's daily bars, never from the live quote.
  Today's bar is kept only once its session is over (the exchange's closing time plus 30 minutes,
  from `currentTradingPeriod` in the response). During market hours the scores stand on the
  previous close and the line under the list says so. The holding's value still uses the live
  price, as now.
- **Backfill, once per stock**: the chart endpoint with `period1` five years and 100 days back,
  `interval=1d`, `events=splits`. Close, not adjusted close: split-adjusted, dividends left in.
  Bars with a null close are skipped.
- **Daily**: the quote request the refresh already makes asks for five days instead of one (longer
  after a gap), so new closes arrive with no extra request.
- **Splits and bonuses**: the past is fetched again only when it has changed. Two signs, both from
  the same daily response: a split event dated after the last full fetch, or a stored close in the
  overlapping days that no longer matches what Yahoo returns. Either one replaces the whole series.
    - The split and bonus entries recorded in the app are not the trigger: they are typed in when
      the
      shares are credited, days after the ex-date on which the price series changes, and some are
      never recorded for a holding bought later.
- The history belongs to one listing, start to end, and its ticker is the series key. Normally that
  is
  the listing the quote came from (`.NS`, `-RR.NS`, `.BO`).

### Refresh and progress

- Rides on the existing price refresh: automatic by the existing interval, "Update prices" on the
  hub, and the new menu item on the lists. Four requests at a time, as now.
- The first run backfills every held security. Progress is a circle that fills, with a count beside
  it ("12 / 20"): in the hub's price line and in the top bar of the two lists.
- The refresh is one for the whole app (`PriceUpdates`) and runs outside any screen, so it goes on
  when
  the screen that started it is left.
- A failed fetch keeps what is stored. The scores go on showing while the series is under seven
  days old, then read "—".

## Found while building

The first runs against real data on the emulator changed four things.

- **Listings without a past.** For some NSE listings, ETFs above all, Yahoo answers with a single
  bar
  whatever span is asked for (`validRanges` stops at five days), on some days and not on others. A
  first history under about a year (250 bars) therefore has the stock's other listings looked at,
  and
  the longest that still trades is taken, in practice the BSE one; it is then asked separately at
  each
  refresh. A short history is looked at again every seven days, the listing's own included, and
  gives
  way to a longer one. A listing that has no past keeps what was gathered day by day instead of
  being
  "fetched whole" down to one bar.
- **The latest close missing.** Yahoo often leaves the latest day's bar without a close for a while
  after the session, though the quote has it. The quote then stands in for that day, under the same
  closed-session rule. A listing whose quote is frozen (a REIT's plain NSE listing) gets no such
  fill
  and runs a day behind until Yahoo fills the bar; the line under the list says so.
- **Zero is not a profit.** A realised or total P/L of exactly zero stays in the plain text colour.
- **The summary kept up.** Every price written during a refresh used to queue a full rebuild of the
  investment summary, so on a slow device the screens trailed far behind. The summary flow now
  builds
  for the latest inputs only (`conflate`).

## Code map

- `data/prices/PricePosition.kt`: the calculator.
- `data/prices/PriceHistoryDatabase.kt`: the cache database and its DAO (version 2, destructive).
- `data/prices/PriceHistory.kt`: keeping the histories (`stockUpdate`, `fundUpdate`, `retain`) and
  reading
  the scores (`scoresFor`, memoised per write and per day).
- `data/prices/MfApi.kt`, `Yahoo.kt` (`ChartSpan`, `Chart`, `parseChart`, `closedBars`).
- `data/prices/PriceRefresher.kt`: calls the above in the pass it already makes; `PriceUpdates.kt`
  runs it
  for the hub and the lists and holds the progress.
- `ui/investments/HoldingListRows.kt`: `HoldingMetric`, the rows, score cells with the floating
  note, the
  column picker, the line under the list. `HoldingsScreens.kt`: the pinned control row, the menu
  item,
  `HoldingSort` with Realised, Total P/L and the three scores.
- `AppPreferences`: the chosen columns per list, beside the sort and grouping already kept.
- Help text, `ChangeLog.tex`, version 5.2.0 (149).

## Tests

- `PricePosition`: population SD, unclamped %B, zero-width bands, the latest excluded from both
  reference sets, midpoint ties, the five-year and 52-week edges, the one-year rule and its "since"
  date, short history, stale data.
- Parsers: an mfapi response and a Yahoo history response with a split event and null closes.
- `PriceHistory` and `PriceRefresher` with a fake HTTP client: backfill, daily append, weekday gap,
  AMFI
  mismatch guard, split detection by event and by overlap, the unfinished-session bar left out, the
  quote standing in for a missing close, a listing without a past borrowing another's, the weekly
  second look, progress, and the histories of sold holdings dropped.

## Not in 5.2.0

- A card on the holding's screen and anything in the Investment summary.
- Scores for securities that are not held.
- Excel export of the scores.
