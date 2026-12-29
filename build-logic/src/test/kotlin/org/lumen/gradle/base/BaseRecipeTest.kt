// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.inputs.InputStore
import org.lumen.gradle.put
import org.lumen.gradle.refusal
import org.lumen.gradle.repository

class BaseRecipeTest {
    @TempDir
    lateinit var dir: File
    private val good = mapOf("product" to "gsi_tv_arm", "sets" to "every", "uffd_gc" to "true")
    private val host = BaseHost("/s", "/o", "image", "/container.sh", "3")

    private fun recipe(values: Map<String, String> = good, modules: List<String>? = null): BaseRecipe {
        dir.put(BaseRecipe.SETS, "[sets]\nevery = 'one two'\nold = 'three'\nagain = 'one'\nlost = 'four'\n")
        dir.put("${BaseRecipe.BASES}/mine.toml", "[base]\n" + values.entries.joinToString("\n") { "${it.key} = '${it.value}'" })
        for (directory in listOf("one", "two", "three")) dir.put("${BaseRecipe.PATCHES}/$directory/1.patch", "--- a/$directory\n+++ b/$directory\n@@ -1 +1 @@\n-a\n+b\n")
        return BaseRecipe.load(dir, "mine", modules)
    }

    /**
     * Whoever changes a patch, the sources or a recipe comes to this test: no image has the change before a base is built and recorded with it. Until then
     * recorded.tsv gets the new key of the recipe, which the message has.
     */
    @Test
    fun `the keys of the recipes are the ones beside the recorded bases`() {
        val bases = RecordedBase.read(File(repository, BaseRecipe.RECORDED))
        assertEquals(bases.associate { it.name to it.key }, BaseRecipe.names(repository).associateWith { InputStore.sha256(BaseRecipe.load(repository, it).sources()) })
        val rows = File(repository, "image-plan/layer/bases.tsv").readLines().drop(1).map { it.split('\t') }
        val pins = rows.drop(1).map { rows.first().zip(it).toMap() }
        assertEquals(pins.associate { it["base"] to it["source"] }, bases.associate { it.name to it.recorded })
        // What the table says about a recorded base is what its recipe asks of the next one.
        for (base in bases) BaseRecipe.load(repository, base.name).let { recipe ->
            val pin = pins.single { it["base"] == base.name }
            assertEquals(pin["uffd"] == "yes", recipe.uffdGc.toBoolean(), base.name)
            assertEquals(pin["abi"] == "arm64", recipe.product.endsWith("arm64"), base.name)
        }
    }

    /** One list for all bases. A fix that somebody gives to one of them alone reaches some projectors and not the others, as Wi-Fi Direct did. */
    @Test
    fun `every base has the common patches, and the Play 6 alone its own ones`() {
        val patches = BaseRecipe.names(repository).associateWith { name -> BaseRecipe.load(repository, name).patches.map { it.first } }
        val common = patches.getValue("arm64")
        assertEquals(common, patches.getValue("arm32"))
        // It was once for the Play 6 alone, and the Z6X Pro Flagship had no keystone.
        assertTrue("sf/0001-sf-keystone-warp.patch" in common)
        assertEquals(common, patches.getValue("arm32-legacy").take(common.size))
        val old = patches.getValue("arm32-legacy").drop(common.size)
        assertEquals(setOf("kernel-compat", "input", "bt-sbc48k"), old.map { it.substringBefore('/') }.toSet())
        // They change other files than the common ones, so the order of the two sets decides nothing.
        fun files(names: List<String>) = names.flatMap { SourcePatch.parse(File(repository, "${BaseRecipe.PATCHES}/$it").readBytes()).files }.map { it.path }.toSet()
        assertEquals(emptySet<String>(), files(common) intersect files(old))
    }

