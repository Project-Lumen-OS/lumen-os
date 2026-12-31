// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.pretty
import org.lumen.imageplan.readJsonObject
import org.lumen.release.Certificate
import org.lumen.release.ReleaseFacts
import org.lumen.release.SUMS
import org.lumen.release.hex
import org.lumen.release.sha256
import org.lumen.release.with

/** A signature from the question to the files that a release takes, with the test key on the other side. How a question and an answer look is asked in tools/sign. */
class SignaturesTest {
    @TempDir lateinit var dir: Path
    private lateinit var scene: Scene
    private val facts = Neutral.facts("g0111", "1.0.10-beta5") as ReleaseFacts.Updates
    private val place get() = scene.dir.resolve("handover")
    private val kit get() = scene.dir.resolve("kit")

    @BeforeEach fun begin() {
        scene = Scene(Files.createTempDirectory(dir, "scene"))
        scene.kit(facts)
        for (file in Files.walk(kit).use { it.toList() }) if ("$file".endsWith(".sig")) Files.delete(file)
        Files.createDirectory(place)
    }

    /** The clock goes on only while somebody rests between two looks, and then something may happen. */
    private var clock = 0L
    private var meanwhile: () -> Unit = {}
    private fun patience(press: Long? = 7, seconds: Long = 360) = Patience(press, seconds, { clock }, { clock += it; meanwhile() })

    private fun signatures(patience: Patience = Patience.NONE) = Signatures(place, scene.certificates, patience)
    private fun questions() = Files.list(place).use { all -> all.filter { Files.isDirectory(it) }.map { "${it.fileName}" }.sorted().toList() }

    private fun answer(make: (String, ByteArray) -> ByteArray = { _, bytes -> Neutral.signature(bytes) }) = answerAll(place, make)
    private fun refused(reason: String, action: () -> Unit) = assertThat(assertThrows<Exception>(action)).hasMessageThat().contains(reason)
    private fun sums(patience: Patience = Patience.NONE) = signatures(patience).run { patiently { sums(facts, kit) } }
    private fun digests(folder: Path, patience: Patience = Patience.NONE) = signatures(patience).run { patiently { digests(facts, folder) } }
    private fun signed() = Files.walk(kit).use { all -> all.filter { "$it".endsWith(".sig") }.map { "${kit.relativize(it)}" }.sorted().toList() }

    @Test fun `the small files of a kit`() {
        assertThrows<Unsigned> { sums() }
        assertThrows<Unsigned> { sums() } // asked once
        assertThat(questions().single()).matches("sums-g0111-[0-9a-f]{16}")
        assertThat(signed()).isEmpty()
        answer()
        sums()
        val names = listOf(SUMS) + facts.channels.map { "channel/${it.file}" }
        assertThat(signed()).containsExactlyElementsIn(names.map { "$it.sig" })
        for (name in names) assertThat(Certificate(Neutral.certificate).signed(kit.resolve(name), kit.resolve("$name.sig"))).isTrue()
        scene.write("kit/$SUMS", "another kit\n") // another question
        assertThrows<Unsigned> { sums() }
        assertThat(questions()).hasSize(2)
    }

    @Test fun `a refusal is said once, and then the question is open again`() {
        val waits = assertThrows<Unsigned> { sums() }.questions
        val name = questions().single()
        assertThat(waits).containsExactly(name, sha256(place.resolve(name).resolve("job.tsv")).hex())
        Files.writeString(place.resolve(name).resolve("refused.tsv"), "lumen-sign-refused\t1\nwhy\tno run asks it\n")
        refused("the computer with the keys has refused $name: no run asks it") { sums() }
        assertThrows<Unsigned> { sums() }
        answer()
        Files.writeString(place.resolve(name).resolve("refused.tsv"), "lumen-sign-refused\t1\nwhy\ttoo late\n")
        sums() // whoever has answered since has the last word
    }

    @Test fun `nobody waits for a question that nobody can answer yet`() {
        assertThrows<Unsigned> { sums(patience()) } // it is new
        assertThrows<Unsigned> { sums(patience()) } // it is there, and no run has said so
        hangOut(place, press = 8)
        assertThrows<Unsigned> { sums(patience()) } // it was another press, which may have ended
        Files.writeString(place.resolve("asked-${"0".repeat(64)}.tsv"), "a damaged table\n")
        hangOut(place)
        for (none in listOf(Patience.NONE, patience(press = null), patience(seconds = 0))) assertThrows<Unsigned> { sums(none) } // a person has started it, or its time is over
        assertThat(clock).isEqualTo(0)
        scene.write("kit/$SUMS", "another kit\n")
        assertThrows<Unsigned> { sums(patience()) } // this one is new again
        assertThat(clock).isEqualTo(0)
        assertThat(questions()).hasSize(2)
    }

