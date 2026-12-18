// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import org.lumen.testkit.Check;

/** The names of audio formats stay what the cards and the diagnostic app show (a rename here is a visible change). */
public final class CodecNamesTest {
    public static void main(String[] args) {
        Check c = new Check("lumen-audio codec names");
        c.eq("PCM", "PCM", CodecNames.PCM);
        c.eq("Dolby Digital", "Dolby Digital", CodecNames.DOLBY_DIGITAL);
        c.eq("Dolby Digital Plus", "Dolby Digital Plus", CodecNames.DOLBY_DIGITAL_PLUS);
        c.eq("Dolby TrueHD", "Dolby TrueHD", CodecNames.DOLBY_TRUEHD);
        c.eq("DTS", "DTS", CodecNames.DTS);
        c.eq("DTS-HD", "DTS-HD", CodecNames.DTS_HD);
        c.eq("Atmos follows a Dolby name", "Dolby TrueHD + Atmos", CodecNames.DOLBY_TRUEHD + CodecNames.ATMOS);
        c.done();
    }
}
