package com.orbit.social

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

object SupabaseApi {
    suspend fun fetchPosts(): List<FeedPost> = withContext(Dispatchers.IO) {
        val url = URL("${BuildConfig.SUPABASE_URL}/rest/v1/posts?select=*&order=created_at.desc&limit=50")
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            if (conn.responseCode !in 200..299) error("Supabase HTTP ${conn.responseCode}")
            val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                FeedPost(
                    handle = o.getString("author_handle"),
                    subtitle = "",
                    title = "",
                    description = o.optString("caption"),
                    likes = compact(o.optInt("like_count")),
                    comments = compact(o.optInt("comment_count")),
                    videoUrl = o.getString("video_url")
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun compact(n: Int) = if (n >= 1000) "%.1fk".format(n / 1000.0) else n.toString()
}
