package com.devbangs.orbit

import android.util.Log
import android.view.LayoutInflater
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A swipe in the feed builds one of these, so it holds the picture and nothing else. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class FeedViewOnDeviceTest {
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    @Test
    fun theFeedBuildsOnlyThePicture() {
        val tools = InstrumentationRegistry.getInstrumentation()
        tools.runOnMainSync {
            fun build() = LayoutInflater.from(tools.targetContext).inflate(R.layout.feed_player_view, null) as PlayerView
            // Both are built a few times first, because the first of anything is slow. Then the middle of nine counts.
            fun time(make: () -> View): Long { repeat(4) { make() }; return List(9) { System.nanoTime().let { t -> make(); (System.nanoTime() - t) / 1000 } }.sorted()[4] }
            val view = build()
            Log.i("FeedViewTest", "${all(view).size} views in ${time(::build)} us; the usual one has ${all(PlayerView(tools.targetContext)).size} in ${time { PlayerView(tools.targetContext) }} us")
            assertTrue("it still has its picture", view.videoSurfaceView is TextureView)
            assertTrue("no hidden buttons", all(view).none { it is PlayerControlView } && all(view).size <= 4)
        }
    }
}