    @Test
    fun `a recipe has every key in its form`() {
        assertEquals(listOf("one/1.patch", "two/1.patch", "three/1.patch"), recipe(good + ("sets" to "every old")).patches.map { it.first })
        for ((values, cause) in listOf(good + ("color" to "red") to "unknown key color", good - "product" to "no product", good + ("uffd_gc" to "") to "uffd_gc='' is not valid",
            good + ("sets" to "") to "sets='' is not valid", good + ("sets" to "every new") to "names the set new", good + ("sets" to "every again") to "has the patches of one twice", good + ("sets" to "lost") to "no patch in lineage/patches/four")) {
            val text = refusal<GradleException> { recipe(values) }
            assertTrue(cause in text, text)
        }
        assertTrue("no base 'other'. -Pbase is one of mine" in refusal<GradleException> { BaseRecipe.load(dir, "other") })
        assertTrue("no base 'sets'" in refusal<GradleException> { BaseRecipe.load(dir, "sets") })
    }

    @Test
    fun `single modules take the place of the image`() {
        assertEquals(listOf("systemimage"), recipe().targets)
        recipe(modules = listOf("bootctl", "gsid")).let {
            assertEquals(listOf("bootctl", "gsid"), it.targets)
            assertEquals("mine-modules", BaseContainer.name(it))
        }
        assertTrue("names no module" in refusal<GradleException> { recipe(modules = emptyList()) })
    }

    @Test
    fun `whatever changes a base is in its source key`() {
        for (name in listOf(BaseRecipe.MANIFEST, BaseRecipe.DOCKERFILE)) dir.put(name, name)
        dir.put(SourceManifest.TAGS, "project\ttag\tcommit\n")
        val key = recipe().sources()
        assertTrue(key.lines().filter { it.isNotEmpty() }.all { Regex("(manifest|dockerfile|patch [a-z]+/1\\.patch) [0-9a-f]{64}|base [A-Za-z_]+=.*").matches(it) }, key)
        for (other in listOf(good + ("uffd_gc" to "false"), good + ("sets" to "every old"), good + ("product" to "gsi_tv_arm64"))) assertFalse(key == recipe(other).sources())
        assertFalse(key == recipe(modules = listOf("bootctl")).sources())
        assertEquals(key, recipe().sources())
        for (name in listOf(BaseRecipe.MANIFEST, BaseRecipe.DOCKERFILE)) {
            dir.put(name, "another one")
            assertFalse(key == recipe().sources(), name)
            dir.put(name, name)
        }
    }

    @Test
    fun `every project of the sources has one commit`() {
        val projects = Regex("<project\\b[^>]*>").findAll(SourceManifest.pinned(repository)).map { it.value }.toList()
        assertTrue(projects.size > 1000, "${projects.size} projects")
        assertEquals(emptyList<String>(), projects.filterNot { Regex("revision=\"[0-9a-f]{40}\"") in it })
        val (one, two) = "a".repeat(40) to "b".repeat(40)
        val manifest = "<project name=\"x\" revision=\"$one\" />\n<project name=\"y\" revision=\"refs/tags/1\" clone-depth=\"1\">\n"
        val head = "project\ttag\tcommit\n"
        assertEquals(manifest.replace("revision=\"refs/tags/1\"", "revision=\"$two\" upstream=\"refs/tags/1\""), SourceManifest.pinned(manifest, "${head}y\trefs/tags/1\t$two\n"))
        for ((rows, cause) in listOf("" to "no commit for the project y", "y\trefs/tags/2\t$two\n" to "the manifest names refs/tags/1", "y\trefs/tags/1\tb\n" to "refs/tags/1 at 'b'",
            "y\trefs/tags/1\t$two\nz\trefs/tags/1\t$two\n" to "does not name by a tag: z")) {
            val text = refusal<GradleException> { SourceManifest.pinned(manifest, head + rows) }
            assertTrue(cause in text, text)
        }
    }

    @Test
    fun `nothing is downloaded by a name alone`() {
        for (name in listOf(BaseRecipe.DOCKERFILE, "tools/container/Dockerfile", "platform/kernel/tools/Dockerfile.clang11")) {
            val text = File(repository, name).readText()
            assertEquals(Regex("(?m)^FROM ").findAll(text).count(), Regex("(?m)^FROM .*@sha256:[0-9a-f]{64}$").findAll(text).count(), name)
        }
    }

