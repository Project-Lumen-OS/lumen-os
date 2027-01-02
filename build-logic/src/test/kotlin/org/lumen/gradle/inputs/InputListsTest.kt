// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.inputs

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.put
import org.lumen.gradle.refusal
import org.lumen.models.TableRefused
import org.lumen.gradle.repository

/** The lists of the repository and how they are read: inputs.lock, the SDK, the programs of the computer. */
class InputListsTest {
    @TempDir
    lateinit var dir: File
    private val head = InputLock.COLUMNS.joinToString("\t")
    private fun row(name: String, sha: Char = 'a', size: String = "5", address: String = "https://example.org/$name") =
        listOf(name, "$name.bin", size, "$sha".repeat(64), "-", "-", "none", address, "a test").joinToString("\t")

    @Test
    fun `a list has one row for each file`() {
        val lock = InputLock.parse("# a remark\n$head\n${row("one")}\n${row("two", 'b')}\n")
        assertEquals(listOf("one", "two"), lock.select(emptyList()).map { it.name })
        assertEquals(listOf("two"), lock.select(listOf("two")).map { it.name })
        assertTrue("no three. It has one, two" in refusal<GradleException> { lock.select(listOf("three")) })
    }

    @Test
    fun `a row that is not complete is refused`() {
        for ((row, cause) in listOf(row("One") to "name 'One'", row("one", size = "0") to "size '0'", row("one", 'x') to "sha256 'xxx", row("one", address = "ftp://a") to "address",
            row("one").substringBeforeLast('\t') to "8 cells", "${row("one")}\n${row("one", 'b')}" to "name one is there already", "${row("one")}\n${row("two")}" to "one and two have the same content aaa")) {
            val text = refusal<RuntimeException> { InputLock.parse("$head\n$row\n") }
            assertTrue(cause in text, "$cause: $text")
        }
        assertTrue("the names of the columns" in refusal<TableRefused> { InputLock.parse(row("one")) })
    }

    @Test
    fun `the lists of this repository are complete`() {
        val files = InputLock.read(File(repository, InputLock.FILE)).files
        assertTrue(files.all { (it.address ?: "/${it.file}").endsWith("/${it.file}") && it.licence.isNotBlank() && it.purpose.isNotBlank() })
        // The owner has decided that the bases are not given out. A row that offers one again is a mistake.
        val kept = files.filter { it.address == null }
        assertEquals(files.filter { it.name.startsWith("base-") || it.name.startsWith("compiler-") || it.forRelease }, kept)
        assertEquals(8, kept.size)
        assertTrue(files.all { it.packed.size < 2L shl 30 }, "GitHub takes no file of 2 GB")
        val sdk = AndroidSdk(repository)
        assertEquals(listOf("platforms/android-34", "build-tools/36.0.0"), sdk.archives.map { it.home })
        assertEquals(listOf("r27c", "r29").map { sdk.ndk(it).home }, AndroidSdk(repository, withNdk = true).archives.map { it.home } - sdk.archives.map { it.home }.toSet())
        assertTrue(sdk.files.map { it.path }.containsAll(listOf("platforms/android-34/android.jar", "build-tools/36.0.0/aapt2")))
    }

    /** Two computers make the same image only with the same programs: those that doctor asks for are those of the container. Docker alone reads its list. */
    @Test
    fun `the container has the programs that doctor asks for`() {
        val programs = HostProgram.read(File(repository, HostProgram.FILE))
        val container = File(repository, "tools/container/Dockerfile").readText()
        val installed = Regex("\\b([a-z0-9][a-z0-9.+-]*)=(\\S+)").findAll(container.substringAfter("apt-get install")).map { it.groupValues[1] to it.groupValues[2] }.toMap()
        assertEquals(programs.filter { (it.use - setOf("base", "release")).isNotEmpty() }.associate { it.pkg to it.version }, installed - setOf("openjdk-21-jdk-headless", "ca-certificates"))
    }

    @Test
    fun `doctor names what is missing, what is another version and what is right`() {
        val file = dir.put("bin/tool", "a program").apply { setExecutable(true) }
        fun program(path: String, sha256: String?) = Doctor.program(HostProgram(path, "tools", "1.0", sha256, setOf("image"), "a test"), listOf(File(dir, "bin"))) { "0.9" }
        assertEquals(Health.OK, program("$file", InputStore.sha256(file)).health)
        assertEquals(Health.OK, program("/nowhere/tool", null).health)
        program("$file", "0".repeat(64)).run { assertEquals(Health.WARN to true, health to ("here it is 0.9" in what)) }
        program("/nowhere/tool", "0".repeat(64)).run { assertEquals(Health.MISS to true, health to ("apt install tools" in help!!)) }
        val pinned = Doctor.pinnedJdk(File(repository, "tools/container/Dockerfile").readText())
        fun jdk(version: String) = Doctor.jdk(Runtime.Version.parse(version), dir, pinned).health
        assertEquals(listOf(Health.MISS, Health.MISS), listOf("17.0.1", "$pinned").map(::jdk)) // another one, and one without a compiler
        dir.put("bin/javac", "a program").apply { setExecutable(true) }
        assertEquals(listOf(Health.WARN, Health.OK, Health.OK, Health.OK), listOf("21.0.1", "$pinned", "$pinned+2-1-Ubuntu", "21.0.99").map(::jdk))
        assertEquals(Health.MISS, Doctor.system("Mac OS X", "aarch64").health)
        assertEquals(Health.WARN, Doctor.memory(4L shl 30).health)
        assertEquals(Health.MISS, Doctor.disk("a test", File(dir, "not/there/yet"), Long.MAX_VALUE).health)
    }

