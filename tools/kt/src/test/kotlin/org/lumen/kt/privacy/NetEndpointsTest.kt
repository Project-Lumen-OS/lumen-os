// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.privacy

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.ToolError

/** kt net-endpoints on a made-up tree: what counts as an address, what is Lumen code, and every rule of the guard. */
class NetEndpointsTest {
    @TempDir
    lateinit var tmp: Path
    private lateinit var g: File

    private fun put(rel: String, text: String) = File(g, rel).apply { parentFile.mkdirs(); writeText(text) }

    private fun row(host: String, path: String = "-", kind: String = "out", owner: String = "third",
                    switch: String = "none") = listOf(host, path, kind, owner, switch, "why", "what", "where").joinToString("\t")

    private fun check(files: List<String>, vararg rows: String): List<String> {
        val errors = ArrayList<String>()
        val r = NetEndpoints.rows(rows.joinToString("\n"), errors)
        return errors + NetEndpoints.check(NetEndpoints.scan(g, files), r)
    }

    /** the rows every tree needs: the Lumen domains of LumenServers */
    private val lumen = arrayOf(row("stats.lumen-os.net", owner = "lumen", switch = "no_contact, stats"))

    @BeforeEach
    fun tree() {
        g = tmp.toFile()
        put("apps/a/src/A.java", "String S = \"https://stats.lumen-os.net/lumen/v1/ping\";")
    }

    @Test
    fun hosts() {
        assertThat(NetEndpoints.host("Stats.Lumen-OS.net")).isEqualTo("stats.lumen-os.net")
        assertThat(NetEndpoints.host("127.0.0.1")).isEqualTo("127.0.0.1")
        assertThat(NetEndpoints.host("example.com.")).isEqualTo("example.com")
        assertThat(NetEndpoints.host("localhost")).isNull()          // loopback by name, no address of the world
        assertThat(NetEndpoints.host("PROJECTOR")).isNull()          // a placeholder in a text
        assertThat(NetEndpoints.host("github")).isNull()             // a pattern cut at its escaped dot
        assertThat(NetEndpoints.host("1.2")).isNull()
    }

    @Test
    fun lumenCode() {
        assertThat(NetEndpoints.lumenCode("apps/home/src/A.java")).isTrue()
        assertThat(NetEndpoints.lumenCode("apps/store/assets/lumen_store/catalog_url.txt")).isTrue()
        assertThat(NetEndpoints.lumenCode("apps/home/test/A.java")).isFalse()
        assertThat(NetEndpoints.lumenCode("apps/x/tests/a.sh")).isFalse()
        assertThat(NetEndpoints.lumenCode("apps/airplay/jni/third_party/x.c")).isFalse()
        assertThat(NetEndpoints.lumenCode("apps/airplay/jni/patches/a.patch")).isFalse()
        assertThat(NetEndpoints.lumenCode("apps/sdk/framework.jar")).isFalse()
        assertThat(NetEndpoints.lumenCode("apps/home/README.md")).isFalse()
        assertThat(NetEndpoints.lumenCode("apps/test.java")).isTrue()   // a file named test is code
    }

    @Test
    fun green() {
        assertThat(check(listOf("apps/a/src/A.java"), *lumen)).isEmpty()
    }

    @Test
    fun newHostIsRed() {
        put("apps/b/src/B.java", "x(\"https://tracker.example.com/collect?id=\" + id);")
        val e = check(listOf("apps/a/src/A.java", "apps/b/src/B.java"), *lumen)
        assertThat(e).hasSize(1)
        assertThat(e[0]).contains("tracker.example.com (named in apps/b/src/B.java) has no row")
        assertThat(check(listOf("apps/a/src/A.java", "apps/b/src/B.java"), *lumen, row("tracker.example.com"))).isEmpty()
    }

    @Test
    fun binaryAndUnlistedFilesAreNotRead() {
        File(g, "apps/b/lib.so").apply { parentFile.mkdirs(); writeBytes(byteArrayOf(0, 1) + "https://x.example.com".toByteArray()) }
        assertThat(check(listOf("apps/a/src/A.java", "apps/b/lib.so"), *lumen)).isEmpty()
    }

    @Test
    fun staleRowIsRed() {
        val e = check(listOf("apps/a/src/A.java"), *lumen, row("gone.example.com"))
        assertThat(e).hasSize(1)
        assertThat(e[0]).contains("no Lumen code names gone.example.com any more")
        // a listener is no URL: its row stays without a file naming it
        assertThat(check(listOf("apps/a/src/A.java"), *lumen, row("-", "-", "listen", "lumen", "network_control"))).isEmpty()
        // what Lumen Installer calls from its own repository stays in the published list
        assertThat(check(listOf("apps/a/src/A.java"), *lumen,
            row("gone.example.com").replace("\twhere", "\tLumen Installer, a repository of its own (A)"))).isEmpty()
    }

