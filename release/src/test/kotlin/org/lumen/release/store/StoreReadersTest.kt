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

    private fun git(vararg words: String) { ProcessBuilder(listOf("git", "-C", "$dir/tree", "-c", "user.name=n", "-c", "user.email=n@n") + words).redirectErrorStream(true).start().let { git -> String(git.inputStream.readAllBytes()).also { check(git.waitFor() == 0) { it } } } }
    private fun put(name: String, text: String) { Files.writeString(dir.resolve("tree/$name").also { Files.createDirectories(it.parent) }, text) }
    /** A small Store: it takes its [format], and no text with [never] in it. Its class has a neighbour, as the real one has. */
    private fun store(format: Int, never: String, place: String = "apps/store") {
        put("$place/src/org/lumen/store/Catalog.java", """
            package org.lumen.store;
            public final class Catalog {
                public static final int FORMAT = $format;
                public static final class Bad extends Exception { Bad(String why) { super(why); } }
                public static Catalog parse(String json, String key) throws Bad {
                    if (new com.google.gson.Gson().fromJson(json, java.util.Map.class).get("format").equals((double) FORMAT) && !org.lumen.moduleapi.ModuleRows.bad(json, "$never")) return new Catalog();
                    throw new Bad("not for me");
                }
            }""".trimIndent())
        put("apps/core/lumen-module-api/src/org/lumen/moduleapi/ModuleRows.java", "package org.lumen.moduleapi;\npublic final class ModuleRows { public static boolean bad(String all, String word) { return all.contains(word); } }\n")
        git("add", "--all"); git("commit", "-q", "-m", "x")
    }
    private fun readers() = StoreReaders(Git(dir.resolve("tree")), Files.createDirectories(dir.resolve("work")), StoreLab.MODULE)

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

    @Test fun `a clone without the tags cannot say it`() {
        Files.createDirectories(dir.resolve("tree")); git("init", "-q")
        store(4, "x")
        assertThat(assertThrows<Refused> { readers().wrong(lab.live) }).hasMessageThat().contains("git fetch --tags")
    }
}
