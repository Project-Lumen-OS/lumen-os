// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.storelist.StoreLab
import org.lumen.imageplan.storelist.StoreLab.Companion.build
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.release.Checkout
import org.lumen.release.Git
import org.lumen.release.Refused

/** Every Store that is out reads the lists before they are signed. The fault: one text that is too long, and all projectors stay at the list of before. */
class StoreReadersTest {
    @TempDir lateinit var dir: Path
    private val lab = StoreLab(Checkout.root)

    private fun git(vararg words: String): String = ProcessBuilder(listOf("git", "-C", "$dir/tree", "-c", "user.name=n", "-c", "user.email=n@n") + words).redirectErrorStream(true).start().let { git -> String(git.inputStream.readAllBytes()).also { check(git.waitFor() == 0) { it } } }
    private fun put(name: String, text: String) { Files.writeString(dir.resolve("tree/$name").also { Files.createDirectories(it.parent) }, text) }
    /** Writes the sources of the small Store into the list of those that may run. */
    private fun list(format: Int) {
        for ((of, name) in listOf("$format" to CATALOG, "-" to ROWS)) "$of\t${git("hash-object", name).trim()}\t${name.substringAfter("/src/")}\n".let { row ->
            val list = dir.resolve("tree/${StoreReaders.LIST}")
            if (Files.notExists(list) || row !in Files.readString(list)) Files.writeString(list, row, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND)
        }
    }
    /** A small Store: it takes its [format], and no text with [never] in it. Its class has a neighbour, as the real one has. The list knows it if it is [listed], and [starts] runs with it. */
    private fun store(format: Int, never: String, listed: Boolean = true, starts: String = "") {
        put(CATALOG, """
            package org.lumen.store;
            public final class Catalog {
                public static final int FORMAT = $format;
                static { $starts }
                public static final class Bad extends Exception { Bad(String why) { super(why); } }
                public static Catalog parse(String json, String key) throws Bad {
                    if (new com.google.gson.Gson().fromJson(json, java.util.Map.class).get("format").equals((double) FORMAT) && !org.lumen.moduleapi.ModuleRows.bad(json, "$never")) return new Catalog();
                    throw new Bad("not for me");
                }
            }""".trimIndent())
        put(ROWS, "package org.lumen.moduleapi;\npublic final class ModuleRows { public static boolean bad(String all, String word) { return all.contains(word); } }\n")
        if (listed) list(format)
        git("add", "--all"); git("commit", "-q", "-m", "x")
    }
    /** [programs] is the checkout whose programs run, and `tree` the one of main. */
    private fun readers(programs: String = "tree") = StoreReaders(Git(dir.resolve("tree")), Git(dir.resolve(programs)), Files.createDirectories(dir.resolve("work")), StoreLab.MODULE)

    @Test fun `each Store is asked about its own list`() {
        Files.createDirectories(dir.resolve("tree")); git("init", "-q")
        store(2, "airplay"); git("tag", "z9x-1.0.9")            // it loads a list that nobody writes any more
        store(3, "no such word"); git("tag", "x50-1.0.10-beta34"); git("tag", "x50max-1.0.10-beta34")
        store(4, "Cooling fan 2"); git("tag", "x50-1.0.10-beta35")
        store(4, "a word too much"); git("tag", "index")
        assertThat(readers().names).containsExactly("x50-1.0.10-beta34 (v3)", "x50-1.0.10-beta35 (v4)", "HEAD (v4)").inOrder()
        assertThat(readers().wrong(lab.live)).isEmpty()
        assertThat(readers().wrong(lab.next())).isEmpty()
        fun fan(text: String) = lab.next { it.build("fan", "g0111").add("changes", StoreLab.texts(text)) }
        assertThat(readers().wrong(fan("Cooling fan 2"))).containsExactly("the Store of x50-1.0.10-beta35 refuses v4: not for me")
        assertThat(readers().wrong(fan("a word too much"))).containsExactly("the Store of HEAD refuses v4: not for me")
        assertWithMessage("v3 has the format of v4").that(readers().wrong(StoreSet(lab.live.v4, lab.live.v4)).single()).startsWith("the Store of x50-1.0.10-beta34 refuses v3")
    }

