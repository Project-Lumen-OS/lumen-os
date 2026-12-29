// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.flag
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.largeio.LargeFile
import org.lumen.imageplan.line
import org.lumen.imageplan.number
import org.lumen.imageplan.packsign.SignAvb
import org.lumen.imageplan.paxreader.PaxReaderFile
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.release.Certificates
import org.lumen.release.ReleaseFacts
import org.lumen.release.Wave
import org.lumen.release.hex
import org.lumen.release.sha256

/** The steps from a signed image to a kit, one model of each kind. */
class ReleaseFilesTest {
    @TempDir lateinit var dir: Path

    private inner class Lab(model: String, version: String, wave: String? = null) {
        val checkout = SmallCheckout(dir, model).apply { wave?.let { write(Wave.FILE, it) } }
        val facts = checkout.facts(model, version)
        val image = MadeImage(dir.resolve("images"), checkout, model, version)
        val said = mutableListOf<String>()
        val live = HashMap<String, ByteArray>()
        val files get() = ReleaseFiles(checkout.root, checkout.models, checkout.wave, Certificates(checkout.root, checkout.models.all), MadeImage::read, { MadePrograms() }) { _, name -> live[name] }
        val out: Path = dir.resolve("out")
        val kit: Path = dir.resolve("kit")
        val notes: Path = Files.createDirectories(dir.resolve("notes"))
        init {
            Files.writeString(notes.resolve("notes.md"), "Lumen OS\n")
            Files.writeString(notes.resolve("changelog.json"), "{\"en\": \"News.\", \"ru\": \"\u041d\u043e\u0432\u043e\u0441\u0442\u0438.\"}")
        }

        fun kit() = files.kit(facts, image.file, out, notes, kit) { said += it }
        fun names() = Files.walk(kit).use { all -> all.filter { Files.isRegularFile(it) }.map { "${kit.relativize(it)}" }.sorted().toList() }
        fun record() = Files.readAllLines(kit.resolve("BUILD_INFO.txt")).associate { it.substringBefore('=') to it.substringAfter('=') }
        fun sums() = Files.readAllLines(kit.resolve("SHA256SUMS")).associate { it.substringAfter("  ") to it.substringBefore(' ') }
    }

    @Test fun `a release with updates over the air`() {
        val lab = Lab("g0111", "1.0.10-beta36")
        val facts = lab.facts as ReleaseFacts.Updates
        lab.image.write()
        lab.files.unsigned(facts, lab.image.file, lab.out) {}
        assertThat(listOf("payload.hash", "metadata.hash").map { Files.size(lab.out.resolve(it)) }).containsExactly(32L, 32L)
        signDigests(lab.out, Keys.updates)
        lab.files.finish(facts, lab.image.file, lab.out, lab.notes) {}
        lab.live["update-x50-beta.json"] = jsonObject("device" to "x50", "channel" to "x50-beta", "model" to "G0111", "version" to "1.0.10-beta35", "version_code" to 1001035, "trial_only" to true).line().toByteArray()
        lab.kit()
        assertThat(lab.names()).containsExactly("BUILD_INFO.txt", "SHA256SUMS", "channel/update-x50-beta.json", "channel/update-x50-test.json", facts.fullPackage, facts.metadata, facts.image, "notes.md")
        assertThat(Files.isSameFile(lab.kit.resolve(facts.image), lab.image.file)).isTrue()
        assertThat(lab.sums()).containsExactly(facts.image, sha256(lab.image.file).hex())
        assertThat(readJsonObject(Files.readAllBytes(lab.kit.resolve("channel/update-x50-beta.json"))).flag("trial_only")).isTrue()
        assertThat(lab.record()).containsExactlyEntriesIn(mapOf("tag" to "x50-1.0.10-beta36", "bid" to "202612250000", "build_id" to "lumen-test-1.0.10-beta36-202612250000", "version" to "1.0.10-beta36", "version_code" to "1001036", "ota_channel" to "x50-nogms",
            "codename" to "g0111", "model" to "G0111", "source_commit" to MadeImage.COMMIT, "base_sha256" to "b".repeat(64), "image" to facts.image, "size" to "${MadeImage.SIZE}", "sha256" to sha256(lab.image.file).hex(), "source_date_epoch" to "1230768000", "uuid" to "8b0c3a52-5d0e-4c5e-9a3a-000000000001"))
        // Signed again after somebody has changed the image: every step asks it anew.
        lab.image.properties["ro.adb.secure"] = "0"
        lab.image.write()
        refused("POLICY adb-key") { lab.files.finish(facts, lab.image.file, lab.out, lab.notes) {} }
        refused("POLICY adb-key") { lab.kit() }
        refused("POLICY adb-key") { lab.files.finished(facts, lab.image.file) {} }
    }

