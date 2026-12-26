// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.security.Signature
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.packsign.SignOrderRow

/** What the computer with the keys answers and what it refuses, for every kind of a question. The files of an order are played here, [OrderSignerTest] has the real ones. */
internal class AnswersTest {
    @TempDir lateinit var t: Path
    private val place by lazy { Files.createDirectory(t.resolve("handover")) }
    private val keys by lazy { Lab.closed(t.resolve("keys")) }
    private lateinit var one: Key
    private lateinit var two: Key
    private lateinit var lists: Key
    private lateinit var packages: Key

    /** As the folders of the keys are: one model with a folder ota, one whose key lies in the folder of all, the lists of Lumen OS Live, and a key for packages. */
    @BeforeEach fun lay() {
        one = Lab.lay(Lab.closed(keys.resolve("one")).resolve("ota"), "ota", Lab.key("one", 4096))
        two = Lab.lay(keys, "ota", Lab.key("two", 4096))
        lists = Lab.lay(keys.resolve("installer-index"), "index", Lab.key("lists", 4096))
        packages = Lab.lay(keys.resolve("one"), "platform", Lab.key("packages", 4096))
    }

    private fun ask(kind: QuestionKind, key: Key?, vararg files: Pair<String, String>, version: String = V, model: String = "g0111"): Question {
        val source = Files.createTempDirectory(t, "source")
        for ((name, text) in files) Lab.write(source.resolve(name), text)
        return Handover(place).ask(kind, model, version, key?.certificate?.sha256, source, files.map { it.first })
    }

    private fun answer(vararg names: String, check: Boolean = false, orders: (Path, String, Boolean) -> Pair<Map<SignOrderRow, Path>, String>? = { _, _, _ -> error("no order") }): Pair<Boolean, String> {
        val out = ByteArrayOutputStream()
        val good = Answers(Handover(place), place, keys, orders, PrintStream(out)).answer(names.toList(), check)
        return good to out.toString()
    }

    private fun taken(question: Question): Path = Files.createTempDirectory(t, "taken").resolve("answer").also { Handover(place).take(question, it) }
    private fun holds(key: Key, said: ByteArray, fill: Signature.() -> Unit) = Signature.getInstance("SHA256withRSA").run { initVerify(key.certificate.x509.publicKey); fill(); verify(said) }

    @Test fun `the small files of a release are signed by the key that the question names`() {
        val files = arrayOf("SHA256SUMS" to "a kit\n", "channel/update-x50-beta.json" to """{"version": "$V", "version_code": 1001005}""")
        val question = ask(QuestionKind.SUMS, one, *files)
        val stable = ask(QuestionKind.STABLE, two, "channel/update-x50.json" to """{"version": "$V"}""")
        assertThat(answer(check = true)).isEqualTo(true to """
            ASKED    ${stable.name}: stable g0111 $V, 1 file
            ASKED    ${question.name}: sums g0111 $V, 2 files
            CHECKED  ${stable.name}
            CHECKED  ${question.name}
            SIGN_JOBS_OK checked=2 refused=0
        """.trimIndent() + "\n")
        assertThat(place.names().filter { "answer" in it }).isEmpty()

        assertThat(answer(question.name).second).contains("SIGN_JOBS_OK signed=1 refused=0")
        assertThat(Handover(place).answered(stable)).isFalse()
        val answer = taken(question)
        for ((name, text) in files) for ((key, good) in listOf(one to true, two to false)) assertWithMessage(name).that(holds(key, Files.readAllBytes(answer.resolve(name))) { update(text.encodeToByteArray()) }).isEqualTo(good)
        assertWithMessage("an answer is not made twice").that(answer().second).contains("signed=1 refused=0")
        assertThat(answer().second).contains("signed=0 refused=0")
    }

    @Test fun `a digest is signed as the one of a file`() {
        val question = ask(QuestionKind.DIGESTS, two, "payload.hash" to "", "metadata.hash" to "").let {
            val source = Files.createTempDirectory(t, "source")
            for (name in it.files.keys) Files.write(source.resolve(name), MessageDigest.getInstance("SHA-256").digest(name.encodeToByteArray()))
            Handover(place).ask(QuestionKind.DIGESTS, "g0111", V, two.certificate.sha256, source, it.files.keys)
        }
        assertThat(answer(question.name).first).isTrue()
        val answer = taken(question)
        for (name in question.files.keys) Files.readAllBytes(answer.resolve(name)).let { said ->
            assertThat(said).hasLength(512)
            assertWithMessage(name).that(holds(two, said) { update(name.encodeToByteArray()) }).isTrue()
        }
    }

