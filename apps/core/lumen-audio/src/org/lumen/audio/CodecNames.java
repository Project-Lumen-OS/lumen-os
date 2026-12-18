// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

/**
 * The brand names of audio formats as people read them, the same in every language: the one place the diagnostic
 * app LumenInfo (the format the audio sink was set to) and the Sound info module (the format of a track in a file)
 * take them from. A name is a product name, not a translatable text. Plain Java.
 */
public final class CodecNames {
    private CodecNames() {}

    public static final String PCM = "PCM", DOLBY_DIGITAL = "Dolby Digital", DOLBY_DIGITAL_PLUS = "Dolby Digital Plus",
            DOLBY_TRUEHD = "Dolby TrueHD", DTS = "DTS", DTS_HD = "DTS-HD";
    /** Follows a Dolby name when audio objects ride along in the stream. */
    public static final String ATMOS = " + Atmos";
}
