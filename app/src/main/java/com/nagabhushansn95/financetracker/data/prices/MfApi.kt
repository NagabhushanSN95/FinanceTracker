package com.nagabhushansn95.financetracker.data.prices

import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * mfapi.in: an unofficial mirror of the NAVs AMFI publishes, with the history AMFI's daily file lacks. It is keyed
 * by the AMFI scheme code, so a history is always that exact scheme and plan. Used for the one-time backfill of a
 * fund's NAV history and to fill days the app missed; the daily NAV itself keeps coming from AMFI.
 */
class MfApi(private val http: HttpClient) {
    /** The published NAVs of scheme [code] from [from] to [to], oldest first. */
    suspend fun history(code: String, from: LocalDate, to: LocalDate): List<PricePoint> =
        parse(http.get(url(code, from, to)), code)

    companion object {
        private val DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy")

        fun url(code: String, from: LocalDate, to: LocalDate) =
            "https://api.mfapi.in/mf/$code?startDate=$from&endDate=$to"

        /** Throws when the answer is for another scheme; days without a positive NAV are left out. */
        fun parse(json: String, code: String): List<PricePoint> {
            val root = JSONObject(json)
            val answered = root.optJSONObject("meta")?.opt("scheme_code")?.toString()
            if (!answered.isNullOrEmpty() && answered != code)
                throw IllegalStateException("Asked for scheme $code, got $answered")
            val data = root.optJSONArray("data") ?: return emptyList()
            val points = ArrayList<PricePoint>(data.length())
            for (i in 0 until data.length()) {
                val row = data.optJSONObject(i) ?: continue
                val date = runCatching { LocalDate.parse(row.optString("date"), DATE) }.getOrNull()
                    ?: continue
                val nav = row.optString("nav").toDoubleOrNull() ?: continue
                if (nav > 0) points += PricePoint(date, nav)
            }
            return points.associateBy { it.date }.values.sortedBy { it.date }
        }
    }
}