    @Test fun `a wrong question is refused and stops no other one`() {
        val good = ask(QuestionKind.CATALOGUE, lists, "catalog.json" to """{"serial": 7}""", "catalog-v3.json" to """{"serial": 7}""", version = "7", model = "live")
        val wrong = mapOf(
            ask(QuestionKind.SUMS, packages, "SHA256SUMS" to "x") to "has the certificate",
            ask(QuestionKind.SUMS, lists, "SHA256SUMS" to "x") to "has the certificate",
            ask(QuestionKind.CATALOGUE, one, "catalog.json" to """{"serial": 7}""", version = "7") to "has the certificate",
            ask(QuestionKind.SUMS, one, "SHA256SUMS" to "x", "notes.md" to "x") to "notes.md does not belong",
            ask(QuestionKind.STABLE, one, "SHA256SUMS" to "x") to "SHA256SUMS does not belong",
            ask(QuestionKind.DIGESTS, one, "payload.hash" to "x".repeat(32), "metadata.hash" to "x") to "not two of 32 bytes",
            ask(QuestionKind.DIGESTS, one, "payload.hash" to "x".repeat(32)) to "not two of 32 bytes",
            ask(QuestionKind.STABLE, one, "channel/update-x50-nogms.json" to """{"version": "1.0.10-beta4"}""") to "is of the version 1.0.10-beta4",
            ask(QuestionKind.STABLE, one, "channel/update-x50-nogms.json" to "[]") to "says no version",
            ask(QuestionKind.FILES, null, "objects/${"a".repeat(64)}" to "x", "g0100/order.tsv" to "x") to "there is not the one order of g0111",
            ask(QuestionKind.FILES, null, "objects/x" to "x", "g0111/order.tsv" to "x") to "objects/x does not belong",
            ask(QuestionKind.SUMS, one, "SHA256SUMS" to "changed").also { Lab.write(place.resolve(it.name).resolve("ask/SHA256SUMS"), "CHANGED") } to "is not the file of its table",
            ask(QuestionKind.SUMS, one, "SHA256SUMS" to "more").also { Lab.write(place.resolve(it.name).resolve("ask/more"), "x") } to "has other files than its table")
        val (fine, said) = answer()
        assertThat(fine).isFalse()
        for ((question, words) in wrong) {
            assertThat(said.lines().single { it.startsWith("REFUSED") && question.name in it }).contains(words)
            assertThat(Files.exists(place.resolve(question.name).resolve("answer"))).isFalse()
        }
        assertThat(said).contains("signed=1 refused=${wrong.size}")
        assertThat(Handover(place).answered(good)).isTrue()
    }

    @Test fun `a key that lies open is not used`() {
        val question = ask(QuestionKind.SUMS, one, "SHA256SUMS" to "x")
        fun refused(words: String) = answer().let { (good, said) -> assertThat(good).isFalse(); assertThat(said).contains(words) }
        Lab.mode(one.pk8, "rw-r-----"); refused("must have the mode 600"); Lab.mode(one.pk8, "rw-------")
        Lab.mode(one.pk8.parent, "rwxr-x---"); refused("its mode must be 700"); Lab.mode(one.pk8.parent, "rwx------")
        Lab.mode(keys, "rwx-----x"); refused("its mode must be 700"); Lab.mode(keys, "rwx------")
        Files.copy(two.pk8, one.pk8, REPLACE_EXISTING); refused("does not belong to")
        assertThat(Handover(place).answered(question)).isFalse()
        Lab.refused("there is no question sums-g0111-nothing") { answer("sums-g0111-nothing") }
    }

    /** Every projector out there checks an update with a key of 4096 bits. */
    @Test fun `a shorter key signs no update`() {
        val short = Lab.lay(keys.resolve("short").also(Lab::closed).resolve("ota"), "ota", Lab.key("short"))
        ask(QuestionKind.SUMS, short, "SHA256SUMS" to "x")
        assertThat(answer().second).contains("SHA256SUMS: the signature has 256 bytes, not 512")
    }

    /** Whoever asked looks for each signed file under the name of the unsigned one, and for the table in the place of the order. */
    @Test fun `the files of an order come back under their names`() {
        val objects = listOf("one", "two").associateBy { FileFact.of(Lab.write(t.resolve(it), it)).sha256 }
        fun ask(model: String) = ask(QuestionKind.FILES, null, *objects.map { (sha256, text) -> "objects/$sha256" to text }.toTypedArray(), "$model/order.tsv" to "the order of $model", model = model)
        fun rows(folder: Path) = objects.keys.flatMap { sha256 -> List(2) { SignOrderRow("system/$sha256-$it.apk", "apk", "platform", sha256, 3, emptyMap()) } }
            .associateWith { row -> Lab.write(folder.resolve("made/${row.sha256}"), "signed ${row.sha256}").let { file -> file.resolveSibling(FileFact.of(file).sha256).also { Files.copy(file, it, REPLACE_EXISTING) } } }
        val question = ask("g0111")
        assertThat(answer(orders = { folder, model, check -> assertThat(folder.names()).isEqualTo(question.files.keys.sorted()); assertThat(model to check).isEqualTo("g0111" to false); rows(t) to "the table" }).first).isTrue()
        val answer = taken(question)
        assertThat(answer.names()).isEqualTo(question.files.keys.sorted())
        assertThat(Files.readString(answer.resolve("g0111/order.tsv"))).isEqualTo("the table")
        for (sha256 in objects.keys) assertThat(Files.readString(answer.resolve("objects/$sha256"))).isEqualTo("signed $sha256")

        val refused = ask("g0100")
        assertThat(answer(orders = { _, _, _ -> throw Refused("another key") }).second).contains("REFUSED  ${refused.name}: another key")
        val other = Lab.write(t.resolve("other/x"), "x").let { file -> Files.move(file, file.resolveSibling(FileFact.of(file).sha256)) }
        assertThat(answer(orders = { _, _, _ -> rows(t).entries.let { all -> all.associate { it.key to if (it === all.last()) other else it.value } } to "the table" }).second).contains("is signed in two ways")
        assertThat(Handover(place).answered(refused)).isFalse()
    }

    private companion object { const val V = "1.0.10-beta5" }
}
