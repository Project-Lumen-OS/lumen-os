// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * A Matroska (MKV) reader of exactly what SoundInfo needs: the audio tracks, the time scale, the cues and the blocks
 * of one audio track over a stretch of time. Only that track's blocks are read; every other element (the picture) is
 * stepped over by its size, so reading 10 s of a 4K film costs about the sound track's bit rate. Damaged sizes end
 * the read of their parent; nothing throws but the source's own IOException.
 */
final class Mkv {
    /** Random reads of the file. */
    interface Source {
        long size() throws IOException;

        /** Reads up to {@code len} bytes at {@code pos}; fewer at the end of the file, -1 past it. */
        int read(long pos, byte[] b, int off, int len) throws IOException;
    }

    /** The bytes of one block of the track, with its time in seconds. */
    interface Sink {
        void block(double t, byte[] data, int from, int len);
    }

    static final int EBML = 0x1A45DFA3, SEGMENT = 0x18538067, SEEK_HEAD = 0x114D9B74, SEEK = 0x4DBB,
            SEEK_ID = 0x53AB, SEEK_POSITION = 0x53AC, INFO = 0x1549A966, TIMESTAMP_SCALE = 0x2AD7B1, DURATION = 0x4489,
            TRACKS = 0x1654AE6B, TRACK_ENTRY = 0xAE, TRACK_NUMBER = 0xD7, TRACK_TYPE = 0x83, CODEC_ID = 0x86,
            NAME = 0x536E, LANGUAGE = 0x22B59C, AUDIO = 0xE1, SAMPLING_FREQUENCY = 0xB5, CHANNELS = 0x9F,
            BIT_DEPTH = 0x6264, CUES = 0x1C53BB6B, CUE_POINT = 0xBB, CUE_TIME = 0xB3, CUE_TRACK_POSITIONS = 0xB7,
            CUE_CLUSTER_POSITION = 0xF1, CLUSTER = 0x1F43B675, CLUSTER_TIMESTAMP = 0xE7, SIMPLE_BLOCK = 0xA3,
            BLOCK_GROUP = 0xA0, BLOCK = 0xA1;
    private static final int TYPE_AUDIO = 2;
    /** At most this much of the track is read for one stretch (a broken file never reads without end). */
    static final long MAX_READ = 64L << 20;
    private static final int MAX_HEADER_ELEMENT = 8 << 20;
    private static final long UNKNOWN = -1;

    /** One audio track. */
    static final class Track {
        long number;
        String codec = "";
        String name = "", language = "";
        int channels, bits;
        double rate;
        /** Its place among the file's audio tracks (0 first), which players number their sound tracks by. */
        int audioIndex;
    }

    final List<Track> audio = new ArrayList<>();
    double scaleNs = 1_000_000;
    double durationS;
    private final Source src;
    private long segmentData = -1, segmentEnd;
    private long firstCluster = -1;
    private final List<long[]> cues = new ArrayList<>();

    private Mkv(Source src) { this.src = src; }

    /** The file's tracks and cues, or null when it is not Matroska. */
    static Mkv open(Source src) throws IOException {
        Mkv m = new Mkv(src);
        return m.header() ? m : null;
    }

    private boolean header() throws IOException {
        long size = src.size();
        Element e = element(0, size);
        if (e == null || e.id != EBML) return false;
        Element s = element(e.end(), size);
        if (s == null || s.id != SEGMENT) return false;
        segmentData = s.data;
        segmentEnd = s.size == UNKNOWN ? size : Math.min(size, s.end());
        long cuesAt = -1;
        long at = segmentData;
        for (int guard = 0; guard < 4096 && at < segmentEnd; guard++) {
            Element c = element(at, segmentEnd);
            if (c == null) break;
            if (c.id == CLUSTER) {
                if (firstCluster < 0) firstCluster = c.start;
                break;
            }
            if (c.size == UNKNOWN) break;
            if (c.id == INFO) info(c);
            else if (c.id == TRACKS) tracks(c);
            else if (c.id == SEEK_HEAD) cuesAt = Math.max(cuesAt, seekHead(c));
            else if (c.id == CUES) cuesAt = c.start;
            at = c.end();
        }
        if (cuesAt >= 0) cues(cuesAt);
        return true;
    }

    private void info(Element e) throws IOException {
        byte[] b = body(e);
        if (b == null) return;
        for (Element c : children(b, 0, b.length)) {
            if (c.id == TIMESTAMP_SCALE) scaleNs = Math.max(1, uint(b, c));
            else if (c.id == DURATION) durationS = flt(b, c);
        }
        durationS = durationS * scaleNs / 1e9;
    }

