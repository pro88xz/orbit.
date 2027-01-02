package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** People and videos that only exist in tests, so the screens have something to draw. */
internal object Sample {
    val people = listOf("kofi.films", "mariama", "lamin_s", "zainab.k", "tejan", "isha.b").mapIndexed { i, n -> SocialPerson("$i", n, n, "") }
    val posts = (0..11).map { i ->
        FeedPost(
            people[i % people.size].username, "", "", listOf("Sunrise over Lumley beach, one take and no edits. Which one should I film next?", "Market day", "")[i % 3], "1.2k", "48",
            videoUrl = "https://example.test/v$i.mp4", id = "p$i", likeCount = 1240 + i, viewCount = intArrayOf(18_300, 940, 4_100, 12, 7_600, 330, 2_200, 55, 1_050, 9_900, 160, 610)[i], width = 720, height = 1280,
            createdAt = if (i < 3) LiveLogic.utcNowIso() else "2026-01-02T10:00:00Z"
        )
    }

    val songs = listOf("Palm Wine Sunday" to "Kofi Lan\u00e9", "Copper Wire" to "Mara Quist", "Night Bus Home (the long version from the album nobody bought)" to "Mara Quist", "\u00c1bel" to "", "Lumley Beach" to "The Tide Tables", "Seven Rivers" to "Kofi Lan\u00e9", "Harmattan" to "Zainab K")
        .mapIndexed { i, (t, a) -> Song(i + 1L, t, a, "", i + 1L, 150_000L + 17_000 * i, i.toLong(), false) } + Song(99, "Voice 004", "", "", 99, 9_000, 99, true)
    /** A still from a video that was never filmed: a sun over a hill, a little further on each time. */
    fun still(i: Int): android.graphics.Bitmap = android.graphics.Bitmap.createBitmap(90, 160, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
        val c = android.graphics.Canvas(b); val p = android.graphics.Paint(1); c.drawColor(android.graphics.Color.HSVToColor(floatArrayOf(18f + i * 6, 0.5f, 0.45f + 0.05f * i))); p.color = 0xFFF2EFE9.toInt(); c.drawCircle(16f + i * 9, 90f - i * 7, 13f, p)
        p.color = 0xFF1C1B1E.toInt(); c.drawOval(-30f + i * 4, 105f, 130f, 220f, p)
    }
    /** Quiet, then louder, with a beat in it. */
    fun shape(lengthMs: Long) = SoundShape(FloatArray((lengthMs / SoundShape.STEP_MS).toInt()) { i -> val s = i / 20f; (if (s < 40) 0.35f else if (s < 100) 0.85f else 0.55f) * (0.45f + 0.55f * kotlin.math.abs(kotlin.math.sin(i * 0.31f + kotlin.math.sin(i * 0.07f)))) }, lengthMs, true)

    private fun json(p: FeedPost) = org.json.JSONObject().put("author_handle", p.handle).put("caption", p.description).put("video_url", p.videoUrl).put("id", p.id).put("view_count", p.viewCount).put("like_count", p.likeCount)
        .put("status", "published").put("created_at", p.createdAt).put("cover_ms", org.json.JSONObject.NULL)

