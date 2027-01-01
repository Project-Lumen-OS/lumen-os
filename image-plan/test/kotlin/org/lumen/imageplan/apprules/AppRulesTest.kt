// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.apprules

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.appsource.HalClasses
import org.lumen.models.Models
import org.lumen.models.Table

// Two projectors with a vendor HAL and their apps, all made up: m1 and m2 have an AIDL one, m3 a HIDL one. Every case plants one fault into sound sources and wants it named.

private const val AIDL = "src/org/lumen/hal"
private const val HIDL = "src/org/lumen/projector/hal"
private const val OLD = "1111111111111111111111111111111111111111"
private const val NEW = "2222222222222222222222222222222222222222"
private const val MANIFEST = "AndroidManifest.xml"
private const val KEYS = "res/xml/global_keys.xml"
private const val MENU = "assets/lumen_menu/menu.json"

private fun manifest(owner: String, inside: String = "") = "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" package=\"$owner\"><application>$inside</application></manifest>"
private fun java(name: String, body: String) = "package ${name.substringBeforeLast('/').removePrefix("src/").replace('/', '.')};\n$body\n"

private val transport = "$AIDL/AidlTransport.java" to java("$AIDL/X", "public abstract class AidlTransport<C> {\n    // b.transact(c.code(), data) in a note is none\n    boolean deliver(IBinder b, C c) { return b.transact(c.code(), data, reply, 0); }\n}")
private const val CALLS = "src/org/lumen/one/GmpfCall.java"
private val aidl = mapOf(
    transport,
    "$AIDL/GmpfHash.java" to java("$AIDL/X", "final class GmpfHash {\n    public static final String OLD = \"$OLD\";\n    public static final String NEW = \"$NEW\";\n    public static final HashRule RULE = new HashRule(OLD, \"v2.0\", NEW);\n}"),
    "$AIDL/GmpfModels.java" to java("$AIDL/X", "final class GmpfModels {\n    static List<GmpfModel> rows() {\n        return Arrays.asList(\n                new GmpfModel(\"m1\", \"M1\", new HashRule(\"$OLD\", \"v2.0\", \"$NEW\"), \"\"),\n                new GmpfModel(\"m2\", \"M2\", new HashRule(\"$OLD\", \"v2.0\", \"$NEW\"), \"\")\n        );\n    }\n}"),
    "$AIDL/GmpfFirmware.java" to java("$AIDL/X", "enum GmpfFirmware {\n    PAGE(\"zoom.page\", GmpfHash.OLD),\n    LENS(\"\", GmpfHash.NEW);\n}"),
    "src/org/lumen/one/GmpfIface.java" to java("src/org/lumen/one/X", "enum GmpfIface implements AidlTransport.Service {\n    LAMP(\"vendor.hal.ILampManager\"), LENS(\"vendor.hal.ILensManager\");\n}"),
    CALLS to java("src/org/lumen/one/X", "enum GmpfCall implements AidlTransport.Method {\n    VERSION(null, 0x00FFFFFF, \"getInterfaceVersion\", null, null),\n    SET(GmpfIface.LAMP, 5, \"setLamp\", \"1..10\", null),   // the light, not (1, 2)\n    GET(GmpfIface.LAMP, 6, \"getLamp\", null, null),\n" +
        "    PAGE(GmpfIface.LENS, 7, \"openPage\", \"0..1\", GmpfFirmware.PAGE),\n    APPLY(GmpfIface.LENS, 7, \"moveLens\", null, GmpfFirmware.LENS);\n}"),
    "src/org/lumen/one/Gmpf.java" to java("src/org/lumen/one/X", "final class Gmpf extends AidlTransport<GmpfCall> { int get() { return call(GmpfCall.GET, null, Parcel::readInt); } }"),
    "src/org/lumen/one/App.java" to java("src/org/lumen/one/X", "public final class App {}"),
    MANIFEST to manifest("org.lumen.one", "<activity android:name=\".App\"/>"),
)
private const val CODES = "src/org/lumen/projector/hal/HalCodes.java"
private const val CEC = "res/values/lumen_cec.xml"
private val codesOrigin = "vendors/w/hal/two/$CODES"

private const val ALLOWED = "apps/x/calls.tsv"
private const val LIST = "vendors/w/hal/two/calls.tsv"
private const val LAMPS = "vendors/v/hal-tables/one"
private const val LENSES = "vendors/w/hal-tables/two"