    private void tracks(Element e) throws IOException {
        byte[] b = body(e);
        if (b == null) return;
        for (Element t : children(b, 0, b.length)) {
            if (t.id != TRACK_ENTRY) continue;
            Track tr = new Track();
            long type = 0;
            for (Element c : children(b, (int) t.data, (int) t.end())) {
                switch (c.id) {
                    case TRACK_NUMBER: tr.number = uint(b, c); break;
                    case TRACK_TYPE: type = uint(b, c); break;
                    case CODEC_ID: tr.codec = str(b, c); break;
                    case NAME: tr.name = str(b, c); break;
                    case LANGUAGE: tr.language = str(b, c); break;
                    case AUDIO:
                        for (Element a : children(b, (int) c.data, (int) c.end())) {
                            if (a.id == SAMPLING_FREQUENCY) tr.rate = flt(b, a);
                            else if (a.id == CHANNELS) tr.channels = (int) uint(b, a);
                            else if (a.id == BIT_DEPTH) tr.bits = (int) uint(b, a);
                        }
                        break;
                    default: break;
                }
            }
            if (type == TYPE_AUDIO) {
                tr.audioIndex = audio.size();
                audio.add(tr);
            }
        }
    }

    private long seekHead(Element e) throws IOException {
        byte[] b = body(e);
        if (b == null) return -1;
        long found = -1;
        for (Element s : children(b, 0, b.length)) {
            if (s.id != SEEK) continue;
            long id = 0, pos = -1;
            for (Element c : children(b, (int) s.data, (int) s.end())) {
                if (c.id == SEEK_ID) id = uint(b, c);
                else if (c.id == SEEK_POSITION) pos = uint(b, c);
            }
            if (id == CUES && pos >= 0) found = segmentData + pos;
        }
        return found;
    }

    private void cues(long at) throws IOException {
        Element e = element(at, segmentEnd);
        if (e == null || e.id != CUES || e.size == UNKNOWN) return;
        byte[] b = body(e);
        if (b == null) return;
        for (Element p : children(b, 0, b.length)) {
            if (p.id != CUE_POINT) continue;
            long time = -1, cluster = -1;
            for (Element c : children(b, (int) p.data, (int) p.end())) {
                if (c.id == CUE_TIME) time = uint(b, c);
                else if (c.id == CUE_TRACK_POSITIONS) {
                    for (Element q : children(b, (int) c.data, (int) c.end())) {
                        if (q.id == CUE_CLUSTER_POSITION) cluster = uint(b, q);
                    }
                }
            }
            if (time >= 0 && cluster >= 0) cues.add(new long[] {time, segmentData + cluster});
        }
        cues.sort((x, y) -> Long.compare(x[0], y[0]));
    }

    /** The cluster to start reading at for time {@code s}: the last cue at or before it, else the first cluster. */
    long clusterFor(double s) {
        long ticks = (long) Math.floor(s * 1e9 / scaleNs);
        long best = firstCluster;
        for (long[] c : cues) {
            if (c[0] <= ticks) best = c[1];
            else break;
        }
        return best;
    }

    /**
     * Hands {@code sink} the blocks of {@code track} from the cluster that holds {@code from} up to {@code to} seconds
     * (laced frames of a block go together, in order). Returns the bytes read of the track.
     */
    long read(Track track, double from, double to, Sink sink) throws IOException {
        long at = clusterFor(from);
        if (at < 0) return 0;
        long read = 0;
        long size = segmentEnd;
        byte[] head = new byte[16];
        while (at < size && read < MAX_READ) {
            Element cl = element(at, size);
            if (cl == null) break;
            if (cl.id != CLUSTER) {
                if (cl.size == UNKNOWN) break;
                at = cl.end();
                continue;
            }
            long end = cl.size == UNKNOWN ? size : Math.min(size, cl.end());
            long clusterTs = 0;
            long p = cl.data;
            boolean past = false;
            while (p < end) {
                Element c = element(p, end);
                if (c == null) break;
                if (c.id == CLUSTER || c.id == CUES) {         // an unknown-size cluster ends where the next begins
                    end = p;
                    break;
                }
                if (c.size == UNKNOWN || c.end() > end) break;
                if (c.id == CLUSTER_TIMESTAMP) {
                    int n = (int) Math.min(8, c.size);
                    if (src.read(c.data, head, 0, n) == n) clusterTs = be(head, 0, n);
                } else if (c.id == SIMPLE_BLOCK || c.id == BLOCK_GROUP) {
                    long bs = c.data, be = c.end();
                    if (c.id == BLOCK_GROUP) {
                        Element blk = null;
                        for (long q = c.data; q < c.end(); ) {
                            Element g = element(q, c.end());
                            if (g == null || g.size == UNKNOWN) break;
                            if (g.id == BLOCK) {
                                blk = g;
                                break;
                            }
                            q = g.end();
                        }
                        if (blk == null) {
                            p = c.end();
                            continue;
                        }
                        bs = blk.data;
                        be = blk.end();
                    }
                    int got = src.read(bs, head, 0, (int) Math.min(head.length, be - bs));
                    if (got >= 4) {
                        int[] len = new int[1];
                        long num = vint(head, 0, got, len, false);
                        if (num == track.number && len[0] + 3 <= got) {
                            int tc = (short) ((head[len[0]] & 0xff) << 8 | head[len[0] + 1] & 0xff);
                            double t = (clusterTs + tc) * scaleNs / 1e9;
                            if (t >= to) {
                                past = true;
                                break;
                            }
                            long dataAt = bs + len[0] + 3;
                            int flags = head[len[0] + 2] & 0xff;
                            long n = be - dataAt;
                            if (n > 0 && n <= MAX_HEADER_ELEMENT * 2L) {
                                byte[] data = new byte[(int) n];
                                if (fully(dataAt, data)) {
                                    read += n;
                                    deliver(t, data, flags, sink);
                                }
                            }
                        }
                    }
                }
                p = c.end();
            }
            if (past) break;
            at = cl.size == UNKNOWN ? end : cl.end();
        }
        return read;
    }

