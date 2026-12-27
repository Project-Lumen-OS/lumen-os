// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.apps

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.modelText
import org.lumen.gradle.modelsOf

// The table of the packages, the sources of one and the questions to a finished one. Small neutral files, no Android SDK and no build.

private lateinit var scratch: File
private var serial = 0

private fun fresh() = scratch.resolve("${serial++}").fresh()
private fun refused(reason: String, action: () -> Unit) = runCatching(action).exceptionOrNull().let { check(it?.message == reason) { "expected: $reason\ngot: $it" } }
private fun same(found: List<String>, vararg wanted: String) = check(found == wanted.asList()) { "expected ${wanted.asList()}\ngot $found" }

private val MODELS = modelsOf(mapOf("m1" to "one", "m2" to "one", "m3" to "two", "m4" to null).mapValues { (id, build) -> modelText(id, image = build?.let { mapOf("projector" to it) }.orEmpty()) })
private const val ROWS = "key\tapp\tmodel\nHome\tLumenHome\tm1\nUp\tLumenUp\tm1\nUpOld\tLumenUp\tm2\nProjector-m1\tLumenProjector\tm1\nProjector-m2\tLumenProjector\tm2\nProjector-m3\tLumenProjector\tm3\n"

private val plain = mapOf("AndroidManifest.xml" to "<manifest/>", "src/a/B.java" to "b", "src/a/A.java" to "a", "res/values/s.xml" to "s", "assets/x/one.tsv" to "1", "assets/f.ttf" to "font")
private fun tree(vararg change: Pair<String, String?>) = fresh().also { root ->
    for ((name, text) in plain + change) if (text != null) root.resolve(name).run { parentFile.mkdirs(); writeText(text) }
}

/** As aapt2 writes a package: the sizes stand in front of the bytes, and nothing lies between two entries. */
private fun linked(entries: List<Pair<String, String>>): File = fresh().resolve("linked.apk").also { file -> writeZip(file, entries.map { (name, text) -> name to text.encodeToByteArray() }) }
private val sound = listOf("AndroidManifest.xml" to "m", "res/values/s.xml" to "s", "assets/x/one.tsv" to "1", "assets/f.ttf" to "font", "resources.arsc" to "r")
private fun packed(entries: List<Pair<String, String>> = sound, dex: String = "dex") = linked(entries).also { it.writeBytes(ApkArchive(it.readBytes()).with(listOf("classes.dex" to dex.encodeToByteArray()))) }
private fun faults(apk: File, own: Set<String> = emptySet(), code: Boolean = true) = PackageCheck.entries(apk, AppTree("Home", tree()).assets, own, code)

private const val PLAIN_ARCHIVE = "no plain archive: a signature, a comment or something between its entries"
private const val BADGING = "package: name='org.lumen.home' versionCode='110' versionName='1.0.10' compileSdkVersion='34'\nminSdkVersion:'34'\ntargetSdkVersion:'34'\n"
private const val A = "        A: http://schemas.android.com/apk/res/android"
private const val OVERLAY = "    E: overlay (line=3)\n$A:targetPackage(0x01010021)=\"android\"\n$A:isStatic(0x01010560)=true\n    E: application (line=5)\n$A:hasCode(0x0101000c)=false\n"

/** The headers of a small library for the processor of [name], with one segment of code and a dynamic table, and with a [change]. */
private fun library(name: String, change: java.nio.ByteBuffer.() -> Unit = {}): ByteArray {
    val wide = name.startsWith("arm64")
    val data = java.nio.ByteBuffer.allocate(256).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    data.putInt(0, 0x464c457f).put(4, if (wide) 2 else 1).put(5, 1).putShort(16, 3).putShort(18, if (wide) 183 else 40)
    val (first, step) = if (wide) 64 to 56 else 52 to 32
    if (wide) data.putLong(32, 64).putShort(54, 56).putShort(56, 2) else data.putInt(28, 52).putShort(42, 32).putShort(44, 2)
    for ((index, kind) in listOf(1, 2).withIndex()) {
        val at = first + index * step
        data.putInt(at, kind)
        if (wide) data.putInt(at + 4, 5).putLong(at + 32, 200).putLong(at + 48, 16384) else data.putInt(at + 24, 5).putInt(at + 16, 200).putInt(at + 28, 16384)
    }
    return data.apply(change).array()
}

