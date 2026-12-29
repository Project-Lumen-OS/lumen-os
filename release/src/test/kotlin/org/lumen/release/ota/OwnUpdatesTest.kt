// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.number
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.models.ReleaseVersion
import org.lumen.models.TrialVersion
import org.lumen.release.Certificates
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.hex
import org.lumen.release.sha256

/** The trial for our own projectors and the way back from it, with neutral images, programs of the test and keys that it makes. */
class OwnUpdatesTest {
    @TempDir lateinit var dir: Path
    private val checkout by lazy { SmallCheckout(dir, MODEL) }
    private val model get() = checkout.models[MODEL]
    private val work get() = dir.resolve("work")
    private val programs = MadePrograms()
    /** What the computer with the keys has answered so far. */
    private var answers = true
    private val asked = mutableListOf<String>()

    private fun own() = OwnUpdates(checkout.root, checkout.models, Certificates(checkout.root, checkout.models.all), MadeImage::read, { programs }, object : OwnUpdates.Sign {
        private fun answer(what: String, sign: () -> Unit) { asked += what; if (answers) sign() else throw Refused("not yet") }
        override fun digests(facts: ReleaseFacts, folder: Path) = answer("digests ${facts.name}") { signDigests(folder, Keys.updates) }
        override fun channel(facts: ReleaseFacts, folder: Path, name: String) = answer("$name ${facts.name}") { Files.write(folder.resolve("$name.sig"), Keys.updates.sign(Files.readAllBytes(folder.resolve(name)))) }
    }) {}
    private fun image(version: String, name: String = "system.img", change: MadeImage.() -> Unit = {}) = MadeImage(dir.resolve("image-$version"), checkout, MODEL, version, name).apply(change).write()
    private fun trial(image: MadeImage, follows: (ReleaseVersion) -> Unit = {}) = own().trial(model, image.file, work) { _, next -> follows(next) }
    private fun said(stick: Path) = readJsonObject(Files.readAllBytes(stick.resolve("update-public-beta.json")))
    private fun files(stick: Path) = Files.list(stick).use { all -> all.map { "${it.fileName}" }.sorted().toList() }

    @Test fun `the stick with a trial`() {
        var next: ReleaseVersion? = null
        val image = image(TRIAL)
        val before = Instant.now().epochSecond
        val stick = trial(image) { next = it }
        assertThat("$next").isEqualTo("1.1.0-beta21")
        assertThat(files(stick)).containsExactly("lumen-os-1.1.0-beta21-trial1-nogms-full-ota.zip", "update-public-beta.json", "update-public-beta.json.sig").inOrder()
        val said = said(stick)
        // An updater takes it over 1.1.0-beta20, which has the same number as the trial has inside, and later 1.1.0-beta21 over the trial.
        assertThat(image.properties["ro.lumen.version_code"]).isEqualTo("1010020")
        assertThat(listOf(said.text("version"), said.text("channel"), said.text("device"))).containsExactly(TRIAL, "public-beta", "z9x").inOrder()
        assertThat(said.number("version_code")).isEqualTo(1010021)
        // It names an address that no release has, and the file on the stick has its name.
        assertThat(said.tables("packages").single().text("url")).endsWith("/z9x-1.1.0-beta21-trial1/lumen-os-1.1.0-beta21-trial1-nogms-full-ota.zip")
        assertThat(said.number("build_utc")).isAtLeast(before)
        val pack = FinishedPackage(stick.resolve("lumen-os-1.1.0-beta21-trial1-nogms-full-ota.zip"), null)
        assertThat(pack.payload.new.sha256).isEqualTo(sha256(image.file).hex())
        assertThat(asked).containsExactly("digests $TRIAL", "channel/update-public-beta.json $TRIAL").inOrder()
    }

    @Test fun `it goes on after each signature and makes nothing twice`() {
        val image = image(TRIAL)
        answers = false
        repeat(2) { refused("not yet") { trial(image) } }
        assertThat(programs.asked).hasSize(1)
        answers = true
        val stick = trial(image)
        val offer = Files.readAllBytes(stick.resolve("update-public-beta.json"))
        assertThat(Files.readAllBytes(trial(image).resolve("update-public-beta.json"))).isEqualTo(offer)
        assertThat(programs.asked).hasSize(1)
        refused("is about another image") { trial(image("1.1.0-beta21-trial2")) }
    }

