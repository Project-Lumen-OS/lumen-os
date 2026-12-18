// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

/**
 * Which light a scope's codes stand for, and how the card says it. Lumen Core's feed names the signal's transfer
 * (frames.feed {@code transfer}: sdr, pq, hlg, or empty when unknown); the user picks in the module's row whether the
 * codes are read as the SIGNAL (PQ by ST 2084, HLG by BT.2100 to his peak, SDR by gamma 2.4 to his peak) or as the
 * LIGHT ON SCREEN (gamma 2.2 to his screen's peak, whatever the signal). The second is what a projector's own output
 * picture is: the frame capture is taken from the display path, and whether it sits before or after the projector's
 * HDR tone mapping is not proven on a unit yet, so the card always names the scale it used ({@link #words}). Plain Java.
 */
public final class Scale {
    /** The kinds of scale. */
    public static final String PQ = "pq", HLG = "hlg", SDR = "sdr", SCREEN = "screen";
    /** BT.1886 SDR display gamma; the gamma of a display's own output picture. */
    public static final double SDR_GAMMA = 2.4, SCREEN_GAMMA = 2.2;
    /** The user's peak in nits: the row's range and its default (SDR reference white). */
    public static final int PEAK_MIN = 20, PEAK_MAX = 400, PEAK_DEFAULT = 100;

    public final String kind;
    public final Transfer transfer;
    /** The user's peak in nits (unused by PQ, which is absolute). */
    public final int peak;
    /** Nits of every code (the feed's codes are full range: Core captures R', G', B' after the expansion). */
    private final double[] lut;

    private Scale(String kind, Transfer transfer, int peak) {
        this.kind = kind;
        this.transfer = transfer;
        this.peak = peak;
        this.lut = transfer.lut(false);
    }

    /**
     * The scale of a feed: {@code screen} = the light on screen (the module's row), else by the signal's
     * {@code transfer}; an unknown transfer reads as SDR. {@code peak} outside the row's range takes the default.
     */
    public static Scale pick(String transfer, boolean screen, int peak) {
        int p = peak < PEAK_MIN || peak > PEAK_MAX ? PEAK_DEFAULT : peak;
        if (screen) return new Scale(SCREEN, Transfer.gamma(SCREEN_GAMMA, p), p);
        if (PQ.equals(transfer)) return new Scale(PQ, Transfer.pq(), p);
        if (HLG.equals(transfer)) return new Scale(HLG, Transfer.hlg(p), p);
        return new Scale(SDR, Transfer.gamma(SDR_GAMMA, p), p);
    }

    /** Nits of an 8-bit code. */
    public double nits(int code) { return lut[Math.max(0, Math.min(255, code))]; }

    /** The code nearest to {@code nits} on this scale. */
    public int code(double nits) { return Transfer.code(transfer.signal(nits), false); }

    /** The card line that names this scale. */
    public String words(Words w) {
        switch (kind) {
            case PQ: return w.text("lumen_scopes_scale_pq");
            case HLG: return w.text("lumen_scopes_scale_hlg", peak);
            case SCREEN: return w.text("lumen_scopes_scale_screen", peak);
            default: return w.text("lumen_scopes_scale_sdr", peak);
        }
    }
}