    @Test fun `what the run before has asked is waited for`() {
        assertThrows<Unsigned> { sums(patience()) }
        hangOut(place)
        val folder = place.resolve(questions().single())
        val (table, half) = folder.resolve("answer.tsv") to folder.resolve("half")
        // The files come first. As long as their table is not there, nobody reads them.
        meanwhile = { when (clock) { 5L -> { answer(); Files.move(table, half); Files.delete(folder.resolve("answer/$SUMS")) }; 10L -> Files.write(folder.resolve("answer/$SUMS"), Neutral.signature(Files.readAllBytes(kit.resolve(SUMS)))); 15L -> Files.move(half, table) } }
        sums(patience())
        assertThat(clock).isEqualTo(15)
        assertThat(signed()).hasSize(1 + facts.channels.size)
        meanwhile = {}
        sums(patience()) // and with the answer there nobody waits
        assertThat(clock).isEqualTo(15)
    }

    @Test fun `a refusal ends the wait`() {
        assertThrows<Unsigned> { sums() }
        hangOut(place)
        val name = questions().single()
        meanwhile = { Files.writeString(place.resolve(name).resolve("refused.tsv"), "lumen-sign-refused\t1\nwhy\tcheck is red\n") }
        refused("the computer with the keys has refused $name: check is red") { sums(patience()) }
        assertThat(clock).isEqualTo(5)
    }

    @Test fun `behind a wait everything is asked again, and without one nothing is`() {
        var begun = 0
        fun once() = signatures(patience()).run { patiently { begun++; sums(facts, kit) } }
        assertThrows<Unsigned> { once() }
        assertThat(begun).isEqualTo(1)
        hangOut(place)
        meanwhile = { if (clock == 10L) answer() }
        once()
        assertThat(begun to clock).isEqualTo(3 to 10L)
        once()
        assertThat(begun to clock).isEqualTo(4 to 10L)
    }

    @Test fun `six minutes are for all questions of a run together`() {
        val out = Files.createDirectory(scene.dir.resolve("out"))
        for (name in listOf("payload", "metadata")) Files.write(out.resolve("$name.hash"), sha256(name.encodeToByteArray()))
        assertThrows<Unsigned> { sums() }
        assertThrows<Unsigned> { digests(out) }
        hangOut(place)
        val one = patience()
        assertThrows<Unsigned> { sums(one) }
        assertThat(clock).isEqualTo(360)
        assertThrows<Unsigned> { digests(out, one) }
        assertThat(clock).isEqualTo(360)
        assertThrows<Unsigned> { digests(out, patience()) } // the next run has its own
        assertThat(clock).isEqualTo(720)
        answer()
        sums(one) // whoever has no time left still finds what is there
    }

    @Test fun `the digests of an update package are signed as they are`() {
        val out = Files.createDirectory(scene.dir.resolve("out"))
        for (name in listOf("payload", "metadata")) Files.write(out.resolve("$name.hash"), sha256(name.encodeToByteArray()))
        assertThrows<Unsigned> { signatures().digests(facts, out) }
        answer { name, _ -> Neutral.signature(name.removeSuffix(".hash").encodeToByteArray()) } // the signature of a text is that of its digest
        signatures().digests(facts, out)
        for (name in listOf("payload", "metadata")) assertThat(Certificate(Neutral.certificate).signed(Files.readAllBytes(out.resolve("$name.hash")), Files.readAllBytes(out.resolve("$name.sig")))).isTrue()
    }

    @Test fun `a channel file of something else is not asked for`() {
        for ((key, value) in listOf("device" to "x50max", "version" to "1.0.10-beta4", "version_code" to 1001004, "channel" to "x50-nogms")) {
            begin()
            val channel = facts.channels[1]
            scene.write("kit/channel/${channel.file}", readJsonObject(scene.offer(facts, channel.name).encodeToByteArray()).with(key, value).pretty(2))
            refused("channel/${channel.file} is not of this release: $key") { sums() }
            assertThat(questions()).isEmpty()
        }
    }

    @Test fun `an answer that is not right leaves nothing behind`() {
        for ((reason, spoil) in listOf<Pair<String, (Path) -> Unit>>(
            "is not the file of its table" to { folder -> Files.write(folder.resolve("answer/$SUMS"), ByteArray(256)) },
            "answers another question" to { folder -> folder.resolve("answer.tsv").let { Files.writeString(it, Files.readString(it).replace(Regex("job\t[0-9a-f]+"), "job\t${"0".repeat(64)}")) } })) {
            begin()
            assertThrows<Unsigned> { sums() }
            answer()
            spoil(place.resolve(questions().single()))
            refused(reason) { sums() }
            assertThat(signed()).isEmpty()
        }
        begin()
        assertThrows<Unsigned> { sums() }
        answer { name, bytes -> if (name == SUMS) Neutral.signature(bytes) else ByteArray(256) { 1 } }
        refused("does not verify with") { sums() }
        assertThat(signed()).isEmpty()
    }

