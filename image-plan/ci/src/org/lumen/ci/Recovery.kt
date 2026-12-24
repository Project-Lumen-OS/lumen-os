// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import org.lumen.imageplan.Registry
import org.lumen.tracks.firstrun.firstRunChecks
import org.lumen.tracks.gateproof.GateReceipt
import org.lumen.tracks.live.main as liveCase
import org.lumen.tracks.releasepick.main as picker
import org.lumen.tracks.readback.liveReadbackCases
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

internal fun child(entry: String, vararg args: String): Process {
    val path = Path.of(System.getProperty("java.home"), "bin", "java")
    val pb = ProcessBuilder(path.toString(), "-cp", System.getProperty("java.class.path"), entry, *args)
    pb.environment().clear()
    return pb.inheritIO().start()
}
internal fun Process.expect(rc: Int) {
    if (!waitFor(30, TimeUnit.SECONDS)) { destroyForcibly(); error("child timeout") }
    check(exitValue() == rc) { "worker rc=${exitValue()}, expected=$rc" }
}

private val groups = listOf("release-pick", "readback", "live-catalog", "stale-client", "scratch", "resume", "lost-worker", "expired-lease",
    "clock-and-format", "first-use", "first-run", "fencing")

fun main() {
    val done = mutableListOf<String>()
    picker(arrayOf("registry.toml", "event-order,publication-and-proof,shared-image,registry-boundaries,conflicting-snapshot,first-entry-t10-fixture"))
    done += "release-pick"
    val cases = liveReadbackCases(Registry.load(registryFile))
    check(cases.size == 9)
    cases.forEach { (id, test) -> test(); println("CASE readback $id OK") }
    done += "readback"
    for (id in listOf("competing-changes", "base-version", "unchanged-repeat", "split-write", "unknown-evidence")) liveCase(arrayOf(id))
    done += "live-catalog"
    child("org.lumen.tracks.live.LiveCatalogTrackTestKt", "h0063-stale-cache").expect(3)
    done += "stale-client"
    scratchChecks()
    done += "scratch"
    scratch(tmpRoot()) { root ->
        fun probe(folder: String, name: String, rc: Int) {
            child("org.lumen.tracks.resume.ResumeProcessProbeKt", name, root.resolve(folder).toString()).expect(rc)
            println("CASE $name rc=$rc OK")
        }
        probe("resume", "transfer-break", 42)
        probe("resume", "transfer-recover", 0)
        probe("resume", "confirm-once", 0)
        probe("resume", "confirmed-duplicate", 25)
        done += "resume"
        probe("lost", "unknown-crash", 43)
        probe("lost", "unknown-duplicate", 24)
        done += "lost-worker"
        probe("expiry", "expiry-before-promote", 26)
        probe("expiry", "expiry-recover", 0)
        done += "expired-lease"
        probe("resume", "clock-rollback", 28)
        probe("old", "old-format-denied", 27)
        done += "clock-and-format"
        Files.createDirectory(root.resolve("first"))
        probe("first/journal", "first-use-lost", 44)
        probe("first/journal", "first-use-again", 0)
        done += "first-use"
        firstRunChecks(Files.createDirectory(root.resolve("first-run")))
        done += "first-run"
        fencingChecks(root)
        done += "fencing"
    }
    check(done == groups) { "groups of ciRecovery: $done" }
    println("CI40 RECOVERY PASS")
    GateReceipt.asked()?.write(groups, done)
}