    @Test fun `a package from the build before stands beside the whole one`() {
        val lab = Lab("g0130", "1.0.10-beta41")
        val facts = lab.facts as ReleaseFacts.Updates
        lab.image.write()
        val from = MadeImage(dir.resolve("published"), lab.checkout, "g0130", "1.0.10-beta40", "lumen-os-hb-1.0.10-beta40-nogms-system.img").write()
        val sums = Files.writeString(from.file.resolveSibling("SHA256SUMS"), "${sha256(from.file).hex()}  ${from.file.fileName}\n")
        Files.write(sums.resolveSibling("SHA256SUMS.sig"), Keys.otherUpdates.sign(Files.readAllBytes(sums)))
        fun delta(sign: (Path) -> Unit) = lab.files.delta(facts, lab.image.file, lab.out, from.file.parent, sign) {}
        lab.files.unsigned(facts, lab.image.file, lab.out) {}
        signDigests(lab.out, Keys.updates)
        lab.files.finish(facts, lab.image.file, lab.out, lab.notes) {}
        refused("is not signed with") { delta {} }
        Files.write(sums.resolveSibling("SHA256SUMS.sig"), Keys.updates.sign(Files.readAllBytes(sums)))
        // The computer with the keys answers later, and the payload is not made again.
        refused("not yet") { delta { throw org.lumen.release.Refused("not yet") } }
        val payload = lab.out.resolve("from-1.0.10-beta40/payload.unsigned.bin")
        val time = Files.getLastModifiedTime(payload)
        delta { assertThat(Files.getLastModifiedTime(payload)).isEqualTo(time); signDigests(it, Keys.updates) }
        lab.kit()
        assertThat(lab.names()).containsAtLeast("lumen-os-hb-1.0.10-beta41-nogms-from-1.0.10-beta40-ota.zip", "lumen-os-hb-1.0.10-beta41-nogms-from-1.0.10-beta40-payload_metadata.bin", facts.fullPackage)
        val said = readJsonObject(Files.readAllBytes(lab.kit.resolve("channel/update-hb-test.json")))
        assertThat(said.tables("packages")).hasSize(1)
        assertThat(said.tables("incremental").single().text("from_version")).isEqualTo("1.0.10-beta40")
        Files.write(from.file, ByteArray(4096))
        refused("is not the file of SHA256SUMS") { delta {} }
    }

