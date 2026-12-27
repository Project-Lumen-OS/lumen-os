// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.image

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.Base64
import kotlin.io.path.appendText
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.createLinkPointingTo
import kotlin.io.path.createParentDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Answer
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse
import org.lumen.shell.say

/**
 * Somebody starts Lumen OS Live from the system of XGIMI, and the picture settings come along (lumen_carry.sh): `save` on the system of XGIMI, `load` and `apply` on Lumen OS. A
 * copy that is torn, or of another model or firmware, changes nothing, and neither does one for a system that has settings already. `choice` is the answer about the
 * statistics that somebody gave before this system started.
 */
class CarryTest {
    @AutoClose private val unit = Projector()
    private val script = Tree.file("vendors/xgimi/image/lumen_carry.sh")
    private val stock = unit.folder("/stock")
    private val live = unit.folder("/live")
    private val copy = unit.file("/metadata/lumen_carry")
    private val misc = unit.file("/misc")

    /** The settings of Android in the system of XGIMI and in Lumen OS. */
    private val settings = mapOf(stock to mutableMapOf<String, String>(), live to mutableMapOf())
    private var system = stock
    private var refuses = false
    private val placed = mutableListOf<String>()

    init {
        unit.properties += mapOf("ro.boot.xgimi.modelname" to "G0111", "ro.vendor.build.fingerprint" to FIRMWARE)
        unit.folder("/metadata")
        unit.folder("/proc")
        unit.program("settings") { args ->
            val all = settings.getValue(system)
            val key = "${args[1]}.${args[2]}"
            if (args[0] == "get") say(all[key] ?: "null") else if (refuses) refuse() else done.also { all[key] = args[3] }
        }
        unit.program("chown") { (owner, file) -> placed += "$owner ${Path.of(file).fileName}"; done }
        database("picture rows")
    }

    private fun database(text: String, log: String? = "the last changes") {
        stock.resolve(DB).writeText("SQLite format 3\u0000$text")
        stock.resolve(LOG).run { if (log != null) writeText(log) else toFile().delete() }
    }

    private fun run(on: Path, word: String): String {
        system = on
        return unit.run(script, word, with = mapOf("LC_DATA" to "$on", "LC_METADATA" to "${unit.root}/metadata", "LC_PROC" to "${unit.root}/proc", "LC_MISC" to "$misc")).lines.last().removePrefix("result ")
    }

