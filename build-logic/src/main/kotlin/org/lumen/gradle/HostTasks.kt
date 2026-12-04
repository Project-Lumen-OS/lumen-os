// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction

/** Where the host's tools are: the Android SDK and the JDK the APK steps use (apps/build_apk.sh). */
object Host {
    const val BUILD_TOOLS = "36.0.0"
    const val PLATFORM = "android-34"

    val isMac: Boolean get() = System.getProperty("os.name").lowercase().contains("mac")

    /** The Android SDK folder: ANDROID_SDK, ANDROID_HOME, ANDROID_SDK_ROOT, then the usual places of the Mac and llm. */
    fun androidSdk(): File {
        val home = System.getProperty("user.home")
        val c = listOfNotNull(System.getenv("ANDROID_SDK"), System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"),
            "$home/Library/Android/sdk", "$home/lumen-tools/android-sdk").map(::File)
        return c.firstOrNull { File(it, "build-tools").isDirectory || File(it, "cmdline-tools").isDirectory } ?: c.first()
    }

    /**
     * The environment the engines need on any host: ANDROID_SDK for apps/build_apk.sh (its default is the Mac's SDK
     * folder) and, off the Mac, JAVA_HOME = the JDK Gradle runs on when none is set (the Mac picks JDK 21 itself).
     */
    fun toolEnv(): Map<String, String> {
        val env = HashMap<String, String>()
        if (System.getenv("ANDROID_SDK") == null) env["ANDROID_SDK"] = androidSdk().path
        if (System.getenv("JAVA_HOME") == null && !isMac) env["JAVA_HOME"] = System.getProperty("java.home")
        return env
    }
}

/**
 * doctor: what this computer has for the build and what is missing (was `./lumen doctor`): python3, a JDK 17+, git,
 * openssl, zip, the Android SDK parts of the APK step (build-tools 36.0.0, android-34), the framework header jar, and
 * whether this host can sign (the release keys exist only on the Mac; nothing of them is read or printed). Red when a
 * part every build needs is missing; `./gradlew sdk` fetches the SDK parts.
 */
abstract class DoctorTask : DefaultTask() {
    @get:Internal
    abstract val gsi: Property<File>

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun run() {
        val miss = mutableListOf<String>()
        fun line(ok: Boolean, what: String, fix: String = "") {
            println((if (ok) "ok    " else "MISS  ") + what + (if (!ok && fix.isNotEmpty()) "  ($fix)" else ""))
            if (!ok) miss += what
        }
        for (t in listOf("python3", "javac", "git", "openssl", "zip", "unzip")) line(onPath(t), t)
        val java = System.getenv("JAVA_HOME") ?: System.getProperty("java.home")
        val v = Proc.out(listOf("$java/bin/javac", "-version"), gsi.get())?.trim()
            ?: Proc.out(listOf("javac", "-version"), gsi.get())?.trim()
        println("      JDK $java ${v ?: ""}".trimEnd())
        val sdk = Host.androidSdk()
        val bt = File(sdk, "build-tools/${Host.BUILD_TOOLS}")
        val pl = File(sdk, "platforms/${Host.PLATFORM}")
        line(listOf("aapt2", "d8", "zipalign", "apksigner").all { File(bt, it).exists() }, "Android build-tools ${Host.BUILD_TOOLS} in $sdk", "./gradlew sdk")
        line(File(pl, "android.jar").isFile && File(pl, "core-for-system-modules.jar").isFile, "Android platform ${Host.PLATFORM} in $sdk", "./gradlew sdk")
        line(File(gsi.get(), "apps/sdk/framework-full-headers.jar").isFile, "apps/sdk/framework-full-headers.jar", "./gradlew sdk")
        val keys = File(System.getProperty("user.home"), ".lumen-keys").isDirectory
        println("      signing: " + if (keys) "this host holds the release keys (apks -Plumen.keys=release, release)" else "test key only (the release keys stay on the Mac)")
        if (miss.isNotEmpty()) throw GradleException("doctor: missing " + miss.joinToString(", "))
    }

    private fun onPath(tool: String): Boolean =
        (System.getenv("PATH") ?: "").split(File.pathSeparator).any { File(it, tool).canExecute() }
}

/**
 * sdk: the Android SDK parts the APK step compiles and signs with (platform android-34, build-tools 36.0.0), installed
 * by the SDK's own sdkmanager when the host lacks them, and the framework header jar (apps/sdk; a tree that does not
 * carry it fetches it with apps/sdk/fetch.sh). Nothing happens when everything is there.
 */
