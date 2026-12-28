package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Android refuses to load a class when one function in it keeps too much at once, and the app closes the moment that
 * screen opens. It builds fine and every other test passes, so this measures it. The cure is to split the function.
 */
class FunctionSizeTest {
    @Test
    fun noFunctionIsTooBigForAndroid() {
        var seen = 0
        val big = HashMap<String, Int>()
        fun measure(name: String, bytes: InputStream) { seen++; locals(name, bytes).filter { it.second > LIMIT }.forEach { big["$name.${it.first}"] = it.second } }
        // A folder or a jar, whichever the build made.
        val root = File(Class.forName("com.devbangs.orbit.PostVideoScreenKt", false, javaClass.classLoader).protectionDomain.codeSource.location.toURI())
        if (root.isDirectory) root.walk().filter { it.extension == "class" }.forEach { measure(it.nameWithoutExtension, it.inputStream()) }
        else ZipFile(root).use { zip -> zip.entries().asSequence().filter { it.name.endsWith(".class") }.forEach { measure(it.name.substringAfterLast('/').removeSuffix(".class"), zip.getInputStream(it)) } }
        assertTrue("only $seen classes in $root", seen > 200)
        // Loads on Android as it is, checked on a device. It has no room left to grow.
        val known = mapOf("PostVideoScreenKt.PostVideoScreen" to 307)
        assertEquals("split these", emptyMap<String, Int>(), big.filter { (name, n) -> n > (known[name] ?: LIMIT) })
    }

    /** How much every function in a class file holds at once: the class file format, read only as far as needed. */
    private fun locals(name: String, bytes: InputStream): List<Pair<String, Int>> = DataInputStream(bytes.buffered()).use { d ->
        d.skipNBytes(8)
        val names = HashMap<Int, String>()
        val count = d.readUnsignedShort()
        var i = 1
        while (i < count) {
            when (val tag = d.readUnsignedByte()) {
                1 -> names[i] = d.readUTF()
                3, 4, 9, 10, 11, 12, 17, 18 -> d.skipNBytes(4)
                5, 6 -> { d.skipNBytes(8); i++ }
                7, 8, 16, 19, 20 -> d.skipNBytes(2)
                15 -> d.skipNBytes(3)
                else -> error("unknown constant $tag in $name")
            }
            i++
        }
        d.skipNBytes(6); d.skipNBytes(2L * d.readUnsignedShort())
        val found = mutableListOf<Pair<String, Int>>()
        repeat(2) {
            repeat(d.readUnsignedShort()) {
                d.skipNBytes(2); val function = names[d.readUnsignedShort()].orEmpty(); d.skipNBytes(2)
                repeat(d.readUnsignedShort()) {
                    val what = names[d.readUnsignedShort()]; val size = d.readInt()
                    if (what == "Code") { d.skipNBytes(2); found += function to d.readUnsignedShort(); d.skipNBytes(size - 4L) } else d.skipNBytes(size.toLong())
                }
            }
        }
        found
    }

    private companion object { const val LIMIT = 250 }
}