    @Test fun `a signature that another model takes too is by a wrong key`() {
        // The same key in another certificate: its last byte belongs to the signature of the certificate, which nobody asks for here.
        val der = Base64.getMimeDecoder().decode(Files.readString(Neutral.certificate).lines().filter { !it.startsWith("-----") }.joinToString(""))
        der[der.size - 1] = (der.last().toInt() xor 1).toByte()
        scene.write("checkout/devices/g0100/certs/ota.x509.pem", "-----BEGIN CERTIFICATE-----\n${Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der)}\n-----END CERTIFICATE-----\n")
        assertThrows<Unsigned> { sums() }
        answer()
        refused("the signature of $SUMS also verifies with ${scene.dir.resolve("checkout/devices/g0100")}") { sums() }
        assertThat(signed()).isEmpty()
    }

    @Test fun `the signed files of an image`() {
        val objects = listOf("one", "two").associateBy { sha256(it.encodeToByteArray()).hex() }
        for ((sha, text) in objects) scene.write("order/objects/$sha", text)
        val ordered = "lumen-sign-order\t1\n" + objects.entries.joinToString("") { (sha, text) -> "system/$text.apk\tAPK\tplatform\t$sha\t3\n" }
        scene.write("order/g0111/order.tsv", ordered)
        val (order, to) = scene.dir.resolve("order") to scene.dir.resolve("signed")
        fun files(there: Path = to, vararg models: String = arrayOf("g0111"), patience: Patience = Patience.NONE) = signedFiles(place, models.toList(), "1.0.10-beta5", order, there, patience)
        assertThat(files().keys).containsExactly("g0111")
        assertThat(Files.exists(to)).isFalse()
        val table = "lumen-signed\t1\norder\tx\npath\tunsigned\tsigned\tsize\n" + objects.entries.joinToString("") { (sha, text) -> (1..2).joinToString("") { n -> "system/$text$n.apk\t$sha\t${sha256("signed $text".encodeToByteArray()).hex()}\t9\n" } } // each file has two places
        answer { name, bytes -> if (name == "g0111/order.tsv") table.encodeToByteArray() else "signed ".encodeToByteArray() + bytes }
        assertThat(files()).isEmpty()
        assertThat(Files.list(to.resolve("objects")).use { all -> all.map { "${it.fileName}" }.toList() }).containsExactlyElementsIn(objects.values.map { sha256("signed $it".encodeToByteArray()).hex() })
        assertThat(scene.read("signed/g0111/signed.tsv")).isEqualTo(table)
        refused("is there already") { files() }
        // Two models of one order: each is a question of its own, so the answer of the first is good beside the other one, which waits.
        scene.write("order/g0100/order.tsv", ordered.replace("two", "more"))
        refused("is not the order of g0111 alone") { files(scene.dir.resolve("signed2")) }
        val both = scene.dir.resolve("signed3")
        assertThat(files(both, "g0111", "g0100").keys).containsExactly("g0100")
        assertThat(Files.list(both).use { all -> all.map { "${it.fileName}" }.toList() }).containsExactly("objects", "g0111")
        // The computer with the keys has refused all of them, because the run had ended. One look reads every reason, and with the next one all are asked again.
        for (name in questions()) place.resolve(name).let { Files.deleteIfExists(it.resolve("answer.tsv")); Files.writeString(it.resolve("refused.tsv"), "lumen-sign-refused\t1\nwhy\tit has ended with failure\n") }
        val said = assertThrows<org.lumen.release.Refused> { files(scene.dir.resolve("signed4"), "g0111", "g0100") }.message!!
        assertThat(said.lines().map { it.substringBefore('-').substringAfterLast(' ') + " " + it.substringAfter("files-").substringBefore('-') + it.substringAfter(':') }).containsExactly("files g0111 it has ended with failure", "files g0100 it has ended with failure")
        assertThat(files(scene.dir.resolve("signed5"), "g0111", "g0100").keys).containsExactly("g0111", "g0100")
        // The next attempt of this job waits for both of them together, and takes the one that comes.
        hangOut(place)
        val other = questions().single { "g0100" in it }.let(place::resolve)
        meanwhile = { if (clock == 20L) { answer { name, bytes -> if (name.endsWith("/order.tsv")) table.encodeToByteArray() else "signed ".encodeToByteArray() + bytes }; Files.delete(other.resolve("answer.tsv")) } }
        assertThat(files(scene.dir.resolve("signed6"), "g0111", "g0100", patience = patience()).keys).containsExactly("g0100")
        assertThat(clock).isEqualTo(360)
    }
}
