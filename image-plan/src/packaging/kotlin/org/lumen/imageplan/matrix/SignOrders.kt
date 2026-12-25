// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.matrix

import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import org.lumen.imageplan.packinputs.PackInputsIssue
import org.lumen.imageplan.packinputs.PackOrder
import org.lumen.imageplan.packinputs.PackShared
import org.lumen.imageplan.packinputs.PackSigning
import org.lumen.imageplan.packinputs.PackSources
import org.lumen.imageplan.packinputs.ask
import org.lumen.imageplan.packinputs.demand
import org.lumen.imageplan.packsign.SignOrder
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.LayerTools

/**
 * What the signing computer has to sign for the images of [pairs], in the new directory [out]: <model>/order.tsv for each model and one objects/ with the files of all of them, so a file that
 * many models share travels once. Each finished tree is worked out and asked everything that an image is asked, with the version of a release all that a release is. A model with a refusal has no
 * order, and then the answer is false. The other ones have theirs all the same. [read] makes sure that the tree of a base is there.
 */
internal fun signOrder(module: Path, order: PackOrder, out: Path, pairs: String, tools: LayerTools = LayerTools.Real, read: ((LayerGround) -> Unit)? = null): Boolean {
    Files.createDirectory(out)
    val objects = Files.createDirectory(out.resolve(SignOrder.OBJECTS))
    val report = MatrixReport(emptyList())
    val made = sortedMapOf<String, SignOrder>()
    val refused = mutableSetOf<String>()
    try {
        demand(order.signed == null, PackInputsIssue.SIGNING, "an order is about the unsigned files, so it is made without -PsignedFiles")
        val shared = PackShared(module, order)
        for ((base, own) in pairs.split(',').distinct().groupBy { shared.model(it.substringBefore('-')).base }) {
            if (read == null) shared.tree(base) else read(base)
            for (pair in own) {
                val (model, stock) = pair.substringBefore('-') to pair.substringAfter('-')
                try {
                    val signing = PackSources(module, order, pair, tools, shared).run { ask(first = true, refused = { refused += model; report.add(it, model, stock) }) { PackSigning(this, it.inputs, it.change) } }?.delivered ?: continue
                    // One image serves every stock of its model, and so does one order.
                    val before = made[model]
                    demand(before == null || before.text == signing.order.text, PackInputsIssue.SIGNING, "the files of $pair are not those of the stock before it")
                    if (before != null) continue
                    signing.copy(objects)
                    made[model] = signing.order
                    println("SIGN ORDER $pair files=${signing.order.rows.size} bytes=${signing.order.rows.sumOf { it.size }} keys=${signing.order.certificates.keys.joinToString(",")} sha256=${signing.order.sha256}")
                } catch (failure: Exception) {
                    refused += model
                    report.add(failure, model, stock)
                }
            }
        }
    } catch (failure: Exception) {
        report.add(failure, null, null)
    }
    made -= refused
    for ((model, one) in made) Files.writeString(Files.createDirectory(out.resolve(model)).resolve(SignOrder.NAME), one.text)
    // Nothing lies there that no order names.
    val named = made.values.flatMap { one -> one.rows.map { it.sha256 } }.toSet()
    val sizes = Files.list(objects).use { it.toList() }.filter { file -> ("${file.fileName}" in named).also { if (!it) Files.delete(file) } }.sumOf(Files::size)
    try { println(report.answer("SIGN ORDER models=${made.size} objects=${named.size} bytes=$sizes. Nothing is signed, and this is no permission to do it")) } catch (wrong: IllegalStateException) {
        System.err.println(wrong.message)
        return false
    }
    return true
}

/** Arguments: the module, the order of the build, a new directory and the pairs with commas. */
fun main(args: Array<String>) {
    require(args.size == 4) { "BLOCKED: module, order, a new directory and pairs required" }
    val module = Path.of(args[0])
    if (!signOrder(module, PackOrder.read(module, Path.of(args[1])), Path.of(args[2]), args[3])) exitProcess(1)
}
