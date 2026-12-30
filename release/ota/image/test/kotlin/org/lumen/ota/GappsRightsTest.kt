// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ota

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.lumen.shell.Answer
import org.lumen.shell.Init
import org.lumen.shell.Projector
import org.lumen.shell.Rc
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse
import org.lumen.shell.say

/**
 * What a start leaves to be put right for the apps of Google (`lumen_gapps_rights.sh`, behind the start): permissions that Android gives only once for a build, and apps that cannot run
 * without the add-on. PackageManager is played here, with the words of Android 14.
 */
class GappsRightsTest {
    private class App(val system: Boolean, vararg val asks: String, val component: String? = null) {
        var on = true
        /** The file of the first version, for an app of the image or of an add-on. */
        var file = ""
        /** What somebody has decided: "granted=true", or the flags of a no. */
        val said = mutableMapOf<String, String>()
        val given get() = said.filterValues { it.startsWith("granted=true") }.keys.map { it.substringAfterLast('.') }
    }

    @AutoClose private val unit = Projector()
    private val apps = linkedMapOf<String, App>()

    init {
        unit.program("cmd") { words -> check(words[0] == "package"); manager(words[1], words.drop(2)) }
        unit.program("dumpsys") { (service, app) -> check(service == "package"); say(dump(app)) }
        unit.write("$ADDED/default-atv-permissions.xml", LISTS)
        googleComes()
    }

    private fun manager(what: String, words: List<String>): Answer {
        val app = apps[words.getOrNull(2) ?: words[0]]
        return when (what) {
            "list" -> if ("--factory-only" in words) say(apps.filterValues { it.system }.map { (name, app) -> "package:${app.file}=$name" }.joinToString("\n")) else say(apps.filter { (name, app) -> (words.last() == "0" || words.last() in name) && ("-3" !in words || !app.system) && ("-e" !in words || app.on) && ("-d" !in words || !app.on) }.keys.joinToString("\n") { "package:$it" })
            "grant" -> if (app == null || words[3] !in app.asks) refuse(255, "Package has not requested the permission") else done.also { app.said[words[3]] = "granted=true, flags=[ ]" }
            "disable-user" -> if (app == null) refuse(255) else done.also { app.on = false }
            "default-state" -> if (app == null) refuse(255) else done.also { app.on = true }
            "uninstall" -> if (app == null || app.system) refuse(1, "Failure [DELETE_FAILED_INTERNAL_ERROR]") else say("Success").also { apps -= words[0] }
            else -> error("cmd package $what")
        }
    }

    private fun dump(name: String): String {
        val app = apps[name] ?: return "Unable to find package: $name"
        return buildString {
            app.component?.let { append("Registered ContentProviders:\n  $name/$it:\n    Provider{1f2e3d $name/$it}\n\n") }
            append("Packages:\n  Package [$name] (5c7a1b):\n    appId=10110\n    pkgFlags=[ ${if (app.system) "SYSTEM " else ""}HAS_CODE ]\n    requested permissions:\n      android.permission.INTERNET\n")
            for (asked in app.asks) append("      $asked${if ("LOCATION" in asked) ": restricted=true" else ""}\n")
            append("    install permissions:\n      android.permission.INTERNET: granted=true\n    User 0: ceDataInode=1711 installed=true hidden=false\n      gids=[3003]\n      runtime permissions:\n")
            for (asked in app.asks) append("        $asked: ${app.said[asked] ?: "granted=false, flags=[ USER_SENSITIVE_WHEN_GRANTED|USER_SENSITIVE_WHEN_DENIED]"}\n")
        }
    }

    /** The add-on is mounted, and PackageManager sees its apps for the first time. */
    private fun googleComes() {
        apps.clear()
        apps[REMOTE] = App(true, ADVERTISE, CONNECT, SCAN)
        apps[CAST] = App(true, LOCATION, CONNECT)   // a newer one, which does not ask for everything on the list
        apps[SERVICES] = App(true, component = PROVIDER)
        apps[STORE] = App(true, CONNECT)   // it stands only in a remark of the list
    }

    /** A start without the add-on: what the user has updated goes on as an ordinary app. */
    private fun googleGoes(vararg updated: String = arrayOf(REMOTE, SERVICES, STORE)) {
        apps.clear()
        for (name in updated) apps[name] = App(false, CONNECT, component = PROVIDER.takeIf { name == SERVICES })
    }

