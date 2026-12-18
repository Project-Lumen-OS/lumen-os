// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

import org.lumen.core.OverlayCap;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleRows;

/**
 * Host tests of Sound info: every parser on streams built bit by bit from the formats' syntax (TrueHD access units with
 * an Evolution frame, E-AC-3 and AC-3 frames with EMDF, DTS core and extension substream, OAMD payloads, Matroska with
 * cues, lacing and a picture track to step over), the same parsers fuzzed with damaged and cut streams (nothing may
 * escape as an exception, every value stays in range), the level arithmetic, the room drawing, the card against Lumen
 * Core's own overlay limits (lumen-core OverlayCap), Kodi's answers and the whole rule over a fake Kodi and Core.
 * Argument: the module folder. Optional: SOUNDINFO_REF_DIR = a folder of TrueHD files with the truehd crate's dump
 * next to each (FILE.ref.txt): every OAMD payload must read the same (ReferenceCheck below).
 */
public final class SoundInfoTest {
    static int failed, passed;

    static void ok(String what, boolean c) {
        if (c) passed++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    static void eq(String what, Object want, Object got) {
        boolean same = want == null ? got == null : want.equals(got);
        if (!same) System.out.println("  want " + want + " got " + got);
        ok(what, same);
    }

    static void near(String what, double want, double got, double tol) {
        boolean c = Math.abs(want - got) <= tol;
        if (!c) System.out.println("  want " + want + " got " + got);
        ok(what, c);
    }

    // ------------------------------------------------------------------ bit writing for the synthetic streams
    static final class W {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        int cur, n;
        long bits;

        W put(long v, int count) {
            for (int i = count - 1; i >= 0; i--) bit((int) (v >> i & 1));
            return this;
        }

        W bit(int b) {
            cur = cur << 1 | b;
            n++;
            bits++;
            if (n == 8) {
                out.write(cur);
                cur = 0;
                n = 0;
            }
            return this;
        }

        W bytes(byte[] b) {
            for (byte x : b) put(x & 0xff, 8);
            return this;
        }

        /** EMDF variable_bits(n) of a value below 2^n (one group). */
        W var(long v, int count) { return put(v, count).bit(0); }

        byte[] done() {
            while (n != 0) bit(0);
            return out.toByteArray();
        }
    }

    // ------------------------------------------------------------------ OAMD
    /**
     * An OAMD payload: a standard bed of L, R, C, LFE (LFE silent) and one moving object at x 31/62, y 0 (the front
     * wall), z +1 (the ceiling), -6 dB; in two blocks when {@code twoBlocks}, the second moving it right by 2/62.
     */
    static byte[] oamd(boolean twoBlocks, boolean ext) {
        W body = new W();
        body.bit(0);                                  // b_discard_unknown_element
        body.put(0, 2);                               // sample_offset_code
        body.put(twoBlocks ? 1 : 0, 3);               // num_obj_info_blocks - 1
        for (int b = 0; b < (twoBlocks ? 2 : 1); b++) body.put(0, 6).put(0, 2);
        body.bit(1);                                  // b_reserved_data_not_present
        int blocks = twoBlocks ? 2 : 1;
        for (int o = 0; o < 5; o++) {
            for (int b = 0; b < blocks; b++) {
                body.bit(0);                          // active
                if (b > 0) body.put(2, 2);            // basic info status: as before
                else {
                    if (o == 3) body.put(1, 2);       // LFE: gain code 1 = silent
                    else if (o < 3) body.put(0, 2);   // 0 dB
                    else body.put(2, 2).put(20, 6);   // 14 - 20 = -6 dB
                    body.bit(1);                      // default priority
                }
                if (o == 4) {
                    if (b == 0) {
                        body.put(31, 6).put(0, 6).bit(1).put(15, 4);   // x, y, +z
                        body.bit(0);                  // no distance
                        body.put(0, 3).bit(1);        // zone, elevation
                        body.put(0, 2);               // size
                        body.bit(0);                  // no screen reference
                        body.bit(0);                  // snap
                    } else {
                        body.put(3, 2);               // render status: read
                        body.put(1, 4);               // only the position
                        body.bit(1);                  // differential
                        body.put(2, 3).put(0, 3).put(0, 3);
                        body.bit(0);                  // no distance
                        body.bit(0);                  // snap
                    }
                }
                body.bit(0);                          // no additional table data
            }
        }
        W full = new W();
        long bodyBits = body.bits;
        byte[] b = body.done();
        full.put(0, 2);                               // version
        full.put(4, 5);                               // 5 objects
        full.bit(0).put(5, 4);                        // not dynamic only; beds and dynamic objects
        full.bit(0).bit(0);                           // no distribution, one bed instance
        full.bit(0).bit(1).put(7, 10);                // not LFE only; standard: L/R, C, LFE
        full.put(0, 5);                               // one dynamic object
        full.bit(0);                                  // no alternate data
        full.put(ext ? 2 : 1, 4);                     // elements
        element(full, 1, b, bodyBits);
        if (ext) {
            W e = new W();
            e.bit(0);                                 // b_discard_unknown_element
            e.bit(0);                                 // no divergence blocks
            e.bit(1);                                 // extended precision positions
            for (int blk = 0; blk < (twoBlocks ? 2 : 1); blk++) e.bit(1).put(1, 3).put(1, 2);   // object 4: x + 2/310
            long bits = e.bits;
            element(full, 5, e.done(), bits);
        }
        return full.done();
    }

    static byte[] oamd(boolean twoBlocks) { return oamd(twoBlocks, false); }

    /** An OAMD element: its id, its size in bytes (variable bits) and the body padded to that size. */
    static void element(W full, int id, byte[] b, long bodyBits) {
        full.put(id, 4);
        int bytes = (int) ((bodyBits + 7) / 8);
        full.var(bytes - 1, 4);
        for (int i = 0; i < bodyBits; i++) full.bit(b[i / 8] >> (7 - i % 8) & 1);
        for (long i = bodyBits; i < (long) bytes * 8; i++) full.bit(0);
    }

    static void oamdTests() {
        Oamd.Frame f = Oamd.read(oamd(false));
        ok("oamd: read", f != null);
        if (f == null) return;
        eq("oamd: objects", 5, f.objectCount);
        eq("oamd: bed and fixed", 4, f.fixedCount);
        eq("oamd: bed labels", "[0, 1, 2, 3]", java.util.Arrays.toString(f.bedLabels));
        eq("oamd: bed sounding", "[true, true, true, false]", java.util.Arrays.toString(f.bedOn));
        eq("oamd: bed gains", "[0, 0, 0, -128]", java.util.Arrays.toString(f.bedGain));
        eq("oamd: one moving object", 1, f.objects.length);
        float[] o = f.objects[0];
        ok("oamd: object present", o != null);
        if (o != null) {
            near("oamd: x middle", 0, o[0], 1e-6);
            near("oamd: y front wall", 1, o[1], 1e-6);
            near("oamd: z ceiling", 1, o[2], 1e-6);
            near("oamd: gain -6 dB", -6, o[3], 0);
        }
        Oamd.Frame g = Oamd.read(oamd(true));
        ok("oamd: two blocks read", g != null && g.objects[0] != null);
        if (g != null && g.objects[0] != null) near("oamd: the last block's differential x", 2 / 31.0, g.objects[0][0], 1e-5);
        Oamd.Frame x = Oamd.read(oamd(true, true));
        ok("oamd: extended element read", x != null && x.objects[0] != null);
        if (x != null && x.objects[0] != null) {
            near("oamd: extended precision adds 2/310 to x", 2 / 31.0 + 4 / 310.0, x.objects[0][0], 1e-5);
            near("oamd: extended precision leaves y", 1, x.objects[0][1], 1e-6);
        }
        ok("oamd: version 1 refused", Oamd.read(new byte[] {(byte) 0x40, 0, 0, 0}) == null);
        ok("oamd: empty refused", Oamd.read(new byte[0]) == null);
        byte[] cut = java.util.Arrays.copyOf(oamd(false), 6);
        ok("oamd: cut payload is null, never thrown", Oamd.read(cut) == null);
    }

    // ------------------------------------------------------------------ EMDF / Evolution
    /** An EMDF container (no sync): version 0, key 0, one OAMD payload with a sample offset, the end mark. */
    static byte[] container(byte[] payload, int sampleOffset) {
        W w = new W();
        w.put(0, 2).put(0, 3);
        w.put(Emdf.OAMD, 5);
        w.bit(sampleOffset >= 0 ? 1 : 0);
        if (sampleOffset >= 0) w.var(sampleOffset, 11);
        w.bit(0).bit(0).bit(0);                       // duration, group, coded data
        w.bit(1);                                     // discard unknown payload
        w.var(payload.length, 8);
        w.bytes(payload);
        w.put(0, 5);                                  // end
        w.put(0, 4);                                  // protection lengths
        return w.done();
    }

    static void emdfTests() {
        byte[] c = container(oamd(false), 24);
        W w = new W();
        w.put(5, 3);                                  // three bits in
        w.put(Emdf.SYNC, 16).put(0xFFFF, 16);         // a sync that leads nowhere (too long)
        w.put(Emdf.SYNC, 16).put(c.length, 16).bytes(c);
        w.put(0, 13);
        byte[] frame = w.done();
        List<Emdf.Payload> found = Emdf.scan(frame, 0, frame.length);
        eq("emdf: one OAMD payload at any bit", 1, found.size());
        if (!found.isEmpty()) {
            eq("emdf: sample offset", 24, found.get(0).sampleOffset);
            ok("emdf: payload readable", Oamd.read(found.get(0).bytes) != null);
        }
        eq("emdf: nothing in zeros", 0, Emdf.scan(new byte[64], 0, 64).size());
        eq("emdf: bad range", 0, Emdf.scan(new byte[8], 4, 8).size());
    }

    // ------------------------------------------------------------------ TrueHD
    static byte[] majorSync(boolean atmos) {
        W w = new W();
        w.put(0xF8726FBAL, 32);
        w.put(0, 4).put(0, 1).put(0, 1).put(0, 2).put(0, 2).put(0, 2).put(15, 5).put(0, 2).put(79, 13);
        w.put(0xB752, 16).put(0x1000, 16).put(0, 16);
        w.bit(1).put(1500, 15);
        w.put(1, 4).put(0, 4).put(atmos ? 0x80 : 0, 8);
        for (int i = 0; i < 8; i++) w.put(0, 8);      // channel meaning, no extension
        w.put(0, 16);                                 // CRC (not checked here)
        return w.done();
    }

    /** One access unit: [major sync], one substream of {@code segWords} words, extra data with an Evolution frame. */
    static byte[] accessUnit(boolean major, boolean atmos, byte[] evo, int segWords) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] ms = major ? majorSync(atmos) : new byte[0];
        body.write(ms, 0, ms.length);
        int dirAt = body.size();
        body.write(segWords >> 8 & 0x0F);
        body.write(segWords & 0xff);
        for (int i = 0; i < segWords * 2; i++) body.write(0x55);
        if (evo != null) {
            int words = (2 + evo.length + 1 + 1) / 2;
            body.write(0x00 | words >> 8 & 0x0F);     // header nibble 0 (parity not checked by the reader)
            body.write(words & 0xff);
            body.write(evo.length >> 8 & 0x0F);
            body.write(evo.length & 0xff);
            body.write(evo, 0, evo.length);
            for (int i = 2 + evo.length; i < words * 2; i++) body.write(0);
        }
        byte[] b = body.toByteArray();
        int total = 4 + b.length;
        if (total % 2 != 0) total++;
        byte[] au = new byte[total];
        int lenWords = total / 2;
        au[0] = (byte) (lenWords >> 8 & 0x0F);
        au[1] = (byte) lenWords;
        au[2] = 0x12;
        au[3] = 0x34;
        System.arraycopy(b, 0, au, 4, b.length);
        int x = 0;
        for (int i = 0; i < 4; i++) x ^= au[i] & 0xff;
        x ^= au[4 + dirAt] & 0xff;
        x ^= au[4 + dirAt + 1] & 0xff;
        int fold = (x >> 4 ^ x) & 0xF;
        au[0] |= (byte) ((0xF ^ fold) << 4);
        return au;
    }

    static byte[] trueHdStream(int units) {
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        byte[] evo = container(oamd(false), 0);
        for (int i = 0; i < units; i++) {
            byte[] au = accessUnit(i % 8 == 0, true, evo, 6);
            s.write(au, 0, au.length);
        }
        return s.toByteArray();
    }

    static void trueHdTests() {
        TrueHd.Info i = TrueHd.majorSync(majorSync(true), 0);
        ok("truehd: major sync read", i != null);
        if (i != null) {
            eq("truehd: 48 kHz", 48_000, i.rate);
            eq("truehd: 7.1", "7.1", i.layout());
            ok("truehd: Atmos flag", i.atmos);
            eq("truehd: peak rate", (1500L * 48_000 + 8) >> 4, i.peakBitrate);
        }
        ok("truehd: no Atmos flag", !TrueHd.majorSync(majorSync(false), 0).atmos);
        eq("truehd: major sync length", 28, TrueHd.majorSyncLength(majorSync(true), 0));

        byte[] s = trueHdStream(20);
        TrueHd.Reader r = new TrueHd.Reader();
        r.push(10.0, s, 0, s.length);
        eq("truehd: an OAMD payload per access unit", 20, r.found.size());
        if (r.found.size() == 20) {
            near("truehd: first at the block's time", 10.0, r.found.get(0).t, 1e-9);
            near("truehd: units 1/1200 s apart", 10.0 + 5 / 1200.0, r.found.get(5).t, 1e-9);
        }
        // the same bytes in odd pieces, two blocks: the same payloads; the second block restarts the clock
        TrueHd.Reader p = new TrueHd.Reader();
        int half = s.length / 2 + 3;
        p.push(0, s, 0, 7);
        p.push(0, s, 7, half - 7);
        p.push(0, s, half, s.length - half);
        eq("truehd: split pushes find the same payloads", 20, p.found.size());
        // garbage before the first major sync is passed over
        byte[] junk = new byte[333 + s.length];
        new Random(7).nextBytes(junk);
        System.arraycopy(s, 0, junk, 333, s.length);
        TrueHd.Reader q = new TrueHd.Reader();
        q.push(0, junk, 0, junk.length);
        ok("truehd: resyncs after junk", q.found.size() >= 19);
        // a unit whose parity fails is dropped and the walk waits for the next major sync
        byte[] bad = s.clone();
        bad[2] ^= 0x10;
        TrueHd.Reader b = new TrueHd.Reader();
        b.push(0, bad, 0, bad.length);
        ok("truehd: bad parity drops until the next major sync", b.found.size() < 20 && b.found.size() >= 12);
    }

    // ------------------------------------------------------------------ E-AC-3, AC-3
    static byte[] eac3Frame(boolean dependent, boolean joc, byte[] emdf, int words) {
        W w = new W();
        w.put(0x0B77, 16).put(dependent ? 1 : 0, 2).put(0, 3).put(words - 1, 11);
        w.put(0, 2).put(3, 2).put(dependent ? 2 : 7, 3).bit(dependent ? 0 : 1).put(16, 5);
        w.put(27, 5).bit(0);                          // dialnorm, no compr
        if (dependent) {
            w.bit(1).put(1 << 9, 16);                 // chanmap: Lrs/Rrs
        } else {
            w.bit(0).bit(0);                          // no mixing, no informational metadata
            w.bit(1).put(0, 6).put(joc ? 1 : 0, 8);   // addbsi: one byte, flag_ec3_extension_type_a
        }
        w.put(0, 7);
        if (emdf != null) w.put(Emdf.SYNC, 16).put(emdf.length, 16).bytes(emdf);
        byte[] head = w.done();
        byte[] f = new byte[words * 2];
        System.arraycopy(head, 0, f, 0, Math.min(head.length, f.length));
        return f;
    }

    static byte[] ac3Frame() {
        W w = new W();
        w.put(0x0B77, 16).put(0, 16).put(0, 2).put(30, 6).put(8, 5).put(0, 3).put(7, 3).put(1, 2).put(1, 2).bit(1);
        byte[] head = w.done();
        byte[] f = new byte[896 * 2];
        System.arraycopy(head, 0, f, 0, head.length);
        return f;
    }

    static void eac3Tests() {
        byte[] emdf = container(oamd(false), -1);
        byte[] ind = eac3Frame(false, true, emdf, 400);
        Eac3.Frame f = Eac3.header(ind, 0, ind.length);
        ok("eac3: header read", f != null && f.eac3);
        if (f != null) {
            ok("eac3: JOC flag", f.joc);
            eq("eac3: 6 blocks", 1536, f.samples());
            eq("eac3: bit rate", 800L * 8 * 48_000 / 1536, f.bitrate);
        }
        byte[] dep = eac3Frame(true, false, null, 100);
        ByteArrayOutputStream block = new ByteArrayOutputStream();
        block.write(ind, 0, ind.length);
        block.write(dep, 0, dep.length);
        block.write(ind, 0, ind.length);
        byte[] b = block.toByteArray();
        Eac3.Reader r = new Eac3.Reader();
        r.push(5.0, b, 0, b.length);
        ok("eac3: E-AC-3", r.info.eac3);
        ok("eac3: objects", r.info.joc);
        eq("eac3: 5.1 and a dependent Lrs/Rrs pair = 7.1", "7.1", r.info.layout());
        eq("eac3: OAMD from both independent frames", 2, r.found.size());
        if (r.found.size() == 2) near("eac3: the second a frame later", 5.0 + 1536 / 48_000.0, r.found.get(1).t, 1e-9);
        byte[] plain = eac3Frame(false, false, null, 400);
        Eac3.Reader n = new Eac3.Reader();
        n.push(0, plain, 0, plain.length);
        ok("eac3: no JOC without the flag", !n.info.joc && n.found.isEmpty());
        byte[] a = ac3Frame();
        Eac3.Frame af = Eac3.header(a, 0, a.length);
        ok("ac3: header", af != null && !af.eac3);
        if (af != null) {
            eq("ac3: 448 kbit/s", 448_000L, af.bitrate);
            eq("ac3: frame size", 1792, af.size);
        }
        Eac3.Reader ar = new Eac3.Reader();
        ar.push(0, a, 0, a.length);
        eq("ac3: 5.1", "5.1", ar.info.layout());
        ok("ac3: not E-AC-3", !ar.info.eac3);
    }

    // ------------------------------------------------------------------ DTS
    static byte[] dtsCore(boolean exss) {
        W w = new W();
        w.put(Dts.CORE_SYNC & 0xFFFFFFFFL, 32).bit(1).put(31, 5).bit(0).put(15, 7).put(1023, 14);
        w.put(9, 6).put(13, 4).put(15, 5).put(0, 1).put(0, 4).put(0, 3).put(0, 1).put(0, 1).put(1, 2);
        byte[] head = w.done();
        byte[] f = new byte[1024 + (exss ? 64 : 0)];
        System.arraycopy(head, 0, f, 0, head.length);
        if (exss) {
            put32(f, 1024, Dts.EXSS_SYNC);
            put32(f, 1024 + 20, Dts.XLL_SYNC);
        }
        return f;
    }

    static void put32(byte[] b, int at, int v) {
        b[at] = (byte) (v >>> 24);
        b[at + 1] = (byte) (v >>> 16);
        b[at + 2] = (byte) (v >>> 8);
        b[at + 3] = (byte) v;
    }

    static void dtsTests() {
        byte[] core = dtsCore(false);
        Dts.Info i = Dts.read(core, 0, core.length);
        ok("dts: core read", i != null);
        if (i != null) {
            eq("dts: 5.1", "5.1", i.layout());
            eq("dts: 48 kHz", 48_000, i.rate);
            eq("dts: 768 kbit/s", 768_000L, i.bitrate);
            eq("dts: plain", Dts.Kind.CORE, i.kind);
        }
        byte[] ma = dtsCore(true);
        Dts.Info m = Dts.read(ma, 0, ma.length);
        eq("dts: the lossless extension = DTS-HD MA", Dts.Kind.MA, m == null ? null : m.kind);
        ok("dts: nothing in zeros", Dts.read(new byte[256], 0, 256) == null);
    }

    // ------------------------------------------------------------------ Matroska
    static byte[] el(int id, byte[] body) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int n = id > 0xFFFFFF ? 4 : id > 0xFFFF ? 3 : id > 0xFF ? 2 : 1;
        for (int i = n - 1; i >= 0; i--) o.write(id >>> (8 * i) & 0xff);
        o.write(0x01);                                // 8-byte size
        for (int i = 6; i >= 0; i--) o.write((int) ((long) body.length >>> (8 * i)) & 0xff);
        o.write(body, 0, body.length);
        return o.toByteArray();
    }

    static byte[] uint(int id, long v) {
        byte[] b = new byte[8];
        for (int i = 0; i < 8; i++) b[i] = (byte) (v >>> (8 * (7 - i)));
        return el(id, b);
    }

    static byte[] flt(int id, double v) {
        long x = Double.doubleToLongBits(v);
        byte[] b = new byte[8];
        for (int i = 0; i < 8; i++) b[i] = (byte) (x >>> (8 * (7 - i)));
        return el(id, b);
    }

    static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }

    static byte[] simpleBlock(int track, int tc, int flags, byte[] data) {
        return el(Mkv.SIMPLE_BLOCK, cat(new byte[] {(byte) (0x80 | track), (byte) (tc >> 8), (byte) tc, (byte) flags}, data));
    }

    /** 1 s of 16-bit stereo PCM at 48 kHz: left a constant half scale (-6.02 dB RMS), right silent. */
    static byte[] pcmSecond() {
        byte[] b = new byte[48_000 * 4];
        for (int i = 0; i < 48_000; i++) {
            b[i * 4] = 0x00;
            b[i * 4 + 1] = 0x40;
        }
        return b;
    }

    /** A Matroska file: a picture track (stepped over), a PCM track and a TrueHD track; two clusters with cues. */
    static byte[] mkv() {
        byte[] info = el(Mkv.INFO, cat(uint(Mkv.TIMESTAMP_SCALE, 1_000_000), flt(Mkv.DURATION, 2000)));
        byte[] video = el(Mkv.TRACK_ENTRY, cat(uint(Mkv.TRACK_NUMBER, 1), uint(Mkv.TRACK_TYPE, 1),
                el(Mkv.CODEC_ID, "V_MPEG4/ISO/AVC".getBytes(StandardCharsets.US_ASCII))));
        byte[] pcm = el(Mkv.TRACK_ENTRY, cat(uint(Mkv.TRACK_NUMBER, 2), uint(Mkv.TRACK_TYPE, 2),
                el(Mkv.CODEC_ID, "A_PCM/INT/LIT".getBytes(StandardCharsets.US_ASCII)),
                el(Mkv.AUDIO, cat(flt(Mkv.SAMPLING_FREQUENCY, 48_000), uint(Mkv.CHANNELS, 2), uint(Mkv.BIT_DEPTH, 16)))));
        byte[] thd = el(Mkv.TRACK_ENTRY, cat(uint(Mkv.TRACK_NUMBER, 3), uint(Mkv.TRACK_TYPE, 2),
                el(Mkv.CODEC_ID, "A_TRUEHD".getBytes(StandardCharsets.US_ASCII)),
                el(Mkv.AUDIO, cat(flt(Mkv.SAMPLING_FREQUENCY, 48_000), uint(Mkv.CHANNELS, 8)))));
        byte[] tracks = el(Mkv.TRACKS, cat(video, pcm, thd));
        byte[] stream = trueHdStream(2400);           // 2 s of access units
        int half = stream.length / 2;
        // cut at an access unit boundary near the middle
        int cutAt = 0;
        for (int p = 0; p < half; ) {
            int len = ((stream[p] & 0x0F) << 8 | stream[p + 1] & 0xff) * 2;
            p += len;
            cutAt = p;
        }
        byte[] pic = new byte[50_000];
        new Random(1).nextBytes(pic);
        byte[] second = pcmSecond();
        byte[] xiph = cat(new byte[] {1, (byte) 255, (byte) 255, 10}, java.util.Arrays.copyOfRange(stream, cutAt,
                stream.length));                       // two laced frames: the lace sizes are taken off
        byte[] c0 = el(Mkv.CLUSTER, cat(uint(Mkv.CLUSTER_TIMESTAMP, 0), simpleBlock(1, 0, 0x80, pic),
                simpleBlock(2, 0, 0x80, second),
                el(Mkv.BLOCK_GROUP, el(Mkv.BLOCK, cat(new byte[] {(byte) 0x83, 0, 0, 0},
                        java.util.Arrays.copyOf(stream, cutAt))))));
        byte[] c1 = el(Mkv.CLUSTER, cat(uint(Mkv.CLUSTER_TIMESTAMP, 1000), simpleBlock(1, 0, 0x80, pic),
                simpleBlock(2, 0, 0x82, cat(new byte[] {1, (byte) 255, (byte) 255, 10}, second)),   // Xiph laced PCM
                simpleBlock(3, 0, 0x82, xiph)));
        byte[] cuesDummy = cues(0, 0);
        long c0Pos = info.length + tracks.length + cuesDummy.length;
        byte[] cues = cues(c0Pos, c0Pos + c0.length);
        byte[] segment = el(Mkv.SEGMENT, cat(info, tracks, cues, c0, c1));
        byte[] ebml = el(Mkv.EBML, el(0x4282, "matroska".getBytes(StandardCharsets.US_ASCII)));
        return cat(ebml, segment);
    }

    static byte[] cues(long a, long b) {
        byte[] p0 = el(Mkv.CUE_POINT, cat(uint(Mkv.CUE_TIME, 0), el(Mkv.CUE_TRACK_POSITIONS,
                cat(uint(0xF7, 1), uint(Mkv.CUE_CLUSTER_POSITION, a)))));
        byte[] p1 = el(Mkv.CUE_POINT, cat(uint(Mkv.CUE_TIME, 1000), el(Mkv.CUE_TRACK_POSITIONS,
                cat(uint(0xF7, 1), uint(Mkv.CUE_CLUSTER_POSITION, b)))));
        return el(Mkv.CUES, cat(p0, p1));
    }

    static final class Mem implements Mkv.Source {
        final byte[] b;
        int reads;
        long bytes;

        Mem(byte[] b) { this.b = b; }

        @Override public long size() { return b.length; }

        @Override public int read(long pos, byte[] d, int off, int len) {
            if (pos < 0 || pos >= b.length) return -1;
            int n = (int) Math.min(len, b.length - pos);
            System.arraycopy(b, (int) pos, d, off, n);
            reads++;
            bytes += n;
            return n;
        }
    }

    static void mkvTests() throws IOException {
        byte[] file = mkv();
        Mem src = new Mem(file);
        Mkv m = Mkv.open(src);
        ok("mkv: opened", m != null);
        if (m == null) return;
        eq("mkv: two audio tracks", 2, m.audio.size());
        eq("mkv: PCM first", "A_PCM/INT/LIT", m.audio.get(0).codec);
        eq("mkv: its place among the sound tracks", 1, m.audio.get(1).audioIndex);
        near("mkv: duration", 2.0, m.durationS, 1e-9);
        ok("mkv: a cue moves the start to the second cluster", m.clusterFor(1.5) > m.clusterFor(0.5));
        List<double[]> seen = new ArrayList<>();
        src.bytes = 0;
        m.read(m.audio.get(0), 0, 10, (t, d, f, n) -> seen.add(new double[] {t, n}));
        eq("mkv: both PCM blocks", 2, seen.size());
        if (seen.size() == 2) near("mkv: second block at 1 s", 1.0, seen.get(1)[0], 1e-9);
        ok("mkv: the picture blocks are not read", src.bytes < 2 * pcmSecond().length + 20_000);
        List<double[]> late = new ArrayList<>();
        m.read(m.audio.get(0), 1.2, 10, (t, d, f, n) -> late.add(new double[] {t, n}));
        eq("mkv: a read from 1.2 s starts at the cue of 1 s", 1, late.size());

        Window w = Analyzer.read(m, m.audio.get(0), 0, 2);
        ok("pcm: measured", w.measured);
        eq("pcm: channels", "[L, R]", java.util.Arrays.toString(w.channels));
        ok("pcm: about 12 moments a second", w.moments.size() >= 22 && w.moments.size() <= 26);
        if (!w.moments.isEmpty()) {
            near("pcm: left at -6.02 dB", -6.0206, w.moments.get(3).levels[0], 0.01);
            ok("pcm: right silent", w.moments.get(3).levels[1] == Levels.SILENT);
            Window.Moment late2 = w.moments.get(w.indexAt(1.5));
            near("pcm: laced block, left still -6.02 dB (lace sizes taken off)", -6.0206, late2.levels[0], 0.01);
            ok("pcm: laced block, right still silent", late2.levels[1] == Levels.SILENT);
        }
        Window t = Analyzer.read(m, m.audio.get(1), 0, 2);
        eq("truehd in mkv: codec", Window.Codec.TRUEHD, t.codec);
        ok("truehd in mkv: Atmos", t.objects);
        eq("truehd in mkv: layout", "7.1", t.layout);
        eq("truehd in mkv: bed from the OAMD", "[L, R, C, LFE]", java.util.Arrays.toString(t.channels));
        eq("truehd in mkv: a moment per access unit over both clusters (laced frames too)", 2400, t.moments.size());
        int i = t.indexAt(1.5);
        ok("truehd in mkv: the moment at 1.5 s", i >= 0 && Math.abs(t.moments.get(i).t - 1.5) < 0.01);
        ok("mkv: not Matroska", Mkv.open(new Mem(new byte[64])) == null);
    }

    // ------------------------------------------------------------------ levels, room, card
    static void levelTests() {
        near("levels: full scale RMS 0 dB", 0, Levels.rmsDb(10, 10), 1e-6);
        ok("levels: nothing is silent", Levels.rmsDb(0, 10) == Levels.SILENT && Levels.rmsDb(1, 0) == Levels.SILENT);
        eq("levels: -6 dB bar", 54, Levels.bar(-6.02f));
        eq("levels: over full scale is full", Levels.RANGE_DB, Levels.bar(3f));
        eq("levels: below range is empty", 0, Levels.bar(-75f));
        eq("levels: silent is empty", 0, Levels.bar(Levels.SILENT));
        eq("levels: NaN is empty", 0, Levels.bar(Float.NaN));
        near("levels: rises at once", -3f, Levels.fall(-40f, -3f, 10), 0);
        near("levels: falls 24 dB a second", -15f, Levels.fall(-3f, -50f, 500), 1e-4);
        near("levels: never below the new level", -10f, Levels.fall(-3f, -10f, 5000), 0);
        ok("levels: falls to silence", Levels.fall(-50f, Levels.SILENT, 1000) == Levels.SILENT);
    }

    static void roomTests() {
        float[] front = Room.project(0, 1, 0, Room.W, Room.H);
        float[] back = Room.project(0, -1, 0, Room.W, Room.H);
        ok("room: the screen wall is farther (smaller) than the back wall", front[2] < back[2]);
        ok("room: the screen wall is above the back wall on the drawing", front[1] < back[1]);
        float[] up = Room.project(0, 0, 1, Room.W, Room.H);
        float[] down = Room.project(0, 0, 0, Room.W, Room.H);
        ok("room: the ceiling above the floor", up[1] < down[1]);
        near("room: a 0 dB dot is full size", 4, Room.dotRadius(0, 4), 1e-6);
        near("room: a silent dot keeps 35 %", 1.4, Room.dotRadius(Float.NEGATIVE_INFINITY, 4), 1e-6);
        List<Window.Moment> ms = new ArrayList<>();
        for (int k = 0; k < 20; k++) {
            float x = -0.5f + k * 0.02f;
            ms.add(new Window.Moment(k * 0.1, new float[][] {{x, 0, 0, 0}, {0.5f, 0.5f, 0, 0}, k == 19 ? null
                    : new float[] {k == 18 ? 0.9f : 0f, 0, 0, 0}}, new float[0]));
        }
        Room.Motion[] mo = Room.motionAt(ms, 19);
        ok("room: a moving object moves", mo[0].moving && mo[0].trail.size() > 2);
        ok("room: a still object is still", !mo[1].moving && mo[1].trail.isEmpty());
        ok("room: a silent object is still", !mo[2].moving);
        Room.Motion[] cut = Room.motionAt(ms, 18);
        ok("room: a jump is a cut, not a move", !cut[2].moving);
        eq("room: no moment, no motion", 0, Room.motionAt(ms, -1).length);
        Window w = new Window(0, 10);
        w.channels = new String[] {"L", "R"};
        w.places = Room.places(w.channels);
        org.lumen.scopes.Plot img = Room.draw(w, ms.get(19), mo);
        eq("room: image size", Room.W * Room.H, img.px.length);
        int lit = 0;
        for (byte b : img.px) if (b != 0) lit++;
        ok("room: something drawn", lit > 200);
    }

    static final SoundCard.Texts EN = (name, args) -> {
        Map<String, String> t = new HashMap<>();
        t.put("soundinfo_name", "Sound info");
        t.put("si_objects", "objects: %1$d");
        t.put("si_khz", "%1$s kHz");
        t.put("si_peak", "peak %1$s Mbit/s");
        t.put("si_rate", "%1$s Mbit/s");
        t.put("si_now", "Sounding now: %1$d, moving: %2$d");
        t.put("si_no_objects", "No objects in this stretch");
        t.put("si_bars", "Bars: %1$s");
        t.put("si_measured", "Levels measured from the samples");
        t.put("si_meta", "Gains from the mix data, not measured");
        t.put("si_dtsx", "DTS:X objects are not read");
        t.put("si_no_levels", "Levels need a decoder: not shown");
        t.put("si_source", "From the file Kodi plays, read ahead");
        t.put("si_st_kodi_off", "Kodi: allow remote control on this system");
        t.put("si_st_kodi", "Kodi plays no film");
        t.put("si_st_net", "Network files are not read yet");
        t.put("si_st_access", "Sound info needs file access to the film");
        t.put("si_st_format", "Only MKV files are read");
        t.put("si_st_track", "The sound track could not be read");
        t.put("si_st_reading", "Reading the sound track");
        String f = t.get(name);
        return f == null ? "?" + name : String.format(Locale.ROOT, f, args);
    };

    static void cardTests(Path dir) throws IOException {
        // every string the card uses exists in every language of the module, with the same placeholders
        for (String res : new String[] {"res/values/strings.xml", "res/values-ru/strings.xml"}) {
            String xml = new String(Files.readAllBytes(dir.resolve(res)), StandardCharsets.UTF_8);
            for (String key : new String[] {"soundinfo_name", "si_objects", "si_khz", "si_peak", "si_rate", "si_now",
                    "si_no_objects", "si_bars", "si_measured", "si_meta", "si_dtsx", "si_no_levels", "si_source",
                    "si_st_kodi_off", "si_st_kodi", "si_st_net", "si_st_access", "si_st_format", "si_st_track",
                    "si_st_reading", "soundinfo_summary", "soundinfo_access", "soundinfo_access_summary",
                    "soundinfo_access_on", "soundinfo_access_off", "soundinfo_kodi_hint", "soundinfo_what"}) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("name=\"" + key + "\">([^<]*)<").matcher(xml);
                ok(res + " has " + key, m.find());
                if (key.startsWith("si_")) {
                    String text = m.group(1).replace("%1$d", "118").replace("%2$d", "118").replace("%1$s", "10.5");
                    ok(res + " " + key + " fits a card line", text.length() <= CoreProtocol.CARD_LINE_CHARS);
                }
            }
        }
        // the largest card: 16 bed channels, 118 objects, every line, the image and the bars inside Core's limits
        Window w = new Window(0, 10);
        w.codec = Window.Codec.TRUEHD;
        w.objects = true;
        w.layout = "7.1";
        w.rate = 48_000;
        w.bitrate = 18_000_000;
        w.peakRate = true;
        w.channels = new String[16];
        for (int i = 0; i < 16; i++) w.channels[i] = Oamd.LABELS[i];
        w.places = Room.places(w.channels);
        float[][] objs = new float[118][];
        for (int i = 0; i < objs.length; i++) objs[i] = new float[] {i / 59f - 1, 0.3f, 0.5f, -3};
        float[] lv = new float[16];
        w.moments.add(new Window.Moment(1, objs, lv));
        w.maxObjects = 118;
        Map<String, Object> c = SoundCard.of(w, 0, lv, EN);
        eq("card: inside Core's overlay limits", null, check(c));
        eq("card: title", "Dolby TrueHD + Atmos", c.get(CoreProtocol.KEY_TITLE));
        String[] text = (String[]) c.get(CoreProtocol.KEY_TEXT);
        eq("card: facts line", "7.1, objects: 118, 48 kHz, peak 18.0 Mbit/s", text[0]);
        eq("card: now line", "Sounding now: 118, moving: 0", text[1]);
        ok("card: says the gains are not measured", java.util.Arrays.asList(text).contains("Gains from the mix data, not measured"));
        eq("card: one bar a channel", 16, ((int[]) c.get(CoreProtocol.KEY_BARS)).length);
        Map<String, Object> st = SoundCard.status(EN.get("si_st_kodi"), EN);
        eq("card: status inside the limits", null, check(st));
        eq("card: fit", "abcd\u2026", org.lumen.scopes.Fmt.cut("abcdefgh", 5));
        Window d = new Window(0, 10);
        d.codec = Window.Codec.DTS;
        d.dts = Dts.Kind.MA;
        eq("card: DTS-HD MA title", "DTS-HD MA", SoundCard.title(d));
        String[] dl = (String[]) SoundCard.of(d, -1, null, EN).get(CoreProtocol.KEY_TEXT);
        ok("card: DTS says objects are not read", java.util.Arrays.asList(dl).contains("DTS:X objects are not read"));
        Window o = new Window(0, 1);
        o.codecId = "A_SOME_VERY_LONG_CODEC_NAME_THAT_GOES_ON_AND_ON";
        eq("card: any codec name fits the title", null, check(SoundCard.of(o, -1, null, EN)));
        eq("card: kHz", "44.1", SoundCard.khz(44_100));
        eq("card: Mbit/s", "0.64", SoundCard.mbps(640_000));
    }

    /** lumen-core OverlayCap's own size check of a card (package org.lumen.core, called by reflection). */
    static String check(Map<String, Object> card) {
        try {
            java.lang.reflect.Method m = OverlayCap.class.getDeclaredMethod("check", Map.class);
            m.setAccessible(true);
            return (String) m.invoke(null, card);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    // ------------------------------------------------------------------ Kodi and the rule
    static final class FakeKodi implements Kodi.Wire {
        boolean on = true, playing = true;
        String file = "/storage/emulated/0/Movies/film.mkv";
        double seconds = 1.5;
        int calls;

        @Override public String call(String request) {
            calls++;
            if (!on) return null;
            String method = Kodi.str(Kodi.at(Kodi.parse(request), "method"));
            String idText = KodiSocket.idOf(request);
            if ("Player.GetActivePlayers".equals(method)) {
                return "{\"id\":" + idText + ",\"jsonrpc\":\"2.0\",\"result\":"
                        + (playing ? "[{\"playerid\":1,\"playertype\":\"internal\",\"type\":\"video\"}]" : "[]") + "}";
            }
            if ("Player.GetItem".equals(method)) {
                return "{\"id\":" + idText + ",\"jsonrpc\":\"2.0\",\"result\":{\"item\":{\"file\":" + quote(file)
                        + ",\"label\":\"film\",\"type\":\"movie\"}}}";
            }
            int s = (int) seconds;
            int ms = (int) Math.round((seconds - s) * 1000);
            return "{\"id\":" + idText + ",\"jsonrpc\":\"2.0\",\"result\":{\"currentaudiostream\":{\"bitrate\":0,"
                    + "\"channels\":8,\"codec\":\"truehd\",\"index\":1,\"language\":\"eng\",\"name\":\"TrueHD 7.1\"},"
                    + "\"speed\":1,\"time\":{\"hours\":0,\"milliseconds\":" + ms + ",\"minutes\":0,\"seconds\":" + s + "}}}";
        }
    }

    /** A JSON string literal (lumen-control's writer). */
    static String quote(String s) {
        String o = new org.lumen.control.vcontrol.Json.Obj().put("f", s).toString();
        return o.substring(5, o.length() - 1);
    }

    static void kodiTests() {
        FakeKodi f = new FakeKodi();
        Kodi k = new Kodi(f);
        Kodi.Now n = k.now();
        ok("kodi: playing", n != null);
        if (n != null) {
            eq("kodi: file", f.file, n.file);
            near("kodi: time", 1.5, n.seconds, 1e-9);
            eq("kodi: sound track", 1, n.audioIndex);
            eq("kodi: codec", "truehd", n.codec);
            eq("kodi: channels", 8, n.channels);
        }
        f.playing = false;
        ok("kodi: not playing", k.now() == null && k.missing == Kodi.Missing.NOT_PLAYING);
        f.on = false;
        ok("kodi: not answering", k.now() == null && k.missing == Kodi.Missing.NO_ANSWER);
        ok("kodi: a local file", Kodi.localFile("/storage/1234-ABCD/a.mkv"));
        ok("kodi: a share is not local", !Kodi.localFile("smb://nas/a.mkv"));
        ok("kodi: special paths are not local", !Kodi.localFile("special://home/a.mkv"));
        ok("kodi: no climbing", !Kodi.localFile("/storage/../data/x"));
        // the socket's framing: a notification before the answer, the answer split in two
        String two = "{\"jsonrpc\":\"2.0\",\"method\":\"Player.OnPause\",\"params\":{\"data\":\"}\"}}{\"id\":3,\"result\":[]}";
        int end = KodiSocket.objectEnd(two, 0);
        ok("json: the notification ends where it ends (a brace inside a string)", end > 0 && two.charAt(end) == '{');
        eq("json: the answer next", "3", KodiSocket.idOf(two.substring(end)));
        eq("json: half an object has no end", -1, KodiSocket.objectEnd("{\"a\":[1,2", 0));
        eq("json: an escaped quote stays inside the string", 11, KodiSocket.objectEnd("{\"a\":\"\\\"}\"}", 0));
        eq("json: unicode", "\u00e9", Kodi.parse("\"\\u00e9\""));
        ok("json: trailing junk refused", Kodi.parse("{} x") == null);
        ok("json: deep nesting refused", Kodi.parse("[".repeat(40) + "1" + "]".repeat(40)) == null);
        ok("json: nesting within the limit read", Kodi.parse("[".repeat(30) + "1" + "]".repeat(30)) != null);
    }

    static void ruleTests() {
        byte[] file = mkv();
        FakeKodi f = new FakeKodi();
        AtomicLong clock = new AtomicLong(1_000_000);
        List<Map<String, Object>> drawn = new ArrayList<>();
        OverlayCap cap = new OverlayCap(clock::get, c -> true, card -> drawn.add(card));
        int[] calls = new int[1];
        Object client = new Object();
        SoundInfo.Core core = (op, args) -> {
            calls[0]++;
            String verb = op.substring(op.indexOf('.') + 1);
            return cap.call(verb, args == null ? new HashMap<>() : args, client);
        };
        List<String> opened = new ArrayList<>();
        SoundInfo rule = new SoundInfo(core, new Kodi(f), path -> {
            opened.add(path);
            return new Mem(file);
        }, EN, Runnable::run, clock::get);

        f.on = false;
        rule.tick();
        ok("rule: a status card when Kodi does not answer", last(drawn) != null
                && "Kodi: allow remote control on this system".equals(((String[]) last(drawn).get(CoreProtocol.KEY_TEXT))[0]));
        clock.addAndGet(SoundInfo.STATUS_MS + 1500);
        rule.tick();
        ok("rule: the status goes after its time", !drawn.isEmpty() && last(drawn) == null);

        f.on = true;
        clock.addAndGet(2000);
        rule.tick();                                  // opens the file, reads the first stretch
        clock.addAndGet(300);
        rule.tick();
        eq("rule: the file Kodi plays is opened once", 1, opened.size());
        Map<String, Object> c = last(drawn);
        ok("rule: a card of the moment", c != null && "Dolby TrueHD + Atmos".equals(c.get(CoreProtocol.KEY_TITLE)));
        if (c != null) {
            int[] bars = (int[]) c.get(CoreProtocol.KEY_BARS);
            eq("rule: bars of L R C LFE from the mix data", "[60, 60, 60, 0]", java.util.Arrays.toString(bars));
            ok("rule: the room image", c.get(CoreProtocol.KEY_IMG) instanceof byte[]);
        }
        int before = calls[0];
        rule.tick();                                  // too soon and nothing changed: no call to Core
        eq("rule: no second call within the card rate", before, calls[0]);
        clock.addAndGet(300);
        rule.tick();
        ok("rule: an unchanged card is not sent again", calls[0] == before);
        f.file = "smb://nas/film.mkv";
        clock.addAndGet(1000);
        rule.tick();
        ok("rule: a network file says so", last(drawn) != null
                && "Network files are not read yet".equals(((String[]) last(drawn).get(CoreProtocol.KEY_TEXT))[0]));
        f.file = "/storage/emulated/0/Movies/other.mkv";
        clock.addAndGet(1000);
        rule.tick();
        eq("rule: another film is opened", 2, opened.size());
        rule.end();
        ok("rule: the card goes at the end", last(drawn) == null);
        // unreadable file: the access problem is said
        SoundInfo denied = new SoundInfo(core, new Kodi(new FakeKodi()), path -> {
            throw new java.io.FileNotFoundException(path + " (Permission denied)");
        }, EN, Runnable::run, clock::get);
        clock.addAndGet(1000);
        denied.tick();
        clock.addAndGet(300);
        denied.tick();
        ok("rule: no file access is said", last(drawn) != null
                && "Sound info needs file access to the film".equals(((String[]) last(drawn).get(CoreProtocol.KEY_TEXT))[0]));
    }

    static Map<String, Object> last(List<Map<String, Object>> l) { return l.isEmpty() ? null : l.get(l.size() - 1); }

    // ------------------------------------------------------------------ fuzzing
    static void fuzzTests() throws IOException {
        Random rnd = new Random(20261215);
        byte[] thd = trueHdStream(64);
        byte[] oamd = oamd(true);
        byte[] eac3 = cat(eac3Frame(false, true, container(oamd(false), 3), 400), eac3Frame(true, false, null, 100));
        byte[] dts = dtsCore(true);
        byte[] mkv = mkv();
        String json = new FakeKodi().call("{\"id\":1,\"method\":\"Player.GetProperties\"}");
        int runs = Integer.getInteger("soundinfo.fuzz", 3000);
        int escaped = 0, outOfRange = 0;
        for (int i = 0; i < runs; i++) {
            try {
                byte[] a = mutate(thd, rnd);
                TrueHd.Reader r = new TrueHd.Reader();
                for (int p = 0; p < a.length; ) {
                    int n = Math.min(a.length - p, 1 + rnd.nextInt(700));
                    r.push(p / 1000.0, a, p, n);
                    p += n;
                }
                for (TrueHd.Found f : r.found) if (!sane(f)) outOfRange++;
                Oamd.Frame o = Oamd.read(mutate(oamd, rnd));
                if (o != null) for (float[] x : o.objects) if (x != null && !inRoom(x)) outOfRange++;
                byte[] e = mutate(eac3, rnd);
                Eac3.Reader er = new Eac3.Reader();
                er.push(0, e, 0, e.length);
                for (TrueHd.Found f : er.found) if (!sane(f)) outOfRange++;
                byte[] rb = new byte[rnd.nextInt(300)];
                rnd.nextBytes(rb);
                Oamd.read(rb);
                Emdf.scan(rb, 0, rb.length);
                Eac3.header(rb, 0, rb.length);
                byte[] d = mutate(dts, rnd);
                Dts.read(d, 0, d.length);
                if (i % 10 == 0) {
                    byte[] mm = mutate(mkv, rnd);
                    Mkv m = Mkv.open(new Mem(mm));
                    if (m != null) for (Mkv.Track t : m.audio) Analyzer.read(m, t, rnd.nextDouble() * 2, 3);
                }
                Kodi.parse(new String(mutate(json.getBytes(StandardCharsets.UTF_8), rnd), StandardCharsets.UTF_8));
            } catch (RuntimeException | StackOverflowError e) {
                if (escaped++ < 3) e.printStackTrace(System.out);
            }
        }
        eq("fuzz: no exception escapes any parser (" + runs + " damaged streams each)", 0, escaped);
        eq("fuzz: every found position and time stays in range", 0, outOfRange);
    }

    static boolean sane(TrueHd.Found f) {
        if (!Double.isFinite(f.t)) return false;
        for (float[] x : f.frame.objects) if (x != null && !inRoom(x)) return false;
        return true;
    }

    static boolean inRoom(float[] x) {
        return x[0] >= -1 && x[0] <= 1 && x[1] >= -1 && x[1] <= 1 && x[2] >= -1 && x[2] <= 1 && x[3] >= -128 && x[3] <= 15;
    }

    static byte[] mutate(byte[] src, Random rnd) {
        byte[] b = src.clone();
        switch (rnd.nextInt(4)) {
            case 0:
                for (int k = 0; k < 1 + rnd.nextInt(8); k++) b[rnd.nextInt(b.length)] ^= (byte) (1 << rnd.nextInt(8));
                return b;
            case 1:
                return java.util.Arrays.copyOf(b, rnd.nextInt(b.length + 1));
            case 2:
                for (int k = 0; k < 1 + rnd.nextInt(32); k++) b[rnd.nextInt(b.length)] = (byte) rnd.nextInt(256);
                return b;
            default:
                int at = rnd.nextInt(b.length);
                int n = Math.min(b.length - at, rnd.nextInt(64));
                for (int k = 0; k < n; k++) b[at + k] = (byte) 0xFF;
                return b;
        }
    }

    // ------------------------------------------------------------------ rows
    static void rowTests(Path dir) throws Exception {
        String text = new String(Files.readAllBytes(dir.resolve("assets/lumen_module/rows.tsv")), StandardCharsets.UTF_8);
        ModuleRows rows = ModuleRows.parse(text);
        ModuleRows.Row on = rows.row("soundinfo");
        ok("rows: the switch", on != null && on.kind == ModuleRows.Kind.TOGGLE && "sound".equals(on.section));
        ok("rows: the switch runs the service", on != null && on.runs());
        ok("rows: off by default (a Lumen addition)", text.contains("default\tsoundinfo\toff"));
        ModuleRows.Row access = rows.row("soundinfo_access");
        ok("rows: the screen", access != null && access.kind == ModuleRows.Kind.SCREEN
                && ".SettingsActivity".equals(access.target));
    }

    // ------------------------------------------------------------------ reference: the truehd crate on real streams
    /** Every OAMD payload of each FILE with a FILE.ref.txt reads as the truehd crate read it (same line format). */
    static void referenceTests() throws IOException {
        String dir = System.getenv("SOUNDINFO_REF_DIR");
        if (dir == null || dir.isEmpty()) {
            System.out.println("SKIP reference (SOUNDINFO_REF_DIR not set)");
            return;
        }
        int files = 0;
        try (java.util.stream.Stream<Path> s = Files.list(Paths.get(dir))) {
            for (Path ref : (Iterable<Path>) s.filter(p -> p.toString().endsWith(".ref.txt")).sorted()::iterator) {
                Path stream = Paths.get(ref.toString().replace(".ref.txt", ""));
                if (!Files.isRegularFile(stream)) continue;
                files++;
                byte[] b = Files.readAllBytes(stream);
                TrueHd.Reader r = new TrueHd.Reader();
                r.push(0, b, 0, b.length);
                List<String> got = new ArrayList<>();
                for (TrueHd.Found f : r.found) got.add(line(f));
                List<String> want = new ArrayList<>();
                for (String l : Files.readAllLines(ref, StandardCharsets.UTF_8)) if (l.startsWith("au=")) want.add(l.trim());
                int diff = 0;
                for (int i = 0; i < Math.max(got.size(), want.size()); i++) {
                    String g = i < got.size() ? got.get(i) : "<none>", w = i < want.size() ? want.get(i) : "<none>";
                    if (!g.equals(w) && diff++ < 3) System.out.println("  " + stream.getFileName() + "\n    want " + w + "\n    got  " + g);
                }
                ok("reference " + stream.getFileName() + ": " + want.size() + " OAMD payloads read as the truehd crate",
                        diff == 0);
            }
        }
        ok("reference: files found", files > 0);
    }

    static String line(TrueHd.Found f) {
        StringBuilder s = new StringBuilder("au=" + f.unit + " off=" + f.offset + " n=" + f.frame.objectCount + " beds="
                + f.frame.fixedCount + " bed=");
        for (int i = 0; i < f.frame.bedLabels.length; i++) s.append(i == 0 ? "" : ",").append(f.frame.bedLabels[i]);
        for (float[] o : f.frame.objects) {
            if (o == null) s.append(" -");
            else s.append(String.format(Locale.ROOT, " %.3f,%.3f,%.3f,%d", o[0], o[1], o[2], (int) o[3]));
        }
        return s.toString();
    }

    public static void main(String[] a) throws Exception {
        Path dir = Paths.get(a.length > 0 ? a[0] : ".");
        oamdTests();
        emdfTests();
        trueHdTests();
        eac3Tests();
        dtsTests();
        mkvTests();
        levelTests();
        roomTests();
        cardTests(dir);
        kodiTests();
        ruleTests();
        rowTests(dir);
        fuzzTests();
        referenceTests();
        System.out.println("soundinfo: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