    /** What the server said last time, as Orbit keeps it. With no connection every screen has to come up from this alone. */
    fun lastTime(c: Context) {
        fun keep(question: String, text: String) = Kept.keepAnswer(c, "me", question, text)
        val now = LiveLogic.utcNowIso()
        keep("public_profile kofi.films", """[{"id":"0","username":"kofi.films","display_name":"Kofi Mensah","bio":"Documentary shorts. Accra and Freetown, mostly before sunrise.","link":"https://kofi.example","avatar_url":null,"pinned":["https://example.test/v3.mp4"],"private_account":false,"can_view":true,"following":214}]""")
        keep("profile_stats kofi.films", """[{"followers":12400,"likes":88200,"views":120000}]""")
        keep("posts?author_handle=eq.kofi.films&status=eq.published&moderation_status=eq.published&select=*&order=created_at.desc", org.json.JSONArray(posts.map(::json)).toString())
        keep(orbitProfileByUsernamePath("kofi.films"), """[{"username":"kofi.films","avatar_url":null,"cover_url":"https://example.test/cover.jpg"}]""")
        keep("notifications?recipient_id=eq.me&select=id,kind,body,post_id,conversation_id,created_at,read_at,actor:orbit_profiles!notifications_actor_id_fkey(username)&order=created_at.desc&limit=50", org.json.JSONArray(
            listOf("like" to "kofi.films", "like" to "tejan", "like" to "isha.b", "comment" to "mariama", "save" to "zainab.k").mapIndexed { i, (kind, who) ->
                org.json.JSONObject().put("id", "n$i").put("kind", kind).put("body", if (kind == "comment") "How did you light this one?" else "").put("post_id", if (kind == "like") "p0" else "p$i").put("created_at", now)
                    .put("read_at", if (i < 3) org.json.JSONObject.NULL else now).put("actor", org.json.JSONObject().put("username", who))
            }).toString())
        keep("follows?followed_id=eq.me&select=follower_handle,created_at&order=created_at.desc&limit=50", """[{"follower_handle":"lamin_s","created_at":"$now"}]""")
        posts.forEach { keep("post ${it.id}", json(it).toString()) }
        val rows = people.indices.joinToString(",") { """{"conversation_id":"c$it","last_read_at":"${if (it < 2) "2020-01-01T00:00:00Z" else now}","conversations":{"id":"c$it","last_message_at":"$now","last_preview":"${listOf("Are you filming on Saturday?", "Sent you the clip", "Ha, exactly")[it % 3]}"}}""" }
        keep("conversation_participants?user_id=eq.me&select=conversation_id,last_read_at,conversations(id,last_message_at,last_preview)", "[$rows]")
        keep("conversation_participants?conversation_id=in.(${people.indices.joinToString(",") { "c$it" }})&user_id=neq.me&select=conversation_id,user_id,orbit_profiles(username)", "[" + people.mapIndexed { i, p -> """{"conversation_id":"c$i","user_id":"${p.id}","orbit_profiles":{"username":"${p.username}"}}""" }.joinToString(",") + "]")
        keep("messages?conversation_id=eq.c0&select=id,sender_id,body,created_at&order=created_at.desc&limit=200", org.json.JSONArray(
            listOf("0" to "Are you filming on Saturday?", "me" to "Bring the small light", "me" to "Yes, from five", "0" to "Still on for the beach?").mapIndexed { i, (who, words) -> org.json.JSONObject().put("id", "m$i").put("sender_id", who).put("body", words).put("created_at", now) }).toString())
    }
    fun photos(c: Context): PhotoPost {
        val folder = java.io.File(c.filesDir, "photos").apply { mkdirs() }
        return PhotoPost(listOf(900 to 1600, 1200 to 1600, 1600 to 1200, 900 to 1600).mapIndexed { i, (w, h) ->
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val (from, to) = listOf(0xFF31546B to 0xFFD08A5A, 0xFF4B3A52 to 0xFFC7A07A, 0xFF24483F to 0xFFB9B27A, 0xFF5A2F2A to 0xFFD9B08C)[i]
            Canvas(b).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w * .4f, h.toFloat(), from.toInt(), to.toInt(), Shader.TileMode.CLAMP) })
            java.io.File(folder, "s$i.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            Photo.fresh("s$i.jpg", w, h).copy(ms = listOf(3000, 5000, 3000, 2000)[i])
        })
    }
    fun live(host: String) = LiveStream("l1", "9", host, "", "room", "Evening set", "music", "public", "live", true, 0, null, null, 12, 12, 0, LiveLogic.utcNowIso(), null)
    val notices = listOf(
        OrbitNotice("1", "like", "", "kofi.films", "p0", null, LiveLogic.utcNowIso(), true), OrbitNotice("2", "comment", "This is the best one yet, how did you light it?", "mariama", "p1", null, LiveLogic.utcNowIso(), true),
        OrbitNotice("3", "follow", "", "lamin_s", null, null, LiveLogic.utcNowIso(), false), OrbitNotice("4", "save", "", "zainab.k", "p2", null, LiveLogic.utcNowIso(), false)
    )
    val threads = people.mapIndexed { i, p -> ConversationPreview("c$i", p.id, p.username, listOf("Are you filming on Saturday?", "Sent you the clip", "Ha, exactly")[i % 3], LiveLogic.utcNowIso(), i < 2) }

    fun comments() = listOf(
        OrbitComment("1", "mariama", "The light in this is unreal. Did you wait for it or was it luck?", likeCount = 12).also { it.liked = true },
        OrbitComment("2", "kofi.films", "Waited an hour!", parentId = "1", likeCount = 3), OrbitComment("3", "zainab.k", "This part right here", momentMs = 4_000),
        OrbitComment("4", "tejan", "Next one from Tokeh please", likeCount = 1), OrbitComment("5", "isha.b", "🔥🔥")
    )

    /** Stills and photos put where Orbit keeps them, so nothing has to come from a network. */
    fun pictures(c: Context) {
        fun paint(w: Int, h: Int, a: Int, b: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { Canvas(it).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w * .4f, h.toFloat(), a, b, Shader.TileMode.CLAMP) }) }
        val tones = listOf(0xFF31546B to 0xFFD08A5A, 0xFF4B3A52 to 0xFFC7A07A, 0xFF24483F to 0xFFB9B27A, 0xFF5A2F2A to 0xFFD9B08C)
        posts.forEachIndexed { i, p -> tones[i % 4].let { (a, b) -> Kept.keepPicture(c, "${p.videoUrl}#first", paint(270, 480, a.toInt(), b.toInt())) } }
        Kept.keepPicture(c, "https://example.test/cover.jpg", paint(960, 320, 0xFF2D4A5E.toInt(), 0xFFE0A070.toInt()))
    }
}

