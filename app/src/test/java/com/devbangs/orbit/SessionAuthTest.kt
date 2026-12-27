package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SessionAuthTest {
    private fun jwt(expSeconds: Long, role: String = "authenticated"): String {
        val header = b64("""{"alg":"none","typ":"JWT"}""")
        val payload = b64("""{"exp":$expSeconds,"role":"$role","sub":"user-1"}""")
        return "$header.$payload.sig"
    }

    private fun b64(raw: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray())

    @Test
    fun bearerHeaderUsesTheAccessToken() {
        assertEquals("Bearer abc.def.ghi", Session.bearer("abc.def.ghi"))
        assertNull(Session.bearer(null))
        assertNull(Session.bearer(""))
        assertNull(Session.bearer("   "))
    }

    @Test
    fun jwtExpiryIsReadFromTheAccessToken() {
        val exp = 1_800_000_000L
        assertEquals(exp * 1000L, Session.jwtExpiryMs(jwt(exp)))
        assertNull(Session.jwtExpiryMs("not-a-jwt"))
    }

    @Test
    fun expiredAndNearExpiryTokensNeedARefresh() {
        val now = 1_700_000_000_000L
        val fresh = jwt((now / 1000L) + 3600L)
        val near = jwt((now / 1000L) + 30L)
        val expired = jwt((now / 1000L) - 5L)
        assertFalse(Session.needsRefresh(fresh, nowMs = now))
        assertTrue(Session.needsRefresh(near, nowMs = now))
        assertTrue(Session.needsRefresh(expired, nowMs = now))
        assertTrue(Session.needsRefresh(null, nowMs = now))
        assertFalse(Session.needsRefresh("opaque-token", nowMs = now))
    }

    @Test
    fun authFailuresIncludeHttpAndPermissionDenied() {
        assertTrue(Session.authFailure(401, ""))
        assertTrue(Session.authFailure(403, "Forbidden"))
        assertTrue(Session.authFailure(400, """{"message":"permission denied for function set_username"}"""))
        assertTrue(Session.authFailure(400, "JWT expired"))
        assertFalse(Session.authFailure(409, "That username is taken."))
        assertFalse(Session.authFailure(200, "ok"))
    }

    @Test
    fun storagePathsMatchTheAuthenticatedRlsFolders() {
        val uid = "11111111-2222-3333-4444-555555555555"
        assertEquals("profiles/$uid/avatar.jpg", Session.profileStoragePath(uid, "avatar"))
        assertEquals("profiles/$uid/cover.jpg", Session.profileStoragePath(uid, "cover"))
        assertEquals("uploads/$uid/clip.mp4", Session.videoStoragePath(uid, "clip.mp4"))
        assertEquals("$uid/icon.png", Session.iconStoragePath(uid, "icon.png"))
    }
}
