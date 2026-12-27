// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.flag
import org.lumen.imageplan.jsonObject
import org.lumen.imageplan.number
import org.lumen.imageplan.packsign.SignKey
import org.lumen.imageplan.table
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.imageplan.texts
import org.lumen.release.Certificate
import org.lumen.release.hex
import org.lumen.release.sha256
import org.lumen.release.with

/** The package of an update from the image to the file, with programs of the test in the place of those of Android and keys that it makes. */
class UpdatePackageTest {
    @TempDir lateinit var dir: Path

    /** One release of [model] and the image of it. */
    private inner class Lab(val model: String, val version: String, private val folder: Path = dir.resolve(model), change: SmallCheckout.() -> Unit = {}) {
        val checkout = SmallCheckout(folder, model).apply(change)
        val rules = checkout.rules(model, version)
        val image = image(version)
        val out: Path = folder.resolve("out")
        val own = certificate(Keys.updates)
        val others = listOf(certificate(Keys.otherUpdates))

        fun certificate(key: SignKey) = Certificate(Files.writeString(folder.resolve("${key.sha256}.pem"), key.pem))
        fun image(version: String, change: MadeImage.() -> Unit = {}): UpdateImage = MadeImage(folder.resolve("image-$version-${counter++}"), checkout, model, version).apply(change).write().file.let { rules.accept(it, Content(Files.size(it), sha256(it).hex()), MadeImage.read(it)) }
        fun pack(programs: OtaPrograms = MadePrograms()) = UpdatePackage(rules, out, programs) {}
        fun finished(old: UpdateImage? = null, programs: OtaPrograms = MadePrograms()): FinishedPackage {
            pack(programs).prepare(image, old)
            signDigests(out, Keys.updates)
            return pack(programs).finish(image.file, own, others, old?.file)
        }
    }
    private var counter = 0

    @Test fun `a whole package and one from an older build`() {
        // The HB takes plain snapshots, the X50 Ultra compressed ones, and the Z9X has no table of its own.
        for ((model, version, name) in listOf(Triple("g0130", "1.0.10-beta41", "lumen-os-hb-1.0.10-beta41-nogms-"), Triple("g0111", "1.0.10-beta36", "lumen-os-x50-1.0.10-beta36-nogms-"), Triple("g0082", "1.1.0-beta20", "lumen-os-1.1.0-beta20-nogms-"))) {
            val lab = Lab(model, version)
            val whole = lab.finished()
            assertThat("${whole.file.fileName}").isEqualTo("${name}full-ota.zip")
            whole.hold(lab.rules, lab.image.content)
            assertThat(whole.payload.compression).isEqualTo(if (model == "g0130") null else "lz4")
            assertThat(whole.signer(lab.others + lab.own)).isEqualTo(lab.own)
            assertThat(whole.signer(lab.others)).isNull()
            ZipFile(whole.file.toFile()).use { zip ->
                val entries = zip.entries().toList()
                assertThat(entries.map { it.name }).containsExactly("payload.bin", "payload_properties.txt", "payload_metadata.bin", "META-INF/com/android/metadata").inOrder()
                assertThat(entries.all { it.method == ZipEntry.STORED }).isTrue()
                val said = zip.getInputStream(entries.last()).readAllBytes().decodeToString().lines()
                assertThat(said).containsAtLeast("pre-device=${lab.rules.facts.wire}", "post-timestamp=${MadeImage.BUILT}", "post-build-incremental=lumen-$version", "lumen-edition=nogms")
            }
            // What the updater reads at the place that the row names has to be the payload.
            val row = whole.row("tag-1")
            assertThat(Slice(whole.file).bytes(row.number("payload_offset"), 4).decodeToString()).isEqualTo("CrAU")
            assertThat(Files.size(whole.file.resolveSibling(row.text("metadata_url").substringAfterLast('/')))).isEqualTo(row.number("metadata_size"))
            assertThat(Files.list(lab.out).use { all -> all.map { "${it.fileName}" }.filter { it.startsWith("payload") }.toList() }).containsNoneOf("payload.bin", "payload.unsigned.bin")

            val before = lab.image(version.replace(Regex("beta\\d+"), "beta1"))
            val delta = lab.finished(before)
            assertThat("${delta.file.fileName}").isEqualTo("${name}from-${before.version}-ota.zip")
            assertThat(delta.payload.old).isEqualTo(before.content)
            assertThat(delta.row("tag-1").keySet().take(5)).containsExactly("type", "from_build_id", "from_version", "from_version_code", "from_sha256").inOrder()
        }
    }