/** Every button the blueprint has, in every size, for looking at and for the pictures in docs. */
@Composable
internal fun BlueprintSheet() {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxWidth().padding(OrbitSpace.gutter), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        // Words only, in two colours, so one row shows both.
        (ButtonRole.entries - ButtonRole.Remove).forEach { role ->
            Text(role.name, color = c.muted, style = OrbitText.meta)
            Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                OrbitButton("Large", Modifier.weight(1f), role, ButtonSize.Large) {}
                OrbitButton("Medium", Modifier.weight(1f), role, ButtonSize.Medium, icon = Ph.PlusBold) {}
                OrbitButton("Small", role = if (role == ButtonRole.Plain) ButtonRole.Remove else role, size = ButtonSize.Small) {}
            }
        }
        Text("Switched off and working", color = c.muted, style = OrbitText.meta)
        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            OrbitButton("Off", Modifier.weight(1f), ButtonRole.Signal, enabled = false) {}
            OrbitButton("Working", Modifier.weight(1f), ButtonRole.Signal, busy = true) {}
        }
        Text("Chips, tabs, discs, field", color = c.muted, style = OrbitText.meta)
        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) { OrbitChip("On", true) {}; OrbitChip("Off", false) {}; OrbitChip("With icon", false, icon = Ph.HeartBold) {} }
        OrbitTabs(listOf("Videos", "Liked", "Saved"), 0) {}

        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) { DiscStyle.entries.forEach { OrbitIconButton(Ph.HeartBold, it.name, style = it) {} } }
        OrbitField("", {}, "Search", icon = Ph.MagnifyingGlassBold)
    }
}

/** The parts that move: the dock with Follow in both states, and the shutter beside the button it grew from. */
@Composable
internal fun MachineSheet() {
    Column(Modifier.fillMaxWidth().padding(OrbitSpace.gutter), verticalArrangement = Arrangement.spacedBy(OrbitSpace.lg), horizontalAlignment = Alignment.CenterHorizontally) {
        for (on in listOf(false, true)) ProfileDock(DockSide(Ph.ChatCircleBold, "Message") {}, DockSide(Ph.ShareNetworkBold, "Share") {}, DockFollow(if (on) "Following" else "Follow", on) {})
        CreateNavItem(Modifier.padding(OrbitSpace.xs)) {}
        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) { ShutterRing(isPhoto = false, recording = false, progress = 0f) {}; ShutterRing(isPhoto = true, recording = false, progress = 0f) {} }
        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) { ShutterRing(isPhoto = false, recording = true, progress = 0.4f) {}; ShutterRing(isPhoto = false, recording = false, paused = true, progress = 0.7f) {} }
    }
}
