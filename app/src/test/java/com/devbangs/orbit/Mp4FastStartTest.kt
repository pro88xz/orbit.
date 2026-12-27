package com.devbangs.orbit

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Mp4FastStartTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun movesMoovBeforeMdatAndShiftsChunkOffsets() {
        val mdatPayload = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val originalChunk = 24 // ftyp(16) + mdat header(8) wait: ftyp 16, mdat starts at 16, payload at 24
        val source = tmp.newFile("late-moov.mp4")
        source.writeBytes(mp4(ftyp(), mdat(mdatPayload), moovWithStco(originalChunk)))

        val out = Mp4FastStart.ensureFastStart(source)
        assertTrue(out != source)
        val boxes = topLevel(out.readBytes())
        assertEquals(listOf("ftyp", "moov", "mdat"), boxes.map { it.first })

        val moovSize = boxes[1].second
        val shifted = stcoOffset(out.readBytes())
        assertEquals(originalChunk + moovSize, shifted)
    }

    @Test
    fun leavesAlreadyFastStartFilesAlone() {
        val source = tmp.newFile("ready.mp4")
        val bytes = mp4(ftyp(), moovWithStco(40), mdat(byteArrayOf(9, 9, 9, 9)))
        source.writeBytes(bytes)
        val out = Mp4FastStart.ensureFastStart(source)
        assertEquals(source, out)
        assertArrayEquals(bytes, source.readBytes())
    }

    @Test
    fun leavesNonMp4FilesAlone() {
        val source = tmp.newFile("clip.webm")
        val bytes = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 1, 2, 3, 4)
        source.writeBytes(bytes)
        assertEquals(source, Mp4FastStart.ensureFastStart(source))
    }

    private fun ftyp(): ByteArray = box("ftyp", "isom".toByteArray() + byteArrayOf(0, 0, 0, 0))

    private fun mdat(payload: ByteArray): ByteArray = box("mdat", payload)

    private fun moovWithStco(chunkOffset: Int): ByteArray {
        val stco = box("stco", byteArrayOf(0, 0, 0, 0) + intBytes(1) + intBytes(chunkOffset))
        val stbl = box("stbl", stco)
        val minf = box("minf", stbl)
        val mdia = box("mdia", minf)
        val trak = box("trak", mdia)
        return box("moov", trak)
    }

    private fun mp4(vararg boxes: ByteArray): ByteArray = boxes.fold(ByteArray(0), ByteArray::plus)

    private fun box(type: String, payload: ByteArray): ByteArray {
        val size = 8 + payload.size
        return intBytes(size) + type.toByteArray(Charsets.US_ASCII) + payload
    }

    private fun intBytes(value: Int) = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte()
    )

    private fun topLevel(data: ByteArray): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        var offset = 0
        while (offset + 8 <= data.size) {
            val size = readInt(data, offset)
            val type = String(data, offset + 4, 4, Charsets.US_ASCII)
            out += type to size
            offset += size
        }
        return out
    }

    private fun stcoOffset(data: ByteArray): Int {
        val marker = "stco".toByteArray(Charsets.US_ASCII)
        val at = data.asList().windowed(4).indexOfFirst { it == marker.toList() }
        return readInt(data, at + 12)
    }

    private fun readInt(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
}
