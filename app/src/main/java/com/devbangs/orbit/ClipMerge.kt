package com.devbangs.orbit

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Joins recorded camera clips into one MP4 in Movies/Orbit. A single clip is returned as-is. */
internal fun mergeRecordedClips(context: Context, uris: List<Uri>): Uri? {
    if (uris.isEmpty()) return null
    if (uris.size == 1) return uris.first()
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "orbit_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()))
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Orbit")
    }
    val dest = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    val ok = runCatching {
        context.contentResolver.openFileDescriptor(dest, "w")?.use { pfd ->
            muxClips(context, uris, pfd.fileDescriptor)
        } ?: false
    }.getOrDefault(false)
    if (!ok) {
        runCatching { context.contentResolver.delete(dest, null, null) }
        return null
    }
    return dest
}

/** Puts a video Orbit joined among the others in the gallery. */
internal fun keepInGallery(context: Context, file: java.io.File): Uri? {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "orbit_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()))
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Orbit")
    }
    val dest = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    val ok = runCatching { context.contentResolver.openOutputStream(dest)!!.use { out -> file.inputStream().use { it.copyTo(out) } } }.isSuccess
    if (!ok) runCatching { context.contentResolver.delete(dest, null, null) }
    return dest.takeIf { ok }
}

internal fun clipDurationMs(context: Context, uri: Uri): Long {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Exception) {
        0L
    } finally {
        runCatching { retriever.release() }
    }
}

internal fun deleteCapturedClip(context: Context, uri: Uri) {
    runCatching { context.contentResolver.delete(uri, null, null) }
}

private fun muxClips(context: Context, uris: List<Uri>, fd: java.io.FileDescriptor): Boolean {
    val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var videoTrack = -1
    var audioTrack = -1
    var started = false
    var videoOffsetUs = 0L
    var audioOffsetUs = 0L
    val buffer = ByteBuffer.allocate(2 * 1024 * 1024)
    val info = MediaCodec.BufferInfo()
    try {
        for (uri in uris) {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                var srcVideo = -1
                var srcAudio = -1
                for (i in 0 until extractor.trackCount) {
                    val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                    if (srcVideo < 0 && mime.startsWith("video/")) srcVideo = i
                    if (srcAudio < 0 && mime.startsWith("audio/")) srcAudio = i
                }
                if (srcVideo < 0) return false
                if (!started) {
                    videoTrack = muxer.addTrack(extractor.getTrackFormat(srcVideo))
                    if (srcAudio >= 0) audioTrack = muxer.addTrack(extractor.getTrackFormat(srcAudio))
                    muxer.start()
                    started = true
                }
                val videoDur = writeTrack(extractor, srcVideo, muxer, videoTrack, videoOffsetUs, buffer, info)
                val audioDur = if (srcAudio >= 0 && audioTrack >= 0) {
                    writeTrack(extractor, srcAudio, muxer, audioTrack, audioOffsetUs, buffer, info)
                } else 0L
                val step = maxOf(videoDur, audioDur, 1L)
                videoOffsetUs += step
                audioOffsetUs += step
            } finally {
                extractor.release()
            }
        }
        return started
    } finally {
        if (started) runCatching { muxer.stop() }
        runCatching { muxer.release() }
    }
}

private fun writeTrack(
    extractor: MediaExtractor,
    srcTrack: Int,
    muxer: MediaMuxer,
    dstTrack: Int,
    offsetUs: Long,
    buffer: ByteBuffer,
    info: MediaCodec.BufferInfo
): Long {
    extractor.selectTrack(srcTrack)
    extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
    var lastPts = 0L
    while (true) {
        val size = extractor.readSampleData(buffer, 0)
        if (size < 0) break
        val pts = extractor.sampleTime.coerceAtLeast(0L)
        info.offset = 0
        info.size = size
        info.presentationTimeUs = pts + offsetUs
        info.flags = extractor.sampleFlags
        muxer.writeSampleData(dstTrack, buffer, info)
        lastPts = pts
        extractor.advance()
    }
    extractor.unselectTrack(srcTrack)
    return lastPts + 1_000L
}
