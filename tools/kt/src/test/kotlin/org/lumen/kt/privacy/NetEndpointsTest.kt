// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.privacy

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.ToolError
import org.lumen.kt.Tree

/** kt net-endpoints on a made-up tree: what counts as an address, what is Lumen code, and every rule of the guard. */
class NetEndpointsTest {
    @TempDir
    lateinit var tmp: Path
    private lateinit var g: File

    /** rot13 of TEXT: the form the retired domain is stored in (no file of the tree spells the name itself) */
    private fun rot13(text: String) = text.map { c ->
        when (c) {
            in 'a'..'z' -> 'a' + (c - 'a' + 13) % 26
            in 'A'..'Z' -> 'A' + (c - 'A' + 13) % 26
            else -> c
        }
    }.joinToString("")

    /** the retired domain, decoded here from its encoded form; every probe string below is built from these */
    private val D = rot13("cebzcg.nm")
    private val P = D.substringBefore('.')
    private val Z = D.substringAfter('.')
    /** the name in capitals, and in mixed case (a capitalised first label, a capital second one) */
    private val DU = D.uppercase()
    private val DM = P.replaceFirstChar { it.uppercase() } + "." + Z.uppercase()

    /** the bytes of TEXT as hex digits, in lower or upper case */
    private fun hex(text: String, upper: Boolean) =
        text.toByteArray().joinToString("") { (if (upper) "%02X" else "%02x").format(it) }

    private fun put(rel: String, text: String) = File(g, rel).apply { parentFile.mkdirs(); writeText(text) }

    private fun row(host: String, path: String = "-", kind: String = "out", owner: String = "third",
                    switch: String = "none") = listOf(host, path, kind, owner, switch, "why", "what", "where").joinToString("\t")

    private fun check(files: List<String>, vararg rows: String): List<String> {
        val errors = ArrayList<String>()
        val r = NetEndpoints.rows(rows.joinToString("\n"), errors)
        return errors + NetEndpoints.check(NetEndpoints.scan(g, files), r)
    }

    /** git -C g ARGS, which must succeed */
    private fun git(vararg a: String) {
        val r = Tree.exec(listOf("git", "-C", g.path) + a, null)
        assertWithMessage("git ${a.joinToString(" ")}: ${String(r.err)}").that(r.rc).isEqualTo(0)
    }

    /** a shell script in g, which must succeed (file names of raw bytes, which no Java String can make) */
    private fun sh(script: String) {
        val r = Tree.exec(listOf("sh", "-c", script), g)
        assertWithMessage("sh: ${String(r.err)}").that(r.rc).isEqualTo(0)
    }

    /** g as a repository with every file in it tracked (in the index; nothing committed) */
    private fun trackAll() {
        git("init", "-q")
        git("add", "-A")
    }

    /** a repo in g with the given files (name -> bytes) tracked */
    private fun track(files: Map<String, ByteArray>) {
        for ((n, b) in files) File(g, n).apply { parentFile.mkdirs(); writeBytes(b) }
        trackAll()
    }

    /** the guard's retired-domain findings over g, each as "path:line[ (working tree)]" */
    private fun red() = NetEndpoints.retiredInTree(g).map { it.substringBefore(": names") }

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

    @Test
    fun retiredDomainIsRedAnywhere() {
        // the guard holds the name encoded; decoded it is the one the probes below are built from
        assertThat(NetEndpoints.RETIRED).containsExactly(D)
        assertThat(NetEndpoints.unrot("Ab.Zz-9")).isEqualTo(rot13("Ab.Zz-9"))
        assertThat(NetEndpoints.unrot(NetEndpoints.unrot("Ab.Zz-9"))).isEqualTo("Ab.Zz-9")
        put("apps/b/test/T.java", "String U = \"https://${D}/lumen/v1/ping\";")
        put("docs/privacy/x.md", "the old address\nsee ${DM} for it\n")
        put("tools/devices/r.txt", "https://a.${D}/lumen/v1/report\n")
        put("tools/stats/server/deploy/nginx-gate-forward.conf", "server_name ${D};")
        put("CHANGELOG-next.md", "- moved off ${D}")
        put("apps/c/src/C.java", "\"https://${D}ure.example\" + \"x${D}\" + \"${P}-${Z}\"")
        File(g, "apps/d/lib.so").apply { parentFile.mkdirs(); writeBytes(byteArrayOf(0, 1) + "${D}".toByteArray()) }
        trackAll()
        // the NUL-containing apps/d/lib.so is searched by bytes like the text files; no path is exempt
        assertThat(red()).containsExactly("CHANGELOG-next.md:1", "apps/b/test/T.java:1", "apps/d/lib.so:1",
            "docs/privacy/x.md:2", "tools/devices/r.txt:1", "tools/stats/server/deploy/nginx-gate-forward.conf:1").inOrder()
        // the message does not spell the name itself
        val first = NetEndpoints.retiredInTree(g)[0]
        assertThat(first).contains("names a retired domain: every Lumen server is a name under lumen-os.net")
        assertThat(first.lowercase()).doesNotContain(D)
    }

