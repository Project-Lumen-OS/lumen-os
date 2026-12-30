// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * The note about a system that has not proven itself: one sector of misc, written whole. The new system itself reads it at every start, before anything of
 * Android runs, and counts there (release/ota/image/lumen_ota_hal.sh, "One half", which has the same form in its own words).
 */
public record AreaNote(String state, int starts, String next, String before) {
    /** {@link #TRY}: an update, and the version before is another Lumen OS. {@link #FIRST}: the installation, and before it was the system of the maker, with data of its own */
    public static final String PARTITION = "misc", TRY = "try", FIRST = "first", KEPT = "kept";
    /** behind the request to the boot loader, the choice about the statistics and everything that Android keeps in misc */
    public static final long OFFSET = 56 << 10;
    public static final int SIZE = 512;
    private static final String FORM = "lumen-areas 1 ", SUM = "[0-9a-f]{64}";

    /** The note of an installation. Both are whole copies of a table, as many bytes as the disk has for each. */
    public static AreaNote first(byte[] next, byte[] before) { return new AreaNote(FIRST, 0, sum(next), sum(before)); }

    static String sum(byte[] copy) { return Bin.hex(Bin.sha256(copy)); }

    /** the system that it names has not completed a start yet */
    boolean open() { return state.equals(TRY) || state.equals(FIRST); }

    public byte[] bytes() {
        byte[] out = new byte[SIZE], said = (FORM + state + ' ' + starts + ' ' + next + ' ' + before + " end").getBytes(StandardCharsets.US_ASCII);
        Arrays.fill(out, (byte) ' ');
        System.arraycopy(said, 0, out, 0, said.length);
        out[SIZE - 1] = '\n';
        return out;
    }

    /** null when there is none that anybody understands */
    public static AreaNote read(byte[] sector) {
        String[] w = new String(sector, StandardCharsets.ISO_8859_1).replace('\0', ' ').trim().split("\\s+");
        if (w.length != 7 || !(w[0] + ' ' + w[1] + ' ').equals(FORM) || !w[6].equals("end")) return null;
        if (!w[2].matches("try|first|back|kept") || !w[3].matches("[0-9]{1,2}") || !w[4].matches(SUM) || !w[5].matches(SUM) || w[4].equals(w[5])) return null;
        return new AreaNote(w[2], Integer.parseInt(w[3]), w[4], w[5]);
    }
}
