// SPDX-License-Identifier: GPL-2.0
package org.lumen.hdr

import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.writeText
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.DynamicTest.dynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.hdr.LumenHdr
import org.lumen.shell.Native
import org.lumen.shell.Tree

/**
 * The curve of Lumen HDR (kernel/lumen_hdr_curve.c, the file that the module is built from) against a reference in floating point.
 *
 * An HDR10 pattern mastered to 1000 nits with squares from 240 to 1000 nits: the stock showed every square, and Lumen HDR at 340 nits showed them only up to about 740, because the
 * engine took the peak of the scene for 4000 nits (its ceiling) and the curve of BT.2390 ends flat. With `meta_mode` the peak of the stream limits that of the scene, a histogram that
 * could not be read falls back to it and never to the ceiling, and `knee_pct`, `knee_min_pct` and `end_slope_pct` keep a slope up to the peak. Without them the engine stays the one of the
 * X50, bit for bit: [ORIGINAL] has its digests.
 */
class CurveTest {
    @TempDir lateinit var place: Path
    private val asked = mutableListOf<DynamicTest>()
    private lateinit var host: Path

    private fun chk(name: String, ok: Boolean, more: Any? = null) { asked += dynamicTest(name) { check(ok) { "$name: $more" } } }

    @TestFactory fun theEngine(): List<DynamicTest> {
        val kernel = "vendors/xgimi/modules/lumen-hdr-mt9681/kernel"
        for (file in listOf("lumen_hdr_curve.c", "lumen_hdr_curve.h", "test/lh_host.c")) Tree.file("$kernel/$file").toFile().copyTo(place.resolve(file).toFile())
        place.resolve("lumen_hdr_tables.h").writeText(LumenHdr.tables())
        host = Native.compile(place, "lh_host", "-O2", "test/lh_host.c", "lumen_hdr_curve.c", "-lm")
        original()
        options()
        return asked
    }

    private fun exec(args: List<Any>, input: String? = null): String = Native.run(place, "$host", *args.map { "$it" }.toTypedArray(), input = input).also { check(it.exit == 0) { "$args: ${it.said}" } }.said
    private fun ints(s: String) = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map { it.toLong() }
    private fun curve(src: Int, tgt: Int, panel: Int) = ints(exec(listOf("curve", src, tgt, panel)))
    private fun curve2(src: Int, tgt: Int, panel: Int, knee: Int, kmin: Int, slope: Int) = ints(exec(listOf("curve2", src, tgt, panel, knee, kmin, slope)))
    private fun feed(rows: List<List<Long>>, dt: Int = 40) = rows.joinToString("") { h -> "%d %d %s\n".format(dt, h.size, h.joinToString(" ")) }
    private fun run2(rows: List<List<Long>>, tgt: Int, panel: Int, metaMode: Int, meta: Int, knee: Int, kmin: Int, slope: Int): List<List<Long>> =
        exec(listOf("run2", tgt, panel, 100, 100, metaMode, meta, knee, kmin, slope), feed(rows)).trim().split("\n").map { ints(it) }
    private fun z9x(rows: List<List<Long>>, tgt: Int, panel: Int, meta: Int) = run2(rows, tgt, panel, 1, meta, Z9X.first, Z9X.second, Z9X.third)
    private fun orig(rows: List<List<Long>>, tgt: Int, panel: Int) = run2(rows, tgt, panel, 0, 0, 150, 0, 0)

    private fun original() {
        val said = mutableMapOf("curve" to listOf(300, 400, 600, 1000, 1500, 2000, 4000, 10000).flatMap { s -> listOf(2000, 3405, 5000).flatMap { t -> listOf(2000, 3405).map { p -> exec(listOf("curve", s, t, p)) } } }.joinToString(""))
        val rows = feed(lcgHists(300) + List(20) { Z9X_HIST } + List(20) { histFor(4000.0) } + List(60) { histFor(600.0) })
        for ((target, strength, budget) in listOf(Triple(3405, 100, 100), Triple(2000, 100, 100), Triple(3405, 50, 1000))) said["run $target $strength $budget"] = exec(listOf("run", target, strength, budget), rows)
        for ((what, text) in said) chk("the original engine, $what", sha256(text) == ORIGINAL[what], sha256(text))
    }

