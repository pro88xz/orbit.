package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromoteFormTest {
    @Test
    fun priceAddsBudgetAndTakesTheBalance() {
        val sub = PromoteForm.subtotal(9.0, 1)
        assertEquals(9.0, sub, 0.0)
        assertEquals(0.01, PromoteForm.deduction(sub), 0.0)
        assertEquals(8.99, PromoteForm.total(sub), 0.0)
        assertEquals(36.0, PromoteForm.subtotal(12.0, 3), 0.0)
    }

    @Test
    fun payStaysOffUntilTheFormIsFilled() {
        assertFalse(PromoteForm.valid(true, 0, PromoteDest.Profile, "", false, listOf("18–24"), ""))
        assertFalse(PromoteForm.valid(false, 1, PromoteDest.Profile, "", false, listOf("18–24"), ""))
        assertFalse(PromoteForm.valid(true, 1, PromoteDest.Custom, "notaurl", false, listOf("18–24"), ""))
        assertFalse(PromoteForm.valid(true, 1, PromoteDest.Bio, "", false, listOf("18–24"), ""))
        assertFalse(PromoteForm.valid(true, 1, PromoteDest.Profile, "", true, emptyList(), ""))
        assertTrue(PromoteForm.valid(true, 1, PromoteDest.Profile, "", false, listOf("18–24"), ""))
        assertTrue(PromoteForm.valid(true, 2, PromoteDest.Custom, "https://example.com", false, listOf("18–24"), ""))
        assertTrue(PromoteForm.validUrl("https://play.google.com/store/apps/details?id=com.devbangs.orbit"))
        assertFalse(PromoteForm.validUrl("example.com"))
    }

    @Test
    fun estimatesFollowTheGoalAndTheBudget() {
        assertEquals("245 – 1,225", PromoteForm.estimate(PromoteGoal.Sales, 9.0, false))
        assertEquals("1,836 – 3,060", PromoteForm.estimate(PromoteGoal.Account, 9.0, true))
        assertEquals("2,160 – 3,600", PromoteForm.estimate(PromoteGoal.Account, 9.0, false))
        assertTrue(PromoteForm.budgetDraftValid("9.00"))
        assertFalse(PromoteForm.budgetDraftValid("0.50"))
        assertEquals(7, PromoteForm.launchDays(14))
        assertEquals("4 creatives", PromoteForm.creativesWord(4))
    }
}
