// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * The note about an update that has not proven itself: one sector of misc, written whole. The new system itself reads it at every start, before anything of
 * Android runs, and counts there (release/ota/image/lumen_ota_hal.sh, "One half", which has the same form in its own words).
 */
record AreaNote(String state, int starts, String next, String before) {
    static final String PARTITION = "misc", TRY = "try", KEPT = "kept";
    /** behind the request to the boot loader, the choice about the statistics and everything that Android keeps in misc */
    static final long OFFSET = 56 << 10;
    static final int SIZE = 512;
    private static final String FORM = "lumen-areas 1 ", SUM = "[0-9a-f]{64}";

    byte[] bytes() {
        byte[] out = new byte[SIZE], said = (FORM + state + ' ' + starts + ' ' + next + ' ' + before + " end").getBytes(StandardCharsets.US_ASCII);
        Arrays.fill(out, (byte) ' ');
        System.arraycopy(said, 0, out, 0, said.length);
        out[SIZE - 1] = '\n';
        return out;
    }

    /** null when there is none that anybody understands */
    static AreaNote read(byte[] sector) {
        String[] w = new String(sector, StandardCharsets.ISO_8859_1).replace('\0', ' ').trim().split("\\s+");
        if (w.length != 7 || !(w[0] + ' ' + w[1] + ' ').equals(FORM) || !w[6].equals("end")) return null;
        if (!w[2].matches("try|back|kept") || !w[3].matches("[0-9]{1,2}") || !w[4].matches(SUM) || !w[5].matches(SUM) || w[4].equals(w[5])) return null;
        return new AreaNote(w[2], Integer.parseInt(w[3]), w[4], w[5]);
    }
}
