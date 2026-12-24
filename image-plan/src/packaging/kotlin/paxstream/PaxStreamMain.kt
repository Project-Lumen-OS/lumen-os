// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package paxstream

import java.nio.file.Path

/** Entry point of the isolated JVM that PaxStreamTask starts. Every option is mandatory except expected. */
fun main(args: Array<String>) {
    val options = args.associate { it.substringBefore("=") to it.substringAfter("=", "") }
    val required = setOf("tree", "inventory", "declarations", "fsConfig", "fileContexts", "epoch", "stage", "destination")
    require(options.size == args.size && options.values.none { it.isEmpty() } &&
        options.keys - "expected" == required) { "paxstream arguments" }
    fun path(name: String) = Path.of(options.getValue(name))
    val hash = PaxStreamArchive.prepare(PaxStreamRequest(path("tree"), path("inventory"), path("declarations"),
        path("fsConfig"), path("fileContexts"), options.getValue("epoch").toLong(), options["expected"],
        path("stage"), path("destination")))
    println("PAXSTREAM archive=$hash reference=${if ("expected" in options) "matched" else "none"}")
}
