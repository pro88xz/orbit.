package com.devbangs.orbit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AuthWordsTest {
    /** Exactly what the live service answers, for an email that has an account and for a wrong password. */
    @Test
    fun theServiceIsPutIntoPlainWords() {
        assertEquals(AuthWords.TAKEN, AuthWords.refusal(JSONObject("""{"code":422,"error_code":"user_already_exists","msg":"User already registered"}""")))
        assertTrue("don't match" in AuthWords.refusal(JSONObject("""{"code":400,"error_code":"invalid_credentials","msg":"Invalid login credentials"}""")))
        assertTrue("Wait a few minutes" in AuthWords.refusal(JSONObject("""{"code":429,"error_code":"over_request_rate_limit","msg":"Request rate limit reached"}""")))
        assertTrue("username" in AuthWords.refusal(JSONObject("""{"code":500,"error_code":"unexpected_failure","msg":"Database error saving new user"}""")))
        assertEquals("That didn't work. Try again.", AuthWords.refusal(JSONObject("""{"msg":"pq: something odd"}"""))); assertEquals("That didn't work. Try again.", AuthWords.refusal(JSONObject()))
    }

    /** With confirming switched on, a taken email looks like a new account that only needs a click. No email ever comes. */
    @Test
    fun aTakenEmailIsNotToldToWaitForAnEmail() {
        assertEquals(AuthWords.TAKEN, AuthWords.notSignedIn(JSONObject("""{"id":"x","email":"a@b.c","identities":[]}""")))
        assertEquals(AuthWords.CONFIRM, AuthWords.notSignedIn(JSONObject("""{"id":"x","email":"a@b.c","identities":[{"provider":"email"}]}""")))
        assertEquals(AuthWords.CONFIRM, AuthWords.notSignedIn(JSONObject("""{"id":"x"}""")))
    }

    @Test
    fun aCodeIsReadHoweverItIsTyped() {
        assertEquals("482913", codeDigits(" 482 913 ")); assertEquals("482913", codeDigits("4829-13-77")); assertEquals("", codeDigits("abc"))
        assertTrue("ask for a new one" in AuthWords.refusal(JSONObject("""{"code":403,"error_code":"otp_expired","msg":"Token has expired or is invalid"}""")))
        assertEquals(null, AuthWords.problem(200 to "{}")); assertTrue("connection" in AuthWords.problem(0 to "")!!); assertEquals("That didn't work. Try again.", AuthWords.problem(500 to "<html>"))
    }

    /** What the app says about a code has to be what the service was told, and no email may carry a link again. */
    @Test
    fun theEmailsMatchTheApp() {
        fun file(path: String) = listOf(path, "../$path").map(::File).first { it.isFile }.readText()
        val apply = file("supabase/emails/apply.sh"); assertTrue("mailer_otp_length: $CODE_LENGTH, mailer_otp_exp: ${CODE_MINUTES * 60}" in apply)
        listOf("reset", "confirm").forEach { val mail = file("supabase/emails/$it.html"); assertTrue(it, "{{ .Token }}" in mail && "$CODE_MINUTES minutes" in mail); assertFalse(it, "http" in mail || "ConfirmationURL" in mail) }
    }
}