private val plain = mapOf(
    "devices/m1/model.toml" to "extends = 'vendors/v/lines/one'\n[device]\nmodels = 'M1'\n", "devices/m2/model.toml" to "extends = 'vendors/v/lines/one'\n[device]\nmodels = 'M2 M2X'\n",
    "devices/m3/model.toml" to "[device]\nmodels = 'M3'\nvendor = 'w'\nhal_tables = '$LENSES'\nhal_firmwares = 'two-v2.0 two-v1.0'\n",
    "vendors/v/lines/one/one.toml" to "[device]\nvendor = 'v'\nhal_tables = '$LAMPS'\nhal_firmwares = 'one-v1.0 one-v2.0'\n[capabilities]\nhdmi_receiver = 'yes'\n",
    "$LAMPS/codes.tsv" to "service\tmethod\tsignature\told\tnew\nLampManager\tgetLamp\tint()\t6\t6\nLampManager\tsetLamp\tint(int)\t5\t5\nLensManager\tmoveLens\tvoid(int)\t-\t7\nLensManager\topenPage\tvoid(boolean)\t7\t8\n",
    "$LAMPS/firmwares.tsv" to "firmware\tinterface\tanswer\tread\none-v1.0\told\t$OLD\tx\none-v2.0\tnew\t$NEW\tx\n",
    "$LAMPS/banned.tsv" to "service\tcode\tmethod\tstate\twhy\nLampManager\t9\tresetLamp\tBANNED\tit resets the unit\nLampManager\t5\tsetLamp\tBANNED\tthe light\nLensManager\t7\tmoveLens\tEXCEPTION\treviewed\n",
    ALLOWED to "# reviewed\nservice\tname\tcode\tmethod\tvalues\tfirmware\tban\twhy\n-\tVERSION\t0x00FFFFFF\tgetInterfaceVersion\tclient\t-\t-\tthe guard\nLampManager\tSET\t5\tsetLamp\t1..10\t-\tthe row of the light\tthe light\n" +
        "LampManager\tGET\t6\tgetLamp\tclient\t-\t-\tthe light\nLensManager\tPAGE\t7\topenPage\t0..1\tPAGE\t-\tthe page\nLensManager\tAPPLY\t7\tmoveLens\tclient\tLENS\t-\tthe lens\n",
    LIST to "service\tname\tmethod\tsignature\tanswer\tvalues\tfirmwares\twhy\nIGmpf\tGMPF_SET_LAMP\tsetLamp\tint\treadBool\t1..10\t-\tx\nIGmpf2\tGMPF2_GET_LENS\tgetLens\t-\treadInt32\tclient\t-\tx\n",
    "$LENSES/codes.tsv" to "service\tmethod\tsignature\tnew\told\nIGmpf\tresetLamp\t-\t4\t4\nIGmpf\tsetLamp\tint\t3\t3\nIGmpf2\tgetLens\t-\t8\t7\nIGmpf2\topenFactoryPage\t-\t9\t-\n",
    "$LENSES/firmwares.tsv" to "firmware\tinterface\tanswer\tread\ntwo-v1.0\told\taaaa\tx\ntwo-v2.0\tnew\tbbbb\tx\n",
    "$LENSES/banned.tsv" to "service\tmethod\tinterfaces\twhy\nIGmpf\tresetLamp\t-\ta reset\nIGmpf2\t*Factory*\tnew\tfactory mode\nIGmpf2\tgetLens\tother\tnot for these projectors\n",
)

/** The class that the generator makes of the list, with these files changed. */
private fun codes(vararg change: Pair<String, String>): String = (plain + change).let { all -> HalClasses.hidl(Table.read(LIST, all.getValue(LIST)), Models(listOf("m3"), all::get)["m3"].hal!!) }
private val hidl = mapOf(
    "$HIDL/HidlCaller.java" to java("$HIDL/X", "abstract class HidlCaller { void call(HidlCode c) { b.transact(c.code, q, r, 0); } }"),
    CODES to codes(),
    MANIFEST to manifest("org.lumen.two"),
)

private class RuleLab(private val scratch: Path) {
    /** What the rules say about these packages and [more]. A [change] is a file of the checkout, or one of a package with its key and a colon before it. */
    fun faults(vararg change: Pair<String, String?>, keys: Set<String> = emptySet(), more: Map<String, Triple<String, String, Map<String, String>>> = emptyMap()): List<String> {
        val packages = mapOf("P1" to Triple("LumenProjector", "m1,m2", aidl), "P3" to Triple("LumenProjector", "m3", hidl), "FW" to Triple("LumenOverlay", "m1,m2,m3", overlay)) + more
        val top = Files.createTempDirectory(scratch, "rules-")
        fun put(root: String, name: String, text: String) = top.resolve(root).resolve(name).let { Files.createDirectories(it.parent); Files.writeString(it, text) }
        for ((name, text) in plain + change.toMap().filterKeys { ':' !in it }) if (text != null) put("checkout", name, text)
        put("sources", "reports/trees.tsv", "tree\tkey\tapp\n" + packages.map { (key, of) -> "t$key\t$key\t${of.first}\n" }.joinToString("") + "tOther\t-\tLumenProjector\n")
        put("sources", "reports/models.tsv", "model\tapp\tkey\n" + packages.flatMap { (key, of) -> of.second.split(',').map { "$it\t${of.first}\t$key\n" } }.joinToString(""))
        for ((key, of) in packages) {
            val files = of.third + change.filter { it.first.startsWith("$key:") }.associate { it.first.substringAfter(':') to it.second }
            for ((name, text) in files) if (text != null) put("sources", "trees/$key/$name", text)
            put("sources", "reports/lists/t$key.tsv", "file\tsize\tsha256\torigin\n" + files.filterValues { it != null }.keys.joinToString("") { "$it\t1\tx\t${origin(it)}\n" })
        }
        return AppRules(top.resolve("checkout"), AppTree.read(top.resolve("sources"), keys), keys.isEmpty()).faults()
    }

    private fun origin(name: String) = when (name) { CODES -> codesOrigin; CEC -> "vendors/xgimi/overlays/framework/$name"; in overlay -> "apps/overlays/framework/$name"; else -> "apps/x/$name" }