    @Test
    fun lumenServerMustBeCutAndSaySo() {
        put("apps/b/src/B.java", "\"https://tracker.example.com/\"")
        val files = listOf("apps/a/src/A.java", "apps/b/src/B.java")
        // a server of ours that No contact would not cut
        assertThat(check(files, *lumen, row("tracker.example.com", owner = "lumen", switch = "no_contact")).joinToString())
            .contains("does not cut it")
        // ours, cut, but the switch column does not say so
        assertThat(check(files, row("stats.lumen-os.net", owner = "lumen", switch = "stats"), row("tracker.example.com")).joinToString())
            .contains("switch names no_contact")
        // only Lumen Installer on the stock system calls it: its own switches there
        assertThat(check(files, row("stats.lumen-os.net", owner = "lumen", switch = "stock_side: the card"),
            row("tracker.example.com"))).isEmpty()
        // cut by No contact but listed as someone else's
        assertThat(check(files, row("stats.lumen-os.net", owner = "third"), row("tracker.example.com")).joinToString())
            .contains("is cut by No contact (LumenServers) but its row says owner third")
        // a text that names our site is no contact: no switch asked
        assertThat(check(files, *lumen, row("tracker.example.com", kind = "ref"))).isEmpty()
    }

    @Test
    fun githubPathsOfOurs() {
        put("apps/b/src/B.java", "\"https://github.com/Project-Lumen-OS/lumen-os/releases\" + \"https://github.com/MindTheGapps/x\"")
        val files = listOf("apps/a/src/A.java", "apps/b/src/B.java")
        val ours = row("github.com", "/Project-Lumen-OS/", owner = "lumen", switch = "no_contact")
        assertThat(check(files, *lumen, ours, row("github.com", "/MindTheGapps/"))).isEmpty()
        assertThat(check(files, *lumen, row("github.com", "/Project-Lumen-OS/")).joinToString()).contains("is cut by No contact")
    }

    @Test
    fun everyLumenDomainHasARow() {
        val e = check(emptyList())
        assertThat(e).containsExactly("LumenServers.DOMAINS names lumen-os.net but ${NetEndpoints.TABLE} has no row of it")
    }

    /** mode 000 on a path for the body, then rwx again (a TempDir is removed after); void for a user no mode binds (root) */
    private fun noAccess(rel: String, body: () -> Unit) {
        val p = File(g, rel).toPath()
        try {
            Files.setPosixFilePermissions(p, emptySet())
            assumeFalse(Files.isReadable(p), "mode 000 does not stop this user, so the test would prove nothing")
            body()
        } finally {
            Files.setPosixFilePermissions(p, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"))
        }
    }

    @Test
    fun theAddressScanStopsOnAFileItCannotRead() {
        for (path in listOf("docs/a.md", "docs/keep/c.md", "docs/sub/deep/b.md")) put(path, "clean\n")
        noAccess("docs/a.md") { assertThrows(ToolError::class.java) { NetEndpoints.scan(g, listOf("docs/a.md")) } }
        noAccess("docs/keep") { assertThrows(ToolError::class.java) { NetEndpoints.scan(g, listOf("docs/keep/c.md")) } }
        noAccess("docs/sub") { assertThrows(ToolError::class.java) { NetEndpoints.scan(g, listOf("docs/sub/deep/b.md")) } }
    }

    @Test
    fun aFileThatIsNotThereHasNoAddress() = assertThat(NetEndpoints.scan(g, listOf("docs/gone.md", "docs/dropped/x.md"))).isEmpty()

    @Test
    fun largeTextFilesAreReadToTheEnd() {
        put("apps/b/src/big.js", ("x".repeat(99) + "\n").repeat(50_000) + "\"https://tracker.example.com/collect\"\n")
        assertThat(NetEndpoints.scan(g, listOf("apps/b/src/big.js")).keys).containsExactly("tracker.example.com")
    }

    @Test
    fun format() {
        val errors = ArrayList<String>()
        NetEndpoints.rows("# a comment\n\nonly\ttwo\n" + row("a.example.com", kind = "push") + "\n" +
            row("b.example.com", owner = "nobody") + "\n" + row("c.example.com", path = "x") + "\n" +
            row("not a host"), errors)
        assertThat(errors).hasSize(5)
        assertThat(errors[0]).contains(":3: 8 tab-separated columns")
        assertThat(errors.joinToString()).contains("kind push")
        assertThat(errors.joinToString()).contains("owner nobody")
        assertThat(errors.joinToString()).contains("path x")
        assertThat(errors.joinToString()).contains("not a host is not a host name")
    }
}
