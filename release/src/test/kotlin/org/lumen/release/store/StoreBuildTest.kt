// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.ci.imagerun.Run
import org.lumen.ci.imagerun.StoreMade
import org.lumen.ci.imagerun.StorePlan
import org.lumen.ci.imagerun.look
import org.lumen.imageplan.packsign.SignItem
import org.lumen.imageplan.packsign.SignLab
import org.lumen.imageplan.storelist.StoreLab
import org.lumen.imageplan.systemlayer.LayerTag
import org.lumen.imageplan.systemlayer.LayerWord
import org.lumen.imageplan.systemlayer.manifest
import org.lumen.release.Checkout
import org.lumen.release.Refused

/** The job that builds what a press brings, with a small lumen-modules whose build only lays down what this test has made and writes down how it was called. */
class StoreBuildTest {
    @TempDir lateinit var dir: Path
    private lateinit var scene: StoreScene
    private val made get() = dir.resolve("made")
    private val packages get() = dir.resolve("packages")
    private val called get() = Files.readString(dir.resolve("called")).trim()

    @BeforeEach fun begin() {
        scene = StoreScene(dir.resolve("scene")) { source ->
            val wrapper = Files.createDirectories(source.resolve("gradle/wrapper"))
            Files.writeString(wrapper.resolve("gradle-wrapper.properties"), "distributionUrl=https\\://example.org/gradle-0.0-bin.zip\n")
            Files.writeString(source.resolve("gradlew"), "#!/bin/sh\necho \"\$@\" > '$dir/called'\nrm -rf build/store && mkdir -p build && cp -r '$made' build/store\n").toFile().setExecutable(true)
        }
        // What storeDraft would leave: the lists of the press, with the digests of these packages.
        for (model in StoreLab.MODELS) core(model)
        val files = scene.lay(dir.resolve("lab"), core = { Files.readAllBytes(StoreCore.of(packages, it)) })
        for (format in listOf(3, 4)) Files.copy(files.list(StoreFiles.DRAFT, format), made.resolve("v$format/catalog.json").also { Files.createDirectories(it.parent) })
        for (file in Files.list(files.apk).use { it.toList() }) Files.copy(file, made.resolve("apk/${"${file.fileName}".substringBeforeLast("-6").substringBefore("-1.apk")}/${file.fileName}").also { Files.createDirectories(it.parent) })
        Files.writeString(made.resolve("CHANGES.md"), "# The next catalogs\n\nv4: serial 106 to 110.\n\n## fan 1.0 (1)\n")
        Files.writeString(made.resolve("published.tsv"), "fan\t1.0\tfan.set\t\n")
        scene.put("vendors/xgimi/platforms/mt9681/app/LumenProjector.layers", "app LumenProjector\nbase vendors/x/hal\n")
        scene.put("vendors/x/hal/AndroidManifest.xml", "<manifest android:versionCode=\"6\" android:versionName=\"0.6\">")
        scene.put("apps/core/lumen-module-api/src/org/lumen/moduleapi/CoreProtocol.java", "int API = 17;")
        scene.put("apps/LumenProjector/store/changes.toml", "[\"0.6\"]\nen = \"The fan.\"\nru = \"Вентилятор.\"\n")
    }
    @AfterEach fun end() = scene.close()

    private val asks = Checkout.text("apps/store/core_permissions.tsv").lines().filter { it.startsWith("perm\thost\t") }.map { it.substringAfterLast('\t') }
    /** The Lumen Core of [model] as the build of the packages leaves it. */
    private fun core(model: String, code: Int = 6, permissions: List<String> = asks) {
        val tags = permissions.map { LayerTag("uses-permission", listOf(LayerWord("name", 0x01010003, 3, it))) }.toTypedArray()
        Files.write(Files.createDirectories(packages).resolve("Projector-$model.apk"), SignLab.zip(listOf(SignItem("AndroidManifest.xml",
            manifest(LayerTag("manifest", listOf(LayerWord("package", 0, 3, "org.lumen.x50.projector"), LayerWord("versionCode", 0x0101021b, 0x10, null, code), LayerWord("versionName", 0x0101021c, 3, "0.$code")), *tags)), stored = false))))
    }

