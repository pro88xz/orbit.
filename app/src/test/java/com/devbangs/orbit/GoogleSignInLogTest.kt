package com.devbangs.orbit

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class GoogleSignInLogTest {
    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun fingerprintsAreUppercaseAndColonSeparated() {
        val sha1 = GoogleSignInLog.fingerprint("orbit".toByteArray(), "SHA-1")
        val sha256 = GoogleSignInLog.fingerprint("orbit".toByteArray(), "SHA-256")
        assertTrue(sha1.matches(Regex("([0-9A-F]{2}:){19}[0-9A-F]{2}")))
        assertTrue(sha256.matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
    }

    @Test
    fun aRealDismissStaysQuietAndASetupFailureDoesNot() {
        assertTrue(GoogleSignInLog.isUserCancel("[16] Cancelled by user."))
        assertTrue(GoogleSignInLog.isUserCancel("Activity is cancelled by the user."))
        assertTrue(GoogleSignInLog.isUserCancel(null))
        assertFalse(GoogleSignInLog.isUserCancel("[16] Account reauth failed."))
        assertFalse(GoogleSignInLog.isUserCancel("Developer console is not set up correctly."))
        assertTrue(GoogleSignInLog.looksLikeSetupFailure("[16] Account reauth failed."))
    }

    @Test
    fun tokensStayOutOfTheCopiedLog() {
        val redacted = GoogleSignInLog.redactSecrets(
            """{"access_token":"secret-access","refresh_token":"secret-refresh","id_token":"secret-id","token_type":"bearer"}"""
        )
        assertFalse("secret-access" in redacted)
        assertFalse("secret-refresh" in redacted)
        assertFalse("secret-id" in redacted)
        assertTrue("[redacted]" in redacted)
        assertTrue("bearer" in redacted)
    }

    @Test
    fun lastAttemptsAreKeptAndReadable() {
        app.getSharedPreferences("orbit_google_log", Context.MODE_PRIVATE).edit().clear().commit()
        repeat(10) { GoogleSignInLog.remember(app, "attempt $it") }
        val text = GoogleSignInLog.text(app)
        assertFalse("attempt 0" in text)
        assertFalse("attempt 1" in text)
        assertTrue("attempt 2" in text)
        assertTrue("attempt 9" in text)
        assertEquals(8, text.split("\n\n").size)
    }

    @Test
    fun googleSignInRecordsEachStepAndThePlaySigningCertificates() {
        val auth = listOf("src/main/java/com/devbangs/orbit/Auth.kt", "app/src/main/java/com/devbangs/orbit/Auth.kt")
            .map(::File).first { it.isFile }.readText()
        val log = listOf("src/main/java/com/devbangs/orbit/GoogleSignInLog.kt", "app/src/main/java/com/devbangs/orbit/GoogleSignInLog.kt")
            .map(::File).first { it.isFile }.readText()
        val sheet = listOf("src/main/java/com/devbangs/orbit/LoginSheet.kt", "app/src/main/java/com/devbangs/orbit/LoginSheet.kt")
            .map(::File).first { it.isFile }.readText()
        assertTrue(auth.contains("GoogleSignInLog.begin"))
        assertTrue(auth.contains("request built"))
        assertTrue(auth.contains("credential type received"))
        assertTrue(auth.contains("token parse"))
        assertTrue(auth.contains("Supabase HTTP"))
        assertTrue(auth.contains("isUserCancel"))
        assertTrue(log.contains("GET_SIGNING_CERTIFICATES"))
        assertTrue(log.contains("signingCertificateHistory"))
        assertTrue(log.contains("GOOGLE_CLIENT_ID"))
        assertTrue(log.contains("Show details"))
        assertTrue(auth.contains("Show details") || auth.contains("GoogleSignInDetailsLink"))
        assertTrue(sheet.contains("GoogleSignInDetailsLink"))
        assertTrue(sheet.contains("GoogleSignInLogSheet"))
    }
}