    @Test fun `the way back is the image that everybody has`() {
        val name = "lumen-os-1.1.0-beta20-nogms-system.img"
        val published = image("1.1.0-beta20", name)
        val sums = Files.writeString(published.file.resolveSibling("SHA256SUMS"), "${sha256(published.file).hex()}  $name\n")
        fun sign(key: org.lumen.imageplan.packsign.SignKey) = Files.write(sums.resolveSibling("SHA256SUMS.sig"), key.sign(Files.readAllBytes(sums)))
        fun back(over: String) = own().back(model, checkNotNull(TrialVersion.read(over)), published.file.parent, work)
        refused("is not signed with") { back(TRIAL) }
        sign(Keys.otherUpdates)
        refused("is not signed with") { back(TRIAL) }
        sign(Keys.updates)
        refused("1.1.0-beta20 is no way back from 1.1.0-beta20-trial1") { back("1.1.0-beta20-trial1") }
        val before = Instant.now().epochSecond
        val stick = back(TRIAL)
        val said = said(stick)
        // Its own name and build, so the screen says the truth after the restart, and the number that lets it in over the trial.
        assertThat(listOf(said.text("version"), said.text("build_id"))).containsExactly("1.1.0-beta20", published.properties["ro.lumen.build_id"]).inOrder()
        assertThat(said.number("version_code")).isEqualTo(1010021)
        val pack = FinishedPackage(stick.resolve("lumen-os-1.1.0-beta20-nogms-full-ota.zip"), null)
        assertThat(pack.payload.new.sha256).isEqualTo(sha256(published.file).hex())
        // Android refuses a package that is older than the running system.
        assertThat(pack.payload.timestamp).isAtLeast(before)
        Files.write(published.file, ByteArray(4096))
        refused("is not the file of SHA256SUMS") { back(TRIAL) }
    }

    @Test fun `the trial beside the stock`() {
        val image = image(TRIAL)
        own().live(model, image.file, work)
        assertThat(files(work)).containsExactly("system_dsu.img", "trial.sh").inOrder()
        val sealed = work.resolve("system_dsu.img")
        assertThat(Slice(sealed, 0, MadeImage.SIZE.toLong()).sha256()).isEqualTo(sha256(image.file).hex())
        val script = Files.readString(work.resolve("trial.sh"))
        assertThat(script).contains("image $TRIAL (${image.properties["ro.lumen.build_id"]})")
        assertThat(script.lines()).containsAtLeast("SIZE=${Files.size(sealed)}", "SUM=${sha256(sealed).hex()}", "MODEL=G0082")
        assertThat(asked).isEmpty()
        refused("has a trial already") { own().live(model, image.file, work) }
    }

    @Test fun `no release is a trial, and no trial a release`() {
        refused("1.1.0-beta21 is no trial") { trial(image("1.1.0-beta21")) }
        refused("1.1.0-beta21-trial1 is no trial") { trial(image(TRIAL) { receipt += listOf("release-candidate", "a decision") }) }
        val image = image(TRIAL)
        refused("a checking build or a trial (no release-candidate)") { FinishedCheck(checkout.root, checkout.models, checkout.wave, MadeImage::read).ask(model, image.file) }
        refused("ro.lumen.version=$TRIAL is no version of a release") { checkout.rules(MODEL, "1.1.0-beta21").accept(image.file, Content(Files.size(image.file), sha256(image.file).hex()), MadeImage.read(image.file)) }
        // What an image is asked before it goes out is asked of a trial too, but for its commit.
        refused("signed: the receipt says unsigned") { trial(image(TRIAL) { receipt += listOf("unsigned", "The packages.") }) }
        assertThat(org.lumen.release.ReleaseTags(checkout.models.all).of("z9x-$TRIAL")).isNull()
        // Lumen OS Live starts a trial of such a model, and nothing is installed.
        assertThat(org.junit.jupiter.api.assertThrows<Exception> { ReleaseFacts.trial(checkout.models["g0104"], TrialVersion.read("1.0.11-trial1")!!) }).hasMessageThat().contains("is started by Lumen OS Live")
    }

    private companion object {
        const val MODEL = "g0082"
        const val TRIAL = "1.1.0-beta21-trial1"
    }
}

/** What the statistics say about the updates of users. The numbers have the form that the server gives. */
class FieldUpdatesTest {
    private fun row(model: String, from: String, to: String, method: String, units: Int) = """{"model":"$model","from_version":"$from","to_version":"$to","method":"$method","units":$units}"""
    private fun seen(model: String, vararg rows: String) = FieldUpdates { """{"day":"2026-12-26","pairs":[${rows.joinToString(",")}]}""".toByteArray() }.of(org.lumen.models.Models.of(tree)[model])

    @Test fun `only an update over the air to a release counts`() {
        assertThat(seen("g0130", row("goat_elegant", "1.0.10-beta39", "1.0.10-beta40", "ota_delta", 27), row("goat_elegant", "1.0.8", "1.0.9", "ota_full", 1), row("g0111", "1.0.10-beta35", "1.0.10-beta36", "ota_full", 9)))
            .isEqualTo("the statistics of 2026-12-26: 28 updates over the air in 90 days, the newest from 1.0.10-beta39 to 1.0.10-beta40")
        assertThat(seen("g0125", row("g0125", "1.0.10-beta8", "1.0.10-beta9", "installer", 1), row("g0125", "1.0.10-beta8", "1.0.10-beta9", "usb", 2), row("g0125", "1.0.10-beta8", "1.0.10-beta9-trial1", "ota_full", 1))).isNull()
        assertThat(seen("g0130")).isNull()
    }

    @Test fun `no answer is no permission`() {
        val model = org.lumen.models.Models.of(tree)["g0130"]
        refused("does not say who has taken an update") { FieldUpdates { throw java.io.IOException("it says 502") }.of(model) }
        refused("gives no numbers") { FieldUpdates { "<html>".toByteArray() }.of(model) }
    }
}
