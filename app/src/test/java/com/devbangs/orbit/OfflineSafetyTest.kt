package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineSafetyTest {
    private fun source(name: String): String =
        listOf("src/main/java/com/devbangs/orbit/$name", "app/src/main/java/com/devbangs/orbit/$name")
            .map { java.io.File(it) }.first { it.isFile }.readText()

    @Test
    fun aWifiSignInPageCountsAsOffline() {
        assertEquals(0 to "", Session.normalizeResponse(200, "\n<!DOCTYPE html><html>Log in to Wi-Fi</html>"))
        assertEquals(200 to "[]", Session.normalizeResponse(200, "[]"))
        assertEquals(204 to "", Session.normalizeResponse(204, ""))
        assertEquals(502 to "<html>", Session.normalizeResponse(502, "<html>"))
    }

    /** Session.ensure can reach the network. On the main thread that crashed the profile when offline. */
    @Test
    fun profileScreenNeverRefreshesTheSessionItself() {
        assertFalse(source("Profile.kt").lines().filterNot { it.trim().startsWith("//") }.any { "Session.ensure" in it || "Session.refresh" in it })
        assertTrue(source("ProfileData.kt").substringAfter("fun fetchMineOrPublic").substringBefore("\n    }").contains("Dispatchers.IO"))
    }

    /** An unread list used to look like "follows nobody", and the sync then unfollowed everyone on the server. */
    @Test
    fun nothingIsUnfollowedBeforeTheListHasLoaded() {
        val main = source("MainActivity.kt")
        val sync = main.substringAfter("snapshotFlow { state.following.toSet() to state.followingReady }").substringBefore("setFollow")
        assertTrue(sync.contains("if (!ready"))
        assertTrue(source("SupabaseApi.kt").substringAfter("fun remoteFollowing").substringBefore("suspend fun").contains("return@withContext null"))
        assertFalse(source("Friends.kt").substringAfter("fun FollowingListScreen").contains("getOrDefault(emptyList())"))
    }
}
