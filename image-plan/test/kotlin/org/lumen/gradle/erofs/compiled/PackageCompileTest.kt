// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.compiled

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.gradle.erofs.PackerLab
import org.lumen.imageplan.digest

/**
 * The step that compiles packages, with a stand-in for the compiler and neutral files for all that belongs to it: the real one is 102 MB long and no part of these
 * sources. What the real one makes was compared by hand with files that Android had made.
 */
class PackageCompileTest {
    @TempDir lateinit var scratch: Path
    private val lab by lazy { PackerLab(scratch.toRealPath()) }
    private val classes = listOf("core.jar", "input/more.jar")
    private val words = "x -Xbootclasspath:${classes.joinToString(":") { "/out/soong/dexpreopt_arm/$it" }} y\n-Xbootclasspath-locations:/apex/core.jar:/system/more.jar " +
        "--instruction-set=arm --instruction-set-variant=generic --instruction-set-features=default --android-root=out/empty\n"
    private val sound = "for i in \"\$@\"; do case \$i in --oat-file=*) o=\${i#*=};; --dex-file=*) d=\${i#*=};; --dex-location=*) l=\${i#*=};; esac; done; { echo \"\$l\"; cat \"\$d\"; } > \"\$o\"; cp \"\$d\" \"\${o%.odex}.vdex\""

    private inner class Bench(body: String = sound, script: String = words, limit: Duration = Duration.ofSeconds(30)) {
        val root: Path = lab.fresh().toRealPath()
        /** What the archive of the compiler has, see PackageCompile. It is packed when the task runs, so a case changes a file here. */
        private val kit: Path = Files.createDirectory(root.resolve("kit"))
        val compiler: Path = Files.writeString(kit.resolve("dex2oatd64"), "#!/bin/sh\n$body\n").also { Files.setPosixFilePermissions(it, PosixFilePermissions.fromString("rwx------")) }
        val boot: Path = Files.createDirectories(kit.resolve("dexpreopt_arm"))
        val list: Path = kit.resolve("dexpreopt_arm.sha256")
        val script: Path = Files.writeString(kit.resolve("dexpreopt.sh"), script)
        val packages = listOf("priv-app/LumenOne/LumenOne.apk", "app/LumenTwo/LumenTwo.apk").associateWith { Files.writeString(root.resolve(it.substringAfterLast('/')), "NEUTRAL FILE OF A TEST, NOT AN APK: $it\n") }
        val jobs: Path = root.resolve("packages.tsv")
        val pack: PackageCompile = ProjectBuilder.builder().withProjectDir(lab.fresh().toFile()).withGradleUserHomeDir(lab.fresh().toFile()).build().tasks.register("compile", PackageCompile::class.java).get()
        val result: Path = root.resolve("result")

        init {
            for (name in classes) Files.writeString(boot.resolve(name).also { Files.createDirectories(it.parent) }, "neutral $name\n")
            Files.writeString(list, classes.joinToString("") { "${sum(boot.resolve(it))}  ./$it\n" })
            write()
            pack.pins = CompilerPins("neutral", sum(compiler), sum(list), sum(this.script), limit)
            pack.kit.set(root.resolve("kit.tar").toFile())
            pack.jobs.set(jobs.toFile())
            pack.destination.set(Files.createDirectory(result).toFile())
        }

        fun compile() {
            check(ProcessBuilder("/usr/bin/tar", "-C", "$kit", "-cf", "$root/kit.tar", ".").inheritIO().start().waitFor() == 0) { "no archive" }
            pack.compile()
        }

        fun write(change: (String) -> String = { it }) { Files.writeString(jobs, change("place\tfile\tsha256\n" + packages.entries.joinToString("") { (place, file) -> "/system/$place\t$file\t${sum(file)}\n" })) }
        fun made() = Files.list(result).use { all -> all.toList() }.associate { "${it.fileName}" to sum(it) }
    }

    private fun sum(file: Path) = digest(file)

