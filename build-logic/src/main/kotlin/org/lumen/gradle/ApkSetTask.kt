// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.io.FileOutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.util.Collections
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction

/**
 * The APKs of a model or of an app folder (`apk`, `apks`, `:apps:<Folder>:assemble`; docs/repo/PIPELINE.md stage 4
 * and 6). One implementation for every key: what tools/devices/build_apps.sh (image keys) and tools/gradle/build_app.py
 * (test key) did, per app:
 *  1. the app's source folder (apps/<name>, or its row of apps/app_dirs.tsv: tools/devices/assemble_app.py --app-dir);
 *  2. the recipe (the model's devices/<m>/app/<name>.layers, else the app's own stand-alone app.layers; none while a
 *     recipe is still in compare mode), assembled by tools/devices/assemble_app.py into a scratch tree;
 *  3. an app whose native libraries are not in git (apps/<dir>/jni/LIBS.sha256, the AirPlay receiver) and that has no
 *     lib/ here takes them from its released pin devices/g0082/pins/<name>.apk, file by file (tools/libs_from_pin.sh);
 *  4. the version of an app whose manifest names none: the version line of the model's recipe, else the folder's
 *     apps/<dir>/BUILD_VERSION "CODE NAME" (tools/devices/assemble_app.py build_version);
 *  5. the APK step (ApkBuilder: aapt2, javac, d8, zipalign, apksigner, the port of apps/build_apk.sh), then the signer
 *     must be the expected certificate;
 *  6. every HAL app of an aidl-table model (hal_app, hal_more) passes tools/devices/check_hal.py --dex on its APK;
 *  7. the TMDB key (Lumen Home's posters, showcase and Continue art read the asset tmdb_key): the apps of
 *     [TMDB_KEY_APPS] get it, on every model alike, from TMDB_KEY_FILE of the caller (set empty: no key), else
 *     -Plumen.tmdbKeyFile=FILE, else ~/.lumen-keys/tmdb.txt; no other APK gets it, whatever the host's environment
 *     holds. With the release keys an app of that list without a key is red (a Home that shows no posters on a
 *     model is a release bug), unless -Plumen.noTmdbKey=true says it is a proof. A build host without the file takes
 *     the key as a RAM file (TMDB_KEY_FILE), never a copy under the tree.
 *
 * Keys (-Plumen.keys):
 *  - `test` (default): the public test key apps/sdk/platform.pk8 (or KEY_PK8 / KEY_PEM from the environment); `apks`
 *    builds every app of the model's image (build.conf apps=, else device.conf apps=), the compile check of CI;
 *  - `release`: the model's platform key, read on the Mac only (the registry's keys_dir, -Plumen.keysDir=DIR for a
 *    test key folder in a proof); `apks` builds the apps the model signs itself (device.conf apps=) and refuses a
 *    certificate that is not the model's or that is another model's or a test key's (rule S1). The private key is
 *    never copied.
 * Writes OUT/<name>.apk and nothing else into OUT (the folder an image stages from), and into REPORT one log per app
 * and APKS ("<name> <sha256>" per APK, sorted). Red when any app is red; an app whose untracked input this host lacks
 * is SKIP with -Plumen.skipMissingInputs=true.
 */
abstract class ApkSetTask : DefaultTask() {
    @get:Internal
    abstract val gsi: Property<File>

    /** -Pmodel= as given (code, registry folder or old name); absent for an app folder's own build. */
    @get:Input
    @get:Optional
    abstract val model: Property<String>

    /**
     * An app folder (:apps:<Folder>:assemble: its name below apps/; :support:<Folder>:assemble: support/apps/<Folder>):
     * its own build, or every app of the model built from it.
     */
    @get:Input
    @get:Optional
    abstract val folder: Property<String>

    /** APK names of the model (apk -Papp=). */
    @get:Input
    abstract val apps: ListProperty<String>

    /** Every app of the model (apks). */
    @get:Input
    abstract val all: Property<Boolean>

    /** test or release (-Plumen.keys). */
    @get:Input
    abstract val keys: Property<String>

    /** release keys from this folder instead of the registry's keys_dir (-Plumen.keysDir; proofs and tests). */
    @get:Input
    @get:Optional
    abstract val keysDir: Property<String>

    /** The output folder: the APKs only; `{code}` = the model code as given. */
    @get:Input
    abstract val out: Property<String>

    /** The logs and the APKS listing; `{code}` as in out. */
    @get:Input
    abstract val report: Property<String>

    @get:Input
    abstract val skipMissingInputs: Property<Boolean>

