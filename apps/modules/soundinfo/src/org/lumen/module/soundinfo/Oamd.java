// SPDX-License-Identifier: Apache-2.0
// Copyright 2025-2026 Rainbaby
// Ported to Java from the truehd crate 0.7.3, src/structs/oamd.rs (truehdd, Copyright 2025-2026 Rainbaby,
// https://github.com/truehdd/truehdd, Apache License 2.0; see assets/licenses/NOTICE). Only the reading SoundInfo
// needs is kept: the program assignment and the object element (positions and gains); every other element is
// stepped over by its declared size. Changes: Java, one result object, no logging.
package org.lumen.module.soundinfo;

/**
 * Dolby object audio metadata (OAMD, Evolution / EMDF payload id 11; ETSI TS 103 420 describes the syntax): where
 * each object of an Atmos mix is and its gain, read from the bit stream with no sound decoded. {@link #read} never
 * throws: a payload it cannot read is null.
 */
final class Oamd {
    /** OAMD's gain code for silence. */
    static final int GAIN_OFF = -128;
    static final int MAX_BLOCKS = 8;
    private static final int OBJECT_ELEMENT = 1, EXTENDED_ELEMENT = 5;
    private static final float[] ZERO = {0, 0, 0};
    /** Extended precision steps of a position (x and y in 1/310 of the room, z in 1/75). */
    private static final float[] EXT_STEPS = {1, 2, -1, -2};
    /** Speaker labels of OAMD's bed assignment, in its bit order (label index = position in this array). */
    static final String[] LABELS = {"L", "R", "C", "LFE", "Ls", "Rs", "Lrs", "Rrs", "Ltf", "Rtf", "Lts", "Rts", "Ltr",
            "Rtr", "Lw", "Rw", "LFE2"};
    private static final float W = 42f / 62f;
    /** Where each label stands: x -1 left .. 1 right, y -1 back .. 1 front, z 0 ear height .. 1 ceiling (LFE below). */
    static final float[][] PLACES = {{-1, 1, 0}, {1, 1, 0}, {0, 1, 0}, {-1, 1, -1}, {-1, 0, 0}, {1, 0, 0}, {-1, -1, 0},
            {1, -1, 0}, {-1, 1, 1}, {1, 1, 1}, {-1, 0, 1}, {1, 0, 1}, {-1, -1, 1}, {1, -1, 1}, {-1, W, 0}, {1, W, 0},
            {1, 1, -1}};
    /** Standard bed assignment: bit n turns on these labels. */
    private static final int[][] STD_BEDS = {{0, 1}, {2}, {3}, {4, 5}, {6, 7}, {8, 9}, {10, 11}, {12, 13}, {14, 15}, {16}};
    private static final int[] ISF_COUNT = {4, 8, 10, 14, 15, 30, 0, 0};

    /** One payload, read. */
    static final class Frame {
        /** Objects in the payload, bed and spatial-format objects first. */
        int objectCount;
        /** How many of them are bed or intermediate-spatial-format objects (not drawn as moving dots). */
        int fixedCount;
        /** The bed's channels, OAMD label indexes in the stream's order. */
        int[] bedLabels = new int[0];
        /** Per bed channel: whether it sounds in this payload (its object active and not silent). */
        boolean[] bedOn = new boolean[0];
        /** Per bed channel: its gain in dB, or {@link #GAIN_OFF}. */
        int[] bedGain = new int[0];
        /** Per moving object: {x, y, z, gain dB} at the end of the payload's last block, or null while silent. */
        float[][] objects = new float[0][];
        /** md_update_info's sample offset (48 kHz samples), to add to the carrier's own offset. */
        int sampleOffset;
    }

    private Oamd() {}

    /** The payload's bytes, or null when they are not OAMD version 0 or are cut short. */
    static Frame read(byte[] payload) {
        try {
            return parse(new Bits(payload));
        } catch (Bits.Short | IllegalStateException e) {
            return null;
        }
    }

