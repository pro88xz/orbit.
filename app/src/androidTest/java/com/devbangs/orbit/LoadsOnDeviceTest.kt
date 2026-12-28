package com.devbangs.orbit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dalvik.system.DexFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Android checks a class the first time it is used, and closes the app if it won't have it. This uses every screen once, without opening any. */
@RunWith(AndroidJUnit4::class)
class LoadsOnDeviceTest {
    @Test
    fun androidAcceptsEveryScreen() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        @Suppress("DEPRECATION") val names = DexFile(app.packageCodePath).entries().toList().filter { it.startsWith("com.devbangs.orbit.") && it.endsWith("Kt") }
        assertTrue("found ${names.size} files", names.size > 40)
        val refused = names.mapNotNull { name ->
            try { Class.forName(name, true, app.classLoader); null } catch (e: VerifyError) { "$name: ${e.message?.take(300)}" } catch (e: Throwable) { null }
        }
        assertEquals("Android refuses these", emptyList<String>(), refused)
    }
}
