package com.nagabhushansn95.financetracker.data.bills

import com.nagabhushansn95.financetracker.data.db.entity.BillSchedule
import com.nagabhushansn95.financetracker.data.db.entity.CreditAgency
import com.nagabhushansn95.financetracker.data.db.entity.CreditScore
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * When the next reading of a credit agency falls due. Nothing is stored for it: the date follows from the agency's
 * schedule and the readings recorded, so a new reading moves it on and deleting one brings it back.
 */
object ScoreChecks {
    const val DEFAULT_VALIDITY_DAYS = 30

    /** DURATION: how long a reading holds. */
    fun validityOf(agency: CreditAgency): Validity =
        Validity(agency.validity ?: DEFAULT_VALIDITY_DAYS, agency.validityUnit)

    /**
     * The date the next reading is due, or null when the agency has no reminder.
     *
     * By validity it is the latest reading plus the validity (30 days after 4 December is 3 January); with no reading
     * yet it is [today]. By the calendar the checks fall every [CreditAgency.everyMonths] months from
     * [CreditAgency.firstDue], and a reading settles the check nearest its date (the earlier one on a tie), so one
     * taken two days early or a week late still counts for that check. Readings nearer a date before the first
     * check settle nothing.
     */
    fun nextDue(agency: CreditAgency, readings: List<LocalDate>, today: LocalDate): LocalDate? =
        when (agency.schedule) {
            null -> null
            BillSchedule.DURATION ->
                readings.maxOrNull()?.let { validityOf(agency).endFrom(it).plusDays(1) } ?: today

            BillSchedule.CALENDAR -> {
                val first = agency.firstDue ?: today
                val every = agency.everyMonths.coerceAtLeast(1)
                val firstMonth = YearMonth.from(first)
                fun check(k: Int) =
                    Bills.clamp(firstMonth.plusMonths(k.toLong() * every), first.dayOfMonth)

                var settled = -1
                for (reading in readings) {
                    val around = Math.floorDiv(
                        ChronoUnit.MONTHS.between(firstMonth, YearMonth.from(reading)).toInt(),
                        every
                    )
                    val nearest = (around - 1..around + 1).minWith(
                        compareBy({ abs(ChronoUnit.DAYS.between(check(it), reading)) }, { it })
                    )
                    if (nearest > settled) settled = nearest
                }
                check(settled + 1)
            }
        }

    /** [nextDue] from the scores of every agency: only [agency]'s own count. */
    fun nextDueOf(agency: CreditAgency, scores: List<CreditScore>, today: LocalDate): LocalDate? =
        nextDue(agency, scores.filter { it.agencyId == agency.id }.map { it.date }, today)

    /** The reminder in words: "No reminder", "Monthly on the 4th", "Every 3 months on the 4th", "30 days after each reading". */
    fun scheduleText(agency: CreditAgency): String = when (agency.schedule) {
        null -> "No reminder"
        BillSchedule.DURATION -> "${validityOf(agency).label} after each reading"
        BillSchedule.CALENDAR -> {
            val day = agency.firstDue?.dayOfMonth?.let { " on the ${Bills.ordinal(it)}" } ?: ""
            when (agency.everyMonths) {
                1 -> "Monthly$day"
                12 -> "Yearly$day"
                else -> "Every ${agency.everyMonths} months$day"
            }
        }
    }
}