    /** A contributor needs no file of ours for his push, only an address that may be public. */
    @Test
    fun `doctor says what a push needs`() {
        val mine = "somebody@example.com"
        fun push(hooks: String?, address: String?, vararg known: String) = Doctor.push(hooks, address, known.toSet())
        assertEquals(listOf(Health.OK, Health.OK), push(".githooks", "1+somebody@users.noreply.github.com").map { it.health })
        assertEquals(listOf(Health.WARN, Health.OK), push(null, mine, mine).map { it.health })
        push(".githooks", mine).let { assertEquals(Health.WARN to true, it[1].health to ("noreply" in it[1].help!!)); assertTrue(mine !in it.joinToString()) }
        assertEquals(Health.WARN, push(".githooks", null)[1].health)
    }

    @Test
    fun `doctor asks for the OTA tools apart from the bases`() {
        val (lock, store) = InputLock.read(File(repository, InputLock.FILE)) to InputStore(dir)
        val said = Doctor.inputs(lock, store).joinToString("\n")
        assertTrue("base-arm64" in said && InputFile.RELEASE !in said, said)
        Doctor.otaTools(lock, store).run { assertEquals(Health.MISS to true, health to ("docs/RELEASE.md" in help!!)) }
        val tools = lock.select(listOf(InputFile.RELEASE)).single()
        assertTrue("docs/RELEASE.md" in tools.way && "docs/BASE.md" in lock.select(listOf("base-arm64")).single().way)
        java.io.RandomAccessFile(store.place(tools), "rw").use { it.setLength(tools.used.size) }
        assertEquals(Health.OK, Doctor.otaTools(lock, store).health)
    }

    @Test
    fun `an SDK is asked for the files that decide a package`() {
        val sdk = AndroidSdk(repository)
        dir.put("platforms/android-34/android.jar", "another one")
        val lacks = sdk.lacks(dir)
        assertEquals(sdk.files.size, lacks.size)
        assertTrue("platforms/android-34/android.jar is another version" in lacks && "build-tools/36.0.0/aapt2 is missing" in lacks)
        assertEquals(File("/given"), AndroidSdk.place("/given", { "/home" }, dir))
        assertEquals(File("/home"), AndroidSdk.place(null, { "/home" }, dir))
        assertEquals(File(dir, "android-sdk"), AndroidSdk.place(null, { null }, dir))
    }

    /** A computer needs nothing by hand for the code of the images and of LumenAirPlay but the word about the licence, once for all parts of the SDK. */
    @Test
    fun `doctor says which NDK the build will bring`() {
        val sdk = AndroidSdk(repository)
        val older = dir.put("older/source.properties", "Pkg.Desc = Android NDK\nPkg.Revision = 27.2.1\n").parentFile
        for (release in listOf("r27c", "r29")) {
            val ndk = sdk.ndk(release)
            val (home, cache) = File(dir, "$release/sdk") to File(dir, "$release/cache")
            // The variable of a computer names an older one, which counts for nothing.
            fun place(given: File? = null) = AndroidSdk.ndkPlace(ndk.version, given, home, cache) { name -> older.path.takeIf { name == "ANDROID_NDK_HOME" } }
            fun ask(agreed: Boolean, given: File? = null) = Doctor.ndk(ndk, place(given), agreed, "someNdk")
            assertEquals(File(cache, "android-sdk/${ndk.home}"), place())
            ask(false).run { assertTrue(health == Health.MISS && "sdk -PwithNdk=true" in help!! && AndroidSdk.LICENCE_PAGE in help!!, "$this") }
            ask(true).run { assertTrue(health == Health.OK && "comes with the first build" in what, "$this") }
            ask(true, older).run { assertTrue(health == Health.MISS && "is 27.2.1" in what && "-PsomeNdk=" in help!!, "$this") }
            // One in the cache of the build, then one in the SDK of the computer, which comes first.
            for (root in listOf(File(cache, "android-sdk"), home)) {
                root.resolve("${ndk.home}/source.properties").apply { parentFile.mkdirs() }.writeText("Pkg.Revision = ${ndk.version}\n")
                assertEquals(root.resolve(ndk.home), place())
            }
            assertTrue("$home" in ask(false).what)
            // It says the right version of itself, and its compiler is no file of Google.
            val clang = sdk.ndkLacks(ndk, place()).single().removeSuffix(" is missing")
            place().resolve(clang).apply { parentFile.mkdirs() }.writeText("another one")
            assertEquals(listOf("$clang is another version"), sdk.ndkLacks(ndk, place()))
        }
    }

