// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import org.lumen.ci.imagerun.Run
import org.lumen.ci.imagerun.StoreMade
import org.lumen.ci.imagerun.StorePlan
import org.lumen.ci.imagerun.look
import org.lumen.imageplan.line
import org.lumen.imageplan.number
import org.lumen.imageplan.packsign.SignKey
import org.lumen.imageplan.storelist.StoreLab
import org.lumen.imageplan.storelist.StoreList
import org.lumen.imageplan.storelist.StoreList.Companion.models
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.imageplan.storelist.StoreSets
import org.lumen.release.Git
import org.lumen.release.publish.Unsigned
import org.lumen.sign.Answers
import org.lumen.sign.Finished
import org.lumen.sign.Handover
import org.lumen.sign.PackageSigner
import org.lumen.sign.SigningRules
import org.lumen.sign.StoreKeys
import org.lumen.sign.Tools

/**
 * The whole way of a real press behind the build, which a person starts after a change:
 *
 *     LUMEN_STORE_WALK=<image-plan/build/image-run/store of a storeBuild> LUMEN_STORE_TREE=<a clone with the release tags> ./gradlew :release:test --tests '*StoreWalkTest'
 *
 * The real packages and lists of `fan core` for the X50 and the TITAN, the real programs of the signer with keys that live as long as the test, every Store that is out there, and a GitHub and a server of this computer.
 * What comes out is left in the folder `walk` beside that of the build.
 */
@EnabledIfEnvironmentVariable(named = "LUMEN_STORE_WALK", matches = ".+")
class StoreWalkTest {
    @TempDir lateinit var dir: Path
    private val built = Path.of(System.getenv("LUMEN_STORE_WALK").orEmpty())

    private fun lay(folder: Path, name: String, key: SignKey) {
        Files.createDirectories(folder)
        for (file in generateSequence(folder) { it.parent }.takeWhile { it.startsWith(dir.resolve("keys")) }) Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwx------"))
        for ((end, bytes) in listOf(".pk8" to key.pair.private.encoded, ".x509.pem" to key.pem.encodeToByteArray())) Files.setPosixFilePermissions(Files.write(folder.resolve(name + end), bytes), PosixFilePermissions.fromString("rw-------"))
    }

    @Test fun `from the packages of the build to the lists that the server takes`() = StoreScene(dir.resolve("scene"), 4096).use { scene ->
        val keys = dir.resolve("keys")
        lay(keys.resolve("lumen"), "store", scene.modules)
        for ((model, key) in scene.platforms) lay(keys.resolve(model), "platform", key)
        val rules = SigningRules("model\tkeys\tpackages\tmodules\tbrand\tline\n" + StoreLab.MODELS.joinToString("") { "$it\t$it\tplatform\tmodule\txgimi\t-\n" }, "layer-signing\t2\nrecipe\tfound\twhat\trole\tpublic\n")
        val signer = PackageSigner(Tools(Path.of(System.getenv("ANDROID_HOME"), "build-tools", "36.0.0"), dir.resolve("none")), Finished(Files.createDirectories(dir.resolve("finished"))))
        val handover = Files.createDirectories(dir.resolve("handover"))
        fun answer() = assertThat(Answers(Handover(handover), handover, keys, { _, _, _ -> error("no order") }, packages = { file, key, check -> signer.fresh(file, key, check) }, store = StoreKeys(scene.modules.certificate.sha256, rules)).answer(emptyList(), false)).isTrue()

        // The real press, with the keys of this test in the place of the real ones.
        val place = Files.createDirectories(dir.resolve("press"))
        val real = StoreFiles(built)
        built.toFile().copyRecursively(place.resolve("files").toFile())
        val files = StoreFiles(place.resolve("files"))
        val live = scene.signed(scene.own(real.base()))
        files.write(StoreFiles.BASE, live)
        files.write(StoreFiles.DRAFT, scene.own(real.draft()).let { StoreSet(it.v3, it.v4) })
        scene.serve(live)
        val entries = scene.lab.press().offers.map { it.item.id to it.models.toList() }
        StorePlan(Run("9001", 1, 1, scene.commit), 77, "auto", listOf("fan", "core"), StoreLab.MODELS.toList(), entries, look(files.images).sha256).table.write(place.resolve("plan.tsv"))
        StoreMade(look(place.resolve("plan.tsv")).sha256, Files.list(files.apk).use { it.toList() }.filter { "${it.fileName}".startsWith("core-host-") }.associate { "${it.fileName}" to look(it) }).table.write(place.resolve(StoreMade.CORES))
        val readers = StoreReaders(Git(Path.of(System.getenv("LUMEN_STORE_TREE"))), Git(Path.of(System.getenv("LUMEN_STORE_TREE"))), Files.createDirectories(dir.resolve("readers")), StoreLab.MODULE)
        // The Stores ask for the real key of the modules, by its certificate in the lists. So they read them with the names of the real keys.
        fun real(set: StoreSet) = scene.lab.by(set, StoreLab.MODULE, StoreLab.MODELS.associateWith { scene.lab.keys(it)!! })
        fun stage() = StoreStage(scene.desk, place, handover) { readers.wrong(real(it)) }
        val lines = (1..3).firstNotNullOf { try { stage().take() } catch (_: Unsigned) { answer(); null } }
        println(lines.joinToString("\n") + "\nread by ${readers.names.joinToString(", ")}")
        // One sign too much, and none of them takes the list. So they are asked in earnest.
        val long = real(StoreSet(live.v3, scene.lab.list(files.draft().v4, 110) { with(StoreLab) { it.build("fan", "g0111") }.add("changes", StoreLab.texts("a".repeat(401))) }))
        assertThat(readers.wrong(long)).hasSize(readers.names.count { it.endsWith("(v4)") })
        stage().release()

        val out = scene.desk.sets.released(110)
        assertThat(out.v3.bytes).isEqualTo(live.v3.bytes)
        for ((id, entry) in live.v4.entries) if (id != "core-host") assertWithMessage(id).that(out.v4.entries.getValue(id).line()).isEqualTo(entry.line())
        assertThat(out.v4.entries.keys - live.v4.entries.keys).containsExactly("fan")
        val (old, new) = listOf(live, out).map { set -> StoreList.builds(set.v4.entries["core-host"]).map { it.line() }.toSet() }
        assertThat(old - new).isEmpty()
        assertThat(StoreList.builds(out.v4.entries["core-host"]).filter { it.line() !in old }.map { "${it.models().single()} ${it.number("version_code")}" }).containsExactlyElementsIn(StoreLab.MODELS.map { "$it 6" })
        val left = built.resolveSibling("walk").also { it.toFile().deleteRecursively(); Files.createDirectories(it) }
        for ((name, bytes) in scene.hub.of(StoreSets.TAG).files) Files.write(left.resolve(name), bytes)
        Files.write(left.resolve("v4-110.real-keys.json"), real(out).v4.bytes)
        Files.writeString(left.resolve("modules.pem"), scene.modules.pem)
        Unit
    }
}
