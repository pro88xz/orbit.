package com.devbangs.orbit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
