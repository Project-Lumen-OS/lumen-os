// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.number
import org.lumen.imageplan.readJsonObject
import org.lumen.release.Certificate
import org.lumen.release.Waits
import org.lumen.release.publish.HubFailed
import org.lumen.release.publish.Neutral
import org.lumen.release.publish.PlayedGitHub
import org.lumen.release.refusal

/** The key of the lists is here the one that Android itself publishes for tests. */
class LiveListsTest {
    @TempDir lateinit var place: Path
    private val folder get() = place.resolve("one")
    private val played = PlayedGitHub()
    private val all = Recorded().make()
    /** What the releases say now. */
    private var rows = all.rows.take(3)
    private var answers = true
    private var opened = emptyMap<String, List<String>>()
    private var gone = emptyList<String>()
    private val asked = mutableListOf<Long>()
    private val said = mutableListOf<String>()
    private val names = listOf("catalog-v3.json", "catalog-v2.json", "catalog.json")
    private fun sign(bytes: ByteArray): ByteArray = Neutral.signature(bytes)

    @AfterEach fun close() = played.close()
    @BeforeEach fun out() {
        val index = played.release("index", beta = false)
        for (list in LiveList.entries) Catalogue(100, rows, all.makers).text(list).encodeToByteArray().let { index.files += mapOf(list.file to it, "${list.file}.sig" to sign(it)) }
    }

    private fun run(now: Long = 1000, really: Boolean = true, press: String = "one"): Boolean = LiveLists(place, press, played.hub(), Certificate(Neutral.certificate), { folder, serial, files ->
        assertThat(files).isEqualTo(names)
        asked += serial
        if (!answers) throw Waits("the signature")
        for (name in files) Files.write(folder.resolve("$name.sig"), sign(Files.readAllBytes(folder.resolve(name))))
    }, said::add).run(now, really, opened, gone) { serial -> Catalogue(serial, rows, all.makers) }

    private fun serials() = names.map { readJsonObject(played.of("index").files.getValue(it)).number("serial") }
    private fun uploads() = played.changes.filter { it.startsWith("upload ") }.map { it.removePrefix("upload index/") }

    @Test fun `lists that say nothing new are neither signed nor written`() {
        assertThat(run()).isFalse()
        assertThat(asked).isEmpty()
        assertThat(played.changes).isEmpty()
    }

    @Test fun `new lists go up once somebody really wants it, the newest app first and each behind its signature`() {
        rows = all.rows
        assertThat(run(really = false)).isTrue()
        assertThat(played.changes).isEmpty()
        assertThat(said).contains("catalog-v3.json: G0130: is new, beta 1.0.10-beta16, starts on v6.16.24 v6.17.12, can be installed for good on v6.16.24 v6.17.12")
        assertThat(run()).isTrue()
        assertThat(uploads()).isEqualTo(names.flatMap { listOf("$it.sig", it) })
        assertThat(serials()).isEqualTo(listOf(1000L, 1000L, 1000L))
        assertThat(run(2000)).isFalse()
    }

    /** 29 December 2026: a new rule of the list took both MIRA and the AURA 3 Max out of it, and only the eye of a person saw that in the dry run. */
    @Test fun `what is open and can be started today does not leave the lists by itself`() {
        val row = rows.first()
        val stocks = row.builds.flatMap { it.stocks }.distinct()
        opened = mapOf(row.code to stocks)
        rows = rows.drop(1)
        assertThat(refusal { run() }).contains("${row.code} ${stocks.joinToString(" ")}. Nothing was signed or written")
        assertThat(asked).isEmpty()
        assertThat(played.changes).isEmpty()
        gone = listOf(row.code)
        assertThat(run(really = false)).isTrue()
        gone = emptyList()
        // The owner has closed it: that is a decision, and nobody has to say it twice.
        opened = emptyMap()
        assertThat(run()).isTrue()
        assertThat(said).contains("catalog-v3.json: ${row.code}: is gone")
    }

    @Test fun `a serial never goes back`() {
        rows = all.rows
        run(5)
        assertThat(serials()).isEqualTo(listOf(101L, 101L, 101L))
    }

    @Test fun `a signature is asked for once, until the releases say something else`() {
        rows = all.rows.take(4)
        answers = false
        for (now in listOf(1000L, 2000L)) assertThrows<Waits> { run(now) }
        rows = all.rows
        assertThrows<Waits> { run(3000) }
        answers = true
        run(4000)
        assertThat(asked).containsExactly(1000L, 1000L, 3000L, 3000L).inOrder()
        assertThat(serials()).isEqualTo(listOf(3000L, 3000L, 3000L))
    }

    /** 1 January 2027: two presses for other models waited at the same time, each wrote its lists over those of the other one, and both ran out of their rounds. */
    @Test fun `two presses that wait at the same time both get what they have asked for`() {
        val (mine, yours) = listOf(all.rows.take(4), all.rows.take(3) + all.rows.drop(4))
        answers = false
        for (round in 1L..2L) { rows = mine; assertThrows<Waits> { run(1000 + round) }; rows = yours; assertThrows<Waits> { run(2000 + round, press = "two") } }
        assertThat(asked).containsExactly(1001L, 2001L, 1001L, 2001L).inOrder()
        answers = true
        rows = mine
        assertThat(run(1003)).isTrue()
        assertThat(serials()).isEqualTo(listOf(1001L, 1001L, 1001L))
        // What the first one has brought is in the lists of the second one too, and for that it asks once more.
        rows = all.rows
        assertThat(run(2003, press = "two")).isTrue()
        assertThat(serials()).isEqualTo(listOf(2003L, 2003L, 2003L))
    }

    @Test fun `a run that broke off goes on where it was`() {
        for (broken in listOf("catalog-v2.json.sig", "catalog-v2.json")) {
            played.of("index").files.clear().also { played.releases.clear() }
            rows = all.rows.take(3)
            out()
            folder.toFile().listFiles().orEmpty().forEach { it.delete() }
            rows = all.rows
            played.fault = { if (it.startsWith("POST uploads") && played.changes.last() == "remove index/$broken") 500 else null }
            assertThrows<HubFailed> { run() }
            played.fault = { null }
            // An upload that failed has left the place empty. Somebody puts the file back that everybody had.
            if (broken !in played.of("index").files) played.of("index").files[broken] = Files.readAllBytes(folder.resolve(broken))
            played.changes.clear()
            // Nor does one of another press take the lists that are half out for those of somebody else.
            assertThrows<Waits> { answers = false; run(1500, press = "two") }
            answers = true
            assertThat(run(2000)).isTrue()
            assertThat(serials()).isEqualTo(listOf(1000L, 1000L, 1000L))
        }
    }

    @Test fun `it stops if a list that is out is not ours or somebody changes one meanwhile`() {
        rows = all.rows
        val files = played.of("index").files
        val good = files.getValue("catalog-v2.json.sig")
        files["catalog-v2.json.sig"] = "of somebody else".encodeToByteArray()
        assertThat(refusal { run() }).isEqualTo("the live catalog-v2.json has no right signature")
        files -= "catalog-v2.json.sig"
        assertThat(refusal { run() }).isEqualTo("index/catalog-v2.json.sig is not out")
        files["catalog-v2.json.sig"] = good
        played.meanwhile = { if (it == "upload index/catalog-v3.json") files["catalog-v2.json"] = "another".encodeToByteArray() }
        assertThat(refusal { run() }).isEqualTo("somebody has changed catalog-v2.json meanwhile, start again")
        assertThat(uploads()).isEqualTo(listOf("catalog-v3.json.sig", "catalog-v3.json"))
    }
}
