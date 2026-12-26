// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import java.net.URLClassLoader
import javax.tools.ToolProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.put

/**
 * Which calls of AIDL V3 go to the supplicant (lineage/patches/wifi): a wrong one drops the P2P interface, and screen mirroring with it. The class is one of
 * Android and lies in the patch alone, so it is taken from there and compiled. Whether the patch belongs to the pinned sources is asked by every build of a base.
 */
class WifiPatchTest {
    @TempDir
    lateinit var dir: File

    /** The `.hash` of version 3 in hardware/interfaces of AOSP. */
    private val frozen = "55b58c9bd6d40c1459073b5d03f4ede5cfc9a212"
    /** What the vendors with a MediaTek TV chip have: version 3 from before it was frozen. */
    private val draft = "4652398bc565e185ec0799d2a9ea9db1774710bc"
    private val connect = "connectWithParams"
    private val find = "findWithParams"
    private val listen = "configureExtListenWithParams"

    private val type: Class<*> by lazy {
        val patch = File(System.getProperty("repository"), "lineage/patches/wifi/0001-p2p-supplicant-v3-snapshot.patch")
        val made = SourcePatch.parse(patch.readBytes()).files.single { it.creates }
        val source = dir.put(made.path, String(made.apply(ByteArray(0))))
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", "$dir/classes", "$source"), "the class needs nothing but the JDK")
        URLClassLoader(arrayOf(File(dir, "classes/").toURI().toURL())).loadClass("com.android.server.wifi.p2p.SupplicantP2pV3Calls")
    }

    private inner class Calls(private val of: Any) {
        fun open() = listOf(connect, find, listen).filter { type.getMethod("has", String::class.java).invoke(of, it) as Boolean }
        /** Whether the answer [message] of the call says that the supplicant does not know it. */
        fun failed(call: String, message: String?) = type.getMethod("dropIfUnimplemented", String::class.java, String::class.java).invoke(of, call, message) as Boolean
        override fun toString() = of.toString()
    }

    private fun supplicant(version: Int, hash: String?) = Calls(type.getMethod("of", Int::class.java, String::class.java).invoke(null, version, hash))

    @Test
    fun `only the frozen version 3 gets its calls`() {
        assertEquals(emptyList<String>(), Calls(type.getMethod("none").invoke(null)).open(), "before there is an interface")
        val others = listOf(1 to null, 2 to null, 2 to frozen, -1 to frozen, 3 to draft, 3 to null, 3 to "notfrozen", 3 to frozen.uppercase(), 3 to "$frozen ", 4 to "0".repeat(40))
        for ((version, hash) in others) assertEquals(emptyList<String>(), supplicant(version, hash).open(), "version $version, hash $hash")
        for (version in 3..4) assertEquals(listOf(connect, find, listen), supplicant(version, frozen).open(), "version $version")
    }

    @Test
    fun `a call that the supplicant does not know is not sent again`() {
        val calls = supplicant(3, frozen)
        for (other in listOf("Method $connect is unimplemented.", "Failed transaction", null, "Method $find is unimplemented")) assertTrue(!calls.failed(find, other), "$other")
        assertEquals(listOf(connect, find, listen), calls.open())
        assertTrue(calls.failed(find, "Method $find is unimplemented."))
        assertEquals(listOf(connect, listen), calls.open())
        assertTrue(calls.failed(listen, "Method $listen is unimplemented.") && calls.failed(connect, "Method $connect is unimplemented."))
        assertTrue(calls.failed(connect, "Method $connect is unimplemented."), "a second time: the caller still takes the call of version 2")
        assertEquals(emptyList<String>(), calls.open())
    }

    @Test
    fun `the log says which one it is`() {
        supplicant(3, draft).toString().let { assertTrue(draft in it && "V2 calls" in it, it) }
        supplicant(3, frozen).toString().let { assertTrue("frozen V3" in it && connect in it, it) }
    }
}