    @Test
    fun `the settings of the computer reach docker`() {
        val words = BaseContainer.build(recipe(), BaseHost("/s", "/o", "image", "/c.sh", "7", "40g", "19", "/cc", "/bin/ccache"), listOf("a/f")).joinToString(" ")
        for (part in listOf("--name lumen-base-mine --memory=40g --memory-swap=40g -e JOBS=7", "-v /cc:/ccache -v /bin/ccache:/usr/local/bin/ccache:ro",
            "-v /s:/src:ro -v /o:/out", "-v /o/overrides/a/f:/src/a/f:ro", "image nice -n 19 bash /container.sh build gsi_tv_arm true 10 systemimage")) assertTrue(part in words, "$part: $words")
        assertTrue("baseCcacheProgram" in refusal<GradleException> { BaseContainer.build(recipe(), BaseHost("/s", "/o", "image", "/c.sh", ccache = "/cc"), emptyList()) })
    }

    /** Runs lineage/container.sh with a small envsetup.sh, whose m writes down its variables, and compares them with the plan. */
    private fun container(recipe: BaseRecipe, m: String): Pair<Int, String> {
        val root = File(dir, "container").apply { deleteRecursively() }
        root.put("src/build/envsetup.sh", "breakfast() { [ \"\$1\" != broken ]; }\nm() { env > \"\$ROOT/env\"; echo \"\$*\" >> \"\$ROOT/orders\"; $m; }\n")
        root.put("out/overrides.sha256", "")
        val words = BaseContainer.build(recipe, host, emptyList()).let { it.drop(it.indexOf("build")) }
        val process = ProcessBuilder(listOf("bash", "$repository/lineage/container.sh") + words).redirectErrorStream(true).redirectOutput(File(root, "log"))
        process.environment().clear()
        process.environment().putAll(mapOf("ROOT" to root.path, "JOBS" to "3", "PATH" to "/usr/bin:/bin"))
        return process.start().waitFor() to File(root, "log").readText()
    }

    @Test
    fun `the container sets what the plan says`() {
        for (values in listOf(good, good + ("uffd_gc" to "false"))) {
            val recipe = recipe(values)
            val (code, log) = container(recipe, "true")
            assertEquals(0, code, log)
            val names = recipe.variables.keys + setOf("OUT_DIR", "PYTHONDONTWRITEBYTECODE")
            val set = File(dir, "container/env").readLines().map { it.substringBefore('=') to it.substringAfter('=').removePrefix("$dir/container") }.filter { it.first in names }.toMap()
            assertEquals(recipe.variables + mapOf("OUT_DIR" to "/out", "PYTHONDONTWRITEBYTECODE" to "1"), set)
            assertEquals("-j3 systemimage", File(dir, "container/orders").readText().trim())
        }
    }

    @Test
    fun `the header jar is found in one variant of the build`() {
        val place = "soong/.intermediates/frameworks/base/framework/android_common"
        assertTrue("0 files" in refusal<GradleException> { FrameworkHeadersTask.find(dir) })
        val jar = dir.put("$place/0a/turbine-combined/framework.jar", "headers")
        dir.put("$place/0a/turbine/framework.jar", "a part of them")
        assertEquals(jar, FrameworkHeadersTask.find(dir))
        dir.put("$place/0b/turbine-combined/framework.jar", "others")
        assertTrue("2 files" in refusal<GradleException> { FrameworkHeadersTask.find(dir) })
    }

    @Test
    fun `a build that cannot go on stops`() {
        fun orders() = File(dir, "container/orders").takeIf { it.isFile }?.readLines()?.size ?: 0
        assertEquals(1 to 2, container(recipe(), "echo 'FAILED: same'; false").first to orders())
        assertEquals(3 to 10, container(recipe(), "echo \"FAILED: \$RANDOM\$RANDOM\"; false").first to orders())
        assertEquals(2 to 0, container(recipe(good + ("product" to "broken")), "true").first to orders())
    }
}
