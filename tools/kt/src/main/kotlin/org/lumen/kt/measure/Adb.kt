// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.measure

import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.lumen.kt.ToolError

/** The shell of one projector. A test has one of its own. */
fun interface Shell {
    /** What [command] prints within [seconds], null when it does not answer or is not for a normal adb shell. */
    fun ask(command: String, seconds: Long): String?
}

/**
 * A projector over adb, with the rights of a normal adb shell. Only what [allowed] knows goes to it: every one of these commands reads, and none of them changes a setting, sends a key,
 * starts an app or calls the services of the vendor.
 */
class Adb(private val serial: String, private val program: String = System.getenv("ADB") ?: "adb") : Shell {
    /** Refuses a projector that is not there before anything is asked of it. */
    fun requireThere() {
        val state = run(listOf("get-state"), 15)
        if (state?.trim() != "device") throw ToolError("no projector $serial in adb (${state?.trim().orEmpty().ifEmpty { "no answer" }}). Is its question about debugging answered? For one in the network: adb connect $serial")
    }

    override fun ask(command: String, seconds: Long): String? {
        check(allowed(command)) { "not a command that only reads: $command" }
        return run(listOf("shell", command), seconds)
    }

    private fun run(what: List<String>, seconds: Long): String? {
        val process = try {
            ProcessBuilder(listOf(program, "-s", serial) + what).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        } catch (e: IOException) {
            throw ToolError("$program does not start: ${e.message}")
        }
        process.outputStream.close()
        val said = CompletableFuture.supplyAsync { process.inputStream.readBytes().toString(Charsets.UTF_8).replace("\r", "") }
        if (!process.waitFor(seconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return null
        }
        return said.get().takeIf { process.exitValue() == 0 || it.isNotBlank() }
    }

    companion object {
        private val exact = setOf(
            "getprop", "date +%FT%T", "bootstat -p", "cat /proc/uptime", "cat /proc/stat", "cat /proc/meminfo", "cat /proc/vmstat", "cat /proc/pressure/memory",
            "logcat -d -b all -v threadtime -v epoch", "ps -A -o PID,RSS,NAME", "ps -A -o PID,TIME+,NAME",
            "dumpsys -t 100 meminfo", "dumpsys -t 15 window", "dumpsys -t 15 display", "dumpsys -t 30 activity lru", "dumpsys -t 30 activity processes", "dumpsys -t 30 activity settings",
            "dumpsys -t 30 activity exit-info", "dumpsys -t 15 media_session", "dumpsys -t 30 SurfaceFlinger", "dumpsys -t 15 SurfaceFlinger --list",
        )
        private val shapes = listOf(Regex("dumpsys -t 15 gfxinfo [A-Za-z0-9._]+"), Regex("dumpsys -t 15 SurfaceFlinger --latency '[^'\\\\\n]+'"))

        fun allowed(command: String) = command in exact || shapes.any { it.matches(command) }
    }
}
