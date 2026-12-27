// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Lumen Core's capability "edid" (Core API 8): the EDID files the projector's HDMI inputs offer, READ ONLY, for the EDID
 * info module (edid-info of lumen-modules). The vendor HAL reads each input's EDID from its own files
 * ({@code edid<version>_<port>.bin}); the image's EDID bridge (lumen_edid, verb {@code stock}) copies them where the
 * projector app may read them. Verbs: {@code info} (names, the input of each, sizes) and {@code read} (the same plus each
 * file's bytes as hex). No verb writes: an EDID write of Lumen goes only through hdmi_audio's bound copy (a few audio
 * bytes, taken back with its holder), never through this capability. The stock files change only with a firmware
 * update, so one bridge read is kept and asked again at most once per {@link #READ_MS}; the bridge's seconds run under a
 * lock of their own, never under this capability's monitor.
 */
public final class EdidCap implements CoreCalls.Capability {
    /** The bridge copies the files again at most this often (they change only with a firmware update). */
    public static final long READ_MS = 10_000L;
    /** A stock EDID file of an input: the version (edid14, edid20_non_hrr, ...) in the name, then the input (1..4). */
    static final Pattern NAME = Pattern.compile("edid[a-z0-9_]*_([1-4])\\.bin");
    /** EDID blocks are 128 bytes; the inputs' files hold two to four. */
    static final int BLOCK = 128, MAX_BYTES = 512;

    /** The bridge side (Android: lumen-hdmi EdidBridge.stock). Blocks for seconds. */
    public interface Unit {
        /** Every stock EDID file of the inputs (name -> bytes); empty when the bridge has none. */
        Map<String, byte[]> stock() throws Exception;
    }

    private final Unit unit;
    private final LongSupplier clock;
    private final Object io = new Object();
    private Map<String, byte[]> files;
    private long readAt;

    public EdidCap(Unit unit, LongSupplier clock) {
        this.unit = unit;
        this.clock = clock;
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
        return switch (verb) {
            case CoreProtocol.EDID_INFO -> answer(files(), false);
            case CoreProtocol.EDID_READ -> answer(files(), true);
            default -> null;                               // read only: there is no verb that writes
        };
    }

    @Override public String[] verbs() { return new String[] {CoreProtocol.EDID_INFO, CoreProtocol.EDID_READ}; }

    @Override public Map<String, String> limits() {
        return Map.of("read_ms", Long.toString(READ_MS), "write", "none");
    }

    /** The kept files, read from the bridge when there are none yet or the last read is {@link #READ_MS} old. */
    private Map<String, byte[]> files() throws Exception {
        Map<String, byte[]> f = fresh();
        if (f != null) return f;
        synchronized (io) {
            f = fresh();
            if (f != null) return f;
            Map<String, byte[]> read = new TreeMap<>();
            Map<String, byte[]> got = unit.stock();
            if (got != null) got.forEach((name, bytes) -> {
                if (file(name, bytes)) read.put(name, bytes.clone());
            });
            synchronized (this) {
                files = read;
                readAt = clock.getAsLong();
            }
            return read;
        }
    }

    private synchronized Map<String, byte[]> fresh() {
        if (files == null || clock.getAsLong() - readAt >= READ_MS) return null;
        return files;
    }

    /** A stock EDID file of an input: its name, whole blocks, two to four of them. */
    static boolean file(String name, byte[] b) {
        return name != null && NAME.matcher(name).matches() && b != null && b.length >= 2 * BLOCK
                && b.length <= MAX_BYTES && b.length % BLOCK == 0;
    }

    /** No input: what {@link #port} says of any other name. */
    static final int NONE = -1;

    /** The input of a stock file name (1..4). */
    public static int port(String name) {
        Matcher m = NAME.matcher(name == null ? "" : name);
        return m.matches() ? Integer.parseInt(m.group(1)) : NONE;
    }

    private static Map<String, Object> answer(Map<String, byte[]> files, boolean data) {
        Map<String, Object> r = CorePort.args(CoreProtocol.KEY_NAMES, files.keySet().toArray(new String[0]),
                CoreProtocol.KEY_PORTS, files.keySet().stream().mapToInt(EdidCap::port).toArray(),
                CoreProtocol.KEY_SIZES, files.values().stream().mapToInt(b -> b.length).toArray());
        if (data) r.put(CoreProtocol.KEY_DATA, files.values().stream().map(HexFormat.of()::formatHex).toArray(String[]::new));
        return r;
    }
}