    private fun save() = run(stock, "save")
    private fun load() = run(live, "load")
    private fun apply() = run(live, "apply")
    private val conf get() = copy.resolve("carry.conf")
    private fun edit(change: (String) -> String) = conf.writeText(change(conf.readText()))
    private fun mode(file: Path) = PosixFilePermissions.toString(Files.getPosixFilePermissions(file))
    private fun sha(file: Path) = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(file.readBytes()))
    private fun names(folder: Path) = folder.toFile().list()!!.sorted()

    /** The last script said this about the picture settings, for a report of the user. */
    private val told get() = unit.properties["sys.lumen.carry"]
    private val firstTold get() = unit.properties["sys.lumen.carry_first"]

    // ---- save

    @Test fun theDatabaseItsLogAndTheNamesOfTheModesAreCopied() {
        stock.resolve("$DB-shm").writeText("x")
        settings.getValue(stock)[NAMES] = MODES
        assertThat(save()).startsWith("saved $DB:")
        assertThat(names(copy)).containsExactly("carry.conf", DB, LOG)
        for (file in listOf(DB, LOG)) assertThat(copy.resolve(file).readBytes()).isEqualTo(stock.resolve(file).readBytes())
        assertThat(conf.readText().trimEnd().lines()).containsExactly("format=1", "model=G0111", "vendor=$FIRMWARE", "file=$DB ${sha(stock.resolve(DB))} ${Files.size(stock.resolve(DB))}",
            "file=$LOG ${sha(stock.resolve(LOG))} ${Files.size(stock.resolve(LOG))}", "set=system:customize_data_key ${base64(MODES)}").inOrder()
        assertThat(mode(copy)).isEqualTo("rwx------")
        // nothing of the system of XGIMI has changed
        assertThat(names(stock)).containsExactly(DB, "$DB-shm", LOG)
        assertThat(unit.calls("setprop") + unit.calls("chown") + unit.calls("settings").filter { !it.startsWith("get") }).isEmpty()
        assertThat(names(unit.file("/metadata"))).containsExactly("lumen_carry")

        // the next copy takes the place of the whole old one
        copy.resolve("stale").writeText("old")
        database("picture rows", log = null)
        settings.getValue(stock).clear()
        save()
        assertThat(names(copy)).containsExactly("carry.conf", DB)
        assertThat(conf.readText()).doesNotContain("set=")
    }

    private fun savesNothing(why: String) {
        assertThat(save()).isEqualTo("none $why")
        assertThat(names(unit.file("/metadata"))).isEmpty()
    }

    @Test fun whatIsNoDatabaseOfThePictureIsNotCopied() {
        stock.resolve(DB).writeText("not a database at all")
        savesNothing("not_sqlite")
        stock.resolve(DB).writeText("SQLite format 3\u0000" + "x".repeat(17 shl 20))
        savesNothing("too_big $DB")
        stock.resolve(DB).deleteExisting()
        savesNothing("no_database")
    }

    @Test fun aSystemThatDoesNotSayWhatItIsGivesNoCopy() {
        unit.properties.remove("ro.boot.xgimi.modelname")
        savesNothing("no_model")
        unit.properties["ro.xgimi.modelname"] = "G0130"   // the older name of the property
        assertThat(save()).startsWith("saved ")
        assertThat(conf.readText()).contains("model=G0130\n")
        copy.toFile().deleteRecursively()
        unit.properties.remove("ro.vendor.build.fingerprint")
        savesNothing("no_vendor_build")
    }

    @Test fun aDatabaseThatTheVendorWritesMeanwhileIsNotCopied() {
        unit.program("cp") { (from, to) -> Path.of(from).copyTo(Path.of(to), overwrite = true); Path.of(from).appendText("y"); done }
        savesNothing("busy")
    }

    @Test fun withoutTheProgramForTheSettingsTheDatabaseStillGoes() {
        // a folder with links to the programs that it needs, and `settings` is not among them
        val few = unit.beside.resolve("few").createDirectories()
        for (name in listOf("sed", "awk", "head", "ls", "cp", "mv", "rm", "mkdir", "chmod", "cat", "tr", "sha256sum", "readlink", "grep", "printf")) few.resolve(name).createSymbolicLinkPointingTo(Projector.real(name))
        for (name in listOf("getprop", "sleep", "sync")) few.resolve(name).createSymbolicLinkPointingTo(unit.standIn(name))
        few.resolve("bash").createSymbolicLinkPointingTo(Projector.real("bash"))
        val said = unit.run(script, "save", with = mapOf("PATH" to "$few", "LC_DATA" to "$stock", "LC_METADATA" to "${unit.root}/metadata", "LC_PROC" to "${unit.root}/proc"))
        assertThat(said.lines.last()).startsWith("result saved ")
        assertThat(conf.readText()).doesNotContain("set=")
    }

    // ---- load and apply

    @Test fun theFirstStartTakesThemOver() {
        settings.getValue(stock)[NAMES] = MODES
        save()
        assertThat(load()).isEqualTo("imported G0111")
        for (file in listOf(DB, LOG)) {
            assertThat(live.resolve(file).readBytes()).isEqualTo(stock.resolve(file).readBytes())
            assertThat(mode(live.resolve(file))).isEqualTo("rw-------")
        }
        assertThat(placed).containsExactly("root:system .lumen_carry.$LOG", "root:system .lumen_carry.$DB").inOrder()   // the database is never there without its log
        assertThat(unit.calls("restorecon")).containsExactly("$live/$LOG", "$live/$DB")
        assertThat(names(live)).containsExactly("lumen_carry", DB, LOG)
        assertThat(copy.exists()).isFalse()
        assertThat(told to firstTold).isEqualTo("imported" to "imported G0111")
        assertThat(apply()).isEqualTo("applied 1")
        assertThat(settings.getValue(live)[NAMES]).isEqualTo(MODES)
        assertThat(apply()).isEqualTo("none no_settings")

        // each later start says it again, so a report of any day shows it
        unit.properties.remove("sys.lumen.carry_first")
        assertThat(load()).isEqualTo("none no_copy")
        assertThat(told to firstTold).isEqualTo("none" to "imported G0111")

        // and a newer copy does not take the place of what the user has set here since
        val here = live.resolve(DB).readText()
        database("changed on the system of XGIMI")
        save()
        assertThat(load()).isEqualTo("kept own_database")
        assertThat(live.resolve(DB).readText()).isEqualTo(here)
        assertThat(copy.exists()).isFalse()
    }

    @Test fun withoutACopyThereIsNothingToTell() {
        assertThat(load()).isEqualTo("none no_copy")
        assertThat(told).isEqualTo("none")
        assertThat(firstTold).isNull()
        copy.createDirectories()   // an empty folder is none
        assertThat(load()).isEqualTo("none no_copy")
        assertThat(copy.exists()).isFalse()
    }

    @Test fun aDatabaseWithoutALogAndWithoutNamesGoesAlone() {
        database("x", log = null)
        save()
        assertThat(load()).isEqualTo("imported G0111")
        assertThat(names(live)).containsExactly("lumen_carry", DB)
        assertThat(live.resolve("lumen_carry/settings.pending").exists()).isFalse()
    }

    @Test fun theLogAloneOfASystemIsItsOwnDatabaseToo() {
        save()
        live.resolve(LOG).writeText("own log")
        assertThat(load()).isEqualTo("kept own_database")
        assertThat(names(live)).containsExactly("lumen_carry", LOG)
        assertThat(live.resolve(LOG).readText()).isEqualTo("own log")
    }

    @Test fun aSettingThatTheUserHasHereStays() {
        settings.getValue(stock)[NAMES] = MODES
        save()
        load()
        settings.getValue(live)[NAMES] = "mine"
        assertThat(apply()).isEqualTo("applied 0")
        assertThat(settings.getValue(live)[NAMES]).isEqualTo("mine")
    }

    @Test fun aNameThatAndroidDoesNotTakeWaitsForTheNextStart() {
        settings.getValue(stock)[NAMES] = MODES
        save()
        load()
        refuses = true
        assertThat(apply()).isEqualTo("applied 0")
        refuses = false
        assertThat(apply()).isEqualTo("applied 1")
        assertThat(settings.getValue(live)[NAMES]).isEqualTo(MODES)
        assertThat(apply()).isEqualTo("none no_settings")
    }

    @Test fun onlyTheNamesOfTheModesAreSetAndOnlyCleanOnes() {
        fun pending(vararg rows: String) = live.resolve("lumen_carry/settings.pending").createParentDirectories().writeText(rows.joinToString("") { "set=$it\n" })
        pending("global:adb_enabled ${base64("1")}", "system:customize_data_key ${base64("[]")}")
        assertThat(apply()).isEqualTo("applied 1")
        assertThat(settings.getValue(live)).containsExactly(NAMES, "[]")
        settings.getValue(live).clear()
        // no decoder sees what is not of its letters: one that is not strict would make something of it
        unit.program("base64") { Answer(out = "[]") }
        pending("system:customize_data_key W10=;;")
        assertThat(apply()).isEqualTo("applied 0")
        assertThat(settings.getValue(live)).isEmpty()
    }

    /** After [change] the copy is not taken, nothing of it is left, and it is gone. */
    private fun skips(why: String, change: () -> Unit) {
        database("picture rows")
        save()
        change()
        assertThat(load()).isEqualTo("skipped $why")
        assertWithMessage(why).that(names(live)).containsExactly("lumen_carry")
        assertThat(copy.exists()).isFalse()
    }

    @Test fun aCopyOfAnotherModelOrFirmwareIsNotTaken() {
        skips("other_model") { unit.properties["ro.boot.xgimi.modelname"] = "G0100" }
        unit.properties["ro.boot.xgimi.modelname"] = "G0111"
        skips("other_vendor_build") { unit.properties["ro.vendor.build.fingerprint"] = FIRMWARE.replace("1.3.38", "1.3.39") }
        skips("format") { edit { it.replace("format=1", "format=2") } }
    }

    @Test fun aCopyThatIsNotWholeIsNotTaken() {
        skips("damaged") { copy.resolve(DB).appendText("z") }
        skips("damaged") { copy.resolve(DB).writeText("SQLite format 3\u0000picture rowz") }   // of the same size
        skips("damaged") { edit { it.replace(Regex("(file=$DB [0-9a-f]+) \\d+"), "$1 99") } }
        skips("damaged") { copy.resolve(LOG).appendText("z") }
        skips("damaged") { copy.resolve(LOG).deleteExisting() }
        skips("unknown_file") { conf.appendText("file=../evil 0 1\n") }
        skips("no_database") { edit { it.replace(Regex("file=$DB .*\n"), "") } }
        skips("not_sqlite") {
            copy.resolve(DB).writeText("NOT A DB AT ALL.")
            edit { it.replace(Regex("file=$DB .*"), "file=$DB ${sha(copy.resolve(DB))} 16") }
        }
    }

    @Test fun aVendorThatIsFasterKeepsItsOwnDatabase() {
        skips("in_use") { unit.folder("/proc/321/fd").resolve("7").createSymbolicLinkPointingTo(live.resolve("$DB-shm")) }
        unit.file("/proc/321").toFile().deleteRecursively()
        unit.program("ln") { args -> if (args.last().endsWith(LOG)) link(args) else refuse() }
        skips("vendor_first") {}
        // it makes its database just before ours would take that place
        unit.program("ln") { args -> if (args.last().endsWith(DB)) Path.of(args.last()).writeText("vendor"); link(args) }
        save()
        assertThat(load()).isEqualTo("skipped vendor_first")
        assertThat(names(live)).containsExactly("lumen_carry", DB)
        assertThat(live.resolve(DB).readText()).isEqualTo("vendor")
    }

    private fun link(args: List<String>) = args.filter { it != "-f" }.let { (from, to) ->
        if ("-f" in args) Path.of(to).toFile().delete()
        if (Path.of(to).exists()) refuse(said = "ln: $to: File exists") else done.also { Path.of(to).createLinkPointingTo(Path.of(from)) }
    }

    // ---- choice

    /** The partition that both systems have, with a block for the answer, [text], between things of others. */
    private fun misc(text: String?) = misc.toFile().run {
        delete()
        RandomAccessFile(this, "rw").use { file ->
            file.setLength(65536)
            for ((at, word) in listOf(0L to "BCB", 32768L to "VAB")) { file.seek(at); file.write(word.toByteArray()) }
            if (text != null) { file.seek(BLOCK); file.write(text.toByteArray()) }
        }
    }

    private fun choice() = run(live, "choice")
    private val left = unit.file("/metadata/lumen_choice")
    private val chosen get() = unit.calls("setprop").filter { it.startsWith("persist.lumen.choice.stats ") }.map { it.last() }

    @Test fun theAnswerFromMiscIsReadOnceAndNothingElseThereIsTouched() {
        for (answer in listOf('0', '1')) {
            unit.forget()
            misc("LUMEN-CHOICE-V1\nstats=$answer\n")
            assertThat(choice()).isEqualTo("chosen $answer")
            assertThat(chosen).containsExactly(answer)
            val bytes = misc.readBytes()
            assertThat(bytes.copyOfRange(BLOCK.toInt(), BLOCK.toInt() + 64)).isEqualTo(ByteArray(64))
            assertThat(bytes.decodeToString(0, 3) + bytes.decodeToString(32768, 32771)).isEqualTo("BCBVAB")
            assertThat(choice()).isEqualTo("none")
            assertThat(chosen).hasSize(1)
        }
    }

    @Test fun anInstalledSystemAsksMiscFirstAndThenTheFile() {
        misc("LUMEN-CHOICE-V1\nstats=0\n")
        left.writeText("LUMEN-CHOICE-V1\nstats=1\n")
        assertThat(choice()).isEqualTo("chosen 0")
        assertThat(left.exists()).isFalse()
        misc(null)
        left.writeText("LUMEN-CHOICE-V1\nstats=1\n")
        assertThat(choice()).isEqualTo("chosen 1")
        assertThat(left.exists()).isFalse()
        assertThat(chosen).containsExactly('0', '1').inOrder()
    }

    @Test fun lumenOsLiveAsksOnlyTheFile() {
        unit.properties["ro.gsid.image_running"] = "1"
        misc("LUMEN-CHOICE-V1\nstats=1\n")
        val before = misc.readBytes()
        for (answer in listOf('0', '1')) {
            left.writeText("LUMEN-CHOICE-V1\nstats=$answer\n")
            assertThat(choice()).isEqualTo("chosen $answer")
            assertThat(left.exists()).isFalse()
        }
        assertThat(choice()).isEqualTo("none")
        assertThat(chosen).containsExactly('0', '1').inOrder()
        assertThat(misc.readBytes()).isEqualTo(before)
    }

    @Test fun whatIsNoAnswerIsNone() {
        for (text in listOf("LUMEN-CHOICE-V1\nstats=2\n", "LUMEN-CHOICE-V1\nstats=0\nx")) {
            misc(text)
            val before = misc.readBytes()
            assertThat(choice()).isEqualTo("none")
            assertThat(misc.readBytes()).isEqualTo(before)   // it may be somebody else's
        }
        misc(null)
        left.writeText("LUMEN-CHOICE-V2\nstats=0\n")
        assertThat(choice()).isEqualTo("none")
        assertThat(left.exists()).isFalse()
        misc.deleteExisting()
        assertThat(choice()).isEqualTo("none")
        assertThat(chosen).isEmpty()
    }

    @Test fun initAsksBeforeAnyAppAndSetsTheNamesBehindTheStart() {
        val rc = Rc(Tree.text("vendors/xgimi/image/lumen_carry.rc"))
        val run = "/system/bin/sh /system/etc/lumen/lumen_carry.sh"
        assertThat(rc.at("post-fs-data")).containsExactly("exec u:r:su:s0 root root -- $run choice", "exec u:r:su:s0 root root -- $run load").inOrder()
        assertThat(rc.actions.single { it.properties == mapOf("sys.boot_completed" to "1") }.commands).containsExactly("exec_background u:r:su:s0 root root -- $run apply")
        for (word in listOf("", "wipe")) assertThat(unit.run(script, word).exit).isEqualTo(2)
    }

    private companion object {
        const val DB = "xgimidisp.db"
        const val LOG = "$DB-wal"
        const val NAMES = "system.customize_data_key"
        const val MODES = "[{\"id\":101,\"name\":\"Мой фильм \\\"ночь\\\" ; \$HOME `x`\"}]"
        const val FIRMWARE = "XGIMI/horse_popular/horse_popular:14/UP1A/1.3.38:user/release-keys"
        const val BLOCK = 49152L

        fun base64(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray())
    }
}