    @Test fun compiled() {
        val bench = Bench()
        repeat(2) {
            bench.compile()
            val made = bench.packages.flatMap { (place, file) -> Files.readAllBytes(file).let { apk -> listOf("odex" to "/system/$place\n".toByteArray() + apk, "vdex" to apk).map { (kind, bytes) -> "${place.substringAfterLast('/').removeSuffix("apk")}$kind" to digest(bytes) } } }.toMap()
            check(bench.made() == made) { "${bench.made()}" }
        }
        // What decides whether they are made again: the place and the content of each package, and not where it lies on this computer.
        check(bench.pack.packages == bench.packages.map { (place, file) -> "/system/$place ${sum(file)}" })
        // The whole command.
        val tool = bench.pack.pins.let { PackageCompiler(it, bench.compiler, bench.boot, bench.list, bench.script) }
        val job = CompileJob.read(bench.jobs).first()
        check(tool.arguments(job, Path.of("/o/LumenOne.odex"), Path.of("/none")).joinToString(" ") == "--runtime-arg -Xms64m --runtime-arg -Xmx512m --runtime-arg -Xbootclasspath:${bench.boot}/core.jar:${bench.boot}/input/more.jar " +
            "--runtime-arg -Xbootclasspath-locations:/apex/core.jar:/system/more.jar --class-loader-context=PCL[] --stored-class-loader-context=PCL[] " +
            "--boot-image=${bench.boot}/dex_bootjars/android/system/framework/boot.art:${bench.boot}/dex_mainlinejars/android/system/framework/boot-framework-adservices.art --dex-file=${job.file} --dex-location=/system/priv-app/LumenOne/LumenOne.apk " +
            "--oat-file=/o/LumenOne.odex --android-root=/none --instruction-set=arm --instruction-set-variant=generic --instruction-set-features=default --no-generate-debug-info --generate-build-id --abort-on-hard-verifier-error --force-determinism " +
            "--no-inline-from=core-oj.jar --copy-dex-files=false --compiler-filter=speed --generate-mini-debug-info --avoid-storing-invocation --compilation-reason=prebuilt -j2")

        /** An earlier result goes with a refusal, and no stage stays. */
        fun refused(reason: String, bench: Bench = Bench(), change: Bench.() -> Unit = {}) {
            Files.writeString(bench.result.resolve("LumenOne.odex"), "NEUTRAL MARKER OF AN EARLIER RESULT\n")
            bench.change()
            lab.refused(reason) { bench.compile() }
            check(bench.made().isEmpty() && Files.list(bench.pack.temporaryDir.toPath()).use { it.count() } == 0L) { "left behind after '$reason'" }
        }
        refused("SHA-256 mismatch for dex2oatd64") { Files.writeString(compiler, "#!/bin/sh\nexit 0\n") }
        refused("SHA-256 mismatch for dexpreopt_arm.sha256") { Files.writeString(list, Files.readString(list) + "\n") }
        refused("SHA-256 mismatch for dexpreopt.sh") { Files.writeString(script, words + "\n") }
        refused("SHA-256 mismatch for more.jar") { Files.writeString(boot.resolve("input/more.jar"), "NEUTRAL input/more.jar\n") }
        refused("Other boot classes than listed: other.jar") { Files.writeString(boot.resolve("other.jar"), "neutral\n") }
        refused("Other boot classes than listed: core.jar") { Files.delete(boot.resolve("core.jar")) }
        refused("SHA-256 mismatch for core.jar") { boot.resolve("core.jar").let { Files.move(it, root.resolve("elsewhere")); Files.createSymbolicLink(it, root.resolve("elsewhere")) } }
        refused("SHA-256 mismatch for LumenTwo.apk") { Files.writeString(root.resolve("LumenTwo.apk"), "another one\n") }
        refused("No list of packages to compile") { write { it.lines().first() + "\n" } }
        refused("Not the place of a package: /product/priv-app/LumenOne/LumenOne.apk") { write { it.replace("/system/priv", "/product/priv") } }
        refused("Not the place of a package: /system/app/LumenTwo/Other.apk") { write { it.replace("/system/app/LumenTwo/LumenTwo.apk", "/system/app/LumenTwo/Other.apk") } }
        refused("A package is listed twice") { write { it + it.lines()[1] + "\n" } }
        refused("dexpreopt.sh has not one --instruction-set=", Bench(script = words.replace("--instruction-set=arm ", "")))
        refused("Boot classes in another place: /else/core.jar", Bench(script = words.replace("/out/soong/dexpreopt_arm/core.jar", "/else/core.jar")))
        refused("BLOCKED: dex2oatd64 exited 3", Bench("exit 3"))
        refused("BLOCKED: dex2oatd64 did not end in PT1S", Bench("exec /usr/bin/sleep 30", limit = Duration.ofSeconds(1)))
        refused("The compiler wrote no LumenOne.vdex", Bench("$sound; rm \"\${o%.odex}.vdex\""))
        refused("The compiler wrote no LumenOne.odex", Bench("$sound; : > \"\$o\""))
        refused("Two runs wrote a different LumenOne.odex", Bench("$sound; pwd >> \"\$o\""))
        for ((place, kind) in listOf("\$0" to "odex", "\$d" to "vdex", "\${b%/dex_boot*}/x" to "odex"))
            refused("LumenOne.$kind has a path of this host", Bench("$sound; for i in \"\$@\"; do case \$i in --boot-image=*) b=\${i#*=}; b=\${b%%:*};; esac; done; echo \"$place\" >> \"\${o%.odex}.$kind\""))
        refused("The package LumenOne was changed while it was compiled", Bench("$sound; echo more >> \"\$d\"; cp /dev/null \"\$o.x\"; echo same > \"\$o\"; echo same > \"\${o%.odex}.vdex\""))
    }
}