    @Test
    fun `the sources of LumenAirPlay come from the four archives and with everything else only if they are named`() {
        val lock = InputLock.read(File(repository, InputLock.FILE))
        assertEquals(AirPlaySource.entries.map { it.input }, lock.files.filter { it.forAirPlay }.map { it.name })
        assertTrue("airplay" !in Doctor.inputs(lock, InputStore(dir)).joinToString("\n"))
        assertEquals(listOf(SpeechLibrary.INPUT), lock.files.filter { it.forSpeech }.map { it.name })
        assertTrue("speech" !in Doctor.inputs(lock, InputStore(dir)).joinToString("\n"))
        // The kernel modules of the add-ons: lumen-modules finds each of them here by the name and the SHA-256 that the table of the add-on has.
        val modules = File(repository, "vendors").walk().filter { it.path.endsWith("assets/lumen_kmod/kmod.rows") }.flatMap { it.readLines() }.filter { it.startsWith("ko ") }.map { it.split(' ') }
            .associate { it[3].substringAfterLast('/') to it[4] }
        assertEquals(modules, lock.files.filter { it.forAddOn }.associate { it.file to it.used.sha256 })
        assertTrue(modules.isNotEmpty() && lock.files.filter { it.forAddOn }.all { it.forStore && it.address != null })
        Doctor.airPlay(lock, InputStore(File(dir, "store"))).run { assertTrue(health == Health.OK && "come with the first build" in what, "$this") }
    }

    /** Google gives its archives only to somebody who has accepted the licence. That is asked once, and its own programs and this build read the same answer. */
    @Test
    fun `an archive of Google comes only after its licence`() {
        assumeTrue(File("/usr/bin/unzip").canExecute(), "this computer has no unzip")
        val sdk = AndroidSdk(repository)
        val zip = File(dir, "thing.zip").also { file ->
            ZipOutputStream(file.outputStream()).use { zip -> zip.putNextEntry(ZipEntry("top/a file")); zip.write("a program".toByteArray()) }
        }
        val thing = SdkArchive("thing.zip", "1", "android-sdk-license", Fingerprint(zip.length(), InputStore.sha256(zip)), "top", "ndk/1")
        val store = InputStore(File(dir, "store"), offer = dir)
        val (one, two, three) = listOf("one", "two", "three").map { File(dir, it) }
        fun bring(place: File, accepted: String? = null, sdks: List<File> = listOf(place)) = sdk.bring(listOf(thing), place, accepted, store, "sdk", sdks) {}
        val text = refusal<GradleException> { bring(one) }
        assertTrue(AndroidSdk.LICENCE_PAGE in text && "./gradlew sdk -PacceptAndroidSdkLicence=android-sdk-license" in text && !one.exists(), text)
        refusal<GradleException> { bring(one, "another-license") }
        bring(one, "android-sdk-license")
        assertEquals("a program", File(one, "ndk/1/a file").readText())
        assertTrue(AndroidSdk.agreed("android-sdk-license", one) && !AndroidSdk.agreed("another-license", one))
        // Accepted for the SDK of the computer. That one stays as it is, and so does the word about the place without one.
        bring(two, sdks = listOf(one, two))
        assertTrue(File(two, "ndk/1").isDirectory && !AndroidSdk.agreed("android-sdk-license", two))
        three.resolve("licenses/android-sdk-license").apply { parentFile.mkdirs() }.writeText("0123456789012345678901234567890123456789\n")
        refusal<GradleException> { bring(three) }
        assertEquals(emptyList<String>(), File(dir, "store").list().orEmpty().filter { it != ".lock" })
    }

    @Test
    fun `an archive of the SDK gets its place and an old one stays`() {
        assumeTrue(File("/usr/bin/unzip").canExecute(), "this computer has no unzip")
        val sdk = AndroidSdk(repository)
        val archive = sdk.archives.first()
        fun zip(text: String) = File(dir, "archive.zip").also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("${archive.top}/android.jar"))
                zip.write(text.toByteArray())
            }
        }
        for (text in listOf("first", "second")) sdk.install(archive, zip(text), File(dir, "sdk"))
        assertEquals("first", File(dir, "sdk/platforms/android-34/android.jar").readText())
        assertEquals(listOf("platforms"), File(dir, "sdk").list()!!.toList())
    }
}