    /** Apps built at the same time (-Plumen.jobs, default 1). */
    @get:Input
    abstract val jobs: Property<Int>

    /** A TMDB key file (-Plumen.tmdbKeyFile), taken when the environment has no TMDB_KEY_FILE. */
    @get:Input
    @get:Optional
    abstract val tmdbKeyFile: Property<String>

    /** -Plumen.noTmdbKey=true: a release build of an app that reads the TMDB key may go without it (a proof). */
    @get:Input
    abstract val noTmdbKey: Property<Boolean>

    init {
        outputs.upToDateWhen { false }
        apps.convention(emptyList())
        all.convention(false)
        keys.convention("test")
        skipMissingInputs.convention(false)
        jobs.convention(1)
        noTmdbKey.convention(false)
    }

    @TaskAction
    fun build() {
        val root = gsi.get()
        val given = model.orNull
        val c = given?.let { ModelRegistry(root).folder(it) }
        val reg = Registry(root, c)
        val release = when (keys.get()) {
            "release" -> true
            "test" -> false
            else -> throw GradleException("-Plumen.keys is test or release, not ${keys.get()}")
        }
        if (release && c == null) throw GradleException("release keys belong to a model: give -Pmodel=<code>")
        val outDir = File(out.get().replace("{code}", given?.lowercase(Locale.ROOT) ?: ""))
        val repDir = File(report.get().replace("{code}", given?.lowercase(Locale.ROOT) ?: ""))

        val jobsList = mutableListOf<Pair<String, String>>()   // (APK name, source folder relative to the tree)
        if (folder.isPresent) {
            val g = folder.get().trim('/')
            val f = if (g.startsWith("support/")) g else "apps/$g"   // an app of apps/ by its name, a developer app by its path
            if (c == null) {
                // a folder only models' recipes build (no stand-alone app.layers) has no build of its own
                if (!File(root, "$f/app.layers").isFile) {
                    val users = reg.recipeUsers(f)
                    if (users.isNotEmpty()) {
                        println("SKIP $f builds only through a model's recipe (" + users.take(4).joinToString(" ") +
                            (if (users.size > 4) " ..." else "") + "): give -Pmodel=<code>")
                        return
                    }
                }
                jobsList += File(f).name to f
            } else {
                for (n in reg.imageApps()) {
                    val d = reg.appDir(n)
                    if (d == f || d.startsWith("$f/")) jobsList += n to d
                }
                if (jobsList.isEmpty()) {
                    println("build_app: $c ships no app built from $f")
                    return
                }
            }
        } else if (c != null && (all.get() || apps.get().isNotEmpty())) {
            val names = if (!all.get()) apps.get() else if (release) reg.get("apps").split(Regex("\\s+")).filter { it.isNotEmpty() } else reg.imageApps()
            if (names.isEmpty()) {
                throw GradleException(if (release) "$c lists no apps (apps= in devices/$c/device.conf)" else "build_app: $c lists no apps")
            }
            if (release && !all.get()) {   // -Papp with the release keys: only apps the model signs itself
                val listed = reg.get("apps").split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (listed.isEmpty()) throw GradleException("$c lists no apps (apps= in devices/$c/device.conf)")
                for (n in names) {
                    if (n !in listed) throw GradleException("-Papp=$n: not an app of $c (apps= of devices/$c/device.conf)")
                }
            }
            for (n in names) jobsList += n to reg.appDir(n)
        } else {
            throw GradleException("give -Pmodel=<code> with -Papp=<APK name> or the apks task (./gradlew tasks --group lumen)")
        }

        val key = keyPair(root, c, reg, release)
        Files.createDirectories(outDir.toPath())
        Files.createDirectories(repDir.toPath())
        val work = Files.createTempDirectory(File(System.getenv("TMPDIR") ?: "/tmp").toPath(), "build_app.").toFile()
        val rows = Collections.synchronizedList(mutableListOf<String>())
        val red = Collections.synchronizedList(mutableListOf<String>())
        try {
            val pool = Executors.newFixedThreadPool(maxOf(1, jobs.get()))
            for ((n, d) in jobsList) {
                pool.execute {
                    val log = File(repDir, "$n.log")
                    log.delete()
                    val (state, what) = try {
                        buildOne(root, reg, n, d, c, outDir, work, key, log)
                    } catch (e: Exception) {
                        "RED" to (e.message ?: e.toString())
                    }
                    synchronized(this) {
                        if (state == "RED") {
                            red += n
                            println("RED  $n ($d): $what, last lines of $log:")
                            if (log.isFile) log.readLines().takeLast(25).forEach { println(it) }
                        } else {
                            println(String.format(Locale.ROOT, "%-4s %s (%s) %s", state, n, d, what))
                            if (state == "OK") rows += "$n $what"
                        }
                    }
                }
            }
            pool.shutdown()
            pool.awaitTermination(1, TimeUnit.DAYS)
        } finally {
            work.deleteRecursively()
        }
        File(repDir, "APKS").writeText(rows.sorted().joinToString("") { "$it\n" })
        println("build_app: ${rows.size} built, ${red.size} red" + (if (c == null) "" else " ($c)") + " -> $outDir")
        if (red.isNotEmpty()) throw GradleException("$name: red: " + red.sorted().joinToString(" "))
    }