    @Test
    fun noPathIsExempt() {
        // the old alias files, a stray note beside them, the changelog and the guard's own files are red like any other
        put("tools/stats/server/deploy/NOTES.md", "the alias:\nhttps://${D}/lumen/v1/ping\n")
        put("tools/stats/server/deploy/gate-forward.sh.bak", "server_name ${D};")
        put("tools/stats/server/deploy/sub/nginx-gate-forward.conf", "server_name ${D};")
        put("tools/stats/server/deploy/gate-forward.sh", "server_name ${D};")
        put("CHANGELOG-next.md", "- moved off ${D}")
        put("tools/kt/src/main/kotlin/org/lumen/kt/privacy/NetEndpoints.kt", "val RETIRED = listOf(\"${D}\")")
        trackAll()
        assertThat(red()).containsExactly("CHANGELOG-next.md:1", "tools/kt/src/main/kotlin/org/lumen/kt/privacy/NetEndpoints.kt:1",
            "tools/stats/server/deploy/NOTES.md:2", "tools/stats/server/deploy/gate-forward.sh:1",
            "tools/stats/server/deploy/gate-forward.sh.bak:1", "tools/stats/server/deploy/sub/nginx-gate-forward.conf:1")
            .inOrder()
    }

    @Test
    fun largeTextFilesAreReadToTheEnd() {
        // 5 MB of text (over the old 4 MiB cut), the retired name on its last line and a new host just before it
        val f = File(g, "docs/big.txt")
        f.parentFile.mkdirs()
        f.bufferedWriter().use { w ->
            val filler = "x".repeat(99) + "\n"
            repeat(50_000) { w.write(filler) }
            w.write("\"https://tracker.example.com/collect\"\n")
            w.write("fallback https://${D}/lumen/v1/report\n")
        }
        assertThat(f.length()).isGreaterThan(5_000_000L)
        val code = File(g, "apps/b/src/big.js").apply { parentFile.mkdirs(); f.copyTo(this) }
        assertThat(code.length()).isGreaterThan(5_000_000L)
        assertThat(NetEndpoints.scan(g, listOf("apps/b/src/big.js")).keys).containsExactly("tracker.example.com", "${D}")
        // a NUL in the first bytes does not hide the word either: every file is searched by bytes, whatever its size
        File(g, "apps/b/blob.bin").writeBytes(byteArrayOf(1, 0, 2) + f.readBytes())
        trackAll()
        assertThat(red()).containsExactly("apps/b/blob.bin:50002", "apps/b/src/big.js:50002", "docs/big.txt:50002").inOrder()
    }

    @Test
    fun onlyTrackedPathsAreTheTrees() {
        put("apps/b/src/B.java", "\"https://${D}/x\"")
        put("apps/c/src/C.java", "nothing")
        git("init", "-q")
        assertThat(red()).isEmpty()          // untracked: not the tree's
        git("add", "-A")
        assertThat(red()).containsExactly("apps/b/src/B.java:1")
        // git's binary attribute does not hide a text file from the guard, nor does its size
        put(".gitattributes", "*.json binary\n")
        put("tools/devices/catalog.json", "{\"reports\": [\"https://${D}/lumen/v1/report\"]}\n")
        File(g, "docs/big.md").apply {
            parentFile.mkdirs()
            bufferedWriter().use { w -> repeat(52_000) { w.write("y".repeat(99) + "\n") }; w.write("${D}\n") }
        }
        git("add", "-A")
        assertThat(red()).containsExactly("apps/b/src/B.java:1", "docs/big.md:52001", "tools/devices/catalog.json:1").inOrder()
    }

    @Test
    fun oddFileNamesAreSearchedToo() {
        // a name with non-ASCII, quote, backslash or control characters: found, named exactly and read
        val word = "see https://${D}/lumen/v1/ping\n".toByteArray()
        val names = listOf("docs/privacy/переезд.md", "docs/privacy/two words.md", "docs/privacy/q\"uote'd.md",
            "docs/privacy/back\\slash.md", "docs/privacy/tab\there.md", "docs/privacy/日本語 ü.txt", "docs/ok.md")
        track(names.associateWith { word } + mapOf("docs/privacy/clean.md" to "nothing\n".toByteArray()))
        // a control character puts the name in quotes with escapes, like git
        val shown = names.map { if ('\t' in it) "\"" + it.replace("\t", "\\t") + "\"" else it }
        assertThat(red()).containsExactlyElementsIn(shown.sorted().map { "$it:1" }).inOrder()
    }

