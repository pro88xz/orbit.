package com.orbit.social

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The signed-in person's profile on the server: details, photo, cover and pinned videos. */
internal object ProfileData {
    private class Session(val token: String, val id: String, val googlePhoto: String)

    private fun call(method: String, path: String, token: String?, type: String?, body: ByteArray?, headers: Map<String, String> = emptyMap()): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL("${BuildConfig.SUPABASE_URL}/$path").openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", type)
                conn.outputStream.use { it.write(body) }
            }
            if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else null
        } catch (e: java.io.IOException) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /** Access tokens last an hour, so each change starts by renewing the sign-in. */
    private fun session(c: Context): Session? {
        val prefs = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)
        val refresh = prefs.getString("auth_refresh", null)?.takeIf { it.isNotBlank() } ?: return null
        val body = JSONObject().put("refresh_token", refresh).toString().toByteArray()
        val json = JSONObject(call("POST", "auth/v1/token?grant_type=refresh_token", null, "application/json", body) ?: return null)
        val token = json.getString("access_token")
        prefs.edit().putString("auth_access", token).putString("auth_refresh", json.getString("refresh_token")).apply()
        val user = json.getJSONObject("user")
        val meta = user.optJSONObject("user_metadata")
        val photo = meta?.optString("avatar_url").orEmpty().ifBlank { meta?.optString("picture").orEmpty() }
        return Session(token, user.getString("id"), photo)
    }

    suspend fun fetch(username: String): JSONObject? = withContext(Dispatchers.IO) {
        val path = "rest/v1/orbit_profiles?username=eq.${Uri.encode(username)}&select=display_name,bio,link,avatar_url,cover_url,pinned"
        call("GET", path, null, null, null)?.let { JSONArray(it).optJSONObject(0) }
    }

    private fun patch(s: Session, changes: JSONObject): Boolean {
        val reply = call(
            "PATCH", "rest/v1/orbit_profiles?id=eq.${s.id}", s.token, "application/json",
            changes.toString().toByteArray(), mapOf("Prefer" to "return=representation")
        )
        return reply != null && JSONArray(reply).length() == 1
    }

    suspend fun save(c: Context, changes: JSONObject): Boolean = withContext(Dispatchers.IO) {
        runCatching { session(c)?.let { patch(it, changes) } ?: false }.getOrDefault(false)
    }

    /** Uploads the cropped picture to the owner's folder and returns its address. */
    suspend fun upload(c: Context, bitmap: Bitmap, column: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
            val s = session(c) ?: return@runCatching null
            val path = "profiles/${s.id}/$column.jpg"
            call("POST", "storage/v1/object/$path", s.token, "image/jpeg", jpeg, mapOf("x-upsert" to "true")) ?: return@runCatching null
            // The version number makes phones fetch the new picture instead of a cached one.
            val url = "${BuildConfig.SUPABASE_URL}/storage/v1/object/public/$path?v=${System.currentTimeMillis()}"
            url.takeIf { patch(s, JSONObject().put("${column}_url", url)) }
        }.getOrNull()
    }

    /**
     * For someone with no photo yet: copies their Google account picture into Orbit and returns its address.
     * Null if they didn't sign in with Google or it couldn't be fetched. A photo they pick later replaces it.
     */
    suspend fun adoptGooglePhoto(c: Context): String? = withContext(Dispatchers.IO) {
        val bitmap = runCatching {
            val source = session(c)?.googlePhoto.orEmpty()
            val address = URL(source.replace("=s96-c", "=s512-c"))
            if (address.protocol != "https" || !address.host.endsWith(".googleusercontent.com")) null
            else address.openStream().use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return@withContext null
        upload(c, bitmap, "avatar")
    }

    /** Reads the picked picture, shrunk so the longest side is about [maxSide]. */
    suspend fun load(c: Context, uri: Uri, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { decode(c, uri, maxSide) }.getOrNull()
    }

    private fun decode(c: Context, uri: Uri, maxSide: Int): Bitmap? =
        if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = maxSide.toFloat() / maxOf(info.size.width, info.size.height)
                if (scale < 1f) d.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
            c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        }
}

private val pictureCache = android.util.LruCache<String, Bitmap>(8)

@Composable
internal fun RemotePicture(url: String, modifier: Modifier = Modifier) {
    val picture by produceState<Bitmap?>(pictureCache.get(url), url) {
        value = pictureCache.get(url) ?: withContext(Dispatchers.IO) {
            runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }?.also { pictureCache.put(url, it) }
    }
    picture?.let { Image(it.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop) }
}

/** Other people's photos, looked up by username and remembered for five minutes. */
internal object Avatars {
    private val urls = mutableStateMapOf<String, String>()
    private val checked = HashMap<String, Long>()

    fun url(handle: String): String = urls[handle].orEmpty()

    fun set(handle: String, url: String) {
        urls[handle] = url
        checked[handle] = System.currentTimeMillis()
    }

    suspend fun refresh(handle: String) {
        if (System.currentTimeMillis() - (checked[handle] ?: 0L) < 300_000) return
        val p = ProfileData.fetch(handle) ?: return
        set(handle, if (p.isNull("avatar_url")) "" else p.optString("avatar_url"))
    }
}

/** Draws a person's photo over whatever is behind it (their initial), if they have one. */
@Composable
internal fun AvatarPhoto(handle: String, modifier: Modifier = Modifier) {
    LaunchedEffect(handle) { Avatars.refresh(handle) }
    val url = Avatars.url(handle)
    if (url.isNotBlank()) RemotePicture(url, modifier)
}
