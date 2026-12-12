// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.io.OutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.time.LocalDateTime
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.system.exitProcess

/**
 * The APK step of the build (was apps/build_apk.sh, ported with the same tool calls and arguments): a signed APK on any
 * host, without the Android Gradle Plugin and without network. The same sources give the same bytes on every host: no
 * step takes the order in which the file system lists a folder (APFS on the Mac and ext4 on the build hosts list the
 * same folder in two orders) or the process umask (022 on the Mac, 002 on the build hosts): javac reads the sources in
 * byte order of their path, classes.jar is written here in byte order with fixed times, the dex and native library
 * entries go in by name with a fixed time and mode.
 *
 * APP_DIR layout:
 *  - AndroidManifest.xml: required (package="..."; versionCode/Name optional, defaults 1 / 1.0)
 *  - res/: optional Android resources
 *  - assets/: optional. Fonts (.ttf .otf .ttc) are stored uncompressed: Typeface.Builder then maps them from the APK
 *    (one shared, clean copy) instead of inflating a private copy for every typeface it builds (Font.Builder
 *    createBuffer: openFd works only on stored entries)
 *  - src/ (any .java file below it): optional; without Java sources the APK is resource-only (RRO etc.), and the manifest must then say
 *    <application android:hasCode="false"/>
 *  - stub/: optional, RRO only: AndroidManifest.xml + res/ + ids.txt (aapt2 stable ids) describing a few resources of
 *    the overlay's target. It is linked as a shared library (--shared-lib) and passed with -I, so the overlay can say
 *    @*target.pkg:type/name and aapt2 writes dynamic references (library id 0x02 -> target package). At runtime
 *    AssetManager2 maps that library id to the target, so the overlay can reuse target resources without overriding
 *    them. ids.txt must list the target's real ids (0x00 package byte); the stub itself never ships.
 *  - lib/<abi>/<name>.so: optional prebuilt JNI libraries (abi = arm64-v8a, armeabi-v7a, x86, x86_64). They are stored
 *    uncompressed and 16 KB page-aligned (zipalign -P 16) so they load straight from the APK; the manifest must then
 *    say <application android:extractNativeLibs="false">. Without lib/ nothing changes (zipalign -p 4).
 *
 * Pipeline: aapt2 compile + link (-I android-34 android.jar, min/target SDK 34) -> javac (-source/-target 17 against
 * Android's own java.base, classpath = our framework header jar, then android.jar; sources in byte order) ->
 * classes.jar (entries in byte order, 1980 times) -> d8 (--min-api 34) ->
 * classes.dex stored uncompressed -> zipalign -p 4 -> apksigner (v2 + v3) with the image's platform key ->
 * apksigner verify, certificate check.
 *
 * Settings (the environment of the caller, all optional):
 *  - ANDROID_SDK: default ~/Library/Android/sdk; BUILD_TOOLS: default $ANDROID_SDK/build-tools/36.0.0;
 *    PLATFORM: default android-34
 *  - JAVA_HOME: default /usr/libexec/java_home -v 21, else -v 17
 *  - KEY_PK8 KEY_PEM: default apps/sdk/platform.pk8 + platform.x509.pem; HEADERS_JAR: default
 *    apps/sdk/framework-full-headers.jar
 *  - VERSION_CODE VERSION_NAME: used only if the manifest has none (aapt2 never overrides)
 *  - BUILD_DIR: default APP_DIR/build (wiped at start); MIN_SDK TARGET_SDK: default 34 / 34
 *  - TMDB_KEY_FILE (Lumen Home): a file with a TMDB v3 API key. Its first word is written to
 *    $BUILD_DIR/secret-assets/tmdb_key and packed as the APK asset tmdb_key; it never goes into the source tree and is
 *    never printed. Unset: no key, the feature is off.
 *
 * Used in-process by the APK tasks (ApkSetTask) and, through the launcher apps/build_apk.sh, by the scripts that still
 * call it (tools/release/gate.py, tools/release/z9x_gate.sh, test suites).
 */
