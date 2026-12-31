package com.nagabhushansn95.financetracker.ui.summary

import com.nagabhushansn95.financetracker.data.db.entity.Account
import com.nagabhushansn95.financetracker.data.db.entity.AccountType
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class SummarySectionsTest {
    private val now = LocalDateTime.of(2026, 12, 16, 10, 0)
    private fun account(
        id: Long,
        type: AccountType,
        balance: Double,
        currency: String = "INR",
        order: Int = id.toInt()
    ) =
        Account(
            id,
            "A$id",
            type,
            currency,
            balance,
            displayOrder = order,
            createdTime = now,
            modifiedTime = now
        )

    private val accounts = listOf(
        account(1, AccountType.WALLET, 500.0),
        account(2, AccountType.BANK, 10_000.0),
        account(3, AccountType.DEMAT, 2_000.0),
        account(4, AccountType.BANK, 4_000.0),
        account(5, AccountType.CREDIT_CARD, -1_500.0),
        account(6, AccountType.DEMAT, 100.0, "USD"),
        account(7, AccountType.BANK, 50.0, "USD"),
        account(8, AccountType.PROVIDENT_FUND, 9_999.0),
    )

    @Test
    fun dematAccountsSitInASectionOfTheirOwnAfterTheCards() {
        val sections = SummaryViewModel.sectionsOf(accounts)
        assertEquals(
            listOf(
                AccountType.WALLET,
                AccountType.BANK,
                AccountType.CREDIT_CARD,
                AccountType.DEMAT
            ),
            sections.map { it.type },
        )
        assertEquals(listOf(2L, 4L, 7L), sections[1].accounts.map { it.id })
        assertEquals(listOf(3L, 6L), sections[3].accounts.map { it.id })
    }

    @Test
    fun dematTotalAddsForeignMoneyAtTheLatestRateAndStaysOutOfCash() {
        val sections = SummaryViewModel.sectionsOf(accounts, fxToInr = mapOf("USD" to 90.0))
        val demat = sections.single { it.type == AccountType.DEMAT }
        assertEquals(11_000.0, demat.totalInr, 1e-9)
        assertEquals(mapOf(6L to 9_000.0), demat.rupees)
        // A foreign bank account is listed but not summed, as before.
        val banks = sections.single { it.type == AccountType.BANK }
        assertEquals(14_000.0, banks.totalInr, 1e-9)
        assertEquals(emptyMap<Long, Double>(), banks.rupees)
        // Wallets + banks - cards.
        assertEquals(13_000.0, SummaryViewModel.cashOf(sections), 1e-9)
    }

    @Test
    fun aForeignDematAccountWithNoRateIsLeftOutOfTheTotal() {
        val demat = SummaryViewModel.sectionsOf(accounts).single { it.type == AccountType.DEMAT }
        assertEquals(2_000.0, demat.totalInr, 1e-9)
        assertEquals(emptyMap<Long, Double>(), demat.rupees)
    }
}
