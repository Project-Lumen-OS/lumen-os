// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt

import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import kotlin.system.exitProcess
import org.lumen.kt.architecture.Architecture
import org.lumen.kt.hdr.LumenHdr
import org.lumen.kt.kmod.Kmod
import org.lumen.kt.measure.Measure
import org.lumen.kt.netapi.NetApiClient
import org.lumen.kt.privacy.NetEndpoints
import org.lumen.kt.privacy.SensorPermissions
import org.lumen.kt.scripts.Scripts
import org.lumen.kt.stock.HalCodes
import org.lumen.kt.stock.KeyLayouts
import org.lumen.kt.stock.LineageOverlay
import org.lumen.kt.stock.StubIds
import org.lumen.kt.texts.AppTexts
import org.lumen.kt.video.VideoPlane

/**
 * kt: the Kotlin command line of the repository's own tools (tools/kt), started by tools/kt/kt.
 *
 *   kt netapi HOST[:PORT] COMMAND ...   a client of the network control API of a projector
 *   kt measure SERIAL OUT SCENARIO   how fast a projector starts, what it needs at rest and how smooth it is, over adb
 *   kt net-endpoints [--root DIR] (check | list)   every network address of Lumen code is a row of the published list
 *                                                   docs/privacy/endpoints.tsv (purpose, payload, switch)
 *   kt sensor-perms [--root DIR] (check | list)   no Lumen app asks for a camera or a microphone unless a reviewed
 *                                                   row of tools/privacy/sensor_permissions.tsv names it
 *   kt video-plane [--root DIR] check   no window of Lumen takes a video off its hardware plane
 *   kt texts [--root DIR] (check | list)   every text that people read is there in every language, once, and written like the others
 *   kt architecture [--root DIR] (check | list)   which part of the Java code may know which other one (tools/kt/architecture.toml)
 *   kt scripts [--root DIR] check   no Python, and shell only where it is at home
 *   kt kmod (accept | record | record-client | symvers | gate) ...   Lumen kernel modules against every stock kernel
 *                                                   that they load into (platform/kernel/lumen_port/README.md)
 *   kt hal-codes (hidl | aidl) ...   a stock firmware more in the tables of the vendor HAL: the number of every call, out of its files
 *   kt key-layouts VENDOR LABELS OUT [MAP]   the key layouts of a stock vendor with the keys that Android knows
 *   kt stub-ids APK...   the numbers of the resources that our overlays name, against the apps of a new Android base
 *   kt lineage-overlay APK   the texts of LineageOS with our name in them, out of a new Android base
 *   kt lumen-hdr tables [OUT]   the tables that the Lumen HDR kernel module is built with
 *
 * The tree is --root, else -Dlumen.root (the launcher's own checkout), else the current folder. Exit 0 = done,
 * 1 = the command's own red result or an error, 2 = a usage error.
 */
fun main(args: Array<String>) {
    val out = PrintStream(FileOutputStream(FileDescriptor.out), false, Charsets.UTF_8)
    val err = PrintStream(FileOutputStream(FileDescriptor.err), true, Charsets.UTF_8)
    val rc = Kt.run(args.toList(), Io(out, err))
    out.flush()
    err.flush()
    exitProcess(rc)
}

/** The two output streams of a command (tests hand in their own). */
class Io(val out: PrintStream, val err: PrintStream)

/** A wrong command line: the usage text and the reason, exit 2. */
class UsageError(val usage: String, message: String) : Exception(message)

/** A failure a command cannot go on after (a git call that failed, a missing file): exit 1. */
class ToolError(message: String) : Exception(message)

object Kt {
    const val USAGE = "usage: kt (netapi | measure | net-endpoints | sensor-perms | video-plane | texts | architecture | scripts | kmod | hal-codes | key-layouts | stub-ids | lineage-overlay | lumen-hdr) [ARGS]"

    /** The tree a command works on when no --root is given. */
    fun defaultRoot(): File = File(System.getProperty("lumen.root") ?: ".")

    fun run(args: List<String>, io: Io): Int = try {
        when (args.firstOrNull()) {
            "netapi" -> NetApiClient.main(args.drop(1), io)
            "measure" -> Measure.main(args.drop(1), io)
            "lumen-hdr" -> LumenHdr.run(args.drop(1), io.out, io.err)
            "kmod" -> Kmod.main(args.drop(1), io)
            "hal-codes" -> HalCodes().main(args.drop(1), io)
            "key-layouts" -> KeyLayouts.main(args.drop(1), io)
            "lineage-overlay" -> LineageOverlay.main(args.drop(1), io)
            "stub-ids" -> StubIds.main(args.drop(1), io)
            "sensor-perms" -> SensorPermissions.main(args.drop(1), io)
            "video-plane" -> VideoPlane.main(args.drop(1), io)
            "texts" -> AppTexts.main(args.drop(1), io)
            "architecture" -> Architecture.main(args.drop(1), io)
            "scripts" -> Scripts.main(args.drop(1), io)
            "net-endpoints" -> NetEndpoints.main(args.drop(1), io)
            else -> throw UsageError(USAGE, "unknown command ${args.firstOrNull() ?: "(none)"}")
        }
    } catch (e: UsageError) {
        io.err.println(e.usage)
        io.err.println("kt: error: ${e.message}")
        2
    } catch (e: ToolError) {
        io.err.println("kt: ERROR ${e.message}")
        1
    }
}