    /** The image is the package, and the signed file of the channel says which one. */
    @Test fun `a projector with one half`() {
        val lab = Lab("g0058", "1.0.11-beta1")
        val facts = lab.facts as ReleaseFacts.Updates
        lab.image.write()
        refused("nothing in it waits for a signature") { lab.files.unsigned(facts, lab.image.file, lab.out) {} }
        refused("no package for the difference") { lab.files.delta(facts, lab.image.file, lab.out, lab.out, {}) {} }
        lab.files.finish(facts, lab.image.file, lab.out, lab.notes) {}
        lab.kit()
        assertThat(lab.names()).containsExactly("BUILD_INFO.txt", "SHA256SUMS", "channel/update-play6-test.json", facts.fullPackage, facts.image, "notes.md")
        val offer = readJsonObject(Files.readAllBytes(lab.kit.resolve("channel/update-play6-test.json")))
        val pack = lab.kit.resolve(facts.fullPackage)
        assertThat(listOf("device", "channel", "version", "build_id").map { offer.text(it) }).containsExactly("play6", "play6-test", "1.0.11-beta1", "lumen-test-1.0.11-beta1-202612250000").inOrder()
        assertThat(offer.number("version_code")).isEqualTo(1001101)
        val sum = sha256(lab.image.file).hex()
        assertThat(offer.tables("packages").single()).isEqualTo(jsonObject("type" to "full", "url" to "https://github.com/Project-Lumen-OS/lumen-os/releases/download/play6-1.0.11-beta1/${facts.fullPackage}", "size" to Files.size(pack),
            "sha256" to sha256(pack).hex(), "image_size" to MadeImage.SIZE, "image_sha256" to sum))
        assertThat(java.util.zip.ZipFile(pack.toFile()).use { zip -> sha256(zip.getInputStream(zip.getEntry("system.img")).readAllBytes()).hex() }).isEqualTo(sum)
        // The same image gives the same package.
        assertThat(sha256(AreaPackage.make(lab.image.file, dir.resolve("again/${facts.fullPackage}")).file).hex()).isEqualTo(sha256(pack).hex())
        // One that has another system inside is no package of this release.
        val other = AreaPackage.make(Files.write(dir.resolve("other.img"), ByteArray(8192)), dir.resolve("other/${facts.fullPackage}"))
        refused("and the image is") { other.hold(UpdateRules(lab.checkout.root, facts), Content(Files.size(lab.image.file), sum)) }
        Files.write(dir.resolve("two.zip"), zip("system.img" to "a", "b" to "c"))
        refused("has other files than system.img") { AreaPackage(dir.resolve("two.zip")) }
        // An image that would look for its next version on another partition.
        lab.image.properties["ro.lumen.ota.spare"] = "userdata"
        lab.image.write()
        refused("ro.lumen.ota.spare=userdata, wanted cache") { lab.files.finish(facts, lab.image.file, lab.out, lab.notes) {} }
    }

    @Test fun `Lumen OS Live alone`() {
        val lab = Lab("g0109", "1.0.10-beta16")
        lab.image.write()
        lab.kit()
        assertThat(lab.names()).containsExactly("BUILD_INFO.txt", "SHA256SUMS", "notes.md", "system_dsu.img", "trial.sh")
        val sealed = lab.kit.resolve("system_dsu.img")
        val size = MadeImage.SIZE.toLong()
        assertThat(Files.size(sealed)).isEqualTo(size + (size / 40 / 4096 + 64) * 4096)
        assertThat(Slice(sealed, 0, size).sha256()).isEqualTo(sha256(lab.image.file).hex())
        LargeFile.open(sealed.toRealPath()).use { file -> SignAvb(PaxReaderFile(file)).run { assertThat(files).isEqualTo(size); assertThat(facts).containsAtLeast("partition", "system", "algorithm", "RSA_4096", "tree", "true") } }
        assertThat(lab.sums()).containsExactly("system_dsu.img", sha256(sealed).hex(), "trial.sh", sha256(lab.kit.resolve("trial.sh")).hex())
        val script = Files.readString(lab.kit.resolve("trial.sh"))
        assertThat(script.lines()).containsAtLeast("SIZE=${Files.size(sealed)}", "SIZE_KIB=${Files.size(sealed) / 1024}", "SUM=${sha256(sealed).hex()}", "MODEL=${lab.checkout.models["g0109"].codes.first()}")
        assertThat(script).doesNotContain("@")
        assertThat(lab.record()["sha256"]).isEqualTo(sha256(lab.image.file).hex()) // the image as it was built, without the seal
        refused("has no updates over the air") { lab.files.unsigned(lab.facts, lab.image.file, lab.out) {} }
        lab.checkout.write("vendors/${lab.checkout.models["g0109"].vendor}/trial.sh.in", "MODEL=@MODEL@\n@SOMETHING@\n")
        refused("asks for @SOMETHING@, and nobody knows it") { lab.kit() }
    }

    @Test fun `a kit says nothing about the one who made it`() {
        val lab = Lab("g0109", "1.0.10-beta16")
        lab.image.write()
        Files.writeString(lab.notes.resolve("notes.md"), "built in /home" + "/somebody/x on 192.168" + ".1.7\n")
        refused("notes.md: a home directory in line 1") { lab.kit() }
    }
}