    /** The job `core`, and what it hands on. */
    private fun record(env: Map<String, String>): String {
        StoreCore(scene.desk(env = env), packages).record()
        val out = scene.root.resolve("image-plan/build/image-run")
        Files.createDirectories(dir.resolve("handover/cores"))
        Files.copy(out.resolve("cores/cores.tsv"), dir.resolve("handover/cores/cores.tsv"), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        return Files.readString(out.resolve("outputs.txt")).trim().removePrefix("cores=")
    }

    private fun build(version: String = "auto", between: () -> Unit = {}, change: (Map<String, String>) -> Map<String, String> = { it }) {
        val hand = Files.createDirectories(dir.resolve("handover/plan"))
        val images = Files.writeString(hand.resolve(StorePlan.IMAGES), StoreLab.MODELS.joinToString("") { "$it\t1.0.10-beta37\t1001037\t16\thost\tyes\t5\n" })
        val entries = scene.lab.press(back = version == "back").offers.map { it.item.id to it.models.toList() }
        val plan = StorePlan(Run("9001", 1, 1, scene.commit), 77, version, listOf("fan", "core"), StoreLab.MODELS.toList(), entries, look(images).sha256, there = scene.desk.names).table.write(hand.resolve("plan.tsv"))
        val env = mapOf("LUMEN_IMAGE_HANDOVER" to "${hand.parent}", "LUMEN_IMAGE_PLAN" to look(plan).sha256, "LUMEN_IMAGE_STORE" to "${Files.createDirectories(dir.resolve("store")).toRealPath()}", "GITHUB_RUN_ID" to "9001", "GITHUB_RUN_NUMBER" to "1", "GITHUB_RUN_ATTEMPT" to "2",
            "LUMEN_REVISION" to scene.commit)
        val cores = if (version == "back") "" else record(env)
        between()
        scene.hub.asked.clear()
        val desk = scene.desk(env = change(env + ("LUMEN_STORE_CORES" to cores)))
        StoreBuild(desk, ModulesBuild(dir.resolve("modules"), null, "/sdk", scene.said::add), packages).build()
        // The plan has said what is there: the job that runs lumen-modules has no token and needs none.
        assertThat(scene.hub.asked.filter { !it.startsWith("GET web") && !it.startsWith("GET store") }).isEmpty()
    }
    private fun page(name: String) = Files.readString(scene.root.resolve("image-plan/build/image-run/$name"))
    private fun refused(words: String, act: () -> Unit) = assertThat(assertThrows<Refused>(act)).hasMessageThat().contains(words)

    @Test fun `the packages go into the store by their digests, and only a table is handed on`() {
        build()
        val out = scene.root.resolve("image-plan/build/image-run")
        val table = StoreMade.read(out.resolve("accepted/accepted.tsv"), look(dir.resolve("handover/plan/plan.tsv")).sha256)
        assertThat(table.files.keys).containsExactlyElementsIn(listOf("fan-1.apk").map { "apk/$it" } + StoreLab.MODELS.map { "apk/core-host-6-$it.apk" } + listOf("base/v3.json", "base/v3.json.sig", "base/v4.json", "base/v4.json.sig", "draft/v3.json", "draft/v4.json", "changes.md", "images.tsv", "published.tsv"))
        for ((name, seen) in table.files) assertWithMessage(name).that(look(dir.resolve("store/${seen.sha256}.img"))).isEqualTo(seen)
        assertThat(Files.list(out.resolve("accepted")).use { all -> all.map { "${it.fileName}" }.toList() }).containsExactly("accepted.tsv")
        // The page of the public run has the word, in the form that lumen.sh looks for.
        assertThat(Regex("`9001\\.[0-9a-f]{40}`").findAll(page("public.md")).count()).isEqualTo(1)
        assertThat(page("public.md")).startsWith("### Lumen images: store made\n")
        // How storeDraft was asked: the module that is named and no other one, the Core before it, the serials above everything that was ever signed.
        for (word in listOf(":fan:assemble storeDraft", "-Pmodules=fan ", "-Pmodels=${StoreLab.MODELS.joinToString(",")}", "-Pserial=110,20", "-Pcore=", "-PlumenOs=${scene.root}")) assertWithMessage(called).that(called).contains(word)
        val cores = Files.readAllLines(out.resolve("core/core.tsv")).map { it.split('\t') }
        assertThat(cores.map { listOf(it[0], it[2], it[3], it[4], it[5]) }).containsExactlyElementsIn(StoreLab.MODELS.map { listOf("core-host", "6", "0.6", "17", it) })
        assertThat(Files.readString(out.resolve("core/changes.json"))).isEqualTo("{\"core-host\": {\"en\": \"The fan.\", \"ru\": \"Вентилятор.\"}}")
    }

    @Test fun `what is not as its record says goes nowhere`() {
        fun wrong(words: String, spoil: () -> Unit) { begin(); spoil(); refused(words) { build() }; assertThat(page("public.md")).startsWith("### Lumen images: store refused\n"); scene.close(); for (name in listOf("made", "lab", "packages", "modules")) dir.resolve(name).toFile().deleteRecursively(); dir.resolve("scene").toFile().deleteRecursively() }
        scene.close(); for (name in listOf("made", "lab", "packages", "scene")) dir.resolve(name).toFile().deleteRecursively()
        wrong("fan-1.apk is another file than the lists say") { Files.write(made.resolve("apk/fan/fan-1.apk"), byteArrayOf(1)) }
        wrong("fan-1.apk is not there") { Files.delete(made.resolve("apk/fan/fan-1.apk")) }
        wrong("nobody has named clipguard, and it is gone") { made.resolve("v4/catalog.json").let { file -> Files.writeString(file, Files.readString(file).replace("\"id\": \"clipguard\"", "\"id\": \"clipguard2\"")) } }
        wrong("nothing in the lists would change") { made.resolve("v4").toFile().deleteRecursively() }
        wrong("storeDraft was given the serials 110 and 20, and its lists have 999999999 and 13") { made.resolve("v4/catalog.json").let { file -> Files.writeString(file, Files.readString(file).replace("\"serial\": 110", "\"serial\": 999999999")) } }
        // Whatever runs in the build of lumen-modules may lay another package in the place of the Lumen Core, with lists that fit.
        wrong("core-host-6-g0111.apk came out of the build of lumen-modules as another file than it went in") { Files.write(made.resolve("apk/core-host/core-host-6-g0111.apk"), scene.packed("org.lumen.x50.projector", 7)) }
        wrong("and the sources say org.lumen.x50.projector 6 0.6") { core("g0111", code = 5) }
        wrong("the Lumen Core of g0111 asks for other permissions") { core("g0111", permissions = asks + "android.permission.CAMERA") }
        begin()
        refused("this runner has no LUMEN_IMAGE_STORE") { build { it - "LUMEN_IMAGE_STORE" } }
        refused("the plan is from another run") { build { it + ("GITHUB_RUN_ID" to "9002") } }
        refused("the table of the Lumen Cores is not the one of the job core") { build { it + ("LUMEN_STORE_CORES" to "0".repeat(64)) } }
        refused("this computer has made another Lumen Core of g0111 than the job core") { build(between = { core("g0111", permissions = asks.drop(1)) }) }
    }

    @Test fun `the build of another repository gets no token`() {
        val own = mutableMapOf("GH_TOKEN" to "x", "GITHUB_TOKEN" to "x", "TOKEN" to "x", "LUMEN_INFRA_TOKEN" to "x", "PATH" to "/bin")
        ModulesBuild(dir, null, "/sdk") {}.environment(own)
        assertThat(own).containsExactly("PATH", "/bin", "JAVA_HOME", System.getProperty("java.home"), "ANDROID_HOME", "/sdk")
    }

    @Test fun `a build of lumen-modules that fails says why`() {
        scene.close(); for (name in listOf("made", "lab", "packages", "scene")) dir.resolve(name).toFile().deleteRecursively()
        begin()
        Files.writeString(dir.resolve("modules-script"), "")
        val build = ModulesBuild(dir.resolve("modules"), null, "/sdk") {}
        val place = build.checkout(scene.desk.source, scene.built)
        Files.writeString(place.resolve("gradlew"), "#!/bin/sh\necho 'FAILURE: Build failed'\necho '* What went wrong:'\necho 'fan needs Lumen Core 17'\necho '* Try:'\nexit 1\n")
        refused("lumen-modules: fan needs Lumen Core 17") { build.tasks("storeDraft") }
    }

    @Test fun `the way back builds nothing`() {
        // The release has the press that is taken back and the lists before it.
        val out = scene.signed(scene.own(scene.lab.next()))
        scene.release(106, scene.live); scene.release(110, out)
        scene.hub.of("store").files["published-112.tsv"] = byteArrayOf(1) // a press that broke off has begun with this number, and this is the first of its files
        for (name in listOf("apk", "published.tsv")) made.resolve(name).toFile().deleteRecursively()
        Files.write(made.resolve("v4/catalog.json"), scene.lab.list(scene.live.v4, 113).bytes)
        build("back")
        assertThat(called).contains("storeDraft -PlumenOs=")
        assertThat(called).contains("-Pserial=113,20")
        assertThat(called).contains("-Pback=fan,core-host")
        assertThat(called).doesNotContain("assemble")
        assertThat(Files.list(scene.root.resolve("image-plan/build/image-run/before")).use { all -> all.map { "${it.fileName}" }.toList() }).containsExactly("v3-106.json", "v4-106.json", "v3-110.json", "v4-110.json")
    }
}
