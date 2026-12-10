// SPDX-License-Identifier: GPL-2.0
package org.lumen.kt.hdr

import java.io.File
import java.io.PrintStream
import java.security.MessageDigest

/**
 * Host test of the Lumen HDR highlight options (meta_mode, knee_pct, knee_min_pct, end_slope_pct) on the lh_host the
 * module's own lumen_hdr_curve.c builds (kernel/test/run_host.sh). Exit 0 only if every check passes.
 *
 * Case behind it (a Z9X, 2026-12-03): an HDR10 pattern mastered to 1000 nits (MaxCLL 1000, MDL 1000) with squares from
 * 240 to 1000 nits. Stock showed every square; Lumen HDR at panel 340 showed them only up to ~740 nits (200: fewer)
 * because the engine took the scene peak as 4000 nits (the ceiling) and BT.2390 ends with slope 0, so the top squares
 * landed within ~2.7 output codes per 20-nit step. With meta_mode the stream's peak caps the source peak, a failed
 * histogram read falls back to it (never to the ceiling), and knee_pct / knee_min_pct / end_slope_pct keep a slope up
 * to the source peak (the end slope backs off where it would starve the middle). The defaults must stay the original
 * engine bit for bit (X50): kernel/test/legacy_golden.json (--write-golden records it).
 * The report lines are those of the Python test it replaces; a FAIL line's details print in Kotlin's own form.
 */
object MetaTest {
    private const val M1 = LumenHdr.M1
    private const val M2 = LumenHdr.M2
    private const val C1 = LumenHdr.C1
    private const val C2 = LumenHdr.C2
    private const val C3 = LumenHdr.C3
    private val Z9X = Triple(200, 25, 85)   // the Z9X kit values (knee, kmin: % of the target, slope)
    private const val VISIBLE_CODES = 4.0   // per 20-nit step

    fun pqToNits(e0: Double): Double {
        val e = minOf(maxOf(e0, 0.0), 1.0)
        val p = Math.pow(e, 1 / M2)
        return 10000.0 * Math.pow(maxOf(p - C1, 0.0) / (C2 - C3 * p), 1 / M1)
    }

    fun nitsToPq(n: Double): Double {
        val y = Math.pow(maxOf(n, 0.0) / 10000.0, M1)
        return Math.pow((C1 + C2 * y) / (1 + C3 * y), M2)
    }

    /** float reference of the engine curve (black 0): BT.2390 Hermite with the knee rule and end slope */
    fun refCurve(src: Double, tgt: Double, panel: Double, knee: Int, kmin: Int, slope: Int): List<Long> {
        val tp = nitsToPq(tgt)
        val sp = nitsToPq(src)
        val ml = tp / sp
        var ks = maxOf(1.5 * ml - 0.5, 0.0)
        if (knee != 150 || kmin != 0) {
            val k = maxOf(150, minOf(400, knee)) / 100.0
            var k2 = k * ml - (k - 1)
            if (kmin != 0) k2 = maxOf(k2, nitsToPq(tgt * minOf(kmin, 100) / 100) / sp)
            ks = minOf(maxOf(k2, 0.0), ks)
        }
        var s = minOf(slope, 100) / 100.0
        if (s != 0.0 && sp > tp) {
            val dl = (ml - ks) / (1 - ks)
            s = minOf(s, maxOf(0.0, 9 * (dl - 21845.0 / 65536)))
        }
        return (0 until 256).map { i ->
            val eIn = 4.0 * i / 1023
            val e4 = if (sp <= tp) minOf(eIn, tp) else {
                val e1 = eIn / sp
                val e2 = when {
                    e1 >= 1 -> ml
                    e1 < ks -> e1
                    else -> {
                        val t = (e1 - ks) / (1 - ks)
                        val t2 = t * t
                        val t3 = Math.pow(t, 3.0)
                        (2 * t3 - 3 * t2 + 1) * ks + (t3 - 2 * t2 + t) * (1 - ks) + (-2 * t3 + 3 * t2) * ml + (t3 - t2) * (1 - ks) * s
                    }
                }
                e2 * sp
            }
            val lin = minOf(maxOf(pqToNits(e4) / panel, 0.0), 1.0)
            LumenHdr.pyRound(1023 * Math.pow(lin, 1 / 2.2))
        }
    }

    /** output code the TMO gives a pixel of this level: 10-bit PQ code, linear between the 256 LUT points */
    fun lutAt(out: List<Long>, nits: Double): Double {
        val code = minOf(maxOf(LumenHdr.pyRound(nitsToPq(nits) * 1023), 0L), 1023L).toInt()
        val i = minOf(code / 4, 254)
        val f = (code - 4 * i) / 4.0
        return if (code <= 1020) out[i] + (out[i + 1] - out[i]) * minOf(f, 1.0) else out[255].toDouble()
    }