    private static Frame parse(Bits r) {
        int version = r.read(2);
        if (version == 3) version += r.read(3);
        if (version != 0) return null;
        int countBits = r.read(5);
        if (countBits == 31) countBits += r.read(7);
        int objectCount = countBits + 1;

        // program assignment
        java.util.List<boolean[]> beds = new java.util.ArrayList<>();
        int isf = 0, dynamic = 0;
        if (r.flag()) {                                           // b_dyn_object_only_program
            dynamic = objectCount;
            if (r.flag()) {                                       // b_lfe_present
                beds.add(lfeOnly());
                dynamic--;
            }
        } else {
            int content = r.read(4);
            if ((content & 1) != 0) {
                r.read(1);                                        // b_bed_chan_distribute
                int instances = r.flag() ? r.read(3) + 2 : 1;
                for (int i = 0; i < instances; i++) {
                    if (r.flag()) beds.add(lfeOnly());
                    else if (r.flag()) beds.add(std(r.read(10)));
                    else beds.add(nonStd((int) r.readLong(17)));
                }
            }
            if ((content & 2) != 0) isf = ISF_COUNT[r.read(3)];
            if ((content & 4) != 0) {
                int n = r.read(5);
                if (n == 31) n += r.read(7);
                dynamic = n + 1;
            }
            if ((content & 8) != 0) r.skip((long) (r.read(4) + 1) << 3);
        }
        int bedObjects = 0;
        for (boolean[] b : beds) bedObjects += count(b);
        int fixed = Math.min(bedObjects + isf, objectCount);

        boolean alternate = r.flag();
        int elements = r.read(4);
        if (elements == 15) elements += r.read(5);

        Frame f = new Frame();
        f.objectCount = objectCount;
        f.fixedCount = fixed;
        int[][] gains = null;           // [object][block], last block wins
        boolean[][] off = null;
        float[][][] pos = null;
        float[][] ext = null;           // extended precision offsets of the last block, per object
        for (int e = 0; e < elements; e++) {
            int id = r.read(4);
            long size = (r.variableBits(4, 4) + 1) << 3;
            long endAt = Math.min(r.pos() + size, r.pos() + r.left());
            if (alternate) r.read(4);
            r.read(1);                                            // b_discard_unknown_element
            if (id == OBJECT_ELEMENT) {                           // a later object element replaces an earlier one
                int sampleOffset;
                switch (r.read(2)) {
                    case 0: sampleOffset = 0; break;
                    case 1: sampleOffset = new int[] {8, 16, 18, 24}[r.read(2)]; break;
                    case 2: sampleOffset = r.read(5); break;
                    default: throw new IllegalStateException("reserved sample offset code");
                }
                f.sampleOffset = sampleOffset;
                int blocks = r.read(3) + 1;
                for (int b = 0; b < blocks; b++) {
                    r.read(6);                                    // block_offset_factor
                    int ramp = r.read(2);
                    if (ramp == 3) {
                        if (r.flag()) r.read(4);
                        else r.read(11);
                    }
                }
                if (!r.flag()) r.read(5);                         // reserved data
                gains = new int[objectCount][blocks];
                off = new boolean[objectCount][blocks];
                pos = new float[objectCount][blocks][];
                objectData(r, objectCount, fixed, blocks, gains, off, pos);
                ext = null;
            } else if (id == EXTENDED_ELEMENT && gains != null) {
                ext = extended(r, objectCount, fixed, gains[0].length, off);
            }
            if (r.pos() < endAt) r.seek(endAt);                   // the rest of the element (or a padding)
        }

        // the bed channels and whether each sounds (one assignment per bed object: its own gain; one for all, as many
        // channels as bed objects: each its own; else any bed object sounding)
        java.util.List<Integer> labels = new java.util.ArrayList<>();
        for (boolean[] b : beds) for (int i = 0; i < b.length; i++) if (b[i]) labels.add(i);
        f.bedLabels = new int[labels.size()];
        f.bedOn = new boolean[labels.size()];
        f.bedGain = new int[labels.size()];
        boolean perObject = beds.size() == bedObjects;
        boolean anyOn = false;
        int anyGain = GAIN_OFF;
        for (int k = 0; k < bedObjects; k++) {
            if (sounding(gains, off, k)) {
                anyOn = true;
                anyGain = Math.max(anyGain, gains[k][gains[k].length - 1]);
            }
        }
        int ch = 0;
        for (int k = 0; k < beds.size(); k++) {
            boolean[] b = beds.get(k);
            for (int i = 0; i < b.length; i++) {
                if (!b[i]) continue;
                int source = perObject ? k : labels.size() == bedObjects ? ch : -1;
                f.bedLabels[ch] = i;
                f.bedOn[ch] = source >= 0 ? sounding(gains, off, source) : anyOn;
                f.bedGain[ch] = source >= 0 ? (f.bedOn[ch] ? gains[source][gains[source].length - 1] : GAIN_OFF) : anyGain;
                ch++;
            }
        }

        // the moving objects: where each is at the end of the last block, in the room's box
        f.objects = new float[objectCount - fixed][];
        for (int i = fixed; i < objectCount; i++) {
            if (!sounding(gains, off, i)) continue;
            float[] p = pos[i][pos[i].length - 1];
            float[] e = ext != null ? ext[i] : ZERO;
            float x = (clamp(p[0] + e[0], 0, 1) - 0.5f) * 2f;
            float y = (0.5f - clamp(p[1] + e[1], 0, 1)) * 2f;
            float z = clamp(p[2] + e[2], -1, 1);
            f.objects[i - fixed] = new float[] {x, y, z, gains[i][gains[i].length - 1]};
        }
        return f;
    }

