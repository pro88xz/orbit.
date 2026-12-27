package com.devbangs.orbit

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

/** Feed playback stays running even when another app, including a phone call, holds audio focus. */
internal fun feedShouldPlay(foreground: Boolean, userPaused: Boolean): Boolean =
    foreground && !userPaused

internal fun feedFocusAvailable(requestGranted: Boolean, inCall: Boolean): Boolean =
    requestGranted && !inCall

internal fun feedPlaybackVolume(
    focusGranted: Boolean,
    startMuted: Boolean,
    forceSilent: Boolean = false
): Float = if (forceSilent || startMuted || !focusGranted) 0f else 1f

internal fun feedInCall(audioMode: Int): Boolean =
    audioMode == AudioManager.MODE_IN_CALL ||
        audioMode == AudioManager.MODE_IN_COMMUNICATION ||
        audioMode == AudioManager.MODE_RINGTONE

/**
 * Requests audio focus when possible, but never pauses the feed if focus is denied.
 * Denied or lost focus falls back to muted playback.
 */
internal class FeedAudioFocus(
    context: Context,
    private val onFocusChanged: (Boolean) -> Unit
) {
    private val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var held = false
    private val listener = AudioManager.OnAudioFocusChangeListener { change ->
        held = change == AudioManager.AUDIOFOCUS_GAIN
        onFocusChanged(available())
    }
    private val request: AudioFocusRequest? =
        if (Build.VERSION.SDK_INT >= 26) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setOnAudioFocusChangeListener(listener)
                .setAcceptsDelayedFocusGain(false)
                .build()
        } else null

    fun available(): Boolean = feedFocusAvailable(held || requestFocus(), feedInCall(audio.mode))

    fun requestFocus(): Boolean {
        val granted = if (Build.VERSION.SDK_INT >= 26) {
            audio.requestAudioFocus(request!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audio.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) ==
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        held = granted
        return granted
    }

    fun abandon() {
        held = false
        if (Build.VERSION.SDK_INT >= 26) {
            request?.let { audio.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audio.abandonAudioFocus(listener)
        }
    }
}

/**
 * What the viewer has tapped. With autoplay on, a tap pauses that one page. With it off nothing starts by itself,
 * and a tap plays that one page.
 */
internal data class FeedTouch(val paused: Int = -1, val started: Int = -1) {
    fun isPaused(page: Int, autoplay: Boolean): Boolean = if (autoplay) paused == page else started != page

    fun tap(page: Int, autoplay: Boolean): FeedTouch =
        if (autoplay) copy(paused = if (paused == page) -1 else page) else copy(started = if (started == page) -1 else page)
}