    @Test fun `the payload is asked and not the file beside it`() {
        for ((fault, word) in listOf("whole" to "take every partition away", "postinstall" to "starts a program", "vendor" to "2 partitions", "compressed" to "compressed snapshots, which the vendor does not take"))
            refused(word) { Lab("g0130", "1.0.10-beta41", dir.resolve(fault)).run { pack(MadePrograms(setOf(fault))).prepare(image) } }
        val lab = Lab("g0130", "1.0.10-beta41")
        val lying = object : OtaPrograms by MadePrograms() { override fun digests(unsigned: Path, length: Int) = Digests(ByteArray(32), ByteArray(32)) }
        refused("over other digests than those of the payload") { lab.pack(lying).prepare(lab.image) }
        refused("the payload does not make") { lab.finished(programs = MadePrograms(setOf("other"))) }
    }

    @Test fun `a package leads only upwards and inside of its channel`() {
        val lab = Lab("g0130", "1.0.10-beta41")
        refused("the image is 1.0.10-beta40, and the release 1.0.10-beta41") { lab.pack().prepare(lab.image("1.0.10-beta40")) }
        refused("1.0.10-beta42 is not older") { lab.pack().prepare(lab.image, lab.image("1.0.10-beta42")) }
        refused("is not older") { lab.pack().prepare(lab.image, lab.image) }
        val elsewhere = lab.image("1.0.10-beta40") { properties["ro.lumen.ota.manifest_url"] = properties.getValue("ro.lumen.ota.manifest_url").replace("hb-nogms", "hb-test") }
        refused("never leads from the channel hb-test to hb-nogms") { lab.pack().prepare(lab.image, elsewhere) }
    }

    @Test fun `only the two signatures of the model finish it`() {
        val lab = Lab("g0130", "1.0.10-beta41")
        val before = lab.image("1.0.10-beta40")
        fun finish(image: Path = lab.image.file, old: Path? = null, others: List<Certificate> = lab.others) = lab.pack().finish(image, lab.own, others, old)
        refused("no package that waits") { finish() }
        lab.pack().prepare(lab.image)
        refused("there is no") { finish() }
        signDigests(lab.out, Keys.otherUpdates)
        refused("payload.sig does not verify") { finish() }
        signDigests(lab.out, Keys.updates)
        refused("is not the image of this package") { finish(image = before.file) }
        refused("a whole package starts from no image") { finish(old = before.file) }
        refused("a wrong key") { finish(others = listOf(lab.certificate(Keys.updates))) }
        Files.write(lab.out.resolve("metadata.sig"), Files.readAllBytes(lab.out.resolve("metadata.sig")).also { it[9]++ })
        refused("metadata.sig does not verify") { finish() }
        assertThat(Files.list(lab.out).use { all -> all.anyMatch { "$it".endsWith(".zip") } }).isFalse()
        lab.pack().prepare(lab.image, before)
        signDigests(lab.out, Keys.updates)
        refused("starts from 1.0.10-beta40, whose image is needed") { finish() }
        refused("the payload starts from") { finish(old = lab.image.file) }
    }