    private static boolean sounding(int[][] gains, boolean[][] off, int k) {
        if (gains == null || k >= gains.length) return false;
        int last = gains[k].length - 1;
        return !off[k][last] && gains[k][last] != GAIN_OFF;
    }

    /** object_data: per object, per block, the basic info (gain) and, for a moving object, the render info. */
    private static void objectData(Bits r, int objects, int fixed, int blocks, int[][] gains, boolean[][] off,
            float[][][] pos) {
        int[] prevGainAtBlock = new int[MAX_BLOCKS];
        for (int o = 0; o < objects; o++) {
            int gain = GAIN_OFF;                       // previous block's basic info of this object (block 0: default)
            float[] at = {0.5f, 0.5f, 0f};             // previous block's render info position (block 0: default)
            for (int b = 0; b < blocks; b++) {
                boolean notActive = r.flag();
                int basicStatus = notActive ? 0 : b == 0 ? 1 : r.read(2);
                int prevGain = b == 0 ? GAIN_OFF : gain;
                int newGain;
                if (basicStatus == 0) {
                    newGain = GAIN_OFF;
                } else if (basicStatus == 1 || basicStatus == 3) {
                    int bits = basicStatus == 1 ? 3 : r.read(2);
                    newGain = prevGain;
                    if ((bits & 1) != 0) {
                        int code = r.read(2);
                        if (code == 0) newGain = 0;
                        else if (code == 1) newGain = GAIN_OFF;
                        else if (code == 2) {
                            int idx = r.read(6);
                            newGain = idx <= 14 ? 15 - idx : 14 - idx;
                        } else newGain = o == 0 ? 0 : prevGainAtBlock[b];
                        prevGainAtBlock[b] = newGain;
                    }
                    if ((bits & 2) != 0 && !r.flag()) r.read(5);     // object priority
                } else {
                    newGain = prevGain;
                }
                gain = newGain;
                boolean inBed = o < fixed;
                int renderStatus = notActive || inBed ? 0 : b == 0 ? 1 : r.read(2);
                float[] prevAt = b == 0 ? new float[] {0.5f, 0.5f, 0f} : at;
                float[] now;
                if (renderStatus == 0) {
                    now = new float[] {0.5f, 0.5f, 0f};
                } else if (renderStatus == 1 || renderStatus == 3) {
                    now = renderInfo(r, prevAt, renderStatus, b);
                } else {
                    now = prevAt;
                }
                at = now;
                if (r.flag()) r.skip((long) (r.read(4) + 1) << 3);   // additional table data
                gains[o][b] = gain;
                off[o][b] = notActive;
                pos[o][b] = now;
            }
        }
    }