    fun minStep(out: List<Long>, levels: List<Int>): Double {
        val c = levels.map { lutAt(out, it.toDouble()) }
        return (1 until c.size).minOf { c[it] - c[it - 1] }
    }

    /** 32-bin PQ histogram of a frame: background around 100 nits, a share at the given peak */
    fun histFor(peak: Double, fracTop: Double = 0.02, bins: Int = 32, total: Long = 6220800): List<Long> {
        val h = LongArray(bins)
        val top = minOf((nitsToPq(peak) * bins).toInt(), bins - 1)
        h[minOf((nitsToPq(100.0) * bins).toInt(), bins - 1)] += (total * (1 - fracTop)).toLong()
        h[top] += total - h.sum()
        return h.toList()
    }

    // last histogram the module read on a Z9X (HDR10 pattern, 2026-12-04, /sys/kernel/lumen_hdr/stats)
    val Z9X_HIST = listOf<Long>(1119097, 467701, 2175, 1824, 50118, 280719, 697455, 617255, 3127, 1490, 24753, 25855, 16973, 77861,
        222576, 254713, 570404, 500528, 99709, 99152, 129366, 153051, 523600, 55994, 229144, 0, 0, 0, 0, 0, 0, 0)

    fun lcgHists(n: Int, seed: Long = 12345): List<List<Long>> {
        var x = seed
        return (0 until n).map {
            (0 until 32).map {
                x = (1103515245 * x + 12345) and 0x7fffffff
                if ((x and 7) != 0L) (x shr 8) % 200000 else 0L
            }
        }
    }

