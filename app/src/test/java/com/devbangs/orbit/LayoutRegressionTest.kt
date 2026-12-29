package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LayoutRegressionTest {
    private fun source(name: String): String {
        val candidates = listOf(
            File("src/main/java/com/devbangs/orbit/$name"),
            File("app/src/main/java/com/devbangs/orbit/$name")
        )
        return candidates.first { it.isFile }.readText()
    }

    @Test
    fun bottomBarPinsHeightAndCreateItemDoesNotFillMax() {
        val main = source("MainActivity.kt")
        assertTrue(main.contains("height(OrbitNav.BAR_CONTENT_DP.dp)"))
        val create = main.substringAfter("internal fun CreateNavItem(").substringBefore("\n}")
        assertFalse("CreateNavItem must wrap its ring so the bar cannot expand", create.contains("fillMaxHeight"))
        assertTrue(create.contains("Canvas("))
        assertTrue(create.contains("orbitCreateButtonSpec"))
        assertTrue(create.contains("OrbitTheme.colors.isDark"))
        assertTrue(create.contains("orbitCreateSatelliteOffset"))
        assertTrue(create.contains("orbitCreateLightRingRadius"))
        assertTrue(create.contains("OrbitNav.CREATE_CONTENT_DESCRIPTION"))
        val darkCreate = create.substringAfter("if (spec.dark)").substringBefore("} else {")
        assertTrue(darkCreate.contains("drawCircle(color = spec.ring, radius = ringRadius, style = Stroke(width = stroke))"))
        assertTrue(darkCreate.contains("drawCircle(color = spec.disc ?: OrbitBone, radius = discRadius)"))
        assertTrue(darkCreate.contains("color = spec.plus"))
        assertTrue(darkCreate.contains("color = spec.halo"))
        assertTrue(darkCreate.contains("color = spec.satellite"))
        assertTrue(darkCreate.contains("(OrbitNav.CREATE_RING_DP.dp.toPx() - stroke) / 2f"))
        val lightCreate = create.substringAfter("} else {")
        assertTrue(lightCreate.contains("drawCircle(color = spec.badge ?: OrbitVoid, radius = badgeRadius)"))
        assertTrue(lightCreate.contains("drawCircle(color = spec.ring, radius = ringRadius, style = Stroke(width = stroke))"))
        assertTrue(lightCreate.contains("color = spec.plus"))
        assertTrue(lightCreate.contains("color = spec.halo"))
        assertTrue(lightCreate.contains("color = spec.satellite"))
        val darkSpec = orbitCreateButtonSpec(dark = true)
        assertEquals(OrbitSignal, darkSpec.ring)
        assertEquals(OrbitBone, darkSpec.disc)
        assertEquals(OrbitVoid, darkSpec.plus)
        assertEquals(OrbitVoid, darkSpec.halo)
        assertEquals(OrbitSignal, darkSpec.satellite)
        val lightSpec = orbitCreateButtonSpec(dark = false)
        assertEquals(OrbitVoid, lightSpec.badge)
        assertEquals(OrbitVoid, lightSpec.halo)
        assertEquals(OrbitSignal, lightSpec.ring)
        assertEquals(OrbitSignal, lightSpec.satellite)
        assertEquals(OrbitBone, lightSpec.plus)
        assertEqualsBarHeight()
    }

    @Test
    fun feedLikeAndSaveUseBrandActiveTints() {
        val main = source("MainActivity.kt")
        assertTrue(main.contains("internal val LikeFill = OrbitHeartRed"))
        assertTrue(main.contains("activeTint = orbitLikeIconTint(true)"))
        assertTrue(main.contains("activeTint = orbitSaveIconTint(true)"))
        assertTrue(main.contains("tint = LikeFill"))
        val action = main.substringAfter("private fun ActionRow(").substringBefore("private fun DockAction")
        assertTrue(action.contains("tint = White"))
        assertTrue(action.contains("Ph.HeartFill"))
        assertTrue(action.contains("Ph.BookmarkSimpleFill"))
    }

    private fun assertEqualsBarHeight() {
        org.junit.Assert.assertEquals(58, OrbitNav.BAR_CONTENT_DP)
    }

    @Test
    fun followingListDoesNotRepeatRootStatusBarPadding() {
        val friends = source("Friends.kt")
        val screen = friends.substringAfter("internal fun FollowingListScreen").substringBefore("internal fun")
        assertFalse(screen.contains("statusBarsPadding()"))
    }

    @Test
    fun nearbySheetScrollsAndPadsTheKeyboard() {
        val nearby = source("Nearby.kt")
        val sheet = nearby.substringAfter("internal fun NearbyControlsSheet").substringBefore("internal fun NearbyGate")
        assertTrue(sheet.contains("imePadding()"))
        assertTrue(sheet.contains("verticalScroll("))
    }

    @Test
    fun commentsFromProfilePlayerDoNotDoublePadInsets() {
        // Comments lie over the screen, so they alone keep clear of the keyboard and the gesture bar, and only once.
        val sheet = source("Comments.kt").substringAfter("internal fun CommentsSheet(")
        assertEquals(1, Regex("WindowInsets\\.ime\\b").findAll(sheet).count())
        assertTrue(sheet.contains("WindowInsets.navigationBars.union(WindowInsets.ime)"))
        assertFalse(sheet.contains("imePadding()"))
        assertFalse("nothing under them may change size when they open", source("MainActivity.kt").contains("commentsFor == null)"))
    }

    @Test
    fun cameraControlsDoNotRepeatNavigationBarPadding() {
        val create = source("CreateFlow.kt")
        val camera = create.substringAfter("private fun CameraCapture").substringAfter("Alignment.BottomCenter")
        assertFalse(camera.substringBefore("captureModes.forEachIndexed").contains("navigationBarsPadding()"))
    }

    @Test
    fun draftsAndUsernameStayReachable() {
        val drafts = source("Drafts.kt").substringAfter("internal fun DraftsPage")
        assertTrue(drafts.contains("LazyColumn"))
        assertTrue(source("CreateFlow.kt").contains("state.draftsOpen = true"))
        val username = source("Username.kt")
        assertTrue(username.contains("verticalScroll("))
    }

    @Test
    fun buttonsShortenTheirWordsAndChatHidesTheBottomBar() {
        val button = source("Components.kt").substringAfter("internal fun OrbitButton(").substringBefore("internal enum class DiscStyle")
        assertTrue(button.contains("TextOverflow.Ellipsis"))
        assertTrue(source("Shell.kt").contains("!(inboxChatOpen && index == 2)"))
        val inbox = source("Inbox.kt")
        val chat = inbox.substringAfter("private fun ChatThread").substringBefore("internal fun shortTime")
        assertFalse(chat.contains("imePadding()"))
        val nav = source("MainActivity.kt").substringAfter("internal fun NavItem(").substringBefore("internal fun CreateNavItem")
        assertTrue(nav.contains("BadgedBox"))
        assertFalse(nav.contains("offset(x = 9.dp, y = (-5).dp)"))
    }

    @Test
    fun createLiveOpensDiscoveryHubBeforeStudio() {
        val create = source("CreateFlow.kt")
        val open = create.substringAfter("internal fun openCreateLive").substringBefore("internal fun CreateFlow")
        assertTrue(open.contains("state.createOpen = false"))
        assertTrue(open.contains("state.liveDiscoveryOpen = true"))
        assertFalse(create.contains("state.createTab == TAB_LIVE -> LiveStudioScreen"))
        val main = source("MainActivity.kt")
        assertTrue(main.contains("onGoLive = { state.liveDiscoveryOpen = false; state.liveStudioOpen = true }"))
    }

    @Test
    fun liveHostKeepsCameraPreviewUntilTrackExists() {
        val room = source("LiveRoomScreen.kt")
        assertTrue(room.contains("engine.applyHostMedia"))
        assertFalse(room.contains("engine.setCamera(ui.cameraOn)"))
        assertTrue(room.contains("local && ui.cameraOn && track != null && !engineState.localPreview"))
        assertTrue(room.contains("LiveCameraPreview"))
        val engine = source("LiveEngine.kt")
        assertFalse(engine.contains("localPreview = false, error = null"))
        assertFalse(engine.contains("VOICE_COMMUNICATION"))
        assertTrue(engine.contains("MediaRecorder.AudioSource.MIC"))
        assertTrue(engine.contains("AudioType.MediaAudioType()"))
        assertFalse(engine.contains("restartTrack"))
        val rules = java.io.File("proguard-rules.pro").takeIf { it.isFile }
            ?: java.io.File("app/proguard-rules.pro")
        val text = rules.readText()
        assertTrue(text.contains("livekit.org.webrtc.**"))
        assertTrue(text.contains("com.google.protobuf.GeneratedMessageLite { <fields>; }"))
        assertFalse("a blanket keep turns shrinking off for the whole library", text.contains("-keep class io.livekit.**"))
    }

    @Test
    fun profileHeadHasACoverAddPeopleAndShare() {
        val profile = source("Profile.kt")
        val page = profile.substringAfter("internal fun ProfileScreen").substringBefore("if (state.editingProfile) {")
        assertTrue("a new profile is offered one", page.contains("SetupStep(\"Add a cover\"") && page.contains("{ pick(\"cover\") }"))
        assertFalse("and changing it is for Edit profile, not a button on top", page.contains("Change cover"))
        assertTrue(page.contains("\"Add people\""))
        assertTrue(page.contains("state.searchOpen = true"))
        assertTrue(page.contains("\"Share profile\"") && page.contains("\"Edit profile\""))
        assertTrue("publishing is the empty place in your own orbit", page.contains("onNew = { state.createOpen = true }"))
        assertFalse("and never a button beside Edit and Share", page.contains("\"Publish\""))
        assertTrue("one head for everybody", source("PublicProfile.kt").contains("ProfileHead(") && page.contains("ProfileHead("))
        assertTrue("other people see it too", source("PublicProfile.kt").contains("cover_url"))
        val edit = profile.substringAfter("if (state.editingProfile) {")
        assertTrue(edit.contains("pick(\"cover\")") && edit.contains("Visible to everyone."))
    }

    @Test
    fun authenticatedWritesRefreshAndRetryOnce() {
        val session = source("Session.kt")
        assertTrue(session.contains("fun ensure("))
        assertTrue(session.contains("fun authedCall("))
        assertTrue(session.contains("grant_type=refresh_token"))
        assertTrue(session.contains("Authorization"))
        assertTrue(session.contains("Bearer"))
        val api = source("SupabaseApi.kt")
        val rpc = api.substringAfter("private fun rpc(").substringBefore("fun compact")
        assertTrue(rpc.contains("Session.ensure(c)"))
        assertTrue(rpc.contains("Session.authFailure"))
        assertTrue(rpc.contains("Session.refresh(c, force = true)"))
        assertTrue(api.contains("Session.videoStoragePath"))
        val profile = source("ProfileData.kt")
        assertTrue(profile.contains("Session.profileStoragePath"))
        assertTrue(profile.contains("Session.authedCall"))
        val username = source("Username.kt")
        assertTrue(username.contains("Session.authedCall"))
        assertFalse(username.contains("Session.access(c)"))
    }

    @Test
    fun liveStageDropsHostBadgeOnSingleSeat() {
        val overlays = source("LiveOverlays.kt")
        val grid = source("LiveStage.kt").substringAfter("internal fun LiveStage(")
        assertTrue(grid.contains("if (seats.size > 1)"))
        assertFalse(grid.contains("if (seat.host) \"HOST\""))
        assertTrue(overlays.contains("LiveDetailsSheet"))
        assertTrue(overlays.contains("if (isHost) \"End live\" else \"Leave\""))
    }
}