    /** The key pair, the certificate the APKs must carry and the certificates they must not (release: rule S1). */
    private class Key(val pk8: File, val pem: File, val want: String, val other: Set<String>)

    private fun keyPair(root: File, c: String?, reg: Registry, release: Boolean): Key {
        if (!release) {
            val pk8 = File(System.getenv("KEY_PK8") ?: File(root, "apps/sdk/platform.pk8").path)
            val pem = File(System.getenv("KEY_PEM") ?: File(root, "apps/sdk/platform.x509.pem").path)
            return Key(pk8, pem, certSha(pem), emptySet())
        }
        var kd = keysDir.orNull ?: reg.get("keys_dir")
        if (kd.startsWith("~/")) kd = System.getProperty("user.home") + kd.substring(1)
        val pk8 = File(kd, "platform.pk8")
        val pem = File(root, "devices/$c/certs/platform.x509.pem")
        if (!pk8.isFile) throw GradleException("no platform key $pk8: run tools/devices/gen_device_keys.sh $c first (owner, on the Mac)")
        if (!pem.isFile) throw GradleException("no certificate $pem: run tools/devices/gen_device_keys.sh $c first")
        if (certSha(pem) != certSha(File(kd, "platform.x509.pem"))) throw GradleException("$pem is not the certificate of $pk8")
        // the certificates of the other devices and of the test keys: none may sign an app of this device
        val other = mutableSetOf<String>()
        val certs = listOf(File(root, "apps/sdk/platform.x509.pem")) +
            listOf("tools/sign/testcerts", "tools/play6/certs", "tools/sign/release_certs").flatMap { dir ->
                (File(root, dir).listFiles() ?: emptyArray()).filter { it.name.endsWith(".x509.pem") }.sortedBy { it.name }
            }
        for (f in certs) if (f.isFile) other += certSha(f)
        return Key(pk8, pem, certSha(pem), other)
    }

