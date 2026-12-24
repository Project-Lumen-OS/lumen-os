// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.bind

import java.nio.file.Path
import org.lumen.tracks.gateproof.GateReceipt

/**
 * From the bytes of a base to a tree that may be handed to the packer: the base alone and the documents of its build in [InputCases], the reviewed change and the
 * root in [TreeCases], and both of them together, for a comparison and for packaging, in [ReceiptCases].
 */
fun main(args: Array<String>) {
    require(args.size == 3) { "expected registry, scratch parent and selection" }
    val lab = BindLab(Path.of(args[0]), Path.of(args[1]))
    val cases = together(InputCases(lab).all, TreeCases(lab).all, ReceiptCases(lab).all)
    val passed = lab.run(cases, args[2])
    GateReceipt.asked()?.write(cases.keys, passed)
}