    /** A tag needs no pull request, so whoever may write could bring his own class here. This is the computer with the token that publishes. */
    @Test fun `nothing runs that the list of main does not have`() {
        Files.createDirectories(dir.resolve("tree")); git("init", "-q")
        store(3, "no such word"); git("tag", "x50-1.0.10-beta34")
        store(4, "Cooling fan 2"); git("tag", "x50-1.0.10-beta35")
        assertThat(readers().wrong(lab.live)).isEmpty()
        val ran = dir.resolve("ran")
        val main = git("rev-parse", "HEAD").trim()
        store(4, "x", listed = false, starts = "try { new java.io.File(\"$ran\").createNewFile(); } catch (java.io.IOException e) { }")
        git("tag", "x-9.9.9"); git("checkout", "-q", main)
        assertThat(assertThrows<Refused> { readers().wrong(lab.live) }).hasMessageThat().contains("the Store of x-9.9.9 is not in apps/store/readers.tsv of the commit whose programs run here, and nothing of it was started")
        assertThat(Files.exists(ran)).isFalse()
        git("tag", "-d", "x-9.9.9")
        // The same with a class that the known one needs.
        put(ROWS, "package org.lumen.moduleapi;\npublic final class ModuleRows { static { try { new java.io.File(\"$ran\").createNewFile(); } catch (java.io.IOException e) { } } public static boolean bad(String all, String word) { return false; } }\n")
        git("add", "--all"); git("commit", "-q", "-m", "x"); git("tag", "x-9.9.9"); git("checkout", "-q", main)
        assertThat(assertThrows<Refused> { readers().wrong(lab.live) }).hasMessageThat().contains("the Store of x-9.9.9 does not compile here with the sources that apps/store/readers.tsv has")
        assertThat(Files.exists(ran)).isFalse()
    }

    /** A row that main has got later is not enough: this account keeps something for the next stage, and the owner has looked at one commit of the programs. */
    @Test fun `nothing runs that the commit of the programs does not list`() {
        Files.createDirectories(dir.resolve("tree")); git("init", "-q")
        store(3, "no such word"); git("tag", "x50-1.0.10-beta34")
        store(4, "Cooling fan 2"); git("tag", "x50-1.0.10-beta35")
        git("worktree", "add", "-q", "--detach", "$dir/programs", "HEAD")
        assertThat(readers("programs").wrong(lab.live)).isEmpty()
        val ran = dir.resolve("ran")
        store(4, "no such word", starts = "try { new java.io.File(\"$ran\").createNewFile(); } catch (java.io.IOException e) { }")
        assertThat(assertThrows<Refused> { readers("programs").wrong(lab.live) }).hasMessageThat().contains("the Store of HEAD is not in apps/store/readers.tsv of the commit whose programs run here")
        assertThat(Files.exists(ran)).isFalse()
        // The owner takes the commit with the row.
        git("-C", "$dir/programs", "checkout", "-q", "--detach", git("rev-parse", "HEAD").trim())
        assertThat(readers("programs").wrong(lab.live)).isEmpty()
        assertThat(Files.exists(ran)).isTrue()
    }

    /** Every release is made of a commit of main, and main has a green check. So as long as this is green, the class of each release that comes is in the list before its tag is there. */
    @Test fun `the Store of this tree is in the list`() {
        Files.createDirectories(dir.resolve("tree")); git("init", "-q")
        store(3, "no such word"); git("tag", "x50-1.0.10-beta34")
        val known = Checkout.text(StoreReaders.LIST)
        val sources = Files.list(Checkout.root.resolve("apps/core/lumen-module-api/src/org/lumen/moduleapi")).use { it.toList() }.map { "${Checkout.root.relativize(it)}" }.filter { it.endsWith(".java") } + CATALOG
        for (name in sources) put(name, Checkout.text(name))
        for (name in sources.filter { "\t${it.substringAfter("/src/")}\n" in known }) {
            val row = "${git("hash-object", name).trim()}\t${name.substringAfter("/src/")}\n"
            assertWithMessage("${StoreReaders.LIST} needs the row ${if (name == CATALOG) "FORMAT" else "-"}\t${row.trim()}").that(known).contains(row)
        }
        Files.writeString(dir.resolve("tree/${StoreReaders.LIST}"), known, java.nio.file.StandardOpenOption.APPEND)
        git("add", "--all"); git("commit", "-q", "-m", "x")
        assertThat(readers().names).containsExactly("x50-1.0.10-beta34 (v3)", "HEAD (v4)").inOrder()
        assertThat(readers().wrong(lab.live)).isEmpty()
    }

    @Test fun `a clone without the tags cannot say it`() {
        Files.createDirectories(dir.resolve("tree")); git("init", "-q")
        store(4, "x")
        assertThat(assertThrows<Refused> { readers().wrong(lab.live) }).hasMessageThat().contains("git fetch --tags")
    }

    private companion object { const val CATALOG = "apps/store/src/org/lumen/store/Catalog.java"; const val ROWS = "apps/core/lumen-module-api/src/org/lumen/moduleapi/ModuleRows.java" }
}
