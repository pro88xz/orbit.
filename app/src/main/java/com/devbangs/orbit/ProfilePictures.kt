package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Pictures this phone already holds, by the address they are shown under. Nobody waits for a download of these. */
internal object HeldPictures {
    private val held = mutableStateMapOf<String, Bitmap>()
    fun of(address: String): Bitmap? = held[address]
    fun hold(address: String, picture: Bitmap) { held[address] = picture }
    fun drop(address: String) { held.remove(address) }
}

/**
 * Your own photo and cover, from the moment you choose one. It shows at once and is saved behind it. Without a connection
 * it waits on this phone and goes up when there is one, also after Orbit was closed. Leaving the profile stops nothing.
 */
internal class ProfilePictures(
    private val upload: suspend (Context, Bitmap, String) -> String?,
    private val offline: () -> Boolean = { Net.offline },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    enum class Step { Saving, Waiting }

    private class One(val picture: Bitmap, val address: String) { var sending = false; var tries = 0 }
    private val waiting = mutableStateMapOf<String, One>()
    /** Where each is, for the words under the name. Nothing once it is saved. */
    private val steps = mutableStateMapOf<String, Step>()
    /** The address the server gave each picture saved since Orbit was opened. */
    private val saved = mutableStateMapOf<String, String>()
    private val savedAt = HashMap<String, Long>()
    private var owner by mutableStateOf("")
    private var count = 0

    val step: Step? get() = if (Step.Saving in steps.values) Step.Saving else steps.values.firstOrNull()

    /** What to show for [target]: the one just chosen, the one just saved, or [known]. */
    fun shown(target: String, known: String): String = waiting[target]?.address ?: saved[target] ?: known

    /** An answer that was asked for before a picture was saved doesn't know about it yet. After that the server's word counts again. */
    fun heard(asked: Long) { saved.keys.toList().forEach { if ((savedAt[it] ?: 0L) < asked) saved.remove(it) } }

    private fun folder(c: Context, account: String) = File(c.noBackupFilesDir, "pictures-waiting/${VideoThumbs.sha256(account)}")

    fun choose(c: Context, account: String, handle: String, target: String, picture: Bitmap) {
        val app = c.applicationContext
        become(account)
        waiting.remove(target)?.let { HeldPictures.drop(it.address) }
        val one = One(picture, "here:$target:${++count}")
        HeldPictures.hold(one.address, picture)
        waiting[target] = one
        if (target == AVATAR) Avatars.set(handle, one.address)
        scope.launch {
            withContext(Dispatchers.IO) { runCatching {
                val dir = folder(app, account).apply { mkdirs() }; val part = File(dir, "$target.part")
                part.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                part.renameTo(File(dir, "$target.jpg"))
            } }
            send(app, account, handle, target, one)
        }
    }

    /** Takes up what was left waiting: when the profile opens, and each time the connection returns. */
    suspend fun resume(c: Context, account: String, handle: String) {
        val app = c.applicationContext
        become(account)
        for (target in listOf(AVATAR, COVER)) {
            val one = waiting[target] ?: withContext(Dispatchers.IO) { File(folder(app, account), "$target.jpg").takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) } }?.let { b ->
                // Somebody may have chosen another one while this was being read.
                waiting[target] ?: One(b, "here:$target:${++count}").also { HeldPictures.hold(it.address, b); waiting[target] = it; if (target == AVATAR) Avatars.set(handle, it.address) }
            } ?: continue
            scope.launch { send(app, account, handle, target, one) }
        }
    }

    private suspend fun send(app: Context, account: String, handle: String, target: String, one: One) {
        if (one.sending || waiting[target] !== one) return
        if (offline()) { steps[target] = Step.Waiting; return }
        one.sending = true; steps[target] = Step.Saving
        val address = try { upload(app, one.picture, target) } finally { one.sending = false }
        // Another one was chosen meanwhile, or somebody else signed in. Then this one no longer matters.
        if (waiting[target] !== one || owner != account) return
        if (address == null) {
            one.tries++
            if (offline()) { steps[target] = Step.Waiting; return }
            if (one.tries < 3) { delay(2000L * one.tries); return send(app, account, handle, target, one) }
            waiting.remove(target); steps.remove(target); HeldPictures.drop(one.address)
            if (target == AVATAR) Avatars.forget(handle)
            withContext(Dispatchers.IO) { File(folder(app, account), "$target.jpg").delete() }
            Notice.show(if (target == AVATAR) "Couldn't save that photo. Choose it again." else "Couldn't save that cover. Choose it again.")
            return
        }
        HeldPictures.hold(address, one.picture)
        savedAt[target] = System.currentTimeMillis(); saved[target] = address
        waiting.remove(target); steps.remove(target); HeldPictures.drop(one.address)
        if (target == AVATAR) Avatars.set(handle, address)
        withContext(Dispatchers.IO) { File(folder(app, account), "$target.jpg").delete() }
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("profile_$target", address).apply()
        Notice.show(if (target == AVATAR) "Photo updated" else "Cover updated")
    }

    /** One person never sees, or sends, what another chose on the same phone. */
    private fun become(account: String) {
        if (owner == account) return
        waiting.values.forEach { HeldPictures.drop(it.address) }
        waiting.clear(); steps.clear(); saved.clear(); savedAt.clear()
        owner = account
    }

    companion object {
        const val AVATAR = "avatar"
        const val COVER = "cover"
        val mine = ProfilePictures({ c, b, t -> ProfileData.upload(c, b, t) })
        fun deleteAll(c: Context) { File(c.noBackupFilesDir, "pictures-waiting").deleteRecursively() }
    }
}
