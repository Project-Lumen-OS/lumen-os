// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci

import org.lumen.imageplan.Planner
import org.lumen.tracks.releasepick.PublicationState
import java.nio.file.*

// Offline test endpoint only. A single sync never accepts a wildcard or a job list.
fun main(args: Array<String>) {
    require(args.size == 5)
    val (cmd, location, tag, stock, commit) = args.toList()
    require(cmd in setOf("publish", "sync", "recover", "barrier"))
    require(if (cmd == "recover") tag.isEmpty() else tagPattern.matches(tag))
    if (cmd in setOf("sync","recover")) require(stock.isEmpty() && commit.isEmpty())
    val planner = Planner.load(registryFile)
    val path = Path.of(location)
    val init = cmd == "publish" && Files.list(path).use { it.findAny().isEmpty }
    val lab = Lab(path, init)
    if (init) lab.exclusive { Index(lab).init() }
    val api = Source(lab,planner)
    val results = when (cmd) {
        "publish" -> {
            val id = tag.substringBefore("-")
            val d = planner.registry.plan(id,stock)
            api.publish(id,stock,tag.substringAfter("beta").toInt(),commit,
                ota = d.boundary != org.lumen.imageplan.Boundary.LIVE_ONLY)
        }
        "recover" -> api.recover()
        "barrier" -> api.publish(tag.substringBefore("-"),stock,tag.substringAfter("beta").toInt(),commit,fault="barrier")
        else -> api.liveCatalogSync(tag)
    }
    check(results.isNotEmpty() && results.all { it.status == "PASS" }) { "BLOCKED: waiting for verified Live" }
}

// The first look at a tag takes the lock of the lab like every other use of it. It opens the journal, and a publisher that finds
// its journal busy would leave a finished step without a known result.
internal fun Source.recover(): List<Observation> = tags().flatMap { tag ->
    val known = lab.exclusive { runCatching { verify(tag).state }.getOrNull() }
    if (known != null && known != PublicationState.PUBLISHED) emptyList() else liveCatalogSync(tag)
}
