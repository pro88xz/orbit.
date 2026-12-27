package com.devbangs.orbit

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthValidationTest {
    @Test
    fun validSignInHasNoFieldErrors() {
        val errors = AuthValidation.validate(false, "maya@orbit.app", "secret1", "")
        assertFalse(errors.any)
        assertNull(errors.email)
        assertNull(errors.password)
    }

    @Test
    fun createAccountRequiresAUsernameAndKeepsOtherFieldsIndependent() {
        val errors = AuthValidation.validate(true, "maya@orbit.app", "secret1", "x")
        assertNotNull(errors.username)
        assertNull(errors.email)
        assertNull(errors.password)
    }

    @Test
    fun shortPasswordAndBadEmailAreReportedSeparately() {
        val errors = AuthValidation.validate(false, "not-an-email", "123", "")
        assertNotNull(errors.email)
        assertNotNull(errors.password)
        assertTrue(errors.any)
    }
}