    @Test
    fun aNameThatIsNoUtf8IsReadByItsBytes() {
        // docs/<FF>.md names the word; docs/<EF BF BD>.md, the file a lossy decoding of that name (U+FFFD) opens, is
        // clean: the guard must read the first one by its bytes
        sh("mkdir -p docs && printf 'see https://${D}/x\\n' > \"\$(printf 'docs/\\377.md')\" && " +
            "printf 'nothing\\n' > \"\$(printf 'docs/\\357\\277\\275.md')\"")
        trackAll()
        // the index's copy is read by its bytes; the working tree's copy has no Java name that opens it: red too
        val r = red()
        assertThat(r).hasSize(2)
        assertThat(r[0]).isEqualTo("\"docs/\\377.md\":1")
        assertThat(r[1]).startsWith("\"docs/\\377.md\" (working tree): a tracked path that cannot be opened by its name")
        // the address scan opens files by name: such a name under the Lumen code roots is red there
        sh("printf 'https://tracker.example.com/\\n' > \"\$(printf 'apps/a/src/\\377.java')\"")
        git("add", "-A")
        assertThat(NetEndpoints.undecodableNames(g)).containsExactly("\"apps/a/src/\\377.java\": a tracked file whose " +
            "name is no valid UTF-8: the address scan cannot open it, rename it")
    }

    @Test
    fun aSymbolicLinkIsReadAsItsTarget() {
        // a link's content is its target text: git keeps it as the blob of the link
        File(g, "docs").mkdirs()
        Files.createSymbolicLink(File(g, "docs/old-server").toPath(), Paths.get("https:", "${D}", "lumen"))
        Files.createSymbolicLink(File(g, "docs/ok").toPath(), Paths.get("clean"))
        trackAll()
        assertThat(red()).containsExactly("docs/old-server (link target)", "docs/old-server:1").inOrder()
        // a link changed only in the working tree
        File(g, "docs/ok").delete()
        Files.createSymbolicLink(File(g, "docs/ok").toPath(), Paths.get("${D}"))
        assertThat(red()).containsExactly("docs/ok (link target, working tree)", "docs/ok:1 (working tree)",
            "docs/old-server (link target)", "docs/old-server:1").inOrder()
    }

    @Test
    fun theIndexAndTheWorkingTreeAreBothRead() {
        put("docs/staged.md", "https://${D}/x\n")
        put("docs/edited.md", "clean\n")
        trackAll()
        put("docs/staged.md", "clean now, but the index still holds the word\n")   // the word only in the index
        put("docs/edited.md", "line\nhttps://${D}/y\n")                      // the word only in the working tree
        assertThat(red()).containsExactly("docs/edited.md:2 (working tree)", "docs/staged.md:1").inOrder()
        // the same content in both: named once
        git("add", "-A")
        assertThat(red()).containsExactly("docs/edited.md:2")
    }

    @Test
    fun aFileRemovedFromTheCheckoutIsStillReadInTheIndex() {
        track(mapOf("docs/a.md" to "${D}\n".toByteArray()))
        File(g, "docs/a.md").delete()
        // the next commit would still carry it
        assertThat(red()).containsExactly("docs/a.md:1")
    }

    @Test
    fun anyFailureOfGitIsRed() {
        track(mapOf("docs/a.md" to "clean\n".toByteArray()))
        assertThat(NetEndpoints.retiredInTree(g)).isEmpty()
        // an index entry whose object is gone: git cat-file says missing
        val sha = String(Tree.exec(listOf("git", "-C", g.path, "rev-parse", ":docs/a.md"), null).out).trim()
        assertThat(File(g, ".git/objects/${sha.take(2)}/${sha.drop(2)}").delete()).isTrue()
        assertThat(NetEndpoints.retiredInTree(g).single()).contains("could not read the tree, so it is not proven clean")
        // a broken index: every git command exits 128
        File(g, ".git/index").writeBytes("not an index".toByteArray())
        assertThat(NetEndpoints.retiredInTree(g).single()).contains("could not read the tree, so it is not proven clean")
    }

    @Test
    fun binaryFilesAreSearchedByBytes() {
        val word = "${D}".toByteArray()
        track(mapOf(
            "apps/x/lib.so" to byteArrayOf(0x7f, 0x45, 0, 0, 1) + word + byteArrayOf(0, 2),
            "apps/x/late.bin" to ByteArray(20_000) + "\nhttps://${D}/x\u0000".toByteArray(),
            "apps/x/clean.bin" to byteArrayOf(0, 1, 2) + "x${D} ${D}ure ${P}-${Z}".toByteArray()))
        assertThat(red()).containsExactly("apps/x/late.bin:2", "apps/x/lib.so:1").inOrder()
    }