    private fun buildOne(root: File, reg: Registry, n: String, d: String, c: String?, outDir: File, work: File, key: Key,
                         log: File): Pair<String, String> {
        var src = File(root, d)
        val rcp = reg.recipeOf(n, d)
        // an app the model's recipe builds may have no folder of its own (LumenProjector: devices/g0058/app)
        if (!src.isDirectory && rcp.isEmpty()) return "RED" to "no app dir $d"
        val env = HashMap<String, String>()
        if (rcp.isNotEmpty()) {
            val tree = File(work, "tree/$n")
            val which = if (c != null) listOf("--device", c, "--app", n) else listOf(rcp)
            val rc = Proc.toFile(listOf("python3", "-B", "tools/devices/assemble_app.py", "--root", root.path) + which +
                listOf("--out", tree.path), root, env, log)
            if (rc != 0) return "RED" to "the recipe $rcp does not assemble"
            src = tree
            // an app whose native libraries are not in git: without a lib/ on this host its assembled tree takes them
            // from the released pin devices/g0082/pins/<name>.apk, checked file by file
            if (File(root, "$d/jni/LIBS.sha256").isFile && !File(src, "lib").isDirectory) {
                val pin = File(root, "devices/g0082/pins/$n.apk")
                if (!pin.isFile && skipMissingInputs.get()) {
                    return "SKIP" to "needs $d/lib or the pin devices/g0082/pins/$n.apk (untracked input)"
                }
                val lrc = Proc.toFile(listOf("sh", File(root, "$d/tools/libs_from_pin.sh").path, pin.path, src.path), root, env, log)
                if (lrc != 0) return "RED" to "no lib/ here and devices/g0082/pins/$n.apk does not carry the libraries of $d/jni/LIBS.sha256"
            }
        } else if (!File(src, "AndroidManifest.xml").isFile) {
            return "RED" to "$d has no AndroidManifest.xml and ${c ?: "no model"} no recipe for it: give -Pmodel=<code>"
        }
        env["KEY_PK8"] = key.pk8.path
        env["KEY_PEM"] = key.pem.path
        env["BUILD_DIR"] = File(work, "b/$n").path
        if (d == "apps/installer") {
            // the PC-free installer runs on the stock Android of the projectors (tools/devices/compile_recipes.sh)
            env["MIN_SDK"] = "29"
            env["TARGET_SDK"] = "29"
        }
        // the build version of an app whose manifest has none (build_apk.sh): the version line of the model's recipe,
        // else the app folder's BUILD_VERSION "CODE NAME" (assemble_app.build_version)
        val v = reg.buildVersion(n, d) ?: return "RED" to "cannot read its build version"
        if (v.isNotEmpty()) {
            val w = v.split(" ", limit = 2)
            env["VERSION_CODE"] = w[0]
            env["VERSION_NAME"] = w.getOrElse(1) { "" }
        }
        val apk = File(outDir, "$n.apk")
        // the APK step in-process (ApkBuilder: what apps/build_apk.sh launches), its lines into the app's log
        val stepEnv = HashMap(System.getenv())
        stepEnv.putAll(Host.toolEnv())
        stepEnv.putAll(env)
        // the TMDB key goes to the apps that read it and to no other APK, on every model the same way
        stepEnv.remove("TMDB_KEY_FILE")
        if (d in TMDB_KEY_APPS) {
            val kf = tmdbKeyPath(System.getenv(), tmdbKeyFile.orNull, System.getProperty("user.home"))
            if (kf.isNotEmpty()) stepEnv["TMDB_KEY_FILE"] = kf
            else if (keys.get() == "release" && !noTmdbKey.get()) {
                return "RED" to "no TMDB key for $n: its posters stay off on this model (TMDB_KEY_FILE, -Plumen.tmdbKeyFile or " +
                    "~/.lumen-keys/tmdb.txt; -Plumen.noTmdbKey=true for a proof without it)"
            }
        }
        val failed = PrintStream(FileOutputStream(log, true), true).use { ps ->
            try {
                ApkBuilder(File(root, "apps"), stepEnv, ps).build(src, apk)
                null
            } catch (e: ApkBuilder.Failure) {
                ps.println(e.message)
                e.message
            }
        }
        if (failed != null) return "RED" to "build failed"
        val got = signer(apk)
        if (got != key.want) return "RED" to "signed by $got, not the expected certificate ${key.want} (${key.pem})"
        if (got in key.other) return "RED" to "signed with a certificate of another device or a test key"
        // every HAL app of the model (hal_app and hal_more), each with its own allow list, on its dex
        if (c != null && reg.get("hal_check") == "aidl-table") {
            val more = reg.get("hal_more").split(Regex("\\s+")).filter { it.isNotEmpty() }.map { it.substringBefore(":") }
            if (reg.get("hal_app") == d || d in more) {
                val hrc = Proc.toFile(listOf("python3", "-B", "tools/devices/check_hal.py", "--root", root.path, "--device", c,
                    "--app", d, "--dex", apk.path), root, emptyMap(), log)
                if (hrc != 0) return "RED" to "HAL gate failed on the APK"
            }
        }
        return "OK" to sha256(apk)
    }

    private fun signer(apk: File): String {
        val bt = System.getenv("BUILD_TOOLS") ?: "${Host.androidSdk()}/build-tools/${Host.BUILD_TOOLS}"
        val text = Proc.out(listOf("$bt/apksigner", "verify", "--print-certs", apk.path), apk.parentFile) ?: return "unverified"
        val prefix = "Signer #1 certificate SHA-256 digest: "
        return text.lines().firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.trim() ?: "none"
    }

    /** The registry facts of one model through the existing readers (devices.py, layered.py, assemble_app.py). */
    private class Registry(val root: File, val c: String?) {
        private val cache = HashMap<String, String>()

        @Synchronized
        fun get(key: String): String = cache.getOrPut(key) {
            if (c == null) "" else Proc.out(listOf("python3", "-B", "tools/devices/devices.py", "--root", root.path, "get", c, key), root)?.trim() ?: ""
        }

