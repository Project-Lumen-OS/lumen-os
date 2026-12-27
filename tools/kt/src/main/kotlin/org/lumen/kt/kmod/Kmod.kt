// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.kmod

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonParseException
import com.google.gson.ToNumberPolicy
import com.google.gson.reflect.TypeToken
import java.io.File
import org.lumen.kt.Io
import org.lumen.kt.Kt
import org.lumen.kt.UsageError

private val gson: Gson = GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create()

/** The record of a gate, or the profile of a stock kernel. */
internal fun readRecord(file: File): Map<String, Any?> = gson.fromJson(file.readText(), object : TypeToken<Map<String, Any?>>() {}) ?: emptyMap()

/**
 * kt kmod: the offline checks of Lumen kernel modules against the STOCK kernels they load into (no device).
 *
 *   kt kmod accept --stock DIR [--cmdline F] [--vendor KO|DIR]... [--modsyms F]... [--json OUT] [--label L] KO...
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
    const val USAGE = "usage: kt kmod (accept --stock DIR [--cmdline F] [--vendor KO|DIR]... [--modsyms F]... [--json OUT] [--label L] KO... | " +
        "record [--root GSI] --vendor V --profile P --stock-root DIR [--cmdline F] [--commit SHA] | " +
        "record-client [--root GSI] --module DIR --stock-root DIR [--cmdline F] [--modsyms F]... [--commit SHA] | " +
        "symvers --out F KO... | profile --out DIR BOOT... | config BOOT | gate [--root GSI])"

    private val MULTI = setOf("--vendor", "--modsyms")
    private val VALUED = setOf("--stock", "--cmdline", "--json", "--label", "--root", "--profile", "--stock-root", "--commit", "--module", "--out") + MULTI

    fun main(args: List<String>, io: Io): Int {
        val cmd = args.firstOrNull() ?: throw UsageError(USAGE, "no kmod command")
        val opts = LinkedHashMap<String, MutableList<String>>()
        val pos = ArrayList<String>()
        var i = 1
        while (i < args.size) {
            val a = args[i]
            if (a in VALUED) {
                if (i + 1 >= args.size) throw UsageError(USAGE, "$a needs a value")
                val l = opts.getOrPut(a) { ArrayList() }
                if (a !in MULTI && l.isNotEmpty()) throw UsageError(USAGE, "$a twice")
                l.add(args[i + 1])
                i += 2
            } else if (a.startsWith("--")) {
                throw UsageError(USAGE, "unknown option $a")
            } else {
                pos.add(a)
                i++
            }
        }
        fun one(k: String) = opts[k]?.single()
        val root = (one("--root")?.let { File(it) } ?: Kt.defaultRoot()).canonicalFile
        return try {
            run(cmd, opts, pos, root, io)
        } catch (e: IllegalArgumentException) {
            io.err.println("kt kmod: ERROR ${e.message}")
            1
        } catch (e: IllegalStateException) {
            io.err.println("kt kmod: ERROR ${e.message}")
            1
        } catch (e: java.io.IOException) {
            io.err.println("kt kmod: ERROR ${e.message}")
            1
        } catch (e: JsonParseException) {
            io.err.println("kt kmod: ERROR a gate record is no JSON: ${e.message}")
            1
        }
    }

    private fun run(cmd: String, opts: Map<String, MutableList<String>>, pos: List<String>, root: File, io: Io): Int {
        fun one(k: String) = opts[k]?.single()
        return when (cmd) {
            "accept" -> {
                val stock = one("--stock") ?: throw UsageError(USAGE, "accept needs --stock")
                if (pos.isEmpty()) throw UsageError(USAGE, "accept needs the modules")
                val dir = File(stock)
                val s = Accept.stock(dir, one("--cmdline")?.let { File(it) }, (opts["--vendor"] ?: emptyList<String>()).map { File(it) },
                    (opts["--modsyms"] ?: emptyList<String>()).map { File(it) }, one("--label") ?: dir.name)
                val res = Accept.check(s, pos.map { Ko.read(File(it)) })
                for (r in res) {
                    io.out.println(r.line(s.label))
                    for ((k, c) in r.checks) if (c.status != "ok") io.out.println("   $k: ${org.lumen.kt.hdr.Py.str(c.detail)}")
                }
                one("--json")?.let { File(it).writeText(Accept.json(s, res, File(dir, "Module.symvers").path, File(dir, "ref.ko").path)) }
                if (res.all { it.ok }) 0 else 1
            }
            "record" -> {
                val vendor = one("--vendor") ?: throw UsageError(USAGE, "record needs --vendor")
                val profile = one("--profile") ?: throw UsageError(USAGE, "record needs --profile")
                val sr = one("--stock-root") ?: throw UsageError(USAGE, "record needs --stock-root")
                val (lines, ok) = HubGate.record(root, vendor, profile, File(sr), one("--cmdline")?.let { File(it) }, one("--commit") ?: "")
                lines.forEach { io.out.println(it) }
                if (ok) 0 else 1
            }
            "record-client" -> {
                val mod = one("--module") ?: throw UsageError(USAGE, "record-client needs --module")
                val sr = one("--stock-root") ?: throw UsageError(USAGE, "record-client needs --stock-root")
                val m = File(mod).let { if (it.isAbsolute) it else File(root, mod) }
                val (lines, ok) = ClientGate.record(root, m.canonicalFile, File(sr), one("--cmdline")?.let { File(it) },
                    (opts["--modsyms"] ?: emptyList<String>()).map { File(it) }, one("--commit") ?: "")
                lines.forEach { io.out.println(it) }
                if (ok) 0 else 1
            }
            "symvers" -> {
                val out = one("--out") ?: throw UsageError(USAGE, "symvers needs --out")
                if (pos.isEmpty()) throw UsageError(USAGE, "symvers needs the modules")
                val text = Symvers.exportRows(pos.map { Ko.read(File(it)) })
                File(out).writeText(text)
                io.out.println("symvers rows ${text.count { it == '\n' }}")
                0
            }
            "profile" -> {
                val out = one("--out") ?: throw UsageError(USAGE, "profile needs --out")
                if (pos.isEmpty()) throw UsageError(USAGE, "profile needs a boot image")
                for (file in pos) StockKernel.read(File(file)).let { io.out.println("${it.write(File(out)).name}\t${it.exports.size} exports\t$file") }
                0
            }
            "config" -> {
                val kernel = StockKernel.read(File(pos.singleOrNull() ?: throw UsageError(USAGE, "config needs one boot image")))
                io.out.print(kernel.config ?: throw IllegalArgumentException("${pos[0]}: the kernel does not carry its configuration"))
                0
            }
            "gate" -> {
                if (pos.isNotEmpty()) throw UsageError(USAGE, "gate takes no files")
                val (hl, hok) = HubGate.gate(root)
                val (cl, cok) = ClientGate.gate(root)
                val lines = hl + cl
                val ok = hok && cok
                lines.forEach { io.out.println(it) }
                io.out.println(if (ok) "kmod gate: GREEN" else "kmod gate: RED")
                if (ok) 0 else 1
            }
            else -> throw UsageError(USAGE, "unknown kmod command $cmd")
        }
    }
}