    private fun options() {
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
        chk("curve2 equals the float reference within 2 codes", worst <= 2, worst)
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
        chk("curve2 monotonic over 300 random parameter sets", bad.isEmpty(), bad.take(3))

        // 3. the 1000-nit pattern: the case that showed it
        val lv = (240..1000 step 20).toList()
        val hot = List(25) { histFor(4500.0) }   // histogram says 4000+ nit (what the module saw), stream says 1000
        for ((tgt, name) in listOf(2000 to "200", 3405 to "340")) {
            val old = orig(hot, tgt, tgt).last()
            val new = z9x(hot, tgt, tgt, 1000).last()
            val oldStep = minStep(old.drop(6), lv)
            val newStep = minStep(new.drop(6), lv)
            chk("panel %s: original engine reproduces the clip (src %d, step %s < 2.8 codes)".format(name, old[2], f(oldStep, 2)),
                old[2] >= 3900 && oldStep < 2.8)
            chk("panel %s: MaxCLL 1000 caps the source peak (src %d)".format(name, new[2]), new[2] in 990..1010)
            chk("panel %s: every 20-nit step 240..1000 >= %s codes (min %s)".format(name, f(VISIBLE_CODES, 1), f(newStep, 2)),
                newStep >= VISIBLE_CODES)
            val top = lutAt(new.drop(6), 1000.0)
            chk("panel %s: 1000 nit reaches the top codes (%d)".format(name, top.toLong()), top >= 1012)
            // mids: the 100-nit level against the original engine on the same scene (its src-4000 curve): the same at
            // 340; at 200 the room for the top squares costs up to ~4 % light there (11 codes)
            val mOld = lutAt(old.drop(6), 100.0)
            val mNew = lutAt(new.drop(6), 100.0)
            chk("panel %s: 100-nit level %s vs %s before".format(name, f(mNew, 0), f(mOld, 0)), mNew >= mOld - (if (tgt == 2000) 12 else 3))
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
                name, new[2], f(lutAt(new.drop(6), 100.0), 0), f(lutAt(old.drop(6), 100.0), 0), f(minStep(new.drop(6), lv4), 2),
                f(minStep(old.drop(6), lv4), 2)),
                new[2] in 3900..4000 && Math.abs(lutAt(new.drop(6), 100.0) - lutAt(old.drop(6), 100.0)) <= 3 &&
                    minStep(new.drop(6), lv4) >= minStep(old.drop(6), lv4))
            val film = List(25) { histFor(4500.0) }
            new = z9x(film, tgt, tgt, 0).last()
            old = orig(film, tgt, tgt).last()
            val lv3 = (300..1000 step 20).toList()
            chk("panel %s, 4000-nit film, no metadata: 100-nit level within 3 codes of the original (%s vs %s)".format(
                name, f(lutAt(new.drop(6), 100.0), 0), f(lutAt(old.drop(6), 100.0), 0)),
                Math.abs(lutAt(new.drop(6), 100.0) - lutAt(old.drop(6), 100.0)) <= 3)
            chk("panel %s, 4000-nit film, no metadata: highlight steps 300..1000 not below the original (%s vs %s)".format(
                name, f(minStep(new.drop(6), lv3), 2), f(minStep(old.drop(6), lv3), 2)),
                minStep(new.drop(6), lv3) >= minStep(old.drop(6), lv3))
        }
        // the middle of the roll-off is never starved: interior slope over 240..src stays monotone and > 0 for the kit
        val starved = ArrayList<List<Int>>()
        for (src in listOf(600, 1000, 1500, 2000, 3000, 4000)) for (tgt in listOf(2000, 3405)) {
            val c = curve2(src, tgt, tgt, Z9X.first, Z9X.second, Z9X.third)
            val l = (240..minOf(src, 1000) step 20).toList()
            if (minStep(c, l) <= 0) starved += listOf(src, tgt)
        }
        chk("kit values: no flat 20-nit step between 240 and min(source peak, 1000) nit (src 600..4000, both panels)", starved.isEmpty(), starved)
    }

    private fun f(value: Double, digits: Int) = "%.${digits}f".format(java.util.Locale.ROOT, value)
    private fun sha256(s: String) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.toByteArray()))

    private fun pqToNits(e0: Double): Double {
        val e = minOf(maxOf(e0, 0.0), 1.0)
        val p = Math.pow(e, 1 / M2)
        return 10000.0 * Math.pow(maxOf(p - C1, 0.0) / (C2 - C3 * p), 1 / M1)
    }

    private fun nitsToPq(n: Double): Double {
        val y = Math.pow(maxOf(n, 0.0) / 10000.0, M1)
        return Math.pow((C1 + C2 * y) / (1 + C3 * y), M2)
    }

    /** float reference of the engine curve (black 0): BT.2390 Hermite with the knee rule and end slope */
    private fun refCurve(src: Double, tgt: Double, panel: Double, knee: Int, kmin: Int, slope: Int): List<Long> {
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
            Math.rint(1023 * Math.pow(lin, 1 / 2.2)).toLong()
        }
    }

    /** output code the TMO gives a pixel of this level: 10-bit PQ code, linear between the 256 LUT points */
    private fun lutAt(out: List<Long>, nits: Double): Double {
        val code = minOf(maxOf(Math.rint(nitsToPq(nits) * 1023).toLong(), 0L), 1023L).toInt()
        val i = minOf(code / 4, 254)
        val f = (code - 4 * i) / 4.0
        return if (code <= 1020) out[i] + (out[i + 1] - out[i]) * minOf(f, 1.0) else out[255].toDouble()
    }

    private fun minStep(out: List<Long>, levels: List<Int>): Double {
        val c = levels.map { lutAt(out, it.toDouble()) }
        return (1 until c.size).minOf { c[it] - c[it - 1] }
    }

    /** 32-bin PQ histogram of a frame: background around 100 nits, a share at the given peak */
    private fun histFor(peak: Double, fracTop: Double = 0.02, bins: Int = 32, total: Long = 6220800): List<Long> {
        val h = LongArray(bins)
        val top = minOf((nitsToPq(peak) * bins).toInt(), bins - 1)
        h[minOf((nitsToPq(100.0) * bins).toInt(), bins - 1)] += (total * (1 - fracTop)).toLong()
        h[top] += total - h.sum()
        return h.toList()
    }

    // last histogram the module read on a Z9X (HDR10 pattern, 2026-12-04, /sys/kernel/lumen_hdr/stats)
    private val Z9X_HIST = listOf<Long>(1119097, 467701, 2175, 1824, 50118, 280719, 697455, 617255, 3127, 1490, 24753, 25855, 16973, 77861,
        222576, 254713, 570404, 500528, 99709, 99152, 129366, 153051, 523600, 55994, 229144, 0, 0, 0, 0, 0, 0, 0)

    private fun lcgHists(n: Int, seed: Long = 12345): List<List<Long>> {
        var x = seed
        return (0 until n).map {
            (0 until 32).map {
                x = (1103515245 * x + 12345) and 0x7fffffff
                if ((x and 7) != 0L) (x shr 8) % 200000 else 0L
            }
        }
    }

    private companion object {
        const val M1 = LumenHdr.M1
        const val M2 = LumenHdr.M2
        const val C1 = LumenHdr.C1
        const val C2 = LumenHdr.C2
        const val C3 = LumenHdr.C3
        /** What the module sets on a Z9X: the knee and its floor in percent of the target, and the slope. */
        val Z9X = Triple(200, 25, 85)
        /** For a step of 20 nits. */
        const val VISIBLE_CODES = 4.0

        /** The engine that shipped for the X50 first. */
        val ORIGINAL = mapOf("curve" to "38dec4a0b5d97d67f307a64d4f43d540c78dd911e9becdc197d318ac0bbdfc4c", "run 2000 100 100" to "c72e6cfa07acc49649faddf69b446e22f0b3293158a03e7d2250041f84af8142",
            "run 3405 100 100" to "270d90599d0c2d05c682ef551ee2a9b91137317d9530e86d11eb41c62ff40501", "run 3405 50 1000" to "5c3ddf73520410650a0d4b0a3c1ae9ff6225699e315f9d4395cfcc2e82ba8fee")
    }
}
