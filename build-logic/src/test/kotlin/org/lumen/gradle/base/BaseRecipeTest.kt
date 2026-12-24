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
    private val good = mapOf("product" to "gsi_tv_arm", "targets" to "systemimage", "patches" to "one", "dexpreopt" to "none", "uffd_gc" to "", "out" to "separate", "attempts" to "2", "jobs" to "3")
    private val host = BaseHost("/s", "/o", "image", "/container.sh")

    private fun recipe(values: Map<String, String> = good, part: BasePart = BasePart.SYSTEM, next: Boolean = false, targets: String? = null): BaseRecipe {
        dir.put(BaseRecipe.RECORDED, "base\trecipe\trecorded-key\tkey\nmine\tlineage/bases/some\t1\t2\n")
        dir.put(BaseRecipe.NEXT, "[next]\npatches = 'two'\ncontainer = 'lineage/other'\n")
        dir.put("lineage/bases/some/some.toml", "[base]\n" + values.entries.joinToString("\n") { "${it.key} = '${it.value}'" })
        for (set in listOf("one", "two")) dir.put("${BaseRecipe.PATCHES}/$set/1.patch", "--- a/$set\n+++ b/$set\n@@ -1 +1 @@\n-a\n+b\n")
        return BaseRecipe.load(dir, "mine", part, next, targets)
    }

    /** Whoever changes a patch, the manifest or a value of a recorded base comes to this test: such a change belongs to the next base. */
    @Test
    fun `the recipes still describe the recorded bases`() {
        val bases = RecordedBase.read(File(repository, BaseRecipe.RECORDED))
        assertEquals(bases.associate { it.name to it.key }, bases.associate { it.name to InputStore.sha256(BaseRecipe.load(repository, it.name).sources()) })
        val pins = File(repository, "image-plan/layer/bases.tsv").readLines().drop(2).map { it.split('\t') }.associate { it[0] to it[2] }
        assertEquals(pins, bases.associate { it.name to it.recorded })
        for (base in bases) assertEquals(BaseRecipe.load(repository, base.name).patches, BaseRecipe.load(repository, base.name, next = true).patches.take(BaseRecipe.load(repository, base.name).patches.size))
    }

    @Test
    fun `a recipe has every key in its form`() {
        assertEquals("3", recipe().jobs)
        for ((values, cause) in listOf(good + ("color" to "red") to "unknown key color", good - "product" to "no product", good + ("attempts" to "0") to "attempts='0'",
            good + ("uffd_gc" to "yes") to "uffd_gc='yes'", good + ("out" to "tree") to "without patches", good + ("patches" to "three") to "no patch in lineage/patches/three")) {
            val text = refusal<GradleException> { recipe(values) }
            assertTrue(cause in text, text)
        }
        assertTrue("no base 'other'. -Pbase is one of mine" in refusal<GradleException> { BaseRecipe.load(dir, "other") })
        assertTrue("has no lib_targets" in refusal<GradleException> { recipe(part = BasePart.LIB) })
    }

    @Test
    fun `single modules and the next patches`() {
        recipe(good + mapOf("lib_targets" to "libone", "lib_out" to "tree", "lib_patches" to ""), BasePart.LIB).run {
            assertEquals(listOf(listOf("libone"), "tree", "1", "3"), listOf(targets, out, attempts, jobs))
            assertTrue(early.isEmpty())
        }
        assertEquals(listOf("two"), recipe(part = BasePart.LIB, targets = "two").targets)
        assertEquals(listOf("one/1.patch", "two/1.patch"), recipe(next = true).patches.map { it.first })
    }

    @Test
    fun `what steers a build is not in its source key`() {
        for (name in listOf(BaseRecipe.MANIFEST, BaseRecipe.DOCKERFILE, "lineage/other")) dir.put(name, name)
        dir.put(SourceManifest.TAGS, "project\ttag\tcommit\n")
        val key = recipe().sources()
        assertEquals(key, recipe(good + mapOf("jobs" to "9", "attempts" to "9")).sources())
        assertFalse(key == recipe(good + ("uffd_gc" to "true")).sources())
        assertFalse(key == recipe(next = true).sources())
        dir.put(BaseRecipe.MANIFEST, "another one")
        assertFalse(key == recipe().sources())
    }

    @Test
    fun `every project of the sources has one commit`() {
        val projects = Regex("<project\\b[^>]*>").findAll(SourceManifest.pinned(repository)).map { it.value }.toList()
        assertEquals(1411, projects.size)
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

    /** What the containers get from outside has a digest or a commit, except in the definition that the recorded bases pin. */
    @Test
    fun `nothing is downloaded by a name alone`() {
        val definitions = listOf("lineage/Dockerfile.next", "tools/container/Dockerfile", "platform/kernel/tools/Dockerfile.clang11").associateWith { File(repository, it).readText() }
        for ((name, text) in definitions) assertTrue(Regex("(?m)^FROM ").findAll(text).count() == Regex("(?m)^FROM .*@sha256:[0-9a-f]{64}$").findAll(text).count(), name)
        assertEquals("lineage/Dockerfile.next", BaseRecipe.load(repository, "arm64", next = true).container)
        assertEquals("lineage/Dockerfile", BaseRecipe.load(repository, "arm64").container)
    }

    @Test
    fun `the settings of the computer reach docker`() {
        val words = BaseContainer.build(recipe(), BaseHost("/s", "/o", "image", "/c.sh", "7", "40g", "19", "/cc", "/bin/ccache"), listOf("a/f")).joinToString(" ")
        for (part in listOf("--name lumen-base-some-system --memory=40g --memory-swap=40g -e JOBS=7", "-v /cc:/ccache -v /bin/ccache:/usr/local/bin/ccache:ro",
            "-v /s:/src:ro -v /o:/out", "-v /o/overrides/a/f:/src/a/f:ro", "image nice -n 19 bash /container.sh build gsi_tv_arm separate none  2 systemimage")) assertTrue(part in words, "$part: $words")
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
        process.environment().putAll(mapOf("ROOT" to root.path, "JOBS" to recipe.jobs, "PATH" to "/usr/bin:/bin"))
        return process.start().waitFor() to File(root, "log").readText()
    }

    @Test
    fun `the container sets what the plan says`() {
        for (values in listOf(good, good + mapOf("dexpreopt" to "boot-and-system-server", "uffd_gc" to "false"), good + mapOf("out" to "tree", "patches" to ""))) {
            val recipe = recipe(values)
            val (code, log) = container(recipe, "true")
            assertEquals(0, code, log)
            val names = setOf("OUT_DIR", "PYTHONDONTWRITEBYTECODE", "WITH_DEXPREOPT", "WITH_DEXPREOPT_BOOT_IMG_AND_SYSTEM_SERVER_ONLY", "SKIP_ABI_CHECKS", "ALLOW_MISSING_DEPENDENCIES", "OVERRIDE_ENABLE_UFFD_GC")
            val set = File(dir, "container/env").readLines().map { it.substringBefore('=') to it.substringAfter('=').removePrefix("$dir/container") }.filter { it.first in names }.toMap()
            assertEquals(recipe.early + recipe.late, set)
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
        assertEquals(1 to 2, container(recipe(good + ("attempts" to "9")), "echo 'FAILED: same'; false").first to orders())
        assertEquals(3 to 4, container(recipe(good + ("attempts" to "4")), "echo \"FAILED: \$RANDOM\$RANDOM\"; false").first to orders())
        assertEquals(2 to 0, container(recipe(good + ("product" to "broken")), "true").first to orders())
    }
}
