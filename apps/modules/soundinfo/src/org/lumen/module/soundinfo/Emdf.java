// SPDX-License-Identifier: MIT AND Apache-2.0
// Copyright (c) 2026 Basswaves
// Copyright 2025-2026 Rainbaby
// Derived from two works, each licence kept (see assets/licenses/NOTICE): the Evolution frame and payload reading
// from the truehd crate 0.7.3, src/structs/evolution.rs (truehdd, Copyright 2025-2026 Rainbaby,
// https://github.com/truehdd/truehdd, Apache License 2.0), and the search for EMDF containers inside E-AC-3 frames
// (the scanner, the bit reader and their comment) from Skrin's src-tauri/src/sound_objects.rs (https://github.com/basswaves/skrin,
// Copyright (c) 2026 Basswaves, MIT License). Changes: Java, bounded containers, no protection words read.
package org.lumen.module.soundinfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * EMDF containers (ETSI TS 102 366 Annex H) and TrueHD's Evolution frame, which share one payload layout: a list of
 * payloads, each an id, a config (its sample offset among other things) and its bytes. SoundInfo keeps the OAMD ones
 * ({@link #OAMD}).
 */
final class Emdf {
    /** The payload id of object audio metadata. */
    static final int OAMD = 11;
    /** EMDF's sync word, which opens a container in an E-AC-3 frame. */
    static final int SYNC = 0x5838;
    private static final int EXTENDED_ID = 31;

    /** One payload: its id, sample offset (-1: none given) and bytes. */
    static final class Payload {
        final int id;
        final int sampleOffset;
        final byte[] bytes;

        Payload(int id, int sampleOffset, byte[] bytes) {
            this.id = id;
            this.sampleOffset = sampleOffset;
            this.bytes = bytes;
        }
    }

    private Emdf() {}

    /**
     * The payloads of one container read from {@code r} (version, key id, payloads up to the end mark), or null when
     * it does not read through to its end mark within {@code endBit}: a false sync inside sound data.
     */
    static List<Payload> container(Bits r, long endBit) {
        try {
            int version = r.read(2);
            if (version == 3) r.variableBits(2, 16);
            int key = r.read(3);
            if (key == 7) r.variableBits(3, 10);
            List<Payload> out = new ArrayList<>();
            while (true) {
                int id = r.read(5);
                if (id == 0) return r.pos() <= endBit ? out : null;
                if (id == EXTENDED_ID) return null;               // a payload this cannot step over
                int sampleOffset = config(r);
                long size = r.variableBits(8, 4);
                if (r.pos() + size * 8 > endBit) return null;
                byte[] bytes = new byte[(int) size];
                for (int i = 0; i < size; i++) bytes[i] = (byte) r.read(8);
                if (r.pos() > endBit) return null;
                out.add(new Payload(id, sampleOffset, bytes));
            }
        } catch (Bits.Short e) {
            return null;
        }
    }

    /** emdf_payload_config: answers the sample offset (-1 when absent) and steps over the rest. */
    private static int config(Bits r) {
        int sampleOffset = -1;
        if (r.flag()) sampleOffset = (int) r.variableBits(11, 2);
        if (r.flag()) r.variableBits(11, 2);                      // duration
        if (r.flag()) r.variableBits(2, 16);                      // group id
        if (r.flag()) r.read(8);                                  // coded data
        if (!r.flag()) {                                          // not discard_unknown_payload
            boolean frameAligned = sampleOffset < 0 && r.flag();
            if (frameAligned) r.read(2);                          // create / remove duplicate
            if (sampleOffset >= 0 || frameAligned) r.read(7);     // priority (5), proc_allowed (2)
        }
        return sampleOffset;
    }

    /**
     * The OAMD payloads of the EMDF containers anywhere in one E-AC-3 frame: a container sits where the frame leaves
     * room (skip fields, auxiliary data), at any bit, after its sync word and 16-bit length. A sync match inside the
     * sound data is told apart by the container not reading through to its end mark within the length it gave.
     */
    static List<Payload> scan(byte[] frame, int from, int len) {
        if (from < 0 || len < 4 || from + len > frame.length) return Collections.emptyList();
        List<Payload> out = new ArrayList<>();
        long total = (long) len * 8;
        long bit = 0;
        while (bit + 32 <= total) {
            if (bits16(frame, from, bit) != SYNC) {
                bit++;
                continue;
            }
            int length = bits16(frame, from, bit + 16);
            long start = bit + 32;
            long end = start + (long) length * 8;
            if (length == 0 || end > total) {
                bit++;
                continue;
            }
            Bits r = new Bits(frame, from, len);
            r.seek((long) from * 8 + start);
            List<Payload> found = container(r, (long) from * 8 + end);
            if (found == null) {
                bit++;
                continue;
            }
            for (Payload p : found) if (p.id == OAMD) out.add(p);
            bit = end;
        }
        return out;
    }

    /** 16 bits from any bit position of {@code b[from..]} (-1 past the end). */
    static int bits16(byte[] b, int from, long bit) {
        int i = from + (int) (bit >>> 3);
        if (i + 1 >= b.length) return -1;
        int w = (b[i] & 0xff) << 16 | (b[i + 1] & 0xff) << 8 | (i + 2 < b.length ? b[i + 2] & 0xff : 0);
        return w >>> (8 - (int) (bit & 7)) & 0xffff;
    }
}