    private static float[] renderInfo(Bits r, float[] prev, int status, int block) {
        float[] p = prev.clone();
        int bits = status == 1 ? 15 : r.read(4);
        if ((bits & 1) != 0) {
            boolean differential = block != 0 && r.flag();
            float x, y, z;
            if (differential) {
                x = prev[0] + r.readSigned(3) / 62f;
                y = prev[1] + r.readSigned(3) / 62f;
                z = prev[2] + r.readSigned(3) / 15f;
            } else {
                x = r.read(6) / 62f;
                y = r.read(6) / 62f;
                float sign = r.flag() ? 1f : -1f;
                z = r.read(4) / 15f * sign;
            }
            p[0] = clamp(x, 0, 1);
            p[1] = clamp(y, 0, 1);
            p[2] = clamp(z, -1, 1);
            if (r.flag() && !r.flag()) r.read(4);                 // distance: not at infinity, its index
        }
        if ((bits & 2) != 0) {
            r.read(3);                                            // zone constraints
            r.read(1);                                            // b_enable_elevation
        }
        if ((bits & 4) != 0) {
            int size = r.read(2);
            if (size == 1) r.read(5);
            else if (size == 2) r.read(15);
        }
        if ((bits & 8) != 0 && r.flag()) r.read(5);               // screen factor (3) and depth factor (2)
        r.read(1);                                                // b_object_snap
        return p;
    }

    /**
     * The extended object element (id 5): object divergence (stepped over) and the extended precision of each moving
     * object's position; answers, per object, the offsets of its last block.
     */
    private static float[][] extended(Bits r, int objects, int fixed, int blocks, boolean[][] off) {
        if (r.flag()) {                                           // b_obj_div_block
            for (int o = 0; o < objects; o++) {
                for (int b = 0; b < blocks; b++) {
                    if (off[o][b] || o < fixed || !r.flag()) continue;
                    int mode = r.read(2);
                    if (mode == 0) r.read(2);                     // divergence table index
                    else if (mode >= 2) r.read(6);                // divergence code
                }
            }
        }
        float[][] ext = new float[objects][3];
        if (!r.flag()) return ext;                                // b_ext_prec_pos_block
        for (int o = 0; o < objects; o++) {
            for (int b = 0; b < blocks; b++) {
                float[] e = {0, 0, 0};
                if (!off[o][b] && o >= fixed && r.flag()) {
                    int presence = r.read(3);
                    if ((presence & 1) != 0) e[0] = EXT_STEPS[r.read(2)] / 310f;
                    if ((presence & 2) != 0) e[1] = EXT_STEPS[r.read(2)] / 310f;
                    if ((presence & 4) != 0) e[2] = EXT_STEPS[r.read(2)] / 75f;
                }
                ext[o] = e;                                       // the last block's offsets stay
            }
        }
        return ext;
    }

    private static boolean[] lfeOnly() {
        boolean[] b = new boolean[LABELS.length];
        b[3] = true;
        return b;
    }

    private static boolean[] std(int value) {
        boolean[] b = new boolean[LABELS.length];
        for (int i = 0; i < STD_BEDS.length; i++) if ((value >> i & 1) != 0) for (int n : STD_BEDS[i]) b[n] = true;
        return b;
    }

    private static boolean[] nonStd(int value) {
        boolean[] b = new boolean[LABELS.length];
        for (int i = 0; i < b.length; i++) b[i] = (value >> i & 1) != 0;
        return b;
    }

    private static int count(boolean[] b) {
        int n = 0;
        for (boolean x : b) if (x) n++;
        return n;
    }

    static float clamp(float v, float lo, float hi) { return v < lo ? lo : v > hi ? hi : v; }
}
