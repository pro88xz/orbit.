package com.devbangs.orbit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DiscoverTest {
    private fun post(id: String, topic: Topic? = null, handle: String = "ama", ai: Boolean = false, reason: String? = null) =
        FeedPost(handle, "", "", "", "0", "0", videoUrl = "https://x/$id.mp4", id = id, topic = topic?.id, aiMade = ai, reason = reason)

    private fun source(path: String) = listOf(path, "../$path").map { File(it) }.first { it.exists() }.readText()

    @Test
    fun appAndServerKnowTheSameTopics() {
        val list = source("supabase/schema.sql").substringAfter("function public.known_topic").substringAfter("array[").substringBefore("]")
        assertEquals(Topic.entries.map { it.id }, list.split(",").map { it.trim().trim('\'') })
    }

    @Test
    fun everyReasonTheServerGivesHasWordsOfItsOwn() {
        val picker = source("supabase/schema.sql").substringAfter("function public.discover_feed").substringBefore("end loop;\nend $$;")
        val reasons = Regex("(?:then|else) '([a-z]+)'").findAll(picker.substringAfter("reason := case")).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("yours", "again", "new", "more", "follow", "less", "liked", "topic", "latest"), reasons)
        val words = reasons.associateWith { Why.words(post("1", Topic.Football, "kofi", reason = it)) }
        assertEquals("$words", reasons.size, words.values.toSet().size)
        // A topic this version doesn't know must not leave a hole in the sentence.
        assertFalse(Why.words(post("1", reason = "more").copy(topic = "chess")).contains("null"))
    }

    @Test
    fun choicesSurviveClosingTheApp() {
        val chosen = listOf(Choice.topic(Topic.Music, Level.More), Choice.topic(Topic.News, Level.Never), Choice.creator("Kofi", true), Choice.video("v1", true), Choice.aiMade(false), Choice.newCreators(false))
            .fold(DiscoverChoices()) { all, one -> all.with(one) }
        assertEquals(chosen, DiscoverChoices.from(JSONObject(chosen.toJson().toString())))
        assertEquals(DiscoverChoices(), DiscoverChoices.from(JSONObject("{}")))
        assertEquals(DiscoverChoices(), chosen.with(Choice.reset))
    }

    @Test
    fun whatIsTurnedOffStaysOut() {
        val c = DiscoverChoices(topics = mapOf("football" to Level.Never), aiMade = false, creators = setOf("kofi"), videos = setOf("9"))
        assertFalse(c.allows(post("1", Topic.Football)))
        assertFalse(c.allows(post("2", handle = "Kofi")))
        assertFalse(c.allows(post("3", ai = true)))
        assertFalse(c.allows(post("9")))
        assertTrue(c.allows(post("4", Topic.Music)))
    }

    @Test
    fun undoGoesBackExactly() {
        val before = DiscoverChoices(topics = mapOf("music" to Level.More, "news" to Level.Less), creators = setOf("kofi"), videos = setOf("1", "2"), newCreators = false)
        listOf(Choice.reset, Choice.topic(Topic.Music, Level.Never), Choice.creator("kofi", false), Choice.aiMade(false), Choice.video("3", true)).forEach { choice ->
            val after = before.with(choice)
            assertEquals("$choice", before, after.backTo(before).fold(after) { all, one -> all.with(one) })
        }
    }

    @Test
    fun onlyTheLastChoiceAboutSomethingIsSent() {
        val waiting = Choice.queue(emptyList(), listOf(Choice.topic(Topic.Music, Level.Less), Choice.video("1", true), Choice.topic(Topic.Music, Level.More)))
        assertEquals(listOf(Choice.video("1", true), Choice.topic(Topic.Music, Level.More)), waiting)
        assertEquals(listOf(Choice.reset, Choice.aiMade(false)), Choice.queue(waiting, listOf(Choice.reset, Choice.aiMade(false))))
        assertEquals(emptyList<Choice>(), Choice.list("damaged"))
    }

    @Test
    fun offlineTopicsAreMixedToo() {
        val posts = (1..6).map { post("m$it", Topic.Music) } + (1..6).map { post("f$it", Topic.Football) } + (1..6).map { post("c$it", Topic.Cooking) }
        val mixed = DiscoverMix.arrange(posts, DiscoverChoices(), after = post("m0", Topic.Music))
        assertEquals(posts.map { it.id }.toSet(), mixed.map { it.id }.toSet())
        assertTrue(mixed.first().topic != "music")
        mixed.zipWithNext { a, b -> assertTrue("${mixed.map { it.id }}", a.topic != b.topic) }
        val tuned = DiscoverMix.arrange(posts, DiscoverChoices(topics = mapOf("music" to Level.More, "football" to Level.Less, "cooking" to Level.Never)))
        assertTrue(tuned.none { it.topic == "cooking" })
        assertEquals("more", tuned.first { it.topic == "music" }.reason)
        assertEquals("less", tuned.first { it.topic == "football" }.reason)
    }

    @Test
    fun aReasonThatIsNoLongerTrueIsDropped() {
        val back = DiscoverMix.arrange(listOf(post("1", Topic.Music, reason = "more"), post("2", Topic.News, reason = "follow")), DiscoverChoices())
        assertEquals(listOf("topic", "follow"), back.map { it.reason })
    }

    @Test
    fun aDraftKeepsItsTopic() {
        val draft = Draft("1", "a.mp4", "hi", "public", 1, "", topic = "faith", aiMade = true)
        assertEquals(draft, Drafts.decode(Drafts.encode(listOf(draft))).single())
        assertNull(Drafts.decode("""[{"id":"1","file":"a.mp4"}]""").single().topic)
    }

    @Test
    fun videosFromAnOlderServerHaveNoTopic() {
        val old = SupabaseApi.parsePost(JSONObject("""{"author_handle":"ama","video_url":"v"}"""))
        assertNull(old.topic)
        assertFalse(old.aiMade)
        assertNull(SupabaseApi.parsePost(JSONObject("""{"author_handle":"ama","video_url":"v","topic":null}""")).topic)
    }
}