/** As zipalign -P 16 does: every library at the start of a page, or [gap] bytes behind it. */
private fun pages(apk: ByteArray, gap: Int): ByteArray {
    val from = java.nio.ByteBuffer.wrap(apk).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    val end = apk.size - 22
    val out = java.io.ByteArrayOutputStream()
    val directory = apk.copyOfRange(from.getInt(end + 16), end)
    val central = java.nio.ByteBuffer.wrap(directory).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    var at = 0
    while (at < directory.size) {
        val local = central.getInt(at + 42)
        val head = 30 + from.getShort(local + 26)
        val isLibrary = String(apk, local + 30, head - 30).startsWith("lib/")
        val extra = if (isLibrary) Math.floorMod(gap - out.size() - head, 16384) else 0
        central.putInt(at + 42, out.size())
        out.write(apk, local, 28)
        out.write(extra and 255); out.write(extra shr 8)
        out.write(apk, local + 30, head - 30)
        out.write(ByteArray(extra))
        out.write(apk, local + head, from.getInt(local + 18))
        at += 46 + central.getShort(at + 28)
    }
    val tail = java.nio.ByteBuffer.wrap(apk.copyOfRange(end, apk.size)).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(16, out.size()).array()
    return out.toByteArray() + directory + tail
}

class AppPackageTest {
    @BeforeEach fun place(@TempDir place: File) { scratch = place.canonicalFile }

    @Test fun table() {
        val table = PackageTable(ROWS, MODELS)
        // Two models with one build of the Projector share its code. Every other package has its own.
        same(table.rows.map { "${it.key} ${it.code}" }, "Home Home", "Up Up", "UpOld UpOld", "Projector-m1 Projector-one", "Projector-m2 Projector-one", "Projector-m3 Projector-two")
        same(table.asked("LumenUp, Home").map { it.key }, "Home", "Up", "UpOld")
        same(table.asked("UpOld").map { it.key }, "UpOld")
        val end = ". The apps are LumenHome, LumenProjector, LumenUp. One of several packages of an app has its own key in apps/packages.tsv."
        refused("There is no app LumenHom$end") { table.asked("LumenHom,Up") }
        refused("Name an app with -Papp=$end") { table.asked(" ,") }
        refused("apps/packages.tsv:1: the first line has the names of the columns: key app model, with a tab between them") { PackageTable(ROWS.replace("model\n", "line\n"), MODELS) }
        refused("apps/packages.tsv:3: 2 cells, and the table has 3 columns: key app model. An empty cell is -") { PackageTable(ROWS.replace("Up\tLumenUp\tm1", "Up\tLumenUp"), MODELS) }
        refused("apps/packages.tsv:4: key Up is there already, see apps/packages.tsv:3") { PackageTable(ROWS.replace("UpOld", "Up"), MODELS) }
        refused("apps/packages.tsv:7: m4 has no projector in [image]") { PackageTable(ROWS.replace("m3", "m4"), MODELS) }
    }