    /** The start of a projector is complete. What the script says that it has done. */
    private fun started(signal: String = "mounted:6", build: String = BUILD, place: String = ""): String {
        unit.forget()
        unit.properties.clear()
        unit.properties += mapOf("sys.lumen.gapps" to signal, "ro.lumen.build_id" to build, "ro.lumen.gapps.place" to place)
        Init(listOf(Rc(Tree.text("$IMAGE/lumen_gapps_addon.rc"))), unit.properties) { service ->
            assertThat(service.command).isEqualTo("/system/bin/sh /system/etc/lumen/lumen_gapps_rights.sh")
            val ended = unit.run(Tree.file("$IMAGE/lumen_gapps_rights.sh"), with = mapOf("Z9X_ROOT" to "${unit.root}"))
            assertThat(ended.said to ended.exit).isEqualTo("" to 0)
        }.set("sys.boot_completed", "1")
        return unit.properties["sys.lumen.gapps_addon.rights"].orEmpty()
    }

    private val asked get() = unit.calls.filter { it.program == "cmd" || it.program == "dumpsys" }
    private val off get() = apps.filterValues { !it.on }.keys
    private val parked get() = unit.lines(PARKED)

    // ---- with the add-on

    @Test fun whatAndroidHasNotGivenIsGivenOnce() {
        assertThat(started()).isEqualTo("given:5")
        assertThat(apps.getValue(REMOTE).given).containsExactly("BLUETOOTH_ADVERTISE", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN")
        assertThat(apps.getValue(CAST).given).containsExactly("ACCESS_FINE_LOCATION", "BLUETOOTH_CONNECT")
        assertThat(started()).isEqualTo("same")
        assertThat(asked).isEmpty()
        assertThat(started(build = "the next one")).isEqualTo("given:0")
        assertThat(started(build = "the next one")).isEqualTo("same")
    }

    @Test fun whatTheUserOrAPolicyHasDecidedStays() {
        val remote = apps.getValue(REMOTE)
        remote.said += mapOf(ADVERTISE to "granted=false, flags=[ USER_SET|USER_SENSITIVE_WHEN_GRANTED]", SCAN to "granted=false, flags=[ POLICY_FIXED]", CONNECT to "granted=true, flags=[ GRANTED_BY_DEFAULT]")
        apps.getValue(CAST).said += mapOf(LOCATION to "granted=false, flags=[ USER_FIXED]", CONNECT to "granted=false, flags=[ SYSTEM_FIXED]")
        assertThat(started()).isEqualTo("given:0")
        assertThat(remote.given).containsExactly("BLUETOOTH_CONNECT")
        assertThat(unit.calls("cmd")).isEmpty()
    }

    /** The first start with the build had no add-on, or a later one: Android gives nothing when the apps are back. */
    @Test fun afterAStartWithoutItTheyAreAskedAgain() {
        assertThat(started()).isEqualTo("given:5")
        googleGoes(CAST)
        assertThat(started("bad:slow")).isEqualTo("same")
        googleComes()
        assertThat(started()).isEqualTo("given:5")
    }

    @Test fun whatFailsIsTriedAtTheNextStart() {
        unit.program("dumpsys") { refuse() }
        assertThat(started()).isEqualTo("failed")
        unit.program("dumpsys") { (_, app) -> say(dump(app)) }
        assertThat(started()).isEqualTo("given:5")
        unit.program("cmd") { refuse(20, "cmd: Can't find service: package") }
        assertThat(started(build = "the next one")).isEqualTo("given:0")
        googleComes()
        assertThat(started(build = "another one")).isEqualTo("failed")
        assertThat(started(build = "another one")).isEqualTo("failed")
    }

    // ---- an add-on in a folder on the data partition (GappsAddonTest)

    /** The folder with its MANIFEST, and the packages that PackageManager finds in it. */
    private fun folder() {
        unit.file("/mnt/lumen_gapps_addon").toFile().deleteRecursively()
        unit.write("$FOLDER/product/etc/default-permissions/default-atv-permissions.xml", LISTS)
        val files = mapOf(REMOTE to "product/priv-app/AtvRemoteService/AtvRemoteService.apk", SERVICES to "product/priv-app/PrebuiltGmsCorePano/PrebuiltGmsCorePano.apk", STORE to "product/priv-app/Tubesky/Tubesky.apk")
        unit.write("$FOLDER/MANIFEST", "# a list\nzip=ab a.zip\n" + files.values.joinToString("") { "00 1 $it\n" } + "00 1 product/etc/permissions/x.xml\n")
        googleComes()
        for ((name, file) in files) apps.getValue(name).file = "/system/$file"
        apps["org.lumen.home"] = App(true).also { it.file = "/system/priv-app/LumenHome/LumenHome.apk" }
        unit.write("$STATE/count", "2 _b\n")
    }

    @Test fun aFolderIsLikeAPartition() {
        folder()
        assertThat(started(place = "data")).isEqualTo("given:5")
        assertWithMessage("the start is complete").that(unit.has("$STATE/count")).isFalse()
        assertThat(unit.lines("$STATE/apps")).containsExactly(REMOTE, SERVICES, STORE)
        assertThat(started(place = "data")).isEqualTo("same")
        assertThat(asked).isEmpty()
        googleGoes()
        assertThat(started("bad:missing", place = "data")).isEqualTo("parked:2")
        assertThat(unit.has("$FOLDER/MANIFEST")).isTrue()
        folder()
        apps.values.forEach { it.on = false }
        assertThat(started(place = "data")).isEqualTo("given:5")
        assertWithMessage("what the user has switched off himself").that(off).containsExactly(CAST, STORE, "org.lumen.home")
    }

    /** The folder goes, and with it what came out of it and stayed after an update. Everything else stays, also an app of Google that the user has got himself. */
    @Test fun aSwitchOffTakesTheFolderAndItsAppsAway() {
        folder()
        started(place = "data")
        googleGoes()
        for (own in listOf("org.somebody.app", "com.google.android.youtube.tv")) apps[own] = App(false)
        unit.write("$STATE/unwanted", "by the user\n")
        assertThat(started("none", place = "data")).isEqualTo("left")
        assertThat(apps.keys).containsExactly("org.somebody.app", "com.google.android.youtube.tv")
        assertThat(unit.has(FOLDER)).isFalse()
        assertThat(unit.file(STATE).toFile().list()).isEmpty()
        assertThat(started("none", place = "data")).isEqualTo("same")
    }

    @Test fun aSwitchOffThatDoesNotWorkIsTriedAgain() {
        folder()
        started(place = "data")
        googleGoes()
        unit.write("$STATE/unwanted", "by the user\n")
        val manager: (List<String>) -> Answer = { words -> manager(words[1], words.drop(2)) }
        unit.program("cmd") { words -> if (words[1] == "uninstall") refuse(1) else manager(words) }
        assertThat(started("none", place = "data")).isEqualTo("failed")
        assertThat(unit.has("$STATE/unwanted")).isTrue()
        unit.program("cmd") { words -> manager(words) }
        assertThat(started("none", place = "data")).isEqualTo("left")
        assertThat(apps).isEmpty()
        assertThat(unit.has(PARKED)).isFalse()
    }

    /** Nobody knows the names, as when no start with them was ever complete: what cannot run without the add-on is switched off as everywhere. */
    @Test fun aSwitchOffWithoutTheNames() {
        folder()
        googleGoes()
        unit.write("$STATE/unwanted", "by the user\n")
        assertThat(started("none", place = "data")).isEqualTo("parked:2")
        assertThat(unit.has(FOLDER) || unit.has("$STATE/unwanted")).isFalse()
        assertThat(off).containsExactly(REMOTE, SERVICES)
    }

    @Test fun whatAnUnpackingHasLeftGoes() {
        apps.clear()
        for (left in listOf("new", "old")) unit.write("$FOLDER.$left/product/x", "x")
        assertThat(started("none", place = "data")).isEqualTo("same")
        assertThat(unit.has("$FOLDER.new") || unit.has("$FOLDER.old")).isFalse()
    }

    @ParameterizedTest @ValueSource(strings = ["builtin", ""]) fun googleAsAPartOfTheImageIsNotTouched(signal: String) {
        assertThat(started(signal)).isEmpty()
        assertThat(asked).isEmpty()
        assertThat(unit.has("/data")).isFalse()
    }

    // ---- without it

    @ParameterizedTest @ValueSource(strings = ["bad:slow", "bad:mount", "off", "none"]) fun appsThatCannotRunWithoutItAreSwitchedOffUntilItIsBack(signal: String) {
        googleGoes()
        assertThat(started(signal)).isEqualTo("parked:2")
        assertThat(off).containsExactly(SERVICES, REMOTE)
        assertThat(parked).containsExactly(SERVICES, REMOTE)
        assertThat(started(signal)).isEqualTo("same")
        googleComes()
        apps.getValue(SERVICES).on = false
        apps.getValue(REMOTE).on = false
        assertThat(started()).isEqualTo("given:5")
        assertThat(off).isEmpty()
        assertThat(unit.has(PARKED)).isFalse()
    }

    @Test fun withoutAppsOfGoogleNothingHappens() {
        apps.clear()
        assertThat(started("none")).isEqualTo("same")
        assertThat(asked).hasSize(1)
        assertThat(unit.has(PARKED)).isFalse()
    }

    /** It has the package name of the services of Google, and runs as an ordinary app. */
    @Test fun microGIsLeftAlone() {
        apps.clear()
        apps[SERVICES] = App(false, component = "org.microg.gms.phenotype.ConfigurationProvider")
        assertThat(started("none")).isEqualTo("same")
        assertThat(off).isEmpty()
    }

    @Test fun whatTheUserSwitchesOnAgainStaysOn() {
        googleGoes()
        started("none")
        apps.getValue(SERVICES).on = true
        assertThat(started("none")).isEqualTo("same")
        assertThat(off).containsExactly(REMOTE)
        googleComes()
        assertThat(started()).isEqualTo("given:5")
        assertThat(unit.has(PARKED)).isFalse()
    }

    /** The crash of these apps can take system_server with it, before it has written down that they are off. */
    @ParameterizedTest @CsvSource("1, parked:1, 1", "2, parked:1, 1", "3, failed, 0") fun aSystemThatForgetsItIsToldAgain(times: Int, said: String, noted: Int) {
        googleGoes(SERVICES)
        for (time in 0 until times) unit.later(12.0 * time + 5) { apps.getValue(SERVICES).on = true }
        assertThat(started("none")).isEqualTo(said)
        assertThat(parked).hasSize(noted)
        assertThat(off).hasSize(noted)
    }

    @Test fun anAppThatStaysOffIsAskedForAtTheNextStart() {
        googleGoes(SERVICES)
        started("none")
        googleComes()
        apps.getValue(SERVICES).on = false
        unit.program("cmd") { words -> if (words[1] == "default-state") refuse() else manager(words[1], words.drop(2)) }
        assertThat(started()).isEqualTo("failed")
        assertThat(parked).containsExactly(SERVICES)
        unit.program("cmd") { words -> manager(words[1], words.drop(2)) }
        assertThat(started()).isEqualTo("given:5")
        assertThat(off).isEmpty()
    }

    private companion object {
        const val IMAGE = "release/ota/image"
        const val BUILD = "lumen-1.0.1-20261009fnp"
        const val ADDED = "/mnt/lumen_gapps_addon/product/etc/default-permissions"
        const val FOLDER = "/data/lumen/gapps"
        const val STATE = "/data/lumen/gapps_state"
        const val PARKED = "/data/lumen/gapps_parked"
        const val REMOTE = "com.google.android.tv.remote.service"
        const val CAST = "com.google.android.apps.mediashell"
        const val SERVICES = "com.google.android.gms"
        const val STORE = "com.android.vending"
        const val PROVIDER = ".chimera.container.router.SingletonComponentRouterProvider"
        const val ADVERTISE = "android.permission.BLUETOOTH_ADVERTISE"
        const val CONNECT = "android.permission.BLUETOOTH_CONNECT"
        const val SCAN = "android.permission.BLUETOOTH_SCAN"
        const val LOCATION = "android.permission.ACCESS_FINE_LOCATION"
        /** Of the form of Android: a remark over several lines, with a row that does not count, and an app that no projector has. */
        val LISTS = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <!--
                Permissions that are given by default, such as
                <exception package="$STORE"><permission name="$CONNECT" fixed="false" /></exception>
            -->
            <exceptions>

                <exception package="$REMOTE">
                    <permission name="$ADVERTISE" fixed="false" />
                    <permission name="$CONNECT" fixed="false" />
                    <permission name="$SCAN" fixed="false" />
                </exception>

                <exception
                    package="$CAST">
                    <permission name="$LOCATION" fixed="false" />
                    <!-- it does not ask for this one --><permission name="$ADVERTISE" fixed="false" />
                    <permission fixed="false" name="$CONNECT"/>
                </exception>

                <exception package="com.google.android.tv.axel">
                    <permission name="$CONNECT" fixed="false" />
                </exception>
            </exceptions>
        """.trimIndent() + "\n"
    }
}