    @Test fun `a finished package that is another one is no offer`() {
        val lab = Lab("g0111", "1.0.10-beta36")
        val whole = lab.finished()
        refused("installs") { whole.hold(lab.rules, Content(1, "0".repeat(64))) }
        refused("the model has") { whole.hold(Lab("g0130", "1.0.10-beta41").rules.let { other -> lab.checkout.change("vendors/xgimi/platforms/mt9681/mt9681.toml", "group_oem=4613734400", "group_oem=1"); check(other.compressed.not()); lab.checkout.rules("g0111", "1.0.10-beta36") }, lab.image.content) }
        val renamed = Files.move(whole.file, whole.file.resolveSibling("lumen-os-x50-1.0.10-beta35-nogms-full-ota.zip"))
        refused("is called lumen-os-x50-1.0.10-beta36-nogms-full-ota.zip") { FinishedPackage(renamed, null).hold(lab.rules, lab.image.content) }
        Files.write(renamed, zip("payload.bin" to "CrAU", "extra" to "neutral"))
        refused("has other files than an update package") { FinishedPackage(renamed, null) }
    }

    // ------------------------------------------------------------------ the channels
    private val news = jsonObject("en" to "The news of the test.", "ru" to "\u041d\u043e\u0432\u043e\u0441\u0442\u0438.")

    @Test fun `the file for the updater`() {
        val lab = Lab("g0130", "1.0.10-beta41")
        val whole = lab.finished()
        val channel = lab.rules.facts.channels.single()
        val said = ChannelFile(lab.rules, lab.image, MadeImage.BUILT, news).packages(channel, whole)
        assertThat(said.keySet()).containsExactly("schema", "device", "channel", "published_utc", "version", "version_code", "build_utc", "build_id", "requires", "changelog", "packages").inOrder()
        assertThat(listOf(said.text("device"), said.text("channel"), said.text("version"))).containsExactly("hb", "hb-test", "1.0.10-beta41").inOrder()
        assertThat(said.number("version_code")).isEqualTo(1001041)
        assertThat(said.table("requires")).isEqualTo(jsonObject("vendor_incremental" to listOf("v6.16.24", "v6.17.12", "v6.17.18"), "min_version_code" to 1000000, "blobs_set" to listOf("neutral-a")))
        val row = said.tables("packages").single()
        assertThat(row.text("url")).isEqualTo("https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x-hb-1.0.10-beta41/lumen-os-hb-1.0.10-beta41-nogms-full-ota.zip")
        assertThat(row.text("sha256")).isEqualTo(sha256(whole.file).hex())
        refused("no English text") { ChannelFile(lab.rules, lab.image, MadeImage.BUILT, jsonObject("ru" to "x")).packages(channel, whole) }
        refused("a channel begins with a whole package") { ChannelFile(lab.rules, lab.image, MadeImage.BUILT, news).packages(channel, lab.finished(lab.image("1.0.10-beta40"))) }
        refused("installs") { ChannelFile(lab.rules, lab.image("1.0.10-beta41") { properties["neutral"] = "x" }, MadeImage.BUILT, news).packages(channel, whole) }
    }