    /** With this [change] every one of the [problems] is named, and nothing else. */
    fun named(vararg problems: String, change: List<Pair<String, String?>>, more: Map<String, Triple<String, String, Map<String, String>>> = emptyMap()) = faults(*change.toTypedArray(), more = more).let { found ->
        check(problems.all { problem -> found.any { problem in it } } && found.all { line -> problems.any { it in line } }) { "expected ${problems.asList()}\ngot ${found.joinToString("\n")}" }
    }
    fun named(problem: String, vararg change: Pair<String, String?>) = named(problem, change = change.asList())
}

private val overlay = mapOf(
    "res/values/lumen_power_menu.xml" to "<resources><string-array name=\"config_globalActionsList\"><item>power</item><item>restart</item></string-array></resources>", "res/layout/shutdown_dialog.xml" to "<x/>", "res/values/lumen_shutdown.xml" to "<resources/>",
    MANIFEST to manifest("org.lumen.overlay"),
)
private fun String.with(old: String, new: String) = also { check(old in it) { "no $old" } }.replaceFirst(old, new)
/** A file of the app with an AIDL HAL, or the class with the calls of the one with a HIDL HAL, changed. */
private fun one(name: String, old: String, new: String) = "P1:$name" to aidl.getValue(name).with(old, new)
private fun two(old: String, new: String) = "P3:$CODES" to hidl.getValue(CODES).with(old, new)
private fun table(name: String, old: String, new: String) = name to plain.getValue(name).with(old, new)
private fun app(body: String) = "P1:src/org/lumen/one/App.java" to java("src/org/lumen/one/X", body)

private const val KEY = "<key keyCode=\"KEYCODE_%s\" component=\"%s\"/>"
private const val TV = "com.google.android.tv/.receiver.GlobalKeyReceiver"
private const val OURS = "org.lumen.one/.KeyReceiver"
private const val PAIRING = "<key keyCode=\"KEYCODE_PAIRING\" component=\"com.android.tv.settings/.GlobalKeyReceiver\" dispatchWhenNonInteractive=\"true\"/>"
private val television = listOf("DVR", "GUIDE", "TV").joinToString("") { KEY.format(it, TV) } + KEY.format("TV_INPUT", OURS) + PAIRING
private fun keys(more: String = "", of: String = television) = "FW:$KEYS" to "<global_keys version=\"1\">$of$more</global_keys>"

private const val ONE = "vendors/v/lines/one/one.toml"

class AppRulesTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { RuleLab(scratch.toRealPath()) }

    @Test fun sound(): Unit = lab.run { check(faults().isEmpty()) { faults() } }

    // The number of a call is nothing without the firmware: there it is this call, another one, or none.
    @Test fun numbersOfAnAIDLHAL(): Unit = lab.run {
        named("SET, LampManager 5 setLamp, is dimLamp on one-v1.0", "SET, LampManager 5 setLamp, is dimLamp on one-v2.0", change = listOf(table("$LAMPS/codes.tsv", "setLamp", "dimLamp")))
        named("GET, LampManager 6 getLamp, is no call on one-v2.0", table("$LAMPS/codes.tsv", "\t6\t6", "\t6\t60"))
        named("GET, LampManager 6 getLamp, is not the same in $LAMPS/codes.tsv:2 and $LAMPS/codes.tsv:3, so it may not be sent", table("$LAMPS/codes.tsv", "getLamp\tint()\t6\t6", "getLamp\tint()\t6\t-\nLampManager\tgetLamp\tlong()\t-\t6"))
        named("GET has the code SIX, and that is no number", one(CALLS, "GmpfIface.LAMP, 6", "GmpfIface.LAMP, SIX"))
        named("VERSION, - 5 getInterfaceVersion, has no interface", "is not in $ALLOWED", "the app has no call - 0x00FFFFFF", change = listOf(one(CALLS, "0x00FFFFFF", "5")))
        named("$LAMPS/codes.tsv:5: LensManager 7 of new is moveLens already", table("$LAMPS/codes.tsv", "\t7\t8", "\t7\t7"))
    }

    @Test fun firmwaresOfACall(): Unit = lab.run {
        // 7 opens a page on the old firmware and moves the lens on the new one.
        named("PAGE, LensManager 7 openPage, is moveLens on one-v2.0", "is for every firmware, and $ALLOWED:6 says PAGE", change = listOf(one(CALLS, "GmpfFirmware.PAGE", "null")))
        named("PAGE, LensManager 7 openPage, is moveLens on one-v2.0", one(CALLS, "GmpfFirmware.PAGE", "GmpfFirmware.LENS"), table(ALLOWED, "0..1\tPAGE", "0..1\tLENS"))
        named("PAGE, LensManager 7 openPage, is moveLens on one-v2.0", one("$AIDL/GmpfFirmware.java", "GmpfHash.OLD)", "GmpfHash.OLD, GmpfHash.NEW)"))
        named("names no firmwares of GmpfFirmware: NONE", one(CALLS, "GmpfFirmware.PAGE", "GmpfFirmware.NONE"), table(ALLOWED, "0..1\tPAGE", "0..1\tNONE"))
        // The guard of the app opens for the answers of these firmwares, whether a table of the app says so for each model or its transport names a rule.
        named("the app opens for the answers [$OLD, $NEW], and those of the firmwares of the model are [$OLD]", table(ONE, "one-v1.0 one-v2.0", "one-v1.0"))
        named("m1: the app opens for the answers [$OLD], and those of the firmwares of the model are [$OLD, $NEW]", one("$AIDL/GmpfModels.java", "\"$OLD\", \"v2.0\", \"$NEW\"", "\"$OLD\""))
        val transport = one("src/org/lumen/one/Gmpf.java", "int get()", "Gmpf() { super(GmpfHash.RULE); } int get()")
        check(faults("P1:$AIDL/GmpfModels.java" to null, transport).isEmpty())
        named("the app opens for the answers [], and those of the firmwares of the model are", "P1:$AIDL/GmpfModels.java" to null)
    }

    @Test fun reviewedCalls(): Unit = lab.run {
        named("GET, LampManager 6 getLamp, is not in $ALLOWED, so nobody has allowed it", table(ALLOWED, "LampManager\tGET\t6\tgetLamp\tclient\t-\t-\tthe light\n", ""))
        named("$ALLOWED:8: the app has no call LampManager 9 resetLamp", ALLOWED to plain.getValue(ALLOWED) + "LampManager\tRESET\t9\tresetLamp\tnone\t-\t-\tnobody sends it\n")
        named("PAGE, LensManager 7 openPage, may have the values 0..2, and $ALLOWED:6 allows 0..1", one(CALLS, "\"0..1\"", "\"0..2\""))
        named("GET, LampManager 6 getLamp, may have any values, and $ALLOWED:5 allows 1", table(ALLOWED, "getLamp\tclient", "getLamp\t1"))
        fun values(said: String) = arrayOf(one(CALLS, "\"0..1\"", "\"$said\""), table(ALLOWED, "openPage\t0..1", "openPage\t${if (said == "-") "none" else said}"))
        for (said in listOf("1..0", "1,,2", "x", "f:1..0", "b5:0..1", "s:0", "99999999999", "d:1")) named("\" in \"$said\" is no value of an argument", *values(said))
        for (said in listOf("-", "1|2|5", "-5..5,f:0", "f:-1.5..2;7", "d:-0.02..0.02", "1..9,s:512", "7,b4:0..100,b3:0..100")) check(faults(*values(said)).isEmpty()) { said }
    }

    @Test fun bannedCalls(): Unit = lab.run {
        val banned = "$LAMPS/banned.tsv"
        named("SET, LampManager 5 setLamp, is banned, see $banned:3", table(ALLOWED, "1..10\t-\tthe row of the light", "1..10\t-\t-"))
        // An exception is for the values that stand beside it, and one that nobody needs is a mistake.
        named("SET, LampManager 5 setLamp, is banned, see $banned:3", "$ALLOWED:4: SET lifts a ban, and there is none that needs it, or its values are not written down", change = listOf(one(CALLS, "\"1..10\"", "null"), table(ALLOWED, "1..10", "client")))
        named("$ALLOWED:5: GET lifts a ban, and there is none that needs it", table(ALLOWED, "getLamp\tclient\t-\t-", "getLamp\tclient\t-\tbecause"))
        named("GET, LampManager 6 getLamp, is not reviewed yet, see $banned:5", banned to plain.getValue(banned) + "LampManager\t6\tgetLamp\tREVIEW\tlater\n")
        // By its name too: another firmware may have it at another number.
        named("GET, LampManager 6 getLamp, is banned, see $banned:5", banned to plain.getValue(banned) + "LampManager\t66\tgetLamp\tBANNED\tx\n")
        // The ban of the lens at 7 is not about the page that the old firmware has there.
        named("APPLY, LensManager 7 moveLens, is banned", table(banned, "EXCEPTION", "BANNED"))
        named("nobody has said which calls no app may send: $LAMPS has no banned.tsv", banned to null)
    }

    @Test fun nobodyForgetsAnApp(): Unit = lab.run {
        named("P1 of m1 m2: LumenProjector talks to the vendor HAL, and nothing is known of it: the model names no hal_tables", table(ONE, "hal_tables = '$LAMPS'\n", ""))
        named("$ONE: [device] hal_firmwares has one-v3.0, and $LAMPS knows one-v1.0 one-v2.0", table(ONE, "one-v1.0 one-v2.0", "one-v3.0"))
        named("P1: apps/x/$CALLS has the calls of the app, and there is no list $ALLOWED beside its sources", ALLOWED to null)
        named("P3: it talks to a vendor HAL and has no class HalCodes.java with its calls", "P3:$CODES" to null)
        check(runCatching { faults(keys = setOf("P1", "P9")) }.exceptionOrNull().let { it is RuleRefused && it.message!!.startsWith("no sources of P9 in ") })
    }

    @Test fun aroundTheTransport(): Unit = lab.run {
        named("App.java:2: it sends a transaction itself. Only $AIDL/AidlTransport.java does", app("class App { void x(Remote b) { b.transact(9, a, r, 0); } }"))
        named("App.java:2: it sends a transaction itself", app("class App { Sender s = b::transact; }"))
        for ((word, body) in mapOf("IBinder" to "IBinder b;", "Parcel" to "Parcel p;", "ServiceManager" to "Object o = ServiceManager.getService(n);", "getMethod" to "Object o = c.getMethod(n);", "forName" to "Object o = Class.forName(n);", "invoke" to "Object o = m.invoke(t);"))
            named("App.java:2: $word, which leads around", app("class App { $body }"))
        check(faults(app("/** ServiceManager and b.transact( in a note */ class App { String s = \"IBinder .transact(\"; char c = '\"'; int transaction; }")).isEmpty())
        named("it sends at 2 places, and it has to be one", one("$AIDL/AidlTransport.java", "return b.transact", "b.transact(1, d, r, 0); return b.transact"))
        named("P3: src/org/lumen/x/B.java:2: HwBinder, which leads around $HIDL/HidlCaller.java", "P3:src/org/lumen/x/B.java" to java("src/org/lumen/x/B", "class B { Object o = HwBinder.getService(d, n); Object p = m.invoke(t); }"))
        named("P3: src/org/lumen/x/B.java:2: it sends a transaction itself", "P3:src/org/lumen/x/B.java" to java("src/org/lumen/x/B", "class B { int x = b.transact(1); }"))
        // The clients of the optional parts extend the one of the app and write their own arguments.
        fun part(of: String, body: String) = "P1:src/org/lumen/one/LensGmpf.java" to java("src/org/lumen/one/X", "class LensGmpf extends $of { $body }")
        check(faults(part("Gmpf", "int x(Parcel p) { return call(GmpfCall.GET, null, Parcel::readInt); }")).isEmpty())
        named("LensGmpf.java:2: Parcel, which leads around", part("Object", "Parcel p;"))
        named("LensGmpf.java:2: IBinder, which leads around", part("Gmpf", "IBinder b;"))
        // A part has a folder of its own and imports the client. A class of the same name from somewhere else is not that client.
        fun apart(of: String) = "P1:src/org/lumen/one/lens/LensGmpf.java" to java("src/org/lumen/one/lens/X", "import $of;\nclass LensGmpf extends Gmpf { Parcel p; }")
        check(faults(apart("org.lumen.one.Gmpf")).isEmpty())
        named("LensGmpf.java:3: Parcel, which leads around", apart("org.lumen.two.Gmpf"))
        val plainApp = mapOf("X" to Triple("LumenX", "m1", mapOf(MANIFEST to manifest("org.lumen.x"), "src/org/lumen/x/B.java" to java("src/org/lumen/x/B", "class B { int x = b.transact(1); IBinder b; }"))))
        named("X: src/org/lumen/x/B.java:2: it sends a transaction itself. Only an app with a transport does", change = emptyList(), more = plainApp)
    }

    /** One class may stand between Android's Bluetooth and the vendor's service. It is no door to anything else, and nobody else may do the same. */
    @Test fun aRelayOfAndroid(): Unit = lab.run {
        fun relay(body: String, name: String = "src/org/lumen/rf3d/AidlLink") = "P1:$name.java" to java(name, "class ${name.substringAfterLast('/')} { $body }")
        val stands = "static final String NAME = \"android.hardware.bluetooth.IBluetoothHci/default\", TAG = \"LumenRf3d\", LATE = \"chip: 0.5 s late\"; IBinder v = ServiceManager.checkService(NAME); void a(Parcel p) { v.transact(1, p, p, 0); v.transact(2, p, p, 0); }"
        named(change = listOf(relay(stands)))
        named("AidlLink.java:2: \"vendor.hal.ILampManager/default\", and this class stands before android.hardware.bluetooth.* alone", relay("$stands Object lamp = ServiceManager.getService(\"vendor.hal.ILampManager/default\");"))
        named("AidlLink.java:2: forName, which leads around", relay("$stands Object o = Class.forName(n);"))
        named("Engine.java:2: it sends a transaction itself", "Engine.java:2: IBinder, which leads around", "Engine.java:2: ServiceManager, which leads around", "Engine.java:2: Parcel, which leads around", change = listOf(relay(stands, "src/org/lumen/rf3d/Engine")))
    }

    @Test fun callsOfAHIDLHAL(): Unit = lab.run {
        val other = "$codesOrigin is not the class that $LIST makes for two-v2.0 two-v1.0"
        named(other, two("\"1..10\"", "\"1..11\""))
        named(other, two("HidlCode(3,", "HidlCode(4,"))
        // The numbers of the second firmware too, which counts one of the two services in another way.
        named(other, two("GMPF2_GET_LENS_V10 = new HidlCode(7,", "GMPF2_GET_LENS_V10 = new HidlCode(8,"))
        named(other, "$LENSES/codes.tsv" to plain.getValue("$LENSES/codes.tsv").with("\t8\t7", "\t10\t7"))
        /** The class and the list with one call more. */
        fun more(row: String) = (LIST to plain.getValue(LIST) + row).let { arrayOf("P3:$CODES" to codes(it), it) }
        named("GMPF_RESET_LAMP, IGmpf resetLamp, is banned, see $LENSES/banned.tsv:2: a reset", *more("IGmpf\tGMPF_RESET_LAMP\tresetLamp\t-\t-\tnone\t-\tx\n"))
        named("GMPF2_PAGE, IGmpf2 openFactoryPage, is banned, see $LENSES/banned.tsv:3: factory mode", *more("IGmpf2\tGMPF2_PAGE\topenFactoryPage\t-\t-\tnone\t-\tx\n"))
        named("$LIST:4: IGmpf2 of two-v2.0 has no turnLens(int). If the projectors can do without it", LIST to plain.getValue(LIST) + "IGmpf2\tGMPF2_TURN\tturnLens\tint\t-\t1\t-\tx\n")
        val wrong = table(LIST, "1..10", "1..")
        named("\"1..\" in \"1..\" is no value of an argument", "P3:$CODES" to codes(wrong), wrong)
        named("nobody has said which calls no app may send: $LENSES has no banned.tsv", "$LENSES/banned.tsv" to null)
    }

    @Test fun globalKeys(): Unit = lab.run {
        check(faults(keys()).isEmpty()) { faults(keys()) }
        named("\"Q\" is no name of a key", keys("<key keyCode=\"Q\" component=\"a.b/.C\"/>"))
        named("KEYCODE_MACRO_1 goes to \"nothing\", which is no package/.Class", keys(KEY.format("MACRO_1", "nothing")))
        named("KEYCODE_MACRO_1 is there twice", keys(KEY.format("MACRO_1", OURS) + KEY.format("MACRO_1", TV)))
        named("Android keeps KEYCODE_VIDEO_APP_3 to itself", keys(KEY.format("VIDEO_APP_3", OURS)))
        named("KEYCODE_GUIDE is lost, which goes to $TV on every Android TV", keys(of = television.with(KEY.format("GUIDE", TV), "")))
        named("KEYCODE_PAIRING needs dispatchWhenNonInteractive", keys(of = television.with(" dispatchWhenNonInteractive=\"true\"", "")))
        named("it is no <global_keys version=\"1\">", "FW:$KEYS" to "<global_keys>$television</global_keys>")
        named("FW: apps/x/$KEYS: ", "FW:$KEYS" to "<global_keys")
    }

    @Test fun buttonsOfARemote(): Unit = lab.run {
        val layout = "vendors/v/image/keylayout/Vendor_000d_Product_3838.kl"
        val tables = mapOf("vendors/v/remotes/remotes.tsv" to "id\tkind\tnames\tvid_pid\nrc\tble\tn\t000d:3838\n", "vendors/v/remotes/keys.tsv" to "remote\tscancode\tstock_label\tstock_action\tkeycode\tbind\tunbound\nrc\t183\tAMBIENT\tx\tMACRO_1\tapp\thost\nrc\t430\tSOURCE\tx\tTV_INPUT\tno\t-\nkeyboard\t-\tF1\tx\tF1\tapp\thost\n",
            "vendors/v/remotes/key_actions.tsv" to "id\tkeycode\tintent\tfeature\nsource\tTV_INPUT\t-\t-\n3d\t-\torg.lumen.THREE_D\tpicture.3d\n", layout to "# neutral\nkey 183 MACRO_1   # the picture button\nkey 88\tTV_DATA_SERVICE\nkey 430 TV_INPUT\n")
        val sound = tables.toList() + keys(KEY.format("MACRO_1", OURS) + KEY.format("TV_DATA_SERVICE", OURS))
        named(change = sound)
        fun with(name: String, old: String, new: String) = sound + (name to tables.getValue(name).with(old, new))
        named("Vendor_000d_Product_3838.kl makes MACRO_2 of the button AMBIENT of rc, not MACRO_1", change = with(layout, "MACRO_1", "MACRO_2"))
        named("the images have no layout Vendor_000d_Product_3838.kl of rc", change = sound + (layout to null))
        named("the button MACRO_1 of a remote does not go to $OURS", change = sound + keys(KEY.format("TV_DATA_SERVICE", OURS)))
        named("the button MACRO_1 of a remote does not go to $OURS", change = sound + keys(KEY.format("MACRO_1", TV) + KEY.format("TV_DATA_SERVICE", OURS)))
        named("the battery report of $layout is TV_DATA_SERVICE and does not go to $OURS", change = sound + keys(KEY.format("MACRO_1", OURS)))
        named("the battery report of $layout is no key", change = with(layout, "key 88\tTV_DATA_SERVICE\n", ""))
        named("nobody gets TV_ZOOM_MODE, so the button SOURCE of rc does nothing", change = with("vendors/v/remotes/keys.tsv", "TV_INPUT", "TV_ZOOM_MODE") + (layout to tables.getValue(layout).with("TV_INPUT", "TV_ZOOM_MODE")))
        named("nobody gets TV_ZOOM_MODE, so the action source for a button does nothing", change = with("vendors/v/remotes/key_actions.tsv", "TV_INPUT", "TV_ZOOM_MODE"))
        named("Android keeps FEATURED_APP_1 to itself, so the button AMBIENT of rc would do nothing", "Android keeps KEYCODE_FEATURED_APP_1 to itself",
            change = with("vendors/v/remotes/keys.tsv", "MACRO_1", "FEATURED_APP_1") + (layout to tables.getValue(layout).with("MACRO_1", "FEATURED_APP_1")) + keys(KEY.format("FEATURED_APP_1", OURS) + KEY.format("TV_DATA_SERVICE", OURS)))
        val menu = "P1:$MENU" to """{"features": {"picture.3d": {}}}"""
        named("P1: its menu offers picture.3d for a button, and no component of the app knows org.lumen.THREE_D", change = sound + menu)
        named(change = sound + menu + ("P1:$MANIFEST" to manifest("org.lumen.one", "<receiver android:name=\".App\"><intent-filter><action android:name=\"org.lumen.THREE_D\"/></intent-filter></receiver>")))
    }

    @Test fun manifests(): Unit = lab.run {
        named("$MANIFEST declares org.lumen.one.Job, and the app has no such class", "P1:$MANIFEST" to manifest("org.lumen.one", "<service android:name=\".Job\"/>"))
        val provider = "<provider android:name=\".App\" android:authorities=\"org.lumen.core;org.lumen.more\"/>"
        fun second(models: String) = mapOf("X" to Triple("LumenX", models, mapOf(MANIFEST to manifest("org.lumen.x", provider), "src/org/lumen/x/App.java" to java("src/org/lumen/x/App", "class App {}"))))
        val first = listOf("P1:$MANIFEST" to manifest("org.lumen.one", provider.with(";org.lumen.more", "")))
        named("m2: P1 and X both want the authority org.lumen.core", change = first, more = second("m2,m3"))
        named(change = first, more = second("m3"))
    }

    @Test fun tablesOfTheModules(): Unit = lab.run {
        val item = "P1:src/org/lumen/signal/SignalItem.java" to java("src/org/lumen/signal/X", "public enum SignalItem {\n    HDR(\"hdr\", By.HAL, ReadSpeed.CARD),\n    FORMAT(\"hdmi_format\", By.BRIDGE, ReadSpeed.CARD),\n    SCREEN(\"screen\", By.ANDROID, ReadSpeed.CARD);\n}")
        fun items(rows: String, own: String? = null) = listOf(item, "P1:assets/lumen_signal/items.tsv" to "# notes\nitem\tcall\n$rows", "P1:assets/lumen_signal/model.tsv" to own) +
            listOf("m1", "m2").map { "image-plan/layer/plans/$it.tsv" to "" }
        named(change = items("hdr\tx\n", "-hdr\tx\n"))
        named("the module knows no screen", change = items("hdr\tx\nscreen\tx\n"))
        named("hdr is there twice", change = items("hdr\tx\nhdr\ty\n"))
        // A model whose menu does not show the panel needs no table.
        named(change = listOf(item))
        named("P1: its menu has the row signal.panel, and the app has no table assets/lumen_signal/items.tsv", item, "P1:$MENU" to """{"features": {"signal.panel": {}}}""")
        // The receiver of the HDMI signal is read by a script of the image.
        val placed = "file\t-\tetc/lumen/lumen_hdmirx.sh\tapps/core/lumen-signal/image/lumen_hdmirx.sh\t-\n"
        fun plans(first: String = placed, second: String = placed) = listOf("image-plan/layer/plans/m1.tsv" to first, "image-plan/layer/plans/m2.tsv" to second)
        val format = items("hdmi_format\tbridge ports=1:2,2:0\n")
        named(change = format + plans())
        named("P1 of m2: the signal panel has the row hdmi_format, and the image does not have", change = format + plans(second = ""))
        named("the signal panel has no row hdmi_format, and the image has", change = items("hdmi_format\tbridge ports=1:2\n", "-hdmi_format\tx\n") + plans())
        named("hdmi_format does not say which port of the receiver each HDMI input is", change = items("hdmi_format\tbridge\n") + plans())
        named("m2: [capabilities] hdmi_receiver is 'no', so apps/core/lumen-signal/image/lumen_hdmirx.sh refuses", change = format + plans() + ("devices/m2/model.toml" to plain.getValue("devices/m2/model.toml") + "[capabilities]\nhdmi_receiver = 'no'\n"))
    }

    @Test fun logsForAReport(): Unit = lab.run {
        val report = "P1:src/org/lumen/report/ReportActivity.java" to java("src/org/lumen/report/X", "class ReportActivity {}")
        val helper = "apps/core/lumen-report/image/lumen_scrub.sh"
        named(change = listOf(report, helper to "HOSTS=\"org.lumen.other org.lumen.one\"\n"))
        named("$helper does not serve org.lumen.one", report, helper to "HOSTS=\"org.lumen.other\"\n")
        named("$helper: no line HOSTS=", report, helper to "")
    }

    @Test fun powerMenu(): Unit = lab.run {
        val list = "res/values/lumen_power_menu.xml"
        named("FW: config_globalActionsList is [power, restart, screenshot], not [power, restart]", "FW:$list" to overlay.getValue(list).with("</string-array>", "<item>screenshot</item></string-array>"))
        named("0 packages say what is in the power menu ()", "FW:$list" to null)
        named("FW: res/layout/shutdown_dialog.xml is missing, and there is one for every model", "FW:res/layout/shutdown_dialog.xml" to null)
        named("m1: 2 packages say what is in the power menu (FW FW2)", change = emptyList(), more = mapOf("FW2" to Triple("LumenPowerOverlay", "m1", overlay)))
    }

    @Test fun hdmiCec(): Unit = lab.run {
        val said = "<resources><bool name=\"config_cecSetMenuLanguageEnabled_default\">true</bool></resources>"
        val written = "vendors/v/cec_defaults.tsv" to "default hdmi_cec_enabled 1\n"
        named(change = listOf(written, "FW:$CEC" to said))
        named("m1: 0 packages have", "m2: 0 packages have", change = listOf(written))
        named("m1: 2 packages have", change = listOf(written, "FW:$CEC" to said), more = mapOf("FW2" to Triple("LumenOther", "m1", mapOf(CEC to said, MANIFEST to manifest("org.lumen.other")))))
        named("FW: apps/x/res/values/config.xml says something about HDMI-CEC", "FW:res/values/config.xml" to said)
        named("P1: it has the page of HDMI-CEC, and assets/lumen_cec/defaults.tsv is missing", "P1:src/org/lumen/projector/cec/CecStockDefaults.java" to java("src/org/lumen/projector/cec/X", "final class CecStockDefaults {}"))
    }

    // As dexdump shows the classes.
    @Test fun classes(): Unit = lab.run {
        val own = "org/lumen/hal/AidlTransport"
        fun method(name: String) = "0002a4:                                        |[0002a4] $name:(ILandroid/os/Parcel;)V\n"
        fun call(of: String) = "0002b4: 7240 0000 3210                         |0002: invoke-interface {v2, v3, v0, v1}, L$of:(ILandroid/os/Parcel;)Z // method@0001\n"
        fun text(of: String) = "0002c0: 1a00 0500                              |0008: const-string v0, \"$of\" // string@0005\n"
        val sends = method("org.lumen.hal.AidlTransport.deliver") + call("android/os/IBinder;.transact")
        fun of(vararg names: String) = HalCalls.transports.filterKeys { it in names }.also { check(it.size == names.size) }
        fun same(classes: String, vararg wanted: String, by: Map<String, HalCalls.Kind> = of(own)) = DexCalls.faults(by, classes.byteInputStream()).let { check(it == wanted.asList()) { "expected ${wanted.asList()}, got $it" } }
        same(sends + method("org.lumen.hal.AidlTransport\$Death.binderDied") + text("ServiceManager") + method("org.lumen.App.run") + call("java/lang/Object;.hashCode"))
        same(method("org.lumen.App.run") + call("java/lang/Object;.hashCode"), by = of())
        same(sends + method("org.lumen.App.run") + call("android/os/IBinder;.transact"), "org.lumen.App sends a transaction with android/os/IBinder")
        same(method("org.lumen.App.run") + call("android/os/IHwBinder;.transact"), "org.lumen.App sends a transaction with android/os/IHwBinder", by = of())
        same(sends + call("android/os/IBinder;.transact"), "$own sends at 2 places, and it has to be one")
        same(sends + method("org.lumen.App.run") + call("android/os/ServiceManager;.getService") + call("android/os/HwBinder;.getService") + call("java/lang/reflect/Method;.invoke") + text("transact"),
            "org.lumen.App looks for a service itself, with android/os/ServiceManager.getService", "org.lumen.App looks for a service itself, with android/os/HwBinder.getService", "org.lumen.App calls something by its name", "org.lumen.App has the text \"transact\"")
        // The one class that stands before Android's Bluetooth sends what both sides say, and knows no other service.
        val stands = method("org.lumen.rf3d.AidlLink.bytes") + call("android/os/IBinder;.transact") + method("org.lumen.rf3d.AidlLink\$1.onTransact") + call("android/os/IBinder;.transact") + call("android/os/ServiceManager;.addService")
        same(sends + stands + text("android.hardware.bluetooth.IBluetoothHci/default") + text("LumenRf3d"))
        same(sends + stands + text("vendor.hal.ILampManager"), "org.lumen.rf3d.AidlLink\$1 has the name \"vendor.hal.ILampManager\", and it stands before android.hardware.bluetooth.* alone")
        same(sends + method("org.lumen.rf3d.AidlLinks.bytes") + call("android/os/IBinder;.transact"), "org.lumen.rf3d.AidlLinks sends a transaction with android/os/IBinder")
        // Gson fills in a class by the names of its fields. Four of its classes may do that, and they may do nothing else.
        val byName = call("java/lang/reflect/Method;.invoke")
        same(sends + method("com.google.gson.internal.UnsafeAllocator.create") + byName + method("com.google.gson.internal.UnsafeAllocator\$1.newInstance") + byName)
        same(sends + method("com.google.gson.internal.UnsafeAllocator.create") + call("android/os/ServiceManager;.getService"), "com.google.gson.internal.UnsafeAllocator looks for a service itself, with android/os/ServiceManager.getService")
        same(sends + method("com.google.gson.internal.UnsafeAllocators.create") + byName + method("com.google.gson.Gson.toJson") + byName, "com.google.gson.internal.UnsafeAllocators calls something by its name", "com.google.gson.Gson calls something by its name")
        // An app with a HIDL HAL reaches it with another binder, and reflection is of no use for that one.
        val caller = "org/lumen/projector/hal/HidlCaller"
        same(method("org.lumen.projector.hal.HidlCaller.call") + call("android/os/IHwBinder;.transact") + method("org.lumen.App.run") + call("java/lang/reflect/Method;.invoke") + call("android/os/HwBinder;.getService"),
            "org.lumen.App looks for a service itself, with android/os/HwBinder.getService", by = of(caller))
        same("", "no classes to look at", by = of())
        // A projector of JMGO has two services, each with its one class that sends.
        val light = "org/lumen/jmgo/shark/SharkHidl"
        val tv = "org/lumen/jmgo/tv/TvBinder"
        val both = method("org.lumen.jmgo.shark.SharkHidl.send") + call("android/os/IHwBinder;.transact") + method("org.lumen.jmgo.tv.TvBinder.send") + call("android/os/IBinder;.transact")
        same(both, by = of(light, tv))
        same(both, "org.lumen.jmgo.tv.TvBinder sends a transaction with android/os/IBinder", by = of(light))
        same(both + call("android/os/IBinder;.transact"), "$tv sends at 2 places, and it has to be one", by = of(light, tv))
        same(method("org.lumen.jmgo.tv.TvBinder.send") + call("android/os/IBinder;.transact"), "$light sends at 0 places, and it has to be one", by = of(light, tv))
    }
}
