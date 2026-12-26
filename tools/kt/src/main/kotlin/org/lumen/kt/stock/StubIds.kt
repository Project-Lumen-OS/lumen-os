// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.stock

import java.io.File
import org.lumen.kt.Io
import org.lumen.kt.Kt
import org.lumen.kt.ToolError
import org.lumen.kt.UsageError

/**
 * kt stub-ids APK...: an overlay with a folder `stub` names the resources of its system app by number alone (stub/ids.txt, which ./gradlew app links as a library). With another number it draws
 * something else or nothing. So ask the apps of each new Android base, TvSettingsTwoPanel.apk of its system_ext and PackageInstaller_tv.apk.
 */
object StubIds {
    private const val USAGE = "usage: kt stub-ids APK..."

    fun main(args: List<String>, io: Io): Int {
        if (args.isEmpty()) throw UsageError(USAGE, "the apps of the new base are needed")
        val aapt2 = OutsideTool("aapt2")
        val wrong = args.flatMap { apk -> faults(Kt.defaultRoot(), aapt2.lines("dump", "packagename", apk).first(), aapt2.lines("dump", "resources", apk)) { io.out.println("ok   $it") } }
        wrong.forEach { io.out.println("BAD  $it") }
        if (wrong.isNotEmpty()) throw ToolError("a stub does not fit this base: correct its ids.txt")
        return 0
    }

    /** Each resource that an overlay names in [app] with another number than [resources] has, as aapt2 prints them. */
    fun faults(root: File, app: String, resources: List<String>, sound: (String) -> Unit): List<String> {
        val ids = resources.mapNotNull { resource.find(it)?.destructured }.associate { (id, name) -> name to id }
        val named = File(root, "apps/overlays").listFiles().orEmpty().sorted().map { File(it, "stub/ids.txt") }.filter { it.isFile }.flatMap { it.readLines() }.mapNotNull { line.matchEntire(it)?.destructured }.filter { (owner) -> owner == app }
        if (named.isEmpty()) throw ToolError("no overlay has a stub of $app")
        return named.mapNotNull { (_, name, id) ->
            // the package of an app has the number 7f
            val wanted = "0x7f$id"
            if (ids[name] == wanted) { sound("$wanted $name"); null } else "$wanted $name ($app has ${ids[name] ?: "no such name"})"
        }
    }

    /** `org.app:string/name = 0x00120034` of ids.txt. */
    private val line = Regex("([\\w.]+):(\\S+) = 0x00([0-9a-f]{6})")
    private val resource = Regex("resource (0x[0-9a-f]{8}) (\\S+)$")
}