    @Test
    fun theWordIsFoundAcrossReadWindows() {
        // the word (and a longer name containing it) at every offset around the edges of the read windows
        fun file(at: Int, word: String): ByteArray {
            val b = ByteArray(200_000) { if (it % 100 == 99) '\n'.code.toByte() else ' '.code.toByte() }
            word.toByteArray().copyInto(b, at)
            return b
        }
        fun lines(b: ByteArray) = NetEndpoints.eachByteLine(b.inputStream(),
            Regex("(?<![A-Za-z0-9-])${P}\\.${Z}(?![A-Za-z0-9-])", RegexOption.IGNORE_CASE))
        // the window cuts of a 64 KiB read fall near 65408, 130944 and 196480
        val offsets = (65_300..65_560) + (130_850..131_050) + (196_400..196_600)
        for (at in offsets) {
            // a match that crosses a line end (the '\n' every 100 bytes) is two names, not one: keep to a line
            val line = at / 100 + 1
            if (at % 100 <= 90) assertThat(lines(file(at, "${D}"))).containsExactly(line)
            if (at % 100 <= 89) assertThat(lines(file(at, "x${D}"))).isEmpty()
        }
    }

    /** a zip of the given members (deflated) */
    private fun zip(vararg members: Pair<String, ByteArray>): ByteArray {
        val o = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(o).use { z ->
            for ((n, b) in members) {
                z.putNextEntry(java.util.zip.ZipEntry(n))
                z.write(b)
                z.closeEntry()
            }
        }
        return o.toByteArray()
    }

    private fun gz(b: ByteArray) =
        java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    private fun deflate(b: ByteArray) =
        java.io.ByteArrayOutputStream().also { o -> java.util.zip.DeflaterOutputStream(o).use { it.write(b) } }.toByteArray()

    /** a PNG of its signature, IHDR, one chunk TYPE with DATA and IEND, each with its CRC (the guard reads no pixels) */
    private fun png(type: String, data: ByteArray): ByteArray =
        pngOf("IHDR" to ByteArray(13), type to data, "IEND" to ByteArray(0))

