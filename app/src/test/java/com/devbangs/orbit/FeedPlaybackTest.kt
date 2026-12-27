package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedPlaybackTest {
    @Test
    fun feedKeepsPlayingUnlessTheViewerPausedOrLeftTheApp() {
        assertTrue(feedShouldPlay(foreground = true, userPaused = false))
        assertFalse(feedShouldPlay(foreground = true, userPaused = true))
        assertFalse(feedShouldPlay(foreground = false, userPaused = false))
    }

    @Test
    fun deniedAudioFocusOrAPhoneCallFallsBackToMutedPlayback() {
        assertTrue(feedFocusAvailable(requestGranted = true, inCall = false))
        assertFalse(feedFocusAvailable(requestGranted = false, inCall = false))
        assertFalse(feedFocusAvailable(requestGranted = true, inCall = true))
        assertEquals(1f, feedPlaybackVolume(focusGranted = true, startMuted = false))
        assertEquals(0f, feedPlaybackVolume(focusGranted = false, startMuted = false))
        assertEquals(0f, feedPlaybackVolume(focusGranted = true, startMuted = true))
        assertEquals(0f, feedPlaybackVolume(focusGranted = true, startMuted = false, forceSilent = true))
    }
}
