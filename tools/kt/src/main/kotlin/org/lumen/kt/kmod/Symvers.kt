// SPDX-License-Identifier: GPL-2.0
package org.lumen.kt.kmod

import java.io.File
import kotlin.system.exitProcess

/**
 * The Module.symvers rows of the exports of kernel modules: what a module built against them takes from them (modpost,
 * KBUILD_EXTRA_SYMBOLS). The hub's binding builds against the stock vendor modules it imports from this way
 * (vendors/<vendor>/kernel/lumen_port/build.sh).
 *
 * GPL-2.0 like the Lumen kernel modules: this file and Ko.kt are the scripts that control the hub's build, published
 * with its source, and need nothing else of tools/kt. In the Lumen tree `tools/kt/kt kmod symvers --out F KO...`;
 * anywhere else:
 *   kotlinc tools/kt/src/main/kotlin/org/lumen/kt/kmod/Ko.kt tools/kt/src/main/kotlin/org/lumen/kt/kmod/Symvers.kt \
 *       -include-runtime -d lumen-kmod.jar
 *   java -cp lumen-kmod.jar org.lumen.kt.kmod.SymversKt --out vendor.symvers mik.ko utpa2k.ko kdrv_xc.ko
 */
fun main(args: Array<String>) {
    val a = args.toList()
    if (a.size < 3 || a[0] != "--out") {
        System.err.println("usage: Symvers --out F KO...")
        exitProcess(2)
    }
    val rc = try {
        val text = Symvers.exportRows(a.drop(2).map { Ko.read(File(it)) })
        File(a[1]).writeText(text)
        println("symvers rows ${text.count { it == '\n' }}")
        0
    } catch (e: IllegalArgumentException) {
        System.err.println("symvers: ERROR ${e.message}")
        1
    }
    System.out.flush()
    exitProcess(rc)
}

object Symvers {
    /**
     * Module.symvers rows (CRC, symbol, module, export type, no namespace) of the versioned exports of [kos], sorted by
     * symbol. An export without a CRC (the vendor's genksyms gave none) is left out, so a module that imports it fails
     * its build instead of importing an unversioned symbol unnoticed; a symbol two of them export is refused (the kernel
     * would refuse the second module).
     */
    fun exportRows(kos: List<Ko>): String {
        val rows = java.util.TreeMap<String, String>()
        for (k in kos) for ((n, e) in k.exports) {
            require(n !in rows) { "${k.path}: $n is exported twice" }
            val crc = e.crc ?: continue
            rows[n] = "0x%08x\t%s\t%s\t%s\t".format(crc, n, k.name, if (e.gpl) "EXPORT_SYMBOL_GPL" else "EXPORT_SYMBOL")
        }
        return rows.values.joinToString("") { it + "\n" }
    }
}
