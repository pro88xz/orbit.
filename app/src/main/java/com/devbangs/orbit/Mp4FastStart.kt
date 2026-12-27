package com.devbangs.orbit

import java.io.File
import java.io.RandomAccessFile

/**
 * Moves an MP4 `moov` atom in front of `mdat` so playback can start before the whole file arrives.
 * Returns [input] unchanged when the file is already faststart, is not a standard MP4, or rewriting fails.
 */
internal object Mp4FastStart {
    fun ensureFastStart(input: File): File {
        if (!input.isFile || input.length() < 16L) return input
        return try {
            rewrite(input) ?: input
        } catch (_: Exception) {
            input
        }
    }

    private fun rewrite(input: File): File? {
        RandomAccessFile(input, "r").use { raf ->
            val boxes = readTopLevel(raf) ?: return null
            val moovIndex = boxes.indexOfFirst { it.type == "moov" }
            val mdatIndex = boxes.indexOfFirst { it.type == "mdat" }
            if (moovIndex < 0 || mdatIndex < 0) return null
            if (moovIndex < mdatIndex) return null
            val moov = boxes[moovIndex]
            if (moov.size > Int.MAX_VALUE) return null
            val moovBytes = ByteArray(moov.size.toInt())
            raf.seek(moov.offset)
            raf.readFully(moovBytes)
            if (!shiftChunkOffsets(moovBytes, moov.size)) return null

            val out = File(input.parentFile, input.nameWithoutExtension + ".faststart.mp4")
            RandomAccessFile(out, "rw").use { dest ->
                dest.setLength(0)
                for ((index, box) in boxes.withIndex()) {
                    if (index == moovIndex) continue
                    if (index == mdatIndex) dest.write(moovBytes)
                    copyBox(raf, dest, box)
                }
            }
            return out
        }
    }

    private data class Box(val offset: Long, val size: Long, val type: String)

    private fun readTopLevel(raf: RandomAccessFile): List<Box>? {
        val boxes = ArrayList<Box>()
        var offset = 0L
        val length = raf.length()
        while (offset + 8 <= length) {
            raf.seek(offset)
            val size32 = raf.readInt().toLong() and 0xFFFFFFFFL
            val type = readType(raf)
            val size = when (size32) {
                1L -> {
                    if (offset + 16 > length) return null
                    raf.readLong()
                }
                0L -> length - offset
                else -> size32
            }
            if (size < 8L || offset + size > length) return null
            boxes += Box(offset, size, type)
            offset += size
        }
        return boxes.takeIf { it.isNotEmpty() && offset == length }
    }

    private fun copyBox(src: RandomAccessFile, dest: RandomAccessFile, box: Box) {
        src.seek(box.offset)
        val buf = ByteArray(64 * 1024)
        var left = box.size
        while (left > 0) {
            val n = src.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n <= 0) break
            dest.write(buf, 0, n)
            left -= n
        }
    }

    private fun shiftChunkOffsets(moov: ByteArray, delta: Long): Boolean {
        return walk(moov, 0, moov.size, delta)
    }

    private fun walk(data: ByteArray, start: Int, end: Int, delta: Long): Boolean {
        var offset = start
        while (offset + 8 <= end) {
            val size32 = readInt(data, offset).toLong() and 0xFFFFFFFFL
            val type = typeAt(data, offset + 4)
            var header = 8
            val size = when (size32) {
                1L -> {
                    if (offset + 16 > end) return false
                    header = 16
                    readLong(data, offset + 8)
                }
                0L -> (end - offset).toLong()
                else -> size32
            }
            if (size < header || offset + size > end) return false
            val boxEnd = (offset + size).toInt()
            when (type) {
                "stco" -> if (!patchStco(data, offset + header, boxEnd, delta)) return false
                "co64" -> if (!patchCo64(data, offset + header, boxEnd, delta)) return false
                "moov", "trak", "mdia", "minf", "stbl", "edts", "udta" ->
                    if (!walk(data, offset + header, boxEnd, delta)) return false
            }
            offset = boxEnd
        }
        return true
    }

    private fun patchStco(data: ByteArray, start: Int, end: Int, delta: Long): Boolean {
        if (start + 8 > end) return false
        val count = readInt(data, start + 4)
        var pos = start + 8
        if (count < 0 || pos + count * 4 > end) return false
        repeat(count) {
            val next = (readInt(data, pos).toLong() and 0xFFFFFFFFL) + delta
            if (next > 0xFFFFFFFFL) return false
            writeInt(data, pos, next.toInt())
            pos += 4
        }
        return true
    }

    private fun patchCo64(data: ByteArray, start: Int, end: Int, delta: Long): Boolean {
        if (start + 8 > end) return false
        val count = readInt(data, start + 4)
        var pos = start + 8
        if (count < 0 || pos + count * 8 > end) return false
        repeat(count) {
            writeLong(data, pos, readLong(data, pos) + delta)
            pos += 8
        }
        return true
    }

    private fun readType(raf: RandomAccessFile): String {
        val b = ByteArray(4)
        raf.readFully(b)
        return String(b, Charsets.US_ASCII)
    }

    private fun typeAt(data: ByteArray, offset: Int) =
        String(data, offset, 4, Charsets.US_ASCII)

    private fun readInt(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)

    private fun readLong(data: ByteArray, offset: Int): Long =
        ((readInt(data, offset).toLong() and 0xFFFFFFFFL) shl 32) or
            (readInt(data, offset + 4).toLong() and 0xFFFFFFFFL)

    private fun writeInt(data: ByteArray, offset: Int, value: Int) {
        data[offset] = (value ushr 24).toByte()
        data[offset + 1] = (value ushr 16).toByte()
        data[offset + 2] = (value ushr 8).toByte()
        data[offset + 3] = value.toByte()
    }

    private fun writeLong(data: ByteArray, offset: Int, value: Long) {
        writeInt(data, offset, (value ushr 32).toInt())
        writeInt(data, offset + 4, value.toInt())
    }
}