        /** The apps of the model's image: build.conf apps= (the image recipe, family files resolved), else device.conf apps=. */
        fun imageApps(): List<String> {
            val conf = File(root, "devices/$c/build.conf")
            if (Descriptor.exists(root, conf)) {
                val eff = Proc.out(listOf("python3", "-B", "tools/devices/layered.py", conf.path), root)
                    ?: throw GradleException("tools/devices/layered.py cannot read $conf")
                val apps = eff.lines().lastOrNull { it.startsWith("apps=") }?.removePrefix("apps=")?.trim() ?: ""
                if (apps.isNotEmpty()) return apps.split(Regex("\\s+"))
            }
            return get("apps").split(Regex("\\s+")).filter { it.isNotEmpty() }
        }

        @Synchronized
        fun appDir(n: String): String = cache.getOrPut("dir:$n") {
            Proc.out(listOf("python3", "-B", "tools/devices/assemble_app.py", "--root", root.path, "--app-dir", n), root)?.trim()
                ?: throw GradleException("$n: cannot read apps/app_dirs.tsv")
        }

        /**
         * The recipe of app NAME: the model's (assemble_app.find_recipe), without a model the folder's own stand-alone
         * apps/<dir>/app.layers; "" when there is none or the recipe is still in compare mode.
         */
        fun recipeOf(n: String, d: String): String = Proc.out(listOf("python3", "-B", "-c", RECIPE_OF,
            File(root, "tools/devices").path, root.path, c ?: "", n, d), root)?.trim()
            ?: throw GradleException("$n: cannot read its recipe")

        /** "CODE NAME" of app NAME from folder d (assemble_app.build_version), "" when it has none, null on an error. */
        fun buildVersion(n: String, d: String): String? = Proc.out(listOf("python3", "-B", "-c", BUILD_VERSION_OF,
            File(root, "tools/devices").path, root.path, c ?: "", n, d), root)?.trim()

        /** The models whose recipes build an app from folder f. */
        fun recipeUsers(f: String): List<String> = (Proc.out(listOf("python3", "-B", "-c", RECIPE_USERS,
            File(root, "tools/devices").path, root.path, f), root) ?: "").split(Regex("\\s+")).filter { it.isNotEmpty() }

        companion object {
            const val RECIPE_OF = "import os, sys\n" +
                "sys.path.insert(0, sys.argv[1]); import assemble_app as a\n" +
                "root, c, n, d = sys.argv[2:6]\n" +
                "own = os.path.join(root, d, 'app.layers')\n" +
                "r = a.find_recipe(root, c, n) if c else (own if os.path.isfile(own) else None)\n" +
                "print(r if r and a.parse(root, r, c)['identical'] != 'allow' else '')\n"
            const val BUILD_VERSION_OF = "import sys\n" +
                "sys.path.insert(0, sys.argv[1]); import assemble_app as a\n" +
                "root, c, n, d = sys.argv[2:6]\n" +
                "v = a.build_version(root, c or None, n, d)\n" +
                "print(' '.join(v) if v else '')\n"
            const val RECIPE_USERS = "import sys\n" +
                "sys.path.insert(0, sys.argv[1]); import assemble_app as a\n" +
                "root, f = sys.argv[2:4]\n" +
                "print(' '.join(sorted({c for c, n, _ in a.all_recipes(root) if a.app_dir(root, n) == f})))\n"
        }
    }

    companion object {
        /** App folders whose APK reads the TMDB key asset (Lumen Home: apps/home, tmdb/TmdbKey). */
        val TMDB_KEY_APPS = setOf("apps/home")

        /**
         * The TMDB key file of a build: TMDB_KEY_FILE of the caller (an empty value is "no key", how a keyless proof
         * says so), else the Gradle property -Plumen.tmdbKeyFile, else ~/.lumen-keys/tmdb.txt when this host has it;
         * "" = none.
         */
        fun tmdbKeyPath(env: Map<String, String>, prop: String?, home: String): String {
            env["TMDB_KEY_FILE"]?.let { return it }
            if (!prop.isNullOrEmpty()) return prop
            val f = File(home, ".lumen-keys/tmdb.txt")
            return if (f.canRead()) f.path else ""
        }

        /** sha256 of a certificate's DER encoding (as `openssl x509 -outform DER | sha256sum`). */
        fun certSha(pem: File): String {
            val cert = pem.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
            return hex(MessageDigest.getInstance("SHA-256").digest(cert.encoded))
        }

        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s ->
                val b = ByteArray(1 shl 20)
                while (true) {
                    val n = s.read(b)
                    if (n < 0) break
                    md.update(b, 0, n)
                }
            }
            return hex(md.digest())
        }

        fun hex(b: ByteArray): String = b.joinToString("") { String.format(Locale.ROOT, "%02x", it) }
    }
}