abstract class SdkTask : DefaultTask() {
    @get:Internal
    abstract val gsi: Property<File>

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun run() {
        val sdk = Host.androidSdk()
        val need = listOf("platforms;${Host.PLATFORM}" to File(sdk, "platforms/${Host.PLATFORM}/android.jar"),
            "build-tools;${Host.BUILD_TOOLS}" to File(sdk, "build-tools/${Host.BUILD_TOOLS}/aapt2"))
            .filter { !it.second.exists() }.map { it.first }
        if (need.isEmpty()) {
            println("ok    Android SDK $sdk (${Host.PLATFORM}, build-tools ${Host.BUILD_TOOLS})")
        } else {
            val mgr = listOf("cmdline-tools/latest/bin/sdkmanager", "tools/bin/sdkmanager").map { File(sdk, it) }.firstOrNull { it.canExecute() }
                ?: throw GradleException("sdk: $sdk lacks ${need.joinToString(" ")} and has no sdkmanager (install the Android command-line tools)")
            println("sdk: installing ${need.joinToString(" ")} into $sdk")
            val pb = ProcessBuilder(listOf(mgr.path, "--sdk_root=${sdk.path}") + need).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            val p = pb.start()
            p.outputStream.bufferedWriter().use { w -> repeat(20) { w.write("y\n") } }
            if (p.waitFor() != 0) throw GradleException("sdk: sdkmanager failed for ${need.joinToString(" ")}")
        }
        val jar = File(gsi.get(), "apps/sdk/framework-full-headers.jar")
        if (!jar.isFile) {
            val fetch = File(gsi.get(), "apps/sdk/fetch.sh")
            if (!fetch.isFile) throw GradleException("sdk: no $jar and no apps/sdk/fetch.sh to fetch it")
            if (Proc.run(listOf("sh", fetch.path), gsi.get()) != 0) throw GradleException("sdk: apps/sdk/fetch.sh failed")
        }
        println("ok    apps/sdk/framework-full-headers.jar")
    }
}

/**
 * publishCheck: nothing private leaves with the public tree. In the private tree: the committed HEAD exported as the
 * export would publish it (docs/repo/export_repo.py into a scratch folder, from a `git archive` of HEAD so untracked
 * files never count) and release/ota/check_publish.py over the result (keys, binaries, personal data). In the public
 * tree (no export machinery): check_publish.py and the licence check over the checkout. `export` (Mac only) writes
 * the export into the public working copy (-Pexport.dir, default ~/lumen-os) and checks it the same way; committing
 * and pushing it stays with the owner.
 */
abstract class PublishTask : DefaultTask() {
    @get:Internal
    abstract val gsi: Property<File>

    /** null: a scratch export (publishCheck); else the public working copy to write (export). */
    @get:Input
    @get:Optional
    abstract val target: Property<String>

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun run() {
        val root = gsi.get()
        fun py(vararg a: String, dir: File = root) {
            val cmd = listOf("python3", "-B") + a
            println("> " + cmd.joinToString(" "))
            if (Proc.run(cmd, dir) != 0) throw GradleException("$name: ${a[0]} failed")
        }
        val exporter = File(root, "docs/repo/export_repo.py")
        if (!exporter.isFile) {
            if (target.isPresent) throw GradleException("export runs in the private tree only")
            py("release/ota/check_publish.py", root.path)
            if (File(root, "release/ota/licences.py").isFile) py("release/ota/licences.py", "check", root.path)
            return
        }
        val scratch = File(tmpDir(), "lumen-publish." + System.nanoTime())
        val archive = File(scratch, "archive")
        archive.mkdirs()
        try {
            val tar = File(scratch, "head.tar")
            if (Proc.run(listOf("git", "archive", "--format=tar", "-o", tar.path, "HEAD"), root) != 0) throw GradleException("$name: git archive failed")
            if (Proc.run(listOf("tar", "-x", "-f", tar.path, "-C", archive.path), root) != 0) throw GradleException("$name: tar failed")
            val out = if (target.isPresent) File(target.get().replaceFirst(Regex("^~"), System.getProperty("user.home"))) else File(scratch, "export")
            if (target.isPresent) {
                if (!Host.isMac) throw GradleException("export runs on the Mac only (the personal patterns never leave it)")
                if (!File(out, ".git").isDirectory) throw GradleException("export: $out is not the public working copy (git clone it first)")
                println("export: pull $out first and port any commit made there since the last export (it would be reverted)")
            }
            out.mkdirs()
            py("docs/repo/export_repo.py", out.path, dir = archive)
            py("release/ota/check_publish.py", out.path)
            println("$name: OK -> $out")
        } finally {
            scratch.deleteRecursively()
        }
    }

    private fun tmpDir(): File = File(System.getenv("TMPDIR") ?: System.getProperty("java.io.tmpdir"))
}
