// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.image

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree

/** The first start of a new image on a projector that saved its settings under the names of an older one: lumen_migrate.sh with the table lumen_legacy_names.tsv. */
class MigrateTest {
    private class Name(val kind: String, val old: String, val new: String)

    @AutoClose private val unit = Projector()
    private val table = Tree.text("platform/image/lumen_legacy_names.tsv")
    private val names = table.lines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }.filter { it[3] == "migrate" }.map { Name(it[0], it[1], it[2]) }
    private val settings = names.filter { it.kind == "prop" }
    private val folders = names.filter { it.kind == "path" && it.old.matches(Regex("/(data|metadata)/.*")) }
    private val markers = names.filter { it.kind == "marker" }

    init {
        unit.properties["ro.lumen.build_id"] = "b1"
        for (folder in listOf("/data/system", "/data/misc", "/metadata")) unit.folder(folder)
        unit.write(TABLE, table)
    }

    private fun start() = assertThat(unit.run(Tree.file("platform/image/lumen_migrate.sh"), with = mapOf("LUMEN_ROOT" to "${unit.root}")).said).isEmpty()

    @Test fun eachSettingGoesToItsNewNameAndTheOldOneIsEmpty() {
        assertThat(settings.size).isAtLeast(10)
        settings.forEachIndexed { at, name -> unit.properties[name.old] = "v$at" }
        // the image has a value of its own for this one, and that of the user wins
        val first = settings.first { it.new.endsWith(".firstrun") }
        unit.properties += mapOf(first.old to "0", first.new to "1")
        start()
        settings.forEachIndexed { at, name ->
            assertWithMessage(name.new).that(unit.properties[name.new]).isEqualTo(if (name === first) "0" else "v$at")
            assertWithMessage(name.old).that(unit.properties[name.old]).isEmpty()
        }
        assertThat(unit.properties["persist.lumen.migrated"]).isEqualTo("b1")
    }

    @Test fun eachFolderMovesAndOneThatIsThereAlreadyGetsWhatItLacks() {
        assertThat(folders).isNotEmpty()
        for (name in folders) unit.write("${name.old}/count", "state of ${name.old}")
        unit.write("/system/etc/init/lumen_diag.rc", "")   // an image with the log of the start keeps it
        val met = folders.first()
        unit.write("${met.new}/count", "new")
        unit.write("${met.old}/off", "off")
        start()
        for (name in folders) {
            assertWithMessage(name.old).that(unit.has(name.old)).isFalse()
            assertWithMessage(name.new).that(unit.read("${name.new}/count")).isEqualTo(if (name === met) "new" else "state of ${name.old}")
        }
        assertThat(unit.read("${met.new}/off")).isEqualTo("off")
    }

    /** An older image still needs them after somebody goes back to it. */
    @Test fun theMarkersOfAResetStay() {
        assertThat(markers.size).isAtLeast(2)
        for (name in markers) unit.folder(name.old)
        start()
        for (name in markers) {
            assertWithMessage(name.old).that(unit.has(name.old)).isTrue()
            assertWithMessage(name.new).that(unit.has(name.new)).isFalse()
        }
    }

    @Test fun whatTheImageHasNoMoreLeavesNoFolderBehind() {
        for (folder in listOf("/metadata/z9x_uires", "/metadata/lumen_uires", "/metadata/lumen_rescue", "/data/misc/z9x_diag", "/data/misc/other")) unit.folder(folder)
        start()
        assertThat(unit.file("/data/misc").toFile().list()).asList().containsExactly("other")
        assertThat(unit.file("/metadata").toFile().list()).asList().containsExactly("lumen_rescue")
    }

    @Test fun itRunsOnceForEachImage() {
        val name = settings.first()
        unit.properties[name.old] = "1"
        start()
        assertThat(unit.properties[name.new]).isEqualTo("1")
        // somebody went back to the older image, which wrote its name again, and starts the same new one
        unit.properties[name.old] = "2"
        unit.forget()
        start()
        assertThat(unit.properties[name.new]).isEqualTo("1")
        assertThat(unit.calls("setprop")).isEmpty()
        unit.properties["ro.lumen.build_id"] = "b2"
        start()
        assertThat(unit.properties[name.new]).isEqualTo("2")
        assertThat(unit.properties[name.old]).isEmpty()
    }

    @Test fun withoutTheTableNothingHappens() {
        unit.file(TABLE).toFile().delete()
        start()
        assertThat(unit.properties["persist.lumen.migrated"]).isNull()
    }

    /** Init alone reads that file. Without the line through the old marker, the first update from an older image resets the settings of the user a second time. */
    @Test fun theFirstStartMakesTheNewMarkerThroughTheOldOne() {
        val made = Rc(Tree.text("devices/g0082/image/first_boot.rc")).actions.flatMap { it.commands }.map { it.substringBefore(" #").trim() }
        for (name in markers) assertThat(made.map { it.split(' ').take(5).joinToString(" ") }).contains("mkdir ${name.old}/../${name.new.substringAfterLast('/')} 0700 system system")
    }

    private companion object {
        const val TABLE = "/system/etc/lumen/legacy_names.tsv"
    }
}
