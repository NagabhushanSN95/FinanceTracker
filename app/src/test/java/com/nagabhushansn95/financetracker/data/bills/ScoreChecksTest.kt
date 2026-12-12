package com.nagabhushansn95.financetracker.data.bills

import com.nagabhushansn95.financetracker.data.db.entity.BillSchedule
import com.nagabhushansn95.financetracker.data.db.entity.CreditAgency
import com.nagabhushansn95.financetracker.data.db.entity.CreditScore
import com.nagabhushansn95.financetracker.data.db.entity.ValidityUnit
import com.nagabhushansn95.financetracker.data.investments.AlertKind
import com.nagabhushansn95.financetracker.data.investments.Alerts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ScoreChecksTest {
    private val today = LocalDate.of(2026, 12, 7)
    private fun day(text: String) = LocalDate.parse(text)

    private fun agency(
        schedule: BillSchedule? = null,
        everyMonths: Int = 1,
        firstDue: LocalDate? = null,
        validity: Int? = null,
        unit: ValidityUnit = ValidityUnit.DAYS,
    ) = CreditAgency(
        id = 1, name = "CIBIL", displayOrder = 1, schedule = schedule, everyMonths = everyMonths,
        firstDue = firstDue, validity = validity, validityUnit = unit,
    )

    private fun next(agency: CreditAgency, vararg readings: String) =
        ScoreChecks.nextDue(agency, readings.map(::day), today)

    @Test
    fun anAgencyWithoutAReminderHasNothingDue() {
        assertNull(next(agency(), "2026-11-04"))
        assertEquals("No reminder", ScoreChecks.scheduleText(agency()))
    }

    @Test
    fun byValidityTheNextCheckFollowsTheLatestReading() {
        val thirtyDays = agency(BillSchedule.DURATION, validity = 30)
        assertEquals(day("2027-01-03"), next(thirtyDays, "2026-11-04", "2026-12-04"))
        // A late reading takes the next check with it; the order the readings come in does not matter.
        assertEquals(day("2027-01-19"), next(thirtyDays, "2026-12-20", "2026-11-04"))
        // Nothing recorded yet: due now.
        assertEquals(today, next(thirtyDays))
        assertEquals(
            day("2027-01-04"),
            next(
                agency(BillSchedule.DURATION, validity = 1, unit = ValidityUnit.MONTHS),
                "2026-12-04"
            )
        )
        assertEquals("30 days after each reading", ScoreChecks.scheduleText(thirtyDays))
    }

    @Test
    fun byTheCalendarAReadingSettlesTheCheckNearestToIt() {
        val monthly = agency(BillSchedule.CALENDAR, firstDue = day("2026-12-04"))
        // Nothing yet, or only readings that belong to the months before the first check: the first check stands.
        assertEquals(day("2026-12-04"), next(monthly))
        assertEquals(day("2026-12-04"), next(monthly, "2026-10-03", "2026-11-04"))
        // On the day, two days early, or a fortnight late: December is done, January is next.
        assertEquals(day("2027-01-04"), next(monthly, "2026-12-04"))
        assertEquals(day("2027-01-04"), next(monthly, "2026-12-02"))
        assertEquals(day("2027-01-04"), next(monthly, "2026-12-19"))
        // Nearer January's check than December's: it counts for January.
        assertEquals(day("2027-02-04"), next(monthly, "2026-12-20"))
        // Exactly between two checks (4 Feb and 4 Mar): the earlier one.
        assertEquals(day("2027-03-04"), next(monthly, "2027-02-18"))
        assertEquals("Monthly on the 4th", ScoreChecks.scheduleText(monthly))
    }

    @Test
    fun aQuarterlyCheckOnThe31stFallsOnShorterMonthsEnds() {
        val quarterly = agency(BillSchedule.CALENDAR, everyMonths = 3, firstDue = day("2027-01-31"))
        assertEquals(day("2027-04-30"), next(quarterly, "2027-02-02"))
        assertEquals(day("2027-07-31"), next(quarterly, "2027-04-28"))
        assertEquals("Every 3 months on the 31st", ScoreChecks.scheduleText(quarterly))
    }

    @Test
    fun homeAlertsFromTheDayTheCheckIsDue() {
        val cibil = agency(BillSchedule.DURATION, validity = 30)
        val experian = cibil.copy(
            id = 2,
            name = "Experian",
            schedule = BillSchedule.CALENDAR,
            firstDue = day("2026-12-08")
        )
        val silent = cibil.copy(id = 3, name = "CRIF", schedule = null)
        val fresh = cibil.copy(id = 4, name = "Equifax")
        val scores = listOf(
            CreditScore(id = 1, agencyId = 1, date = day("2026-10-05"), score = 771),
            CreditScore(
                id = 2,
                agencyId = 1,
                date = day("2026-11-04"),
                score = 780
            ),   // due 4 Dec: three days ago
            CreditScore(id = 3, agencyId = 3, date = day("2026-01-01"), score = 700),
        )
        val alerts = Alerts.forScores(listOf(cibil, experian, silent, fresh), scores, today)
        // Experian is due tomorrow: no run-up, so not yet. CRIF has no reminder.
        assertEquals(listOf("CIBIL credit score", "Equifax credit score"), alerts.map { it.title })
        val first = alerts[0]
        assertEquals(AlertKind.SCORE_CHECK_DUE, first.kind)
        assertEquals("Check overdue by 3 days · last 780 on 4 Nov 2026", first.detail)
        assertEquals(day("2026-12-04"), first.date)
        assertEquals(-3L, first.daysLeft)
        assertEquals(1L, first.agencyId)
        assertEquals("Check due today · no reading yet", alerts[1].detail)
        // The day Experian's check arrives it lists; a reading on that day clears it.
        val tomorrow = today.plusDays(1)
        assertTrue(
            Alerts.forScores(listOf(experian), scores, tomorrow)
                .single().detail.startsWith("Check due today")
        )
        val read = scores + CreditScore(id = 4, agencyId = 2, date = tomorrow, score = 765)
        assertTrue(Alerts.forScores(listOf(experian), read, tomorrow).isEmpty())
    }
}