    /** One block's frames to the sink: as they are, or with the lacing header taken off (the frames joined). */
    private static void deliver(double t, byte[] d, int flags, Sink sink) {
        int lacing = flags >> 1 & 3;
        if (lacing == 0) {
            sink.block(t, d, 0, d.length);
            return;
        }
        if (d.length < 1) return;
        int frames = (d[0] & 0xff) + 1;
        int p = 1;
        if (lacing == 1) {                                        // Xiph
            for (int i = 0; i < frames - 1; i++) {
                while (p < d.length && (d[p] & 0xff) == 255) p++;
                p++;
            }
        } else if (lacing == 3) {                                 // EBML
            int[] len = new int[1];
            for (int i = 0; i < frames - 1 && p < d.length; i++) {
                vint(d, p, d.length, len, false);
                if (len[0] == 0) return;
                p += len[0];
            }
        }
        if (p < d.length) sink.block(t, d, p, d.length - p);
    }

    // ---- EBML

    /** An element: where it starts, its id, where its data starts and its size (UNKNOWN: up to the parent's end). */
    static final class Element {
        long start, data, size;
        int id;

        long end() { return size == UNKNOWN ? Long.MAX_VALUE : data + size; }
    }

    private Element element(long at, long limit) throws IOException {
        byte[] h = new byte[12];
        int got = src.read(at, h, 0, (int) Math.min(12, Math.max(0, limit - at)));
        if (got < 2) return null;
        return element(h, 0, got, at);
    }

    /** The element header at {@code b[p]} (file position {@code base} + p), or null. */
    static Element element(byte[] b, int p, int end, long base) {
        int[] len = new int[1];
        long id = vint(b, p, end, len, true);
        if (len[0] == 0 || len[0] > 4) return null;
        int il = len[0];
        long size = vint(b, p + il, end, len, false);
        if (len[0] == 0) return null;
        Element e = new Element();
        e.start = base + p;
        e.id = (int) id;
        e.data = base + p + il + len[0];
        e.size = size == allOnes(len[0]) ? UNKNOWN : size;
        return e;
    }

    private static long allOnes(int n) { return (1L << (7 * n)) - 1; }

    /** An EBML variable-size integer at {@code b[p]}; its length in len[0] (0: none). An id keeps its marker bit. */
    static long vint(byte[] b, int p, int end, int[] len, boolean keepMarker) {
        len[0] = 0;
        if (p >= end || p < 0) return 0;
        int first = b[p] & 0xff;
        int n = Integer.numberOfLeadingZeros(first) - 23;
        if (first == 0 || n > 8 || p + n > end) return 0;
        long v = keepMarker ? first : first & (0xff >> n);
        for (int i = 1; i < n; i++) v = v << 8 | b[p + i] & 0xff;
        len[0] = n;
        return v;
    }

    private List<Element> children(byte[] b, int from, int to) {
        List<Element> out = new ArrayList<>();
        int p = from;
        while (p < to && out.size() < 65_536) {
            Element e = element(b, p, to, 0);
            if (e == null || e.size == UNKNOWN || e.data + e.size > to) break;
            out.add(e);
            p = (int) (e.data + e.size);
        }
        return out;
    }

    /** The data of an element (without its header): child offsets are relative to it. */
    private byte[] body(Element e) throws IOException {
        if (e.size == UNKNOWN || e.size > MAX_HEADER_ELEMENT) return null;
        byte[] b = new byte[(int) e.size];
        return fully(e.data, b) ? b : null;
    }

    private boolean fully(long at, byte[] b) throws IOException {
        int off = 0;
        while (off < b.length) {
            int n = src.read(at + off, b, off, b.length - off);
            if (n <= 0) return false;
            off += n;
        }
        return true;
    }

    private static long uint(byte[] b, Element e) {
        return be(b, (int) e.data, (int) Math.min(8, e.size));
    }

    private static long be(byte[] b, int at, int n) {
        long v = 0;
        for (int i = 0; i < n && at + i < b.length; i++) v = v << 8 | b[at + i] & 0xff;
        return v;
    }

    private static double flt(byte[] b, Element e) {
        if (e.size == 4) return Float.intBitsToFloat((int) be(b, (int) e.data, 4));
        if (e.size == 8) return Double.longBitsToDouble(be(b, (int) e.data, 8));
        return 0;
    }

    private static String str(byte[] b, Element e) {
        int n = (int) e.size;
        while (n > 0 && b[(int) e.data + n - 1] == 0) n--;
        return new String(b, (int) e.data, n, java.nio.charset.StandardCharsets.UTF_8);
    }
}
