package com.orbit.social

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePreviewStateTest {
    @Test
    fun normalizeLiveKitUrlConvertsSchemesHostsAndWhitespace() {
        assertEquals("wss://my-app.livekit.cloud", LiveLogic.normalizeLiveKitUrl("https://my-app.livekit.cloud"))
        assertEquals("ws://my-app.livekit.cloud", LiveLogic.normalizeLiveKitUrl("http://my-app.livekit.cloud"))
        assertEquals("wss://my-app.livekit.cloud", LiveLogic.normalizeLiveKitUrl("wss://my-app.livekit.cloud"))
        assertEquals("wss://my-app.livekit.cloud", LiveLogic.normalizeLiveKitUrl("https://my-app.livekit.cloud/"))
        assertEquals("wss://my-app.livekit.cloud", LiveLogic.normalizeLiveKitUrl("my-app.livekit.cloud"))
        assertEquals("wss://my-app.livekit.cloud", LiveLogic.normalizeLiveKitUrl("  https://my-app.livekit.cloud/  "))
        assertEquals("wss://my-app.livekit.cloud", LiveLogic.normalizeLiveKitUrl("  my-app.livekit.cloud  "))
        assertEquals("", LiveLogic.normalizeLiveKitUrl("   "))
        assertEquals("", LiveLogic.normalizeLiveKitUrl(null))
    }

    @Test
    fun keysMissingOnlyWhenTokenIsNotConfigured() {
        assertTrue(LiveLogic.keysMissing(null))
        assertTrue(
            LiveLogic.keysMissing(
                LiveToken(false, "wss://live.example", "jwt", "orbit-1", LiveRole.Host, listOf("LIVEKIT_URL"))
            )
        )
        assertFalse(
            LiveLogic.keysMissing(
                LiveToken(true, "https://live.example", "jwt", "orbit-1", LiveRole.Host, emptyList())
            )
        )
    }

    @Test
    fun bannerHidesWhileConnectingAndWhenLiveVideoIsUp() {
        assertEquals(
            LivePreviewBannerKind.Hidden,
            LiveLogic.previewBannerKind(
                keysConfigured = true,
                link = LiveLinkState.Connecting,
                localPreview = false,
                localVideoPresent = false,
                error = null,
                dismissed = false
            )
        )
        assertEquals(
            LivePreviewBannerKind.Hidden,
            LiveLogic.previewBannerKind(
                keysConfigured = true,
                link = LiveLinkState.Connected,
                localPreview = false,
                localVideoPresent = true,
                error = null,
                dismissed = false
            )
        )
        assertFalse(LiveLogic.localPreviewWhileConnecting())
    }

    @Test
    fun bannerShowsKeysMissingOnlyWhenLiveKitIsNotConfigured() {
        val kind = LiveLogic.previewBannerKind(
            keysConfigured = false,
            link = LiveLinkState.LocalPreview,
            localPreview = true,
            localVideoPresent = false,
            error = null,
            dismissed = false
        )
        assertEquals(LivePreviewBannerKind.KeysMissing, kind)
        assertEquals(
            "Local preview mode — add LiveKit keys in Supabase to stream globally",
            LiveLogic.previewBannerMessage(kind, null)
        )
    }

    @Test
    fun bannerShowsConnectionErrorWhenKeysExistButLiveKitFails() {
        val kind = LiveLogic.previewBannerKind(
            keysConfigured = true,
            link = LiveLinkState.LocalPreview,
            localPreview = true,
            localVideoPresent = false,
            error = "websocket closed",
            dismissed = false
        )
        assertEquals(LivePreviewBannerKind.ConnectionError, kind)
        val message = LiveLogic.previewBannerMessage(kind, "websocket closed")
        assertEquals("Couldn't connect to LiveKit — websocket closed", message)
        assertFalse(message!!.contains("add LiveKit keys"))
    }

    @Test
    fun configuredCameraFailureNeverUsesTheKeysMissingCopy() {
        val kind = LiveLogic.previewBannerKind(
            keysConfigured = true,
            link = LiveLinkState.Connected,
            localPreview = true,
            localVideoPresent = false,
            error = "1080p camera left no local video track",
            dismissed = false
        )
        assertEquals(LivePreviewBannerKind.ConnectionError, kind)
        val message = LiveLogic.previewBannerMessage(kind, "1080p camera left no local video track")
        assertTrue(message!!.startsWith("Couldn't connect to LiveKit — "))
        assertFalse(message.contains("add LiveKit keys"))
    }

    @Test
    fun dismissedBannerStaysHidden() {
        assertEquals(
            LivePreviewBannerKind.Hidden,
            LiveLogic.previewBannerKind(
                keysConfigured = false,
                link = LiveLinkState.LocalPreview,
                localPreview = true,
                localVideoPresent = false,
                error = null,
                dismissed = true
            )
        )
        assertNull(LiveLogic.previewBannerMessage(LivePreviewBannerKind.Hidden, "ignored"))
    }

    @Test
    fun engineSyncCopiesLinkPreviewQualityAndError() {
        val next = LiveLogic.reduce(
            LiveRoomUi(),
            LiveRoomEvent.EngineSync(
                link = LiveLinkState.Connected,
                localPreview = false,
                quality = LiveQuality.Good,
                error = null,
                keysConfigured = true
            )
        )
        assertEquals(LiveLinkState.Connected, next.link)
        assertFalse(next.localPreview)
        assertEquals(LiveQuality.Good, next.quality)
        assertTrue(next.keysConfigured)
        assertNull(next.error)
    }
}