    private fun sha256(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun run(host: String, golden: File, write: Boolean, out: PrintStream): Int {
        val checks = ArrayList<Pair<String, Map<String, Any?>>>()
        val fails = ArrayList<String>()
        fun chk(name: String, ok: Boolean, d: Map<String, Any?> = emptyMap()) {
            checks += name to (mapOf("ok" to ok) + d)
            if (!ok) fails += name
        }
        fun exec(args: List<Any>, stdin: String? = null): String {
            val p = ProcessBuilder(listOf(host) + args.map { it.toString() }).start()
            val writer = Thread { p.outputStream.use { o -> if (stdin != null) o.write(stdin.toByteArray()) } }
            writer.start()
            val text = p.inputStream.readBytes().toString(Charsets.UTF_8)
            p.errorStream.readBytes()
            writer.join()
            if (p.waitFor() != 0) throw IllegalStateException("$host ${args.joinToString(" ")} exited ${p.exitValue()}")
            return text
        }
        fun ints(s: String) = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map { it.toLong() }
        fun curve(src: Int, tgt: Int, panel: Int) = ints(exec(listOf("curve", src, tgt, panel)))
        fun curve2(src: Int, tgt: Int, panel: Int, knee: Int, kmin: Int, slope: Int) =
            ints(exec(listOf("curve2", src, tgt, panel, knee, kmin, slope)))
        fun feed(rows: List<List<Long>>, dt: Int = 40) = rows.joinToString("") { h -> "%d %d %s\n".format(dt, h.size, h.joinToString(" ")) }
        fun run2(rows: List<List<Long>>, tgt: Int, panel: Int, metaMode: Int, meta: Int, knee: Int, kmin: Int, slope: Int,
                 strength: Int = 100, budget: Int = 100): List<List<Long>> {
            val o = exec(listOf("run2", tgt, panel, strength, budget, metaMode, meta, knee, kmin, slope), feed(rows))
            return o.trim().split("\n").map { ints(it) }
        }
        fun z9x(rows: List<List<Long>>, tgt: Int, panel: Int, meta: Int) = run2(rows, tgt, panel, 1, meta, Z9X.first, Z9X.second, Z9X.third)
        fun orig(rows: List<List<Long>>, tgt: Int, panel: Int) = run2(rows, tgt, panel, 0, 0, 150, 0, 0)

        // 1. the original engine is untouched by default (X50 behaviour): legacy commands vs the recorded digests
        val sections = sortedMapOf<String, String>()
        val sb = StringBuilder()
        for (s in listOf(300, 400, 600, 1000, 1500, 2000, 4000, 10000)) for (t in listOf(2000, 3405, 5000)) for (p in listOf(2000, 3405))
            sb.append(exec(listOf("curve", s, t, p)))
        sections["curve"] = sb.toString()
        val rows = lcgHists(300) + List(20) { Z9X_HIST } + List(20) { histFor(4000.0) } + List(60) { histFor(600.0) }
        val txt = feed(rows)
        for ((t, st, b) in listOf(Triple(3405, 100, 100), Triple(2000, 100, 100), Triple(3405, 50, 1000)))
            sections["run_%d_%d_%d".format(t, st, b)] = exec(listOf("run", t, st, b), txt)
        val digests = LinkedHashMap<String, Any?>()
        for ((k, v) in sections) digests[k] = sha256(v)
        if (write) {
            golden.writeText(Py.json(digests, 1, sortKeys = true))
            out.println("golden written: $golden")
            return 0
        }
        val want = LinkedHashMap<String, Any?>()
        for (m in Regex("\"([^\"]+)\": \"([0-9a-f]+)\"").findAll(golden.readText())) want[m.groupValues[1]] = m.groupValues[2]
        chk("defaults = the original engine (curve + run digests recorded from 081619f8e)", digests == want,
            mapOf("differ" to want.keys.filter { digests[it] != want[it] }))
        val same = listOf(400, 1000, 4000).all { s -> listOf(2000, 3405).all { t -> listOf(2000, 3405).all { p ->
            curve2(s, t, p, 150, 0, 0) == curve(s, t, p) } } }
        chk("curve2 with 150/0/0 equals curve", same)

        // 2. new curve vs float reference, and monotonic over a parameter sweep
        var worst = 0L
        for (src in listOf(300, 500, 1000, 1500, 4000, 10000)) for (tgt in listOf(2000, 3405))
            for ((knee, kmin, slope) in listOf(Triple(200, 25, 85), Triple(175, 0, 60), Triple(250, 50, 30), Triple(400, 0, 100), Triple(150, 40, 50))) {
                val c = curve2(src, tgt, tgt, knee, kmin, slope)
                val r = refCurve(src.toDouble(), tgt / 10.0, tgt / 10.0, knee, kmin, slope)
                worst = maxOf(worst, c.zip(r).maxOf { Math.abs(it.first - it.second) })
            }
        chk("curve2 equals the float reference within 2 codes", worst <= 2, mapOf("max_code_diff" to worst))
        val bad = ArrayList<List<Long>>()
        var x = 7L
        repeat(300) {
            x = (1103515245 * x + 12345) and 0x7fffffff
            val src = 200 + x % 9800
            val tgt = 500 + (x shr 4) % 4500
            val knee = 150 + (x shr 8) % 251
            val kmin = (x shr 12) % 101
            val slope = (x shr 16) % 101
            val c = curve2(src.toInt(), tgt.toInt(), tgt.toInt(), knee.toInt(), kmin.toInt(), slope.toInt())
            if ((1 until 256).any { c[it] < c[it - 1] }) bad += listOf(src, tgt, knee, kmin, slope)
        }
        chk("curve2 monotonic over 300 random parameter sets", bad.isEmpty(), mapOf("first" to bad.take(3)))

        // 3. the 1000-nit pattern: the case that showed it
        val lv = (240..1000 step 20).toList()
        val hot = List(25) { histFor(4500.0) }   // histogram says 4000+ nit (what the module saw), stream says 1000
        for ((tgt, name) in listOf(2000 to "200", 3405 to "340")) {
            val old = orig(hot, tgt, tgt).last()
            val new = z9x(hot, tgt, tgt, 1000).last()
            val oldStep = minStep(old.drop(6), lv)
            val newStep = minStep(new.drop(6), lv)
            chk("panel %s: original engine reproduces the clip (src %d, step %s < 2.8 codes)".format(name, old[2], Py.f(oldStep, 2)),
                old[2] >= 3900 && oldStep < 2.8)
            chk("panel %s: MaxCLL 1000 caps the source peak (src %d)".format(name, new[2]), new[2] in 990..1010)
            chk("panel %s: every 20-nit step 240..1000 >= %s codes (min %s)".format(name, Py.f(VISIBLE_CODES, 1), Py.f(newStep, 2)),
                newStep >= VISIBLE_CODES, mapOf("min_step" to Math.rint(newStep * 100) / 100))
            val top = lutAt(new.drop(6), 1000.0)
            chk("panel %s: 1000 nit reaches the top codes (%d)".format(name, top.toLong()), top >= 1012)
            // mids: the 100-nit level against the original engine on the same scene (its src-4000 curve): the same at
            // 340; at 200 the room for the top squares costs up to ~4 % light there (11 codes)
            val mOld = lutAt(old.drop(6), 100.0)
            val mNew = lutAt(new.drop(6), 100.0)
            chk("panel %s: 100-nit level %s vs %s before".format(name, Py.f(mNew, 0), Py.f(mOld, 0)), mNew >= mOld - (if (tgt == 2000) 12 else 3))
        }

        // 4. the real Z9X histogram: PQ input domain (top bin 983..1310 nit), metadata caps the bin edge
        val z = z9x(List(10) { Z9X_HIST }, 3405, 3405, 1000).last()
        val zl = orig(List(10) { Z9X_HIST }, 3405, 3405).last()
        chk("Z9X histogram: raw peak in the top used bin (%d nit)".format(z[0]), z[0] in 983..1310)
        chk("Z9X histogram + MaxCLL 1000: source %d nit (original engine %d)".format(z[2], zl[2]), z[2] in 990..1010)

        // 5. failed reads are no data: never the ceiling, metadata (or the static peak) instead
        val fail = List(50) { emptyList<Long>() }   // 2 s of failed reads
        var r = z9x(fail, 3405, 3405, 1000)
        chk("only failed reads + MaxCLL 1000: source = 1000 every tick", r.all { it[2] in 990..1010 })
        r = z9x(fail, 3405, 3405, 0)
        chk("only failed reads, no metadata: static 1000, not the ceiling", r.all { it[2] in 990..1010 })
        r = z9x(List(10) { histFor(4500.0) } + fail, 3405, 3405, 0)
        chk("4000+ scene then reads fail: after hist_stale_ms the source leaves the ceiling (%d -> %d)".format(r[9][2], r.last()[2]),
            r[9][2] >= 3900 && r.last()[2] in 990..1010)
        r = z9x(List(10) { histFor(4500.0) } + List(20) { emptyList() }, 3405, 3405, 0)
        chk("short read gap (0.8 s) keeps the scene peak", r.last()[2] >= 3900)

        // 6. dark scene in a 1000-nit stream: scene peak below the metadata still adapts (brighter mids)
        val dark = z9x(List(100) { histFor(500.0) }, 3405, 3405, 1000).last()
        chk("dark scene under MaxCLL 1000: source follows the scene (%d nit)".format(dark[2]), dark[2] in 400 until 990)

        // 7. streams above the 4000-nit ceiling and 4000-nit films without metadata: the metadata only caps downward,
        //    and where the knee floor meets the BT.2390 knee the end slope backs off to the original curve
        val ten = List(25) { histFor(10000.0, 0.05) }
        for ((tgt, name) in listOf(2000 to "200", 3405 to "340")) {
            var new = z9x(ten, tgt, tgt, 10000).last()
            var old = orig(ten, tgt, tgt).last()
            val lv4 = (1000..4000 step 100).toList()
            chk("panel %s, MDL 10000 stream: source at the 4000 ceiling (%d), 100-nit level %s vs %s, 1000..4000 steps %s vs %s".format(
                name, new[2], Py.f(lutAt(new.drop(6), 100.0), 0), Py.f(lutAt(old.drop(6), 100.0), 0), Py.f(minStep(new.drop(6), lv4), 2),
                Py.f(minStep(old.drop(6), lv4), 2)),
                new[2] in 3900..4000 && Math.abs(lutAt(new.drop(6), 100.0) - lutAt(old.drop(6), 100.0)) <= 3 &&
                    minStep(new.drop(6), lv4) >= minStep(old.drop(6), lv4))
            val film = List(25) { histFor(4500.0) }
            new = z9x(film, tgt, tgt, 0).last()
            old = orig(film, tgt, tgt).last()
            val lv3 = (300..1000 step 20).toList()
            chk("panel %s, 4000-nit film, no metadata: 100-nit level within 3 codes of the original (%s vs %s)".format(
                name, Py.f(lutAt(new.drop(6), 100.0), 0), Py.f(lutAt(old.drop(6), 100.0), 0)),
                Math.abs(lutAt(new.drop(6), 100.0) - lutAt(old.drop(6), 100.0)) <= 3)
            chk("panel %s, 4000-nit film, no metadata: highlight steps 300..1000 not below the original (%s vs %s)".format(
                name, Py.f(minStep(new.drop(6), lv3), 2), Py.f(minStep(old.drop(6), lv3), 2)),
                minStep(new.drop(6), lv3) >= minStep(old.drop(6), lv3))
        }
        // the middle of the roll-off is never starved: interior slope over 240..src stays monotone and > 0 for the kit
        val starved = ArrayList<List<Int>>()
        for (src in listOf(600, 1000, 1500, 2000, 3000, 4000)) for (tgt in listOf(2000, 3405)) {
            val c = curve2(src, tgt, tgt, Z9X.first, Z9X.second, Z9X.third)
            val l = (240..minOf(src, 1000) step 20).toList()
            if (minStep(c, l) <= 0) starved += listOf(src, tgt)
        }
        chk("kit values: no flat 20-nit step between 240 and min(source peak, 1000) nit (src 600..4000, both panels)", starved.isEmpty(),
            mapOf("flat" to starved))

        for ((name, d) in checks) out.println(Py.left(name, 100) + " " + if (d["ok"] == true) "OK" else "FAIL " + Py.repr(mapOf("check" to name) + d))
        out.println("META_TESTS " + if (fails.isEmpty()) "GREEN" else "RED " + Py.repr(fails))
        return if (fails.isEmpty()) 0 else 1
    }
}