    // Whatever would be missing in the package without a word is refused, and so are sources that are not there.
    @Test fun sources() {
        val sources = AppTree("Home", tree("BUILD_VERSION" to "7 0.7\n", "R_EXTRA_PACKAGES" to "org.lumen.icons # shared\n\n", "LIBRARIES" to "gson\n", "test/T.kt" to "t", "README.md" to "r", "core.tsv" to "t", "image/x.xml" to "i"))
        same(sources.sources.map { it.name }, "A.java", "B.java")
        same(sources.assets.map { it.first }, "f.ttf", "x/one.tsv")
        check(sources.version == "7" to "0.7" && sources.resourcePackages == listOf("org.lumen.icons") && sources.libraries == listOf("gson") && AppTree("Home", tree()).version == "1" to "1.0")
        same(sources.resources().keys.toList(), "AndroidManifest.xml", "R_EXTRA_PACKAGES", "res/values/s.xml")
        same(sources.code().keys.toList(), "LIBRARIES", "src/a/A.java", "src/a/B.java")
        val parts = "would not get into the package. It is made of AndroidManifest.xml, R_EXTRA_PACKAGES, LIBRARIES, BUILD_VERSION, res, assets, src, stub, and in src are only Java sources"
        refused("Home: lib $parts") { AppTree("Home", tree("lib/arm64-v8a/x.so" to "x")) }
        refused("Home: sound.wav, src/a/C.kt $parts") { AppTree("Home", tree("sound.wav" to "x", "src/a/C.kt" to "x")) }
        refused("Home: BUILD_VERSION is a number and a name") { AppTree("Home", tree("BUILD_VERSION" to "0.7")) }
        val empty = fresh()
        refused("Home: no sources in $empty, where assembleApps puts them. With -Papp only the named ones are there") { AppTree("Home", empty) }
    }

    // A work directory can have a link to the sources in it.
    @Test fun emptied() {
        val (kept, work) = fresh() to fresh()
        kept.resolve("source").writeText("s")
        java.nio.file.Files.createSymbolicLink(work.resolve("link").toPath(), kept.toPath())
        work.resolve("deep/er").run { mkdirs(); resolve("x").writeText("x") }
        check(work.fresh().list()!!.isEmpty() && kept.resolve("source").readText() == "s")
        work.erase()
        work.erase()
        check(!work.exists() && kept.list()!!.toList() == listOf("source"))
    }

    @Test fun sharedCode() {
        fun whole(root: File) = AppTree("Home", root).run { resources() + code() }
        val (mine, theirs) = listOf(tree("assets/x/one.tsv" to "2"), tree()).map(::whole)
        same(PackageCheck.shared(mine, theirs))
        val other = whole(tree("src/a/A.java" to "other", "res/values/more.xml" to "m", "src/a/B.java" to null))
        same(PackageCheck.shared(other, theirs), "res/values/more.xml", "src/a/A.java", "src/a/B.java")
    }

