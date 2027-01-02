// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import com.google.gson.JsonParseException
import java.io.File
import java.io.IOException
import java.io.PrintStream
import org.lumen.kt.Io
import org.lumen.kt.UsageError
import org.lumen.kt.Words

/**
 * kt kmod: the offline checks of Lumen kernel modules against the STOCK kernels they load into (no device).
 *
 *   kt kmod compare --candidate OUT --reference OUT/BUILT.ko KO...
 *        compare a whole set of unmodified drivers with the final exports of a new kernel build
 *   kt kmod accept --stock DIR [--cmdline F] [--vendor KO|DIR]... [--modsyms F]... [--label L] KO...
 *        the insmod model ({@link Accept}) of the modules in load order against one profiled stock build (DIR:
 *        Module.symvers, ref.ko = a stock module, config; the vendor modules already loaded); exit 1 on a refusal
 *   kt kmod record [--root GSI] --vendor V --profile P --stock-root DIR [--cmdline F] [--commit SHA]
 *        the gate record of the profile's prebuilt hub against every stock build under DIR (build host)
 *   kt kmod record-client [--root GSI] --module DIR --stock-root DIR [--cmdline F] [--modsyms F]... [--commit SHA]
 *        the gate records of a vendor module's client kernel modules (its kmod.rows) against every stock build of their
 *        profile, the tree's hub loaded first (--modsyms: the hub's Module.symvers for its namespace) ({@link ClientGate})
 *   kt kmod symvers --out F KO...
 *        the Module.symvers rows of the exports of modules (a binding of the hub builds against the stock vendor
 *        modules it imports from: KBUILD_EXTRA_SYMBOLS of vendors/<vendor>/kernel/lumen_port/build.sh; {@link Symvers},
 *        GPL-2.0 with Ko.kt, also built alone outside this tree)
 *   kt kmod profile --out DIR BOOT...
 *        the folder DIR/<release>_<sha256> of each stock kernel, a boot image or a kernel out of one, that accept, record and the builds read ({@link StockKernel})
 *   kt kmod config BOOT
 *        the configuration that a stock kernel was built with
 *   kt kmod gate [--root GSI]
 *        every hub row of every vendor's kprofiles.tsv against its prebuilt file and record, and every client kernel
 *        module of a kmod.rows against its record (CI, suite lumen_port_gate)
 */
object Kmod {
    const val USAGE = "usage: kt kmod (accept --stock DIR [--cmdline F] [--vendor KO|DIR]... [--modsyms F]... [--label L] KO... | " +
        "record [--root GSI] --vendor V --profile P --stock-root DIR [--cmdline F] [--commit SHA] | " +
        "record-client [--root GSI] --module DIR --stock-root DIR [--cmdline F] [--modsyms F]... [--commit SHA] | " +
        "compare --candidate OUT --reference BUILT_KO KO... | symvers --out F KO... | profile --out DIR BOOT... | config BOOT | gate [--root GSI])"

    private val options = setOf("--candidate", "--reference", "--stock", "--cmdline", "--vendor", "--modsyms", "--label", "--root", "--profile", "--stock-root", "--commit", "--module", "--out")

    /** Each prints what it has to say, and is true if nothing is wrong. */
    private val commands = mapOf<String, (Words, PrintStream) -> Boolean>("compare" to ::compare, "accept" to ::accept, "record" to ::record, "record-client" to ::recordClient, "symvers" to ::symvers, "profile" to ::profile, "config" to ::config, "gate" to ::gate)

    fun main(args: List<String>, io: Io): Int {
        val run = commands[args.firstOrNull()] ?: throw UsageError(USAGE, "unknown kmod command ${args.firstOrNull() ?: "(none)"}")
        val words = Words(USAGE, args.drop(1), options, often = setOf("--vendor", "--modsyms"))
        val fault = try { return if (run(words, io.out)) 0 else 1 } catch (wrong: IllegalArgumentException) { wrong } catch (wrong: IllegalStateException) { wrong } catch (wrong: IOException) { wrong } catch (wrong: JsonParseException) { wrong }
        io.err.println("kt kmod: ERROR ${fault.message}")
        return 1
    }

    private fun Words.files(what: String): List<File> = rest.map(::File).ifEmpty { wrong("$what needed") }
    private fun Words.modsyms() = all("--modsyms").map(::File)

    private fun compare(words: Words, out: PrintStream) = KernelCompare.report(
        File(words.need("--candidate")), File(words.need("--reference")), words.files("the modules are"), out,
    )

    private fun accept(words: Words, out: PrintStream): Boolean {
        val folder = File(words.need("--stock"))
        val stock = Accept.stock(folder, words.file("--cmdline"), words.all("--vendor").map(::File), words.modsyms(), words.one("--label") ?: folder.name)
        val results = Accept.check(stock, words.files("the modules are").map(Ko::read))
        for (result in results) {
            out.println(result.line(stock.label))
            for ((name, check) in result.checks) if (check.status != "ok") out.println("   $name: ${check.detail}")
        }
        return results.all { it.ok }
    }

    private fun said(answer: Pair<List<String>, Boolean>, out: PrintStream): Boolean = answer.second.also { answer.first.forEach(out::println) }

    private fun record(words: Words, out: PrintStream) =
        said(HubGate.record(words.root, words.need("--vendor"), words.need("--profile"), File(words.need("--stock-root")), words.file("--cmdline"), words.one("--commit").orEmpty()), out)

    private fun recordClient(words: Words, out: PrintStream) =
        said(ClientGate.record(words.root, words.root.resolve(words.need("--module")).canonicalFile, File(words.need("--stock-root")), words.file("--cmdline"), words.modsyms(), words.one("--commit").orEmpty()), out)

    private fun symvers(words: Words, out: PrintStream): Boolean {
        val rows = Symvers.exportRows(words.files("the modules are").map(Ko::read))
        File(words.need("--out")).writeText(rows)
        out.println("symvers rows ${rows.lines().size - 1}")
        return true
    }

    private fun profile(words: Words, out: PrintStream): Boolean {
        val folder = File(words.need("--out"))
        for (file in words.files("a boot image is")) StockKernel.read(file).let { out.println("${it.write(folder).name}\t${it.exports.size} exports\t$file") }
        return true
    }

    private fun config(words: Words, out: PrintStream): Boolean {
        val file = words.files("a boot image is").singleOrNull() ?: words.wrong("config takes one boot image")
        out.print(StockKernel.read(file).config ?: throw IllegalArgumentException("$file: the kernel does not carry its configuration"))
        return true
    }

    private fun gate(words: Words, out: PrintStream): Boolean {
        if (words.rest.isNotEmpty()) words.wrong("gate takes no files")
        val good = listOf(HubGate.gate(words.root), ClientGate.gate(words.root)).map { said(it, out) }.all { it }
        out.println("kmod gate: ${if (good) "GREEN" else "RED"}")
        return good
    }
}