    @Test fun `the channel for everybody waits for a real update`() {
        val lab = Lab("g0130", "1.0.10-beta41")
        val whole = lab.finished()
        fun stable() = ChannelFile(lab.rules, lab.image, MadeImage.BUILT, news).packages(lab.rules.facts.stable, whole)
        refused("nobody has written it down") { stable() }
        val table = "devices/g0130/${UpdateRules.RESULTS}"
        lab.checkout.write(table, "# no trial yet\n\nT5\tpass\t2026-11-01\tb1\t\nT6\tpass\t2026-11-01\tb1\t\n")
        refused("nobody has written it down") { stable() }
        lab.checkout.write(table, "T7\tpass\t2026-11-03\tb2\tfrom a to b\n")
        assertThat(stable().text("channel")).isEqualTo("hb-nogms")
        lab.checkout.write(table, "T7\tpass\t2026-11-03\tb2\tfrom a to b\nT7\tfail\t2026-11-04\tb3\tno merge\n")
        refused("it failed on b3") { stable() }
        for ((row, word) in listOf("T7\tpass\t2026-11-01\tb1" to "not 4 cells", "T7 pass 2026-11-01 b1 x" to "not 1 cells", "T7\tok\t2026-11-01\tb1\t" to "not pass or fail", "T10\tpass\t2026-11-01\tb1\t" to "is no test",
            "T7\tpass\t1.11.2026\tb1\t" to "no day until today", "T7\tpass\t2026-02-31\tb1\t" to "no day until today", "T7\tpass\t2099-01-01\tb1\t" to "no day until today", "T7\tpass\t2026-11-01\tb 1\t" to "is no build")) {
            lab.checkout.write(table, "T7\tpass\t2026-11-03\tb2\t\n$row\n")
            refused(word) { stable() }
        }
        lab.rules.requireOpen("hb-test")
        // Nobody has to write anything down once the projectors of users have taken updates. A failure that somebody has written down comes before that.
        lab.checkout.write(table, "# nothing\n")
        fun asked(field: String?) = lab.rules.requireOpen("hb-nogms") { model -> field.takeIf { model.id == "g0130" } }
        assertThat(asked("28 updates over the air")).isEqualTo("28 updates over the air")
        refused("the statistics know no update over the air") { asked(null) }
        lab.checkout.write(table, "T7\tfail\t2026-11-04\tb3\tno merge\n")
        refused("it failed on b3") { asked("28 updates over the air") }
        // Whoever has an image that reads the channel for tests is no one from the other.
        lab.checkout.write(table, "T7\tpass\t2026-11-03\tb2\t\n")
        val tests = lab.image("1.0.10-beta41") { properties["ro.lumen.ota.manifest_url"] = properties.getValue("ro.lumen.ota.manifest_url").replace("hb-nogms", "hb-test") }
        refused("reads the channel hb-test") { ChannelFile(lab.rules, tests, MadeImage.BUILT, news).packages(lab.rules.facts.stable, lab.finished()) }
    }

    @Test fun `the file for Lumen OS Live`() {
        val lab = Lab("g0111", "1.0.10-beta36")
        val channel = lab.rules.facts.channels.first { !it.packages }
        fun tree(change: MadeImage.() -> Unit = {}) = MadeImage(dir.resolve("live-${counter++}"), lab.checkout, "g0111", "1.0.10-beta36").apply(change).write().let { MadeImage.read(it.file) }
        fun offer(live: JsonObject?, tree: ImageTree = tree()) = ChannelFile(lab.rules, lab.image, MadeImage.BUILT, news).image(channel, tree, live)
        val first = offer(null)
        assertThat(first.keySet()).containsExactly("schema", "device", "channel", "published_utc", "version", "version_code", "build_utc", "build_id", "requires", "model", "trial_only", "image", "changelog", "packages").inOrder()
        assertThat(first.flag("trial_only")).isFalse() // the model says that it may be installed for good on some stock
        assertThat(first.table("requires").number("min_version_code")).isEqualTo(0)
        // Whether the app may install is decided by what the channel says now, and not by the model.
        val live = first.with("trial_only", true).with("version_code", 1001035)
        assertThat(offer(live).flag("trial_only")).isTrue()
        refused("offers 1.0.10-beta36 already") { offer(first) }
        refused("is out for x50max") { offer(live.with("device", "x50max")) }
        // A line of models has its list under another name, which its reader knows.
        val elsewhere = tree { files -= "system/etc/lumen/blobs_allow.txt"; files["system/etc/lumen/blobs.conf"] = "allow=own_allow.txt\n".toByteArray(); files["system/etc/lumen/own_allow.txt"] = "set=own-b\n".toByteArray() }
        assertThat(offer(null, elsewhere).table("requires").texts("blobs_set")).containsExactly("own-b")
        refused("names no set of codec files") { offer(null, tree { files -= "system/etc/lumen/blobs_allow.txt" }) }
    }
}