    // The classes stand last and uncompressed, and the entries of aapt2 keep their bytes.
    @Test fun archive() {
        val apk = packed()
        same(ApkArchive(apk.readBytes()).names, *sound.map { it.first }.toTypedArray(), "classes.dex")
        ZipFile(apk).use { zip -> check(zip.entries().toList().all { it.method == ZipEntry.STORED } && zip.getInputStream(zip.getEntry("classes.dex")).readBytes().decodeToString() == "dex") }
        val bytes = apk.readBytes()
        check(bytes.contentEquals(packed().readBytes()))
        val directory = bytes.size - 22 - java.nio.ByteBuffer.wrap(bytes, bytes.size - 10, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt()
        // A signature of Android lies between the last entry and the directory, whose place is then another one.
        val signed = (bytes.take(directory) + "APK Sig Block 42".encodeToByteArray().toList() + bytes.drop(directory)).toByteArray()
        java.nio.ByteBuffer.wrap(signed).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(signed.size - 6, directory + 16)
        for (wrong in listOf(signed, bytes + 0, byteArrayOf(0) + bytes, bytes.copyOf(40), ByteArray(0))) refused(PLAIN_ARCHIVE) { ApkArchive(wrong) }
    }

    @Test fun entries() {
        same(faults(packed()))
        same(faults(linked(sound), code = false))
        same(faults(packed(sound - ("assets/x/one.tsv" to "1"))), "it lacks assets/x/one.tsv")
        same(faults(packed(sound + ("assets/none.tsv" to "0") + ("META-INF/CERT.RSA" to "c") + ("lib/arm64-v8a/x.so" to "x"))), "it has the foreign META-INF/CERT.RSA, assets/none.tsv, lib/arm64-v8a/x.so")
        same(faults(packed(sound.map { if (it.first == "assets/x/one.tsv") it.first to "2" else it })), "it has other bytes in assets/x/one.tsv")
        same(faults(linked(sound)), "it lacks classes.dex")
        same(faults(packed(), code = false), "it has the foreign classes.dex")
        // The key of the film database is in a package only if the build has put it there.
        same(faults(packed(sound + ("assets/tmdb_key" to "k"))), "it has the foreign assets/tmdb_key")
        same(faults(packed(sound + ("assets/tmdb_key" to "k")), own = setOf(PackageCheck.TMDB)))
        same(faults(packed(), own = setOf(PackageCheck.TMDB)), "it lacks assets/tmdb_key")
    }

    // The finished overlays of the package installer and of the system UI, as aapt2 shows them.
    @Test fun overlays() {
        fun style(name: String, vararg kinds: String) = "    resource 0x7f010001 style/$name\n" + kinds.joinToString("") { "      ($it) (style) size=1 parent=@android:style/Theme\n        android:x=1\n" }
        val themes = style("Theme.AlertDialogActivity", "television", "television-night") + style("Theme.AlertDialogActivity.NoActionBar", "television", "television-night")
        fun manifest(target: String, priority: Int) = "    E: overlay (line=3)\n$A:targetPackage(0x01010021)=\"$target\" (Raw: \"$target\")\n$A:priority(0x0101001c)=$priority\n"
        fun installer(resources: String, target: String = "com.android.packageinstaller", priority: Int = 100) = Overlays.faults("LumenPackageInstallerOverlay", resources, manifest(target, priority))
        same(installer(themes))
        same(installer(style("Theme.AlertDialogActivity", "television") + style("Theme.AlertDialogActivity.NoActionBar", "television", "television-night"), "android", 1),
            "it is no overlay of com.android.packageinstaller", "its Theme.AlertDialogActivity has nothing for television-night. aapt2 has taken it for a copy, or it is not there", "its priority is not above 1, so the overlay of the base wins")
        same(installer("$themes    resource 0x7f020000 string/app_name\n      () \"x\"\n"), "it has the text string/app_name, and the installer has its own in every language")
        fun panel(blur: String, side: String, more: String = "") = Overlays.faults("LumenSystemUIOverlay",
            "    resource 0x7f010000 bool/config_volumeDialogUseBackgroundBlur\n      () $blur\n    resource 0x7f020000 integer/volume_dialog_gravity\n      () $side\n$more", manifest("com.android.systemui", 100))
        same(panel("false", "21"))
        same(panel("true", "8388629", "    resource 0x7f030000 string/x\n      () \"x\"\n"), "its bool/config_volumeDialogUseBackgroundBlur is () true, not () false", "its integer/volume_dialog_gravity is () 8388629, not () 21", "it changes string/x too")
        same(Overlays.faults("LumenSystemUIOverlay", "", manifest("com.android.systemui", 100)), "its bool/config_volumeDialogUseBackgroundBlur is missing, not () false", "its integer/volume_dialog_gravity is missing, not () 21")
    }

    // Every image has these four files, so none of them may be another one than the recorded.
    @Test fun signInHelper() {
        val made = GmsFiles.NAMES.associateWith { it.encodeToByteArray() }
        val table = made.map { (name, bytes) -> "${GmsFiles.sha256(bytes)}  $name\n" }
        val want = GmsFiles.digests(table.joinToString(""))
        same(GmsFiles.NAMES, "liblumen_gmsprops-arm.so", "lumen_gmsprops-arm", "liblumen_gmsprops-arm64.so", "lumen_gmsprops-arm64")
        same(GmsFiles.faults(want, made))
        for (name in GmsFiles.NAMES) {
            same(GmsFiles.faults(want, made - name), "$name is missing")
            same(GmsFiles.faults(want, made + (name to byteArrayOf(1))), "$name has the SHA-256 ${GmsFiles.sha256(byteArrayOf(1))}, recorded is ${want[name]}")
        }
        same(GmsFiles.faults(want, made + ("lumen_gmsprops-x86" to byteArrayOf(1))), "lumen_gmsprops-x86 is not asked for")
        refused("the digests are about ${GmsFiles.NAMES.drop(1)} and not about ${GmsFiles.NAMES}") { GmsFiles.digests(table.drop(1).joinToString("")) }
        refused("the digests are about ${GmsFiles.NAMES + GmsFiles.NAMES.last()} and not about ${GmsFiles.NAMES}") { GmsFiles.digests((table + table.last()).joinToString("")) }
        refused("no row of a digest: 12  lumen_gmsprops-arm") { GmsFiles.digests("12  lumen_gmsprops-arm\n") }
        same(GmsFiles.exports("00001 T __system_property_read\n00002 W __system_property_get\n00003 B table\n         U dlsym\n"), "__system_property_get", "__system_property_read")
        val source = File("/x/src")
        check(GmsFiles.call(source, "t", true, File("/o")).run { "-shared" in this && "-pie" !in this && takeLast(2) == listOf("/x/src/gmsprops_conf.c", "/x/src/gmsprops_hook.c") })
        check(GmsFiles.call(source, "t", false, File("/o")).run { "-pie" in this && "-shared" !in this && last() == "/x/src/gmsprops_init.c" })
    }

    // Android loads a library out of the package. So it lies there as it is, at the start of a page, for each processor and with its own headers.
    @Test fun libraries() {
        val names = listOf("arm64-v8a/libx.so", "armeabi-v7a/libx.so")
        val files = names.associateWith { name -> fresh().resolve("x").apply { writeBytes(library(name)) } }
        same(NativeLibrary.incomplete(names))
        same(NativeLibrary.incomplete(names.take(1)), "armeabi-v7a/libx.so is missing")
        same(NativeLibrary.incomplete(emptyList()), "there is no library")
        for (name in names) {
            fun fault(change: java.nio.ByteBuffer.() -> Unit) = NativeLibrary.fault(name, library(name, change))
            val wide = name == names[0]
            val first = if (wide) 64 else 52
            check(fault {} == null) { "$name: ${fault {}}" }
            check(NativeLibrary.fault(name, ByteArray(100)) == "it is no shared library" && fault { putShort(16, 2) } == "it is no shared library")
            check(fault { putShort(18, 62) } == "it is for another processor")
            check(NativeLibrary.fault(if (wide) names[1] else names[0], library(name)) == "it is for another processor")
            check(fault { if (wide) putLong(first + 48, 4096) else putInt(first + 28, 4096) } == "a segment is not aligned to 16 KB")
            check(fault { if (wide) putLong(first + 16, 4096) else putInt(first + 8, 4096) } == "a segment is not aligned to 16 KB")
            check(fault { if (wide) putLong(first + 32, 9999) else putInt(first + 16, 9999) } == "a segment ends behind the file")
            check(fault { putInt(first, 3) } == "it is a program")
            check(fault { putInt(first + if (wide) 4 else 24, 4) } == "it has no code or no dynamic table")
            check(fault { putShort(if (wide) 56 else 44, 500) } == "its table of segments is broken")
        }
        check(NativeLibrary.fault("x86_64/libx.so", library(names[0])) == "no projector has this processor" && NativeLibrary.fault("arm64-v8a/x.txt", library(names[0])) == "it is no library")
        val inside = files.mapKeys { "lib/${it.key}" }
        val content = inside.map { it.key to it.value.readBytes() }
        fun placed(gap: Int, entries: List<Pair<String, ByteArray>> = content) = linked(sound).also { it.writeBytes(pages(ApkArchive(it.readBytes()).with(entries + ("classes.dex" to "dex".encodeToByteArray())), gap)) }
        fun ask(apk: File) = PackageCheck.entries(apk, AppTree("AirPlay", tree()).assets, emptySet(), true, inside)
        same(ask(placed(0)))
        same(ask(placed(4)), "it has not at an address of 16 KB lib/arm64-v8a/libx.so, lib/armeabi-v7a/libx.so")
        same(ask(placed(0, content.take(1))), "it lacks lib/armeabi-v7a/libx.so")
        same(ask(placed(0, content.map { it.first to byteArrayOf(1) })), "it has other bytes in lib/arm64-v8a/libx.so, lib/armeabi-v7a/libx.so")
        // Nobody has declared them for another package.
        same(faults(placed(0)), "it has the foreign lib/arm64-v8a/libx.so, lib/armeabi-v7a/libx.so")
        val twice = "libraries, and the manifest does not say extractNativeLibs=false, so Android would keep a second copy of each"
        same(PackageCheck.manifest(BADGING, "    E: application (line=5)\n", true, true).second, twice)
        same(PackageCheck.manifest(BADGING, "    E: application (line=5)\n$A:extractNativeLibs(0x010104ea)=false\n", true, true).second)
    }

    // What the sources say and what aapt2 reads out of the package have to be the same.
    @Test fun index() {
        val sources = "key\tapp\tpackage\tcode\tversion\tmodels\nHome\tLumenHome\torg.lumen.home\t110\t1.0.10\tg1,g2\nM\tLumenM\torg.lumen.m\t1\t1.0\t-\n"
        fun fact(key: String, code: Int) = "$key\tLumen$key\torg.lumen.${key.lowercase()}\t$code\t${if (code == 1) "1.0" else "1.0.10"}\t7\tsum\t-\n"
        check(AppsTable.joined(sources, listOf(fact("Home", 110), fact("M", 1))) == listOf("Home LumenHome org.lumen.home 110 1.0.10 g1,g2 7 sum -", "M LumenM org.lumen.m 1 1.0 - 7 sum -").map { it.split(' ') })
        check(AppsTable.HEAD.size == 9)
        // An image takes the packages of its own models. An app that no image has belongs to none.
        val more = sources + "Up\tLumenUp\torg.lumen.up\t1\t1.0\tg2\n"
        check(listOf(setOf("g1"), setOf("g2"), setOf("g1", "g2"), setOf("g"), setOf("-x")).map { packagesOf(more, it) } == listOf(setOf("Home"), setOf("Home", "Up"), setOf("Home", "Up"), emptySet(), emptySet()))
        refused("Home: the package is org.lumen.home 111 1.0.10, and its sources say org.lumen.home 110 1.0.10") { AppsTable.joined(sources, listOf(fact("Home", 111))) }
        refused("Up: assembleApps does not know this package") { AppsTable.joined(sources, listOf(fact("Up", 1))) }
    }

    @Test fun manifest() {
        fun ask(badging: String = BADGING, manifest: String = "    E: application (line=5)\n", code: Boolean = true) = PackageCheck.manifest(badging, manifest, code)
        check(ask() == PackageFacts("org.lumen.home", 110, "1.0.10") to emptyList<String>()) { ask() }
        same(ask(manifest = OVERLAY, code = false).second)
        same(ask(manifest = OVERLAY).second, "an overlay with classes")
        same(ask(manifest = OVERLAY.replace("isStatic(0x01010560)=true", "isStatic(0x01010560)=false"), code = false).second, "an overlay that is not static, which Android would leave switched off")
        same(ask(code = false).second, "no Java sources, and the manifest does not say hasCode=false")
        val home = checkNotNull(ask().first)
        same(PackageCheck.version(home, null))
        same(PackageCheck.version(home, "110" to "1.0.10"))
        same(PackageCheck.version(home, "111" to "1.0.10"), "its recipe says version 111 1.0.10, and its manifest 110 1.0.10. Only one of them may name it")
        same(PackageCheck.version(home, "110" to "1.0.11"), "its recipe says version 110 1.0.11, and its manifest 110 1.0.10. Only one of them may name it")
        same(ask(BADGING.replace("targetSdkVersion:'34'", "targetSdkVersion:'33'")).second, "targetSdkVersion is not 34")
        same(ask(BADGING.replace("minSdkVersion:'34'\n", "")).second, "minSdkVersion is not 34")
        same(ask(BADGING.replace("110", "")).second, "no package name with a version: package: name='org.lumen.home' versionCode='' versionName='1.0.10' compileSdkVersion='34'")
    }
}
