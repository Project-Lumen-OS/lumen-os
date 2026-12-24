// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.baserecords

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import org.lumen.imageplan.baserecords.BaseIssue.*
import org.lumen.imageplan.createPrivateDirectory
import org.lumen.imageplan.createPrivateFile

/**
 * Packs the staged tree of a build once more, with the tools of that build and with the orders that its packer got. Two things are
 * different: no hash tree is put behind the file system, so no key is needed, and the paths of the container that the build ran in
 * become the real ones. The fingerprint, which the packer takes for the UUID, stands in the orders for the hash tree only and gets
 * a row of its own.
 *
 * The build is only read. Whoever runs this has to be able to read the whole staged tree.
 */
internal object BasePacking {
    /** Everything that the packer writes is in the new directory [work]. The result is the image in it. */
    fun pack(build: BaseBuild, work: Path): Path {
        val orders = build.words.filterKeys { !it.startsWith("avb_") }.map { (key, value) -> "$key=${build.here(value)}" } + "fingerprint=${build.fingerprint}"
        val info = work.resolve("info.txt")
        createPrivateFile(info).use { it.write(orders.joinToString("\n", postfix = "\n").encodeToByteArray()) }
        val image = work.resolve("system.img")
        val temporary = createPrivateDirectory(work.resolve("tmp"))
        val program = build.tools.getValue(PACKER)
        demand(Files.isExecutable(program), MISSING, "$PACKER is not executable")
        val log = work.resolve("packer.log")
        val builder = ProcessBuilder("$program", "${build.stagedSystem}", "$info", "$image", "${build.stagedSystem}")
            .directory(work.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).redirectInput(File("/dev/null"))
        builder.environment().apply {
            clear()
            // Its helpers are found by their names, those of the build first.
            put("PATH", "${program.parent}:/usr/bin:/bin")
            put("HOME", "$temporary"); put("TMPDIR", "$temporary"); put("LC_ALL", "C.UTF-8"); put("TZ", "UTC")
        }
        val child = builder.start()
        try {
            demand(child.waitFor(MINUTES, TimeUnit.MINUTES), PACKER_FAILED, "$PACKER did not end in $MINUTES minutes")
        } finally {
            child.descendants().forEach { it.destroyForcibly() }
            child.destroyForcibly().waitFor()
        }
        if (child.exitValue() != 0) {
            println("BASE RECORDS the last lines of $PACKER:\n" + Files.readAllBytes(log).takeLast(2000).toByteArray().decodeToString())
            throw BaseRefused(PACKER_FAILED, "$PACKER ended with ${child.exitValue()}")
        }
        demand(Files.isRegularFile(image, NOFOLLOW_LINKS), PACKER_FAILED, "$PACKER wrote no image")
        return image
    }

    private const val PACKER = "build_image"
    private const val MINUTES = 20L
}