    /** a PNG of its signature and the given chunks in this order, each with its CRC */
    private fun pngOf(vararg chunks: Pair<String, ByteArray>): ByteArray {
        val o = java.io.ByteArrayOutputStream()
        val d = java.io.DataOutputStream(o)
        d.write(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a))
        for ((t, b) in chunks) {
            d.writeInt(b.size)
            d.write(t.toByteArray())
            d.write(b)
            d.writeInt(java.util.zip.CRC32().apply { update(t.toByteArray()); update(b) }.value.toInt())
        }
        return o.toByteArray()
    }

    @Test
    fun aPathNamingTheWordIsRedWhateverItHolds() {
        val clean = "nothing\n".toByteArray()
        track(mapOf(
            "docs/${D}" to clean,
            "docs/${DM}/readme.md" to clean,       // any case, a folder too
            "docs/${P}/${Z}.txt" to clean,             // a separator in place of the dot
            "docs/${P}\\${Z}.md" to clean,             // a backslash in place of the dot
            "docs/backup-${D}-copy" to clean,     // inside a longer word: a path names it wherever it stands
            "docs/x${D}.md" to clean, "docs/${D}ure.md" to clean, "docs/old_${P}/${Z}_notes.txt" to clean,
            "docs/a.md" to clean, "docs/${P}-${Z}.md" to clean, "docs/${P}${Z}.md" to clean))
        // a name of raw bytes that is no UTF-8
        sh("printf 'nothing\\n' > \"\$(printf 'docs/\\377${D}')\"")
        git("add", "-A")
        // a submodule entry (no content in this repository) named after it
        git("update-index", "--add", "--cacheinfo", "160000,${"1".repeat(40)},vendor/${D}")
        val r = red()
        assertThat(r.filter { "(path)" in it }).containsExactly("\"docs/\\377${D}\" (path)",
            "docs/${DM}/readme.md (path)", "docs/backup-${D}-copy (path)", "docs/old_${P}/${Z}_notes.txt (path)",
            "docs/${D} (path)", "docs/${D}ure.md (path)", "docs/${P}/${Z}.txt (path)", "docs/${P}\\${Z}.md (path)",
            "docs/x${D}.md (path)", "vendor/${D} (path)").inOrder()
        // and nothing else but the name no Java name opens in the working tree
        assertThat(r.filter { "(path)" !in it }.single()).contains("(working tree): a tracked path that cannot be opened")
        assertThat(NetEndpoints.pathNamesRetired("docs/a.md".toByteArray())).isFalse()
        assertThat(NetEndpoints.pathNamesRetired("docs/${P}-${Z}.md".toByteArray())).isFalse()
    }

    @Test
    fun aGitlinkPlaceHoldingAFileIsRead() {
        track(mapOf("docs/a.md" to "clean\n".toByteArray()))
        // gitlinks (submodule entries): one whose place holds a file, one a link, one the usual folder, one nothing
        for (p in listOf("vendor/sub", "vendor/link", "vendor/dir", "vendor/gone")) {
            git("update-index", "--add", "--cacheinfo", "160000,${"1".repeat(40)},$p")
        }
        put("vendor/sub", "https://${D}/x\n")
        Files.createSymbolicLink(File(g, "vendor/link").toPath(), Paths.get("${D}"))
        put("vendor/dir/inside.txt", "the submodule's own files are not this repository's\n")
        assertThat(red()).containsExactly("vendor/link (link target, working tree)", "vendor/link:1 (working tree)",
            "vendor/sub:1 (working tree)").inOrder()
    }

    /** a tar of the files under the folder SRC of g (GNU or BSD tar, FORMAT its --format), gzipped when GZ */
    private fun tar(out: String, src: String, format: String, gz: Boolean): ByteArray {
        sh("tar -c${if (gz) "z" else ""}f '$out' --format=$format -C '$src' .")
        return File(g, out).readBytes().also { File(g, out).delete() }
    }

    @Test
    fun tarMemberNamesAreJudged() {
        val clean = "nothing here\n"
        put("t1/${P}/${Z}", clean)
        val deep = "d".repeat(60) + "/" + "e".repeat(60)
        put("t2/$deep/${D}.txt", clean)                   // over 100 bytes: GNU long name / pax path
        put("t3/ok.txt", clean)
        File(g, "t4").mkdirs()
        Files.createSymbolicLink(File(g, "t4/l").toPath(), Paths.get("../${D}"))   // a link's target
        val files = mapOf(
            "a/name.tgz" to tar("x.tgz", "t1", "ustar", true),
            "a/name.tar" to tar("x.tar", "t1", "pax", false),
            "a/gnu.tgz" to tar("x.tgz", "t2", "gnu", true),
            "a/pax.tar" to tar("x.tar", "t2", "pax", false),
            "a/link.tar" to tar("x.tar", "t4", "ustar", false),
            "a/clean.tgz" to tar("x.tgz", "t3", "ustar", true))
        for (t in listOf("t1", "t2", "t3", "t4")) File(g, t).deleteRecursively()
        track(files)
        val r = red()
        assertThat(r.map { it.substringBefore('!').substringBefore(':') }.toSet())
            .containsExactly("a/gnu.tgz", "a/link.tar", "a/name.tar", "a/name.tgz", "a/pax.tar")
        assertThat(r).containsAtLeast("a/name.tgz!gunzip!./${P}/${Z} (member name)", "a/name.tar!./${P}/${Z} (member name)",
            "a/gnu.tgz!gunzip!./$deep/${D}.txt (member name)", "a/pax.tar!./$deep/${D}.txt (member name)",
            "a/link.tar!./l -> ../${D} (link target)")
    }

    @Test
    fun brokenOrCutArchivesAreRed() {
        val clean = "nothing here\n".toByteArray()
        val z = zip("ok.txt" to clean, "more.txt" to clean)
        val p = png("zTXt", "Comment\u0000\u0000".toByteArray() + deflate(clean))
        put("t/ok.txt", "nothing\n")
        val t = tar("x.tar", "t", "ustar", false)
        File(g, "t").deleteRecursively()
        val badCrc = p.copyOf().also { it[it.size - 13] = (it[it.size - 13] + 1).toByte() }   // the CRC of the zTXt
        val badSum = t.copyOf().also { it[0] = 'X'.code.toByte() }                            // a name byte, same checksum field
        track(mapOf(
            "a/sig.zip" to byteArrayOf(0x50, 0x4b, 3, 4),
            "a/cut.zip" to z.copyOf(z.size - 30),                // the central directory's end is gone
            "a/half.zip" to z.copyOf(z.size / 2),
            "a/sig.png" to p.copyOf(8),
            "a/cut.png" to p.copyOf(p.size - 12),                // no IEND
            "a/crc.png" to badCrc,
            "a/sig.gz" to byteArrayOf(0x1f, 0x8b.toByte()),
            "a/cut.tar" to t.copyOf(1024),                       // header and data, no end block
            "a/sum.tar" to badSum,
            "a/ok.zip" to z, "a/ok.png" to p, "a/ok.tar" to t, "a/ok.gz" to gz(clean)))
        val r = red()
        assertThat(r.map { it.substringBefore(":") }).containsExactly("a/crc.png", "a/cut.png", "a/cut.tar", "a/cut.zip",
            "a/half.zip", "a/sig.gz", "a/sig.png", "a/sig.zip", "a/sum.tar").inOrder()
        assertThat(r.all { "its content cannot be searched, so it is not proven clean" in it }).isTrue()
    }

    /** the little-endian 32-bit number at AT of B (zip records) */
    private fun le32(b: ByteArray, at: Int) = (0..3).sumOf { (b[at + it].toInt() and 0xff) shl (8 * it) }

    private fun putLe32(b: ByteArray, at: Int, v: Int) {
        for (i in 0..3) b[at + i] = (v ushr (8 * i)).toByte()
    }

    @Test
    fun archivesMustAgreeWithThemselvesToTheEnd() {
        val clean = "nothing here\n".toByteArray()
        // zip: the central directory's record of a member says another CRC than its local header and its bytes
        val z = zip("ok.txt" to clean, "more.txt" to clean)
        val cd = le32(z, z.size - 22 + 16)                                   // the end record names where it starts
        val crcCentral = z.copyOf().also { it[cd + 16] = (it[cd + 16] + 1).toByte() }
        // zip: a member with a local header the central directory does not list (what most readers never see)
        val one = zip("ok.txt" to clean)
        val two = zip("ok.txt" to clean, "hidden.txt" to clean)
        val cd2 = le32(two, two.size - 22 + 16)
        val hidden = two.copyOf(cd2) + one.copyOfRange(le32(one, one.size - 22 + 16), one.size).also {
            putLe32(it, it.size - 22 + 16, cd2)
        }
        // tar: one zero end block only, and data after the two
        put("t/ok.txt", "nothing\n")
        val t = tar("x.tar", "t", "ustar", false)
        File(g, "t").deleteRecursively()
        val end = (t.indexOfLast { it != 0.toByte() } / 512 + 1) * 512                   // the first end block
        val oneEnd = t.copyOf(end + 512)
        val after = t.copyOf().also { it[it.size - 1] = 1 }
        // PNG: a first chunk that is not IHDR, data in IEND, bytes after IEND, a bad IHDR CRC
        val text = "Comment\u0000x".toByteArray()
        val notFirst = pngOf("tEXt" to text, "IHDR" to ByteArray(13), "IEND" to ByteArray(0))
        val iendData = pngOf("IHDR" to ByteArray(13), "IEND" to byteArrayOf(1))
        val trailing = png("tEXt", text) + byteArrayOf(0)
        val ihdrCrc = png("tEXt", text).also { it[8 + 8 + 13] = (it[8 + 8 + 13] + 1).toByte() }
        track(mapOf(
            "a/crc-central.zip" to crcCentral, "a/hidden.zip" to hidden,
            "a/one-end.tar" to oneEnd, "a/after-end.tar" to after,
            "a/not-first.png" to notFirst, "a/iend-data.png" to iendData, "a/trailing.png" to trailing,
            "a/ihdr-crc.png" to ihdrCrc,
            "a/ok.zip" to z, "a/ok.tar" to t, "a/ok.png" to png("tEXt", text)))
        val r = red()
        assertThat(r.map { it.substringBefore(":") }).containsExactly("a/after-end.tar", "a/crc-central.zip",
            "a/hidden.zip", "a/iend-data.png", "a/ihdr-crc.png", "a/not-first.png", "a/one-end.tar", "a/trailing.png")
            .inOrder()
        assertThat(r.all { "its content cannot be searched, so it is not proven clean" in it }).isTrue()
    }

    @Test
    fun aSymbolicLinkTargetIsJudgedAsAPath() {
        fun link(at: String, to: String) {
            File(g, at).apply { parentFile.mkdirs(); delete() }
            Files.createSymbolicLink(File(g, at).toPath(), Paths.get(to))
        }
        // targets that name it only as a path (inside a longer word, a separator for the dot): no content form
        link("docs/l1", "../backup-${D}-copy")
        link("docs/l2", "../old_${P}/${Z}_notes.txt")
        link("docs/ok", "../${P}-${Z}.md")
        link("CHANGELOG-next.md", "docs/backup-${D}-copy")    // a link at the changelog's path is judged too
        put("docs/same", "../x/${D}ure.md")                     // a regular file: these bytes are no path
        trackAll()
        assertThat(red()).containsExactly("CHANGELOG-next.md (link target)", "docs/l1 (link target)",
            "docs/l2 (link target)").inOrder()
        // only in the working tree: a link changed; a regular file of the index replaced by a link of its very bytes
        // (the same object id); a link at a gitlink's place
        link("docs/ok", "x/backup-${D}")
        link("docs/same", "../x/${D}ure.md")
        git("update-index", "--add", "--cacheinfo", "160000,${"1".repeat(40)},vendor/sub")
        link("vendor/sub", "../backup-${D}-copy")
        assertThat(red()).containsExactly("CHANGELOG-next.md (link target)", "docs/l1 (link target)",
            "docs/l2 (link target)", "docs/ok (link target, working tree)", "docs/same (link target, working tree)",
            "vendor/sub (link target, working tree)").inOrder()
    }

    @Test
    fun upperCaseHexAndBase64AreFound() {
        fun b64(s: String) = java.util.Base64.getEncoder().encodeToString(s.toByteArray()) + "\n"
        track(mapOf(
            "docs/b64.txt" to b64("https://${DU}/x").toByteArray(),
            "docs/b64b.txt" to b64("xHTTPS://${DU}/").toByteArray(),
            "docs/hex.txt" to "${hex(DU, false)}\n".toByteArray(),
            "docs/clean.txt" to b64("https://lumen-os.net/x").toByteArray()))
        assertThat(red()).containsExactly("docs/b64.txt:1", "docs/b64b.txt:1", "docs/hex.txt:1").inOrder()
    }

    @Test
    fun noIndexFlagOrFilterHidesTheWorkingTree() {
        val clean = "clean\n".toByteArray()
        track(mapOf("docs/a.md" to clean, "docs/b.md" to clean, "docs/c.md" to clean, "docs/d.txt" to clean))
        git("update-index", "--assume-unchanged", "docs/a.md")
        git("update-index", "--skip-worktree", "docs/b.md")
        git("update-index", "--assume-unchanged", "docs/c.md")
        git("update-index", "--skip-worktree", "docs/c.md")
        // a clean filter would hand git add a copy without the word
        git("config", "filter.hide.clean", "sed s/${P}/xxxxxx/")
        put(".gitattributes", "*.txt filter=hide\n")
        for (f in listOf("docs/a.md", "docs/b.md", "docs/c.md", "docs/d.txt")) put(f, "https://${D}/x\n")
        assertThat(red()).containsExactly("docs/a.md:1 (working tree)", "docs/b.md:1 (working tree)",
            "docs/c.md:1 (working tree)", "docs/d.txt:1 (working tree)").inOrder()
    }

    @Test
    fun theWordIsFoundInTheFormsFilesWriteItIn() {
        fun b64(s: String) = java.util.Base64.getEncoder().encodeToString(s.toByteArray()) + "\n"
        val text = "see https://${D}/x\n"
        val forms = linkedMapOf(
            "utf16le.txt" to ("\uFEFF" + text).toByteArray(Charsets.UTF_16LE),
            "utf16be.txt" to text.toByteArray(Charsets.UTF_16BE),
            "utf32.txt" to text.toByteArray(charset("UTF-32")),
            "regex.kt" to "Regex(\"https://${P}\\\\.${Z}/\")\n".toByteArray(),
            "bracket.md" to "${P}[.]${Z}\n".toByteArray(),
            "spelled.md" to "${P} [dot] ${Z}\n".toByteArray(),
            "percent.txt" to "https%3A%2F%2F${P}%2E${Z}%2F\n".toByteArray(),
            "escaped.json" to "\"https:\\u002f\\u002f${D}\"\n".toByteArray(),
            "entity.html" to "${P}&#46;${Z}\n".toByteArray(),
            "unicode.json" to "\"${P}\\u002e${Z}\"\n".toByteArray(),
            "package.kt" to "package ${Z}.${P}.stats\n".toByteArray(),
            "dns.bin" to byteArrayOf(0, 0, 6) + P.toByteArray() + byteArrayOf(2) + Z.toByteArray() + byteArrayOf(0),
            "hex.txt" to "${hex(D, true)}\n".toByteArray(),
            "b64a.txt" to b64("https://${D}/x").toByteArray(),
            "b64b.txt" to b64("xhttps://${D}/x").toByteArray(),
            "b64c.txt" to b64("xyhttps://${D}/x").toByteArray())
        val clean = mapOf(
            "clean.txt" to "${P}-${Z} ${P}${Z} x${D} ${D}ure ${Z}.${P}er ${P}_${Z} https://lumen-os.net\n".toByteArray(),
            "clean16.txt" to "${P}-${Z} https://lumen-os.net\n".toByteArray(Charsets.UTF_16LE))
        track((forms + clean).mapKeys { "docs/${it.key}" })
        val wide = setOf("utf16le.txt", "utf16be.txt", "utf32.txt")
        assertThat(red()).containsExactlyElementsIn(forms.keys.sorted().map {
            "docs/$it:1" + if (it in wide) " (NUL bytes dropped)" else ""
        }).inOrder()
    }

    @Test
    fun packedContentIsOpened() {
        val word = "see https://${D}/x\n".toByteArray()
        val clean = "nothing here\n".toByteArray()
        track(mapOf(
            "a/in.zip" to zip("lib/readme.txt" to word, "ok.txt" to clean),
            "a/name.zip" to zip("${D}/readme.txt" to clean),
            "a/nested.zip" to zip("inner.jar" to zip("x/y.txt" to word)),
            "a/text.gz" to gz(word),
            "a/tar.tgz" to gz(ByteArray(512) + word + ByteArray(512)),
            "a/icon.png" to png("zTXt", "Comment\u0000\u0000".toByteArray() + deflate(word)),
            "a/itxt.png" to png("iTXt", "Source\u0000\u0001\u0000en\u0000\u0000".toByteArray() + deflate(word)),
            "a/clean.zip" to zip("ok.txt" to clean),
            "a/clean.gz" to gz(clean),
            "a/clean.png" to png("zTXt", "Comment\u0000\u0000".toByteArray() + deflate(clean))))
        val r = red()
        assertThat(r.map { it.substringBefore('!').substringBefore(':') }.toSet()).containsExactly("a/icon.png",
            "a/in.zip", "a/itxt.png", "a/name.zip", "a/nested.zip", "a/tar.tgz", "a/text.gz")
        assertThat(r).containsAtLeast("a/icon.png!zTXt:1", "a/in.zip!lib/readme.txt:1", "a/itxt.png!iTXt:1",
            "a/name.zip!${D}/readme.txt (member name)", "a/nested.zip!inner.jar!x/y.txt:1", "a/tar.tgz!gunzip:1",
            "a/text.gz!gunzip:1")
    }

    @Test
    fun contentTheGuardCannotOpenIsRed() {
        var deep = "${D}\n".toByteArray()
        repeat(5) { deep = zip("d.zip" to deep) }
        track(mapOf(
            "a/x.xz" to byteArrayOf(0xfd.toByte(), 0x37, 0x7a, 0x58, 0x5a, 0, 1, 2),
            "a/x.zst" to byteArrayOf(0x28, 0xb5.toByte(), 0x2f, 0xfd.toByte(), 1),
            "a/broken.gz" to byteArrayOf(0x1f, 0x8b.toByte(), 8, 0, 1, 2, 3),
            "a/deep.zip" to deep,
            "a/ok.txt" to "clean\n".toByteArray()))
        val r = red()
        assertThat(r.map { it.substringBefore(":") }).containsExactly("a/broken.gz", "a/deep.zip", "a/x.xz", "a/x.zst").inOrder()
        assertThat(r.all { "its content cannot be searched, so it is not proven clean" in it }).isTrue()
        // a FIFO in place of a tracked file is never opened (it would block the guard) and is red
        File(g, "a/ok.txt").delete()
        sh("mkfifo a/ok.txt")
        assertThat(red().single { it.startsWith("a/ok.txt") }).contains("neither a file nor a symbolic link")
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

    private fun trackWorkingTreeFiles() {
        val clean = "clean\n".toByteArray()
        track(mapOf("docs/a.md" to clean, "docs/gone.md" to clean, "docs/dropped/x.md" to clean, "docs/keep/c.md" to clean,
            "docs/sub/deep/b.md" to clean))
    }

    @Test
    fun onlyATrackedFileThatIsAbsentIsASkip() {
        trackWorkingTreeFiles()
        File(g, "docs/gone.md").delete()
        File(g, "docs/dropped").deleteRecursively()      // a whole folder gone: ENOENT on the way
        assertThat(NetEndpoints.retiredInTree(g)).isEmpty()
        NetEndpoints.scan(g, listOf("docs/gone.md", "docs/dropped/x.md"))   // no error either
    }

    @Test
    fun aFileThatCannotBeOpenedIsRed() {
        trackWorkingTreeFiles()
        noAccess("docs/a.md") {
            val r = NetEndpoints.retiredInTree(g)
            assertThat(r.single()).startsWith("docs/a.md (working tree): cannot be read")
            assertThat(r.single()).contains("not proven clean")
        }
    }

    @Test
    fun aFolderThatCannotBeEnteredMakesItsFileRed() {
        trackWorkingTreeFiles()
        noAccess("docs/keep") {
            val r = NetEndpoints.retiredInTree(g)
            assertThat(r.single()).startsWith("docs/keep/c.md (working tree):")
            assertThat(r.single()).contains("not proven clean")
        }
    }

    @Test
    fun aFolderHigherUpThatCannotBeEnteredMakesTheFileRedToo() {
        // the file is two folders below it: the look at the folder between fails with no permission, which is no ENOENT
        trackWorkingTreeFiles()
        noAccess("docs/sub") {
            val r = NetEndpoints.retiredInTree(g)
            assertThat(r.single()).startsWith("docs/sub/deep/b.md (working tree): a folder on its path cannot be looked at")
            assertThat(r.single()).contains("not proven clean")
        }
        assertThat(NetEndpoints.retiredInTree(g)).isEmpty()      // restored: clean again
    }

    @Test
    fun theAddressScanStopsOnAFileItCannotRead() {
        trackWorkingTreeFiles()
        noAccess("docs/a.md") { assertThrows(ToolError::class.java) { NetEndpoints.scan(g, listOf("docs/a.md")) } }
        noAccess("docs/keep") { assertThrows(ToolError::class.java) { NetEndpoints.scan(g, listOf("docs/keep/c.md")) } }
        noAccess("docs/sub") { assertThrows(ToolError::class.java) { NetEndpoints.scan(g, listOf("docs/sub/deep/b.md")) } }
    }

    @Test
    fun shownNames() {
        assertThat(NetEndpoints.shown("docs/a b.md".toByteArray())).isEqualTo("docs/a b.md")
        assertThat(NetEndpoints.shown("docs/переезд.md".toByteArray())).isEqualTo("docs/переезд.md")
        assertThat(NetEndpoints.shown(byteArrayOf(0x61, 0xff.toByte(), 0x0a, 0x22))).isEqualTo("\"a\\377\\n\\\"\"")
        // a valid name that starts with a quote is quoted too: no two names look alike
        assertThat(NetEndpoints.shown("\"a\\377\"".toByteArray())).isEqualTo("\"\\\"a\\\\377\\\"\"")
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