class ApkBuilder(
    /** gsi/apps: the folder of apps/sdk and the app checks (check_global_keys.py, check_hal_callers.py). */
    private val apps: File,
    /** The settings above; normally System.getenv() plus the caller's own. */
    private val env: Map<String, String>,
    /** Where the build's own lines and every tool's output go. */
    private val out: PrintStream,
) {
    class Failure(message: String) : Exception(message)

    private fun die(msg: String): Nothing = throw Failure("build_apk: $msg")

    private fun log(msg: String) = out.println("build_apk: $msg")

    private fun setting(key: String, default: String): String = env[key]?.takeIf { it.isNotEmpty() } ?: default

    private var childEnv: Map<String, String> = emptyMap()

    /** A tool run with every line to [out]; returns its exit code. */
    private fun run(cmd: List<String>, dir: File? = null, extra: Map<String, String> = emptyMap(), quiet: Boolean = false,
                    stdin: List<String>? = null): Int {
        val pb = ProcessBuilder(cmd).redirectErrorStream(true)
        if (dir != null) pb.directory(dir)
        pb.environment().clear()
        pb.environment().putAll(childEnv)
        pb.environment().putAll(extra)
        val p = pb.start()
        if (stdin != null) p.outputStream.bufferedWriter().use { w -> stdin.forEach { w.write(it); w.write("\n") } } else p.outputStream.close()
        val sink: OutputStream = if (quiet) OutputStream.nullOutputStream() else out
        p.inputStream.use { it.copyTo(sink) }
        out.flush()
        return p.waitFor()
    }

    private fun must(cmd: List<String>, dir: File? = null, extra: Map<String, String> = emptyMap()) {
        val rc = run(cmd, dir, extra)
        if (rc != 0) die("${File(cmd[0]).name} exited $rc")
    }

    /** The stdout of a tool (stderr to [out]), or null when it fails. */
    private fun capture(cmd: List<String>): String? {
        val pb = ProcessBuilder(cmd)
        pb.environment().clear()
        pb.environment().putAll(childEnv)
        val p = pb.start()
        p.outputStream.close()
        val err = Thread { p.errorStream.use { it.copyTo(out) } }
        err.start()
        val text = p.inputStream.bufferedReader().readText()
        err.join()
        return if (p.waitFor() == 0) text else null
    }

    /** Builds APP_DIR into outApk (default APP_DIR/<name>.apk). */
    fun build(appDir: File, outApk: File?) {
        if (!appDir.isDirectory) die("no such dir: $appDir")
        val app = appDir.absoluteFile.normalize()
        val apk = (outApk ?: File(app, app.name + ".apk")).absoluteFile.normalize()
        val home = System.getProperty("user.home")
        val sdk = setting("ANDROID_SDK", "$home/Library/Android/sdk")
        val bt = setting("BUILD_TOOLS", "$sdk/build-tools/36.0.0")
        val platform = setting("PLATFORM", "android-34")
        val aj = "$sdk/platforms/$platform/android.jar"
        val core = "$sdk/platforms/$platform/core-for-system-modules.jar"
        val sdkDir = File(apps, "sdk")
        val headers = setting("HEADERS_JAR", File(sdkDir, "framework-full-headers.jar").path)
        val keyPk8 = setting("KEY_PK8", File(sdkDir, "platform.pk8").path)
        val keyPem = setting("KEY_PEM", File(sdkDir, "platform.x509.pem").path)
        val minSdk = setting("MIN_SDK", "34")
        val targetSdk = setting("TARGET_SDK", "34")
        val b = File(setting("BUILD_DIR", File(app, "build").path)).absoluteFile.normalize()

        var javaHome = env["JAVA_HOME"] ?: ""
        if (javaHome.isEmpty()) {
            javaHome = listOf("21", "17").firstNotNullOfOrNull { v ->
                if (File("/usr/libexec/java_home").canExecute()) {
                    childEnv = env
                    capture(listOf("/usr/libexec/java_home", "-v", v))?.trim()?.takeIf { it.isNotEmpty() }
                } else null
            } ?: ""
        }
        if (javaHome.isEmpty() || !File(javaHome, "bin/javac").canExecute()) die("need a JDK 17+ (set JAVA_HOME)")
        // d8 and apksigner are wrappers that run 'java' from PATH
        childEnv = env + mapOf("JAVA_HOME" to javaHome, "PATH" to "$javaHome/bin:" + (env["PATH"] ?: ""))

        for (f in listOf(File(app, "AndroidManifest.xml").path, aj, keyPk8, keyPem, "$bt/aapt2", "$bt/d8", "$bt/zipalign", "$bt/apksigner")) {
            if (!File(f).exists()) die("missing $f")
        }
        val manifest = File(app, "AndroidManifest.xml").readText()

        val src = File(app, "src")
        val hasCode = src.isDirectory && src.walk().any { it.isFile && it.name.endsWith(".java") }
        if (!hasCode && !manifest.contains("hasCode=\"false\"")) {
            die("no Java sources, so the manifest must have <application android:hasCode=\"false\"/>")
        }

        // optional native libraries: only ABI dirs with .so files, and the manifest must not extract them
        val lib = File(app, "lib")
        val hasLibs = lib.isDirectory && lib.walk().any { it.isFile && it.name != ".DS_Store" }
        if (hasLibs) {
            if (!manifest.contains("android:extractNativeLibs=\"false\"")) {
                die("lib/ has native libraries, so the manifest must have android:extractNativeLibs=\"false\"")
            }
            for (d in (lib.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }.sortedBy { it.name }) {
                if (!d.isDirectory) die("lib/ may only contain ABI directories: ${d.name}")
                if (d.name !in ABIS) die("lib/${d.name}: unknown ABI")
            }
            val bad = lib.walk().filter { it != lib && it.parentFile != lib && it.name != ".DS_Store" }
                .firstOrNull { !it.isFile || !it.name.endsWith(".so") }
            if (bad != null) die("lib/<abi>/ may only contain .so files: $bad")
        }

        // a framework RRO that replaces xml/global_keys: a typo there silently drops remote keys, so validate it like
        // GlobalKeyManager would read it (gsi/apps/check_global_keys.py)
        val globalKeys = File(app, "res/xml/global_keys.xml")
        val keysCheck = File(apps, "check_global_keys.py")
        if (globalKeys.isFile && keysCheck.isFile) {
            val kc = File(apps, "../build/aosp14_keycodes.txt")
            val cmd = listOf("python3", keysCheck.path, globalKeys.path) + if (kc.isFile) listOf(kc.path) else emptyList()
            if (run(cmd) != 0) die("global_keys.xml check failed")
        }

        // a lumen-menu profile names only ids of the module's FeatureId: an unknown one shows no menu on the device
        // (gsi/apps/core/lumen-menu/tools/menu_ids.py)
        val menu = File(app, "assets/lumen_menu/menu.json")
        val featureId = File(app, "src/org/lumen/menu/FeatureId.java")
        if (menu.isFile && featureId.isFile) {
            if (run(listOf("python3", File(apps, "core/lumen-menu/tools/menu_ids.py").path, featureId.path, menu.path)) != 0) {
                die("menu.json check failed")
            }
        }

        // org.lumen.projector: every HAL method that transacts must have a reviewed caller outside hal/ (no dead
        // whitelist entries in the dex; gsi/apps/check_hal_callers.py)
        if (File(app, "src/org/lumen/projector/hal/GmpfClient.java").isFile) {
            val hc = File(apps, "check_hal_callers.py")
            if (!hc.isFile) die("missing $hc")
            if (run(listOf("python3", hc.path, src.path)) != 0) die("HAL caller check failed")
        }

        b.deleteRecursively()
        b.mkdirs()
        apk.parentFile.mkdirs()

        val tmdb = env["TMDB_KEY_FILE"] ?: ""
        val secret = File(b, "secret-assets")
        if (tmdb.isNotEmpty()) {
            if (!File(tmdb).canRead()) die("TMDB_KEY_FILE is not readable")
            secret.mkdirs()
            val first = File(tmdb).readText().substringBefore('\n')
            val word = first.trimStart(' ', '\t').split(Regex("[ \t]+"))[0]
            val f = File(secret, "tmdb_key")
            f.writeText(word)
            Files.setPosixFilePermissions(f.toPath(), setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE))
            if (f.length() == 0L) die("TMDB_KEY_FILE is empty")
            log("TMDB key packed as asset tmdb_key (value not shown)")
        }

        // 1) resources
        val res = File(app, "res")
        var flat: File? = null
        if (res.isDirectory && res.walk().any { it.isFile }) {
            log("aapt2 compile res/")
            must(listOf("$bt/aapt2", "compile", "--dir", res.path, "-o", File(b, "res.zip").path))
            flat = File(b, "res.zip")
        }

        var stub: File? = null
        val stubManifest = File(app, "stub/AndroidManifest.xml")
        if (stubManifest.isFile) {
            if (hasCode) die("stub/ is only for resource-only overlays")
            log("aapt2 stub library from stub/ (target ids from stub/ids.txt)")
            must(listOf("$bt/aapt2", "compile", "--dir", File(app, "stub/res").path, "-o", File(b, "stub-res.zip").path))
            must(listOf("$bt/aapt2", "link", "--shared-lib", "-o", File(b, "stub.apk").path, "-I", aj, "--manifest",
                stubManifest.path, "--stable-ids", File(app, "stub/ids.txt").path, File(b, "stub-res.zip").path))
            stub = File(b, "stub.apk")
        }

        log("aapt2 link (min $minSdk, target $targetSdk)")
        val link = mutableListOf("$bt/aapt2", "link", "-o", File(b, "base.apk").path, "-I", aj, "--manifest",
            File(app, "AndroidManifest.xml").path, "--min-sdk-version", minSdk, "--target-sdk-version", targetSdk,
            "--version-code", setting("VERSION_CODE", "1"), "--version-name", setting("VERSION_NAME", "1.0"),
            "-0", ".ttf", "-0", ".otf", "-0", ".ttc")
        if (stub != null) link += listOf("-I", stub.path)
        if (File(app, "assets").isDirectory) link += listOf("-A", File(app, "assets").path)
        if (secret.isDirectory) link += listOf("-A", secret.path)
        if (hasCode) link += listOf("--java", File(b, "gen").path)
        // R_EXTRA_PACKAGES (optional, one Java package per line): R classes for these packages too, for shared module
        // code that imports another package's R (apps/core/lumen-menu uses org.lumen.projector.R)
        val extra = File(app, "R_EXTRA_PACKAGES")
        if (hasCode && extra.isFile) {
            val xp = lines(extra).filter { !it.startsWith("#") && it.isNotEmpty() }.joinToString(":")
            if (xp.isNotEmpty()) link += listOf("--extra-packages", xp)
        }
        if (flat != null) link += flat.path
        must(link)

        var current = File(b, "base.apk")
        if (hasCode) {
            if (!File(headers).exists()) die("missing $headers")
            if (!File(core).exists()) die("missing $core")

            // 2) java.base of Android (core-for-system-modules.jar) as a javac --system image, built once and cached
            //    next to the keys. Without it javac -source 17 would compile java.* calls against the host JDK's
            //    java.base and could reference methods Android does not have. Only the JDK 21 image is committed
            //    (apps/sdk, the pins are built with it); another JDK's image is a local cache under build/sdk.
            val jv = (capture(listOf("$javaHome/bin/jlink", "--version")) ?: die("jlink --version failed")).trim().substringBefore('.')
            val sysmod = if (jv == "21") File(sdkDir, "system-modules-$platform-jdk$jv")
            else File(apps, "../build/sdk/system-modules-$platform-jdk$jv")
            if (!File(sysmod, "lib/modules").isFile || !File(sysmod, "lib/jrt-fs.jar").isFile) {
                systemImage(b, javaHome, jv, core, sysmod)
            }

            // 3) javac, the sources in byte order (src/, then gen/). Argfile entries are quoted because the project path
            //    has spaces.
            val sources = javaFiles(src) + javaFiles(File(b, "gen"))
            File(b, "sources.txt").writeText(sources.joinToString("") { "\"${it.path}\"\n" })
            log("javac ${sources.size} files (-source/-target 17)")
            File(b, "classes").mkdirs()
            must(listOf("$javaHome/bin/javac", "--system", sysmod.path, "-XDstringConcat=inline", "-source", "17",
                "-target", "17", "-encoding", "UTF-8", "-proc:none", "-g", "-Xlint:-options", "-classpath", "$headers:$aj",
                "-d", File(b, "classes").path, "@" + File(b, "sources.txt").path))
            classesJar(File(b, "classes"), File(b, "classes.jar"))

            // 4) d8
            log("d8 --min-api $minSdk")
            File(b, "dex").mkdirs()
            must(listOf("$bt/d8", "--release", "--min-api", minSdk, "--lib", aj, "--classpath", headers, "--output",
                File(b, "dex").path, File(b, "classes.jar").path))
            if (!File(b, "dex/classes.dex").isFile) die("d8 produced no classes.dex")

            // 5) add classes*.dex, stored (not deflated) so ART can map it from /system directly, with a fixed
            //    timestamp (as aapt2 does) and a fixed mode, so the same sources give a byte-identical APK
            File(b, "base.apk").copyTo(File(b, "code.apk"))
            val dex = (File(b, "dex").listFiles() ?: emptyArray()).map { it.name }
                .filter { it.startsWith("classes") && it.endsWith(".dex") }.sorted()
            for (d in dex) fixEntry(File(b, "dex/$d"))
            must(listOf("zip", "-q", "-0", "-X", File(b, "code.apk").path) + dex, dir = File(b, "dex"), extra = UTC)
            current = File(b, "code.apk")
        }

        // 5b) lib/<abi>/<name>.so, stored (not deflated) with a fixed timestamp and mode, no directory entries
        val align: List<String>
        val native = File(b, "native")
        if (hasLibs) {
            native.mkdirs()
            must(listOf("cp", "-R", lib.path, File(native, "lib").path))
            native.walk().filter { it.name == ".DS_Store" }.toList().forEach { it.delete() }
            current.copyTo(File(b, "libs.apk"))
            val libs = File(native, "lib").walk().filter { it.isFile }.map { it.relativeTo(native).path }.toList()
            log("add ${libs.size} native libraries (stored)")
            for (f in libs) fixEntry(File(native, f))
            val rc = run(listOf("zip", "-q", "-0", "-X", "-D", File(b, "libs.apk").path, "-@"), dir = native, extra = UTC,
                stdin = libs.sortedWith(C_ORDER))
            if (rc != 0) die("zip exited $rc")
            current = File(b, "libs.apk")
            align = listOf("-P", "16")   // 16 KB page alignment of the stored .so files (also satisfies 4 KB devices)
        } else {
            align = listOf("-p")         // 4 KB page alignment of stored .so files (none here); the original behaviour
        }

        // 6) zipalign + sign
        log("zipalign ${align.joinToString(" ")} 4")
        must(listOf("$bt/zipalign") + align + listOf("-f", "4", current.path, File(b, "aligned.apk").path))
        log("apksigner sign (v2 + v3, ${File(keyPem).name})")
        must(listOf("$bt/apksigner", "sign", "--key", keyPk8, "--cert", keyPem, "--v1-signing-enabled", "false",
            "--v2-signing-enabled", "true", "--v3-signing-enabled", "true", "--out", apk.path, File(b, "aligned.apk").path))
        File(apk.path + ".idsig").delete()

        // 7) checks
        if (run(listOf("$bt/zipalign", "-c") + align + listOf("4", apk.path), quiet = true) != 0) {
            die("zipalign check (${align.joinToString(" ")}) failed for $apk")
        }
        val entries = ZipFile(apk).use { z -> z.entries().toList().map { it.name to (it.method == ZipEntry.STORED) } }
        if (hasLibs) {
            val nlib = File(native, "lib").walk().count { it.isFile }
            val nstored = entries.count { it.first.startsWith("lib/") && it.second }
            if (nstored != nlib) die("expected $nlib stored lib/ entries, found $nstored")
            val want = (File(native, "lib").list() ?: emptyArray()).sortedWith(C_ORDER).joinToString(" ")
            val badging = capture(listOf("$bt/aapt2", "dump", "badging", apk.path)) ?: ""
            val got = badging.lines().firstOrNull { it.startsWith("native-code: ") }?.removePrefix("native-code: ")
                ?.replace("'", "")?.split(" ")?.filter { it.isNotEmpty() }?.sortedWith(C_ORDER)?.joinToString(" ") ?: ""
            if (want != got) die("native-code is '$got', expected '$want'")
            log("native-code: $got ($nlib libraries stored, 16 KB aligned)")
        }
        val fonts = entries.filter { FONT.containsMatchIn(it.first) }
        if (fonts.isNotEmpty()) {
            val stored = fonts.count { it.second }
            if (stored != fonts.size) die("expected ${fonts.size} stored font entries, found $stored")
            log("fonts: ${fonts.size} stored")
        }
        if (run(listOf("$bt/apksigner", "verify", "--min-sdk-version", minSdk, apk.path)) != 0) die("apksigner verify failed")
        val want = certSha(File(keyPem))
        val certs = capture(listOf("$bt/apksigner", "verify", "--print-certs", apk.path)) ?: ""
        val got = certs.lines().firstOrNull { it.startsWith(SIGNER) }?.removePrefix(SIGNER) ?: ""
        if (want != got) die("signer $got is not $want")
        log("OK $apk")
        log("   signer SHA-256 $got")
    }

    /**
     * A file that zip adds: the zip format's first time and a fixed mode, 0755 when its owner may run it (a native
     * library of the checkout), else 0644. zip stores the file's mode in the entry, and d8 writes classes.dex with the
     * mode the process umask leaves: 0644 on the Mac (umask 022), 0664 on the build hosts (umask 002), so every APK
     * with code differed by those bytes between the Mac and a host.
     */
    private fun fixEntry(f: File) {
        f.setLastModified(EPOCH_1980)
        val exec = PosixFilePermission.OWNER_EXECUTE in Files.getPosixFilePermissions(f.toPath())
        Files.setPosixFilePermissions(f.toPath(), if (exec) MODE_EXEC else MODE_FILE)
    }

    /** The javac --system image of Android's java.base (core-for-system-modules.jar), built once. */
    private fun systemImage(b: File, javaHome: String, jv: String, core: String, sysmod: File) {
        log("building javac system image $sysmod (one time)")
        sysmod.parentFile.mkdirs()
        val w = File(b, "sysmod")
        val cls = File(w, "cls")
        listOf(cls, File(w, "mi"), File(w, "jmods")).forEach { it.mkdirs() }
        must(listOf("$javaHome/bin/jar", "xf", core), dir = cls)
        File(cls, "META-INF").deleteRecursively()
        val pkgs = cls.walk().filter { it.isFile && it.name.endsWith(".class") }
            .map { it.parentFile.relativeTo(cls).path.replace('/', '.') }.toSortedSet(C_ORDER)
        File(w, "mi/module-info.java").writeText("module java.base {\n" + pkgs.joinToString("") { "    exports $it;\n" } + "}\n")
        must(listOf("$javaHome/bin/javac", "--system=none", "--patch-module=java.base=$core", "-d", cls.path,
            File(w, "mi/module-info.java").path))
        must(listOf("$javaHome/bin/jmod", "create", "--module-version", jv, "--target-platform", "LINUX-OTHER",
            "--class-path", cls.path, File(w, "jmods/java.base.jmod").path))
        val tmp = File(sysmod.path + ".tmp")
        tmp.deleteRecursively()
        must(listOf("$javaHome/bin/jlink", "--module-path", File(w, "jmods").path, "--add-modules", "java.base",
            "--output", tmp.path, "--disable-plugin", "system-modules"))
        File(javaHome, "lib/jrt-fs.jar").copyTo(File(tmp, "lib/jrt-fs.jar"))
        sysmod.deleteRecursively()
        if (!tmp.renameTo(sysmod)) die("cannot move $tmp to $sysmod")
    }

    /**
     * The .java files under dir (what `find DIR -name '*.java' -type f` finds) in byte order of their path below dir
     * (LC_ALL=C sort), never in the order the file system lists a folder: javac's input order reaches the class files
     * and the dex, so the pins built on the Mac (APFS) did not rebuild on a build host (ext4).
     */
    private fun javaFiles(dir: File): List<File> {
        if (!dir.isDirectory) return emptyList()
        val outList = mutableListOf<File>()
        fun visit(d: File) {
            Files.newDirectoryStream(d.toPath()).use { s ->
                for (p in s) {
                    val f = p.toFile()
                    if (Files.isSymbolicLink(p)) continue   // find neither follows a linked folder nor lists a link
                    if (f.isDirectory) visit(f) else if (f.isFile && f.name.endsWith(".java")) outList += f
                }
            }
        }
        visit(dir)
        return outList.sortedWith(compareBy(C_ORDER) { it.relativeTo(dir).path.replace(File.separatorChar, '/') })
    }

    /**
     * classes.jar for d8 from the class files under dir: one entry per file in byte order of its path, no folder
     * entries, no manifest, each entry with the zip format's first time. `jar cf` took the order in which the file
     * system lists the folders and the times of the build, so d8 read the classes in a host's own order.
     */
    private fun classesJar(dir: File, jar: File) {
        val files = dir.walk().filter { it.isFile }.map { it.relativeTo(dir).path.replace(File.separatorChar, '/') to it }
            .sortedWith(compareBy(C_ORDER) { it.first }).toList()
        if (files.isEmpty()) die("javac produced no class files")
        ZipOutputStream(jar.outputStream().buffered()).use { z ->
            for ((name, f) in files) {
                val e = ZipEntry(name)
                e.timeLocal = ZIP_FIRST_TIME
                z.putNextEntry(e)
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
    }

    private fun lines(f: File): List<String> {
        val t = f.readText()
        return if (t.isEmpty()) emptyList() else t.removeSuffix("\n").split("\n")
    }

    companion object {
        private val ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        private val FONT = Regex("(?i)\\.(ttf|otf|ttc)$")
        private const val SIGNER = "Signer #1 certificate SHA-256 digest: "
        /** 1980-01-01 00:00 UTC, the zip format's first time (touch -t 198001010000 with TZ=UTC0). */
        private const val EPOCH_1980 = 315532800000L
        /** The same time as a zip entry's local time (classes.jar; no time zone involved). */
        private val ZIP_FIRST_TIME: LocalDateTime = LocalDateTime.of(1980, 1, 1, 0, 0)
        /** The modes of the entries zip adds (fixEntry): what a umask of 022 gives, the Mac's. */
        private val MODE_FILE: Set<PosixFilePermission> = PosixFilePermissions.fromString("rw-r--r--")
        private val MODE_EXEC: Set<PosixFilePermission> = PosixFilePermissions.fromString("rwxr-xr-x")
        private val UTC = mapOf("TZ" to "UTC0")
        /** Byte order of the names (LC_ALL=C sort). */
        val C_ORDER: Comparator<String> = Comparator { a, b -> compareBytes(a.toByteArray(), b.toByteArray()) }

        private fun compareBytes(a: ByteArray, b: ByteArray): Int {
            for (i in 0 until minOf(a.size, b.size)) {
                val c = (a[i].toInt() and 0xff) - (b[i].toInt() and 0xff)
                if (c != 0) return c
            }
            return a.size - b.size
        }

        /** sha256 of a certificate's DER encoding (as `openssl x509 -outform DER | shasum -a 256`). */
        fun certSha(pem: File): String {
            val cert = pem.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
            return MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { String.format(Locale.ROOT, "%02x", it) }
        }
    }
}

/**
 * `java -cp <build-logic> org.lumen.gradle.BuildApk APP_DIR [OUT_APK]`: the APK step for the scripts that still call
 * apps/build_apk.sh (its launcher); people use ./gradlew apk, apks or :apps:<Folder>:assemble. Exit 0 with the APK
 * built and checked, 1 otherwise (the reason on stderr).
 */
object BuildApk {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.isEmpty() || args.size > 2) {
            System.err.println("build_apk: usage: build_apk.sh APP_DIR [OUT_APK]")
            exitProcess(1)
        }
        val apps = File(System.getProperty("lumen.apps") ?: error("lumen.apps not set (apps/build_apk.sh sets it)"))
        val cwd = File(System.getProperty("user.dir"))
        val outApk = args.getOrNull(1)?.let { if (File(it).isAbsolute) File(it) else File(cwd, it) }
        val appDir = File(args[0]).let { if (it.isAbsolute) it else File(cwd, args[0]) }
        try {
            ApkBuilder(apps, System.getenv(), System.out).build(appDir, outApk)
        } catch (e: ApkBuilder.Failure) {
            System.out.flush()
            System.err.println(e.message)
            exitProcess(1)
        }
        System.out.flush()
        exitProcess(0)
    }
}
