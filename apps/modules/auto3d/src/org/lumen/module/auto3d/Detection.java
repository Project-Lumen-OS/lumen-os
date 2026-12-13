// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.auto3d;

/**
 * Is the HDMI signal on screen 3D, and which layout? Two independent proofs, nothing else:
 * <ol>
 * <li>the signal's Vendor Specific InfoFrame announces 3D (its HDMI 3D_Structure, read and checked by Lumen Core from
 *     the HDMI receiver: capability stereo, verb receiver);</li>
 * <li>the active size is a frame-packed timing ({@link FramePackTiming}), from the cheap signal reading or the
 *     receiver.</li>
 * </ol>
 * A half SBS or TB picture sent WITHOUT a VSIF (a PC, a media player set to plain 1080p, a streaming app) looks exactly
 * like 2D on the wire: it is never guessed (no picture analysis), the user picks the mode by hand.
 */
public final class Detection {
    public enum Source {
        /** the VSIF announced the layout */
        VSIF,
        /** the frame-packed active size proved it (VSIF absent or not read) */
        TIMING,
        /** nothing says 3D: VSIF read and not 3D, or not read and the size is plain */
        PLAIN,
        /** no usable signal facts (no timing, or VSIF and timing contradict each other) */
        UNKNOWN
    }

    public final Stereo stereo;
    public final Source source;
    /** true when the receiver was read for this detection (false: timing only, TB/SBS cannot be seen) */
    public final boolean vsifRead;

    private Detection(Stereo stereo, Source source, boolean vsifRead) {
        this.stereo = stereo;
        this.source = source;
        this.vsifRead = vsifRead;
    }

    public static final Detection UNKNOWN = new Detection(Stereo.NONE, Source.UNKNOWN, false);

    /**
     * @param vsifRead   true when the receiver was read for the current signal (whether or not it announced 3D)
     * @param structure  the HDMI 3D_Structure it announced, -1 none
     * @param width      active width, 0 = unknown
     * @param height     active height, 0 = unknown
     * @param interlaced null = unknown
     */
    public static Detection of(boolean vsifRead, int structure, int width, int height, Boolean interlaced) {
        boolean timingKnown = width > 0 && height > 0;
        boolean fpTiming = timingKnown && FramePackTiming.is(width, height, interlaced);
        Stereo s = vsifRead && structure >= 0 ? Stereo.ofHdmiCode(structure) : null;
        Stereo announced = s == null ? Stereo.NONE : s;
        if (fpTiming) {
            // the size alone proves frame packing; a VSIF that names another layout contradicts the wire
            if (announced.is3d() && announced != Stereo.FRAME_PACKING) return UNKNOWN;
            return new Detection(Stereo.FRAME_PACKING, announced == Stereo.FRAME_PACKING ? Source.VSIF : Source.TIMING,
                    vsifRead);
        }
        if (announced == Stereo.FRAME_PACKING && timingKnown) {
            // frame packing announced on a plain-size signal: a leftover packet or a half-switched source
            return UNKNOWN;
        }
        if (announced.is3d()) return new Detection(announced, Source.VSIF, true);
        if (!timingKnown && !vsifRead) return UNKNOWN;
        return new Detection(Stereo.NONE, Source.PLAIN, vsifRead);
    }

    /** True when both name the same layout from usable facts (the debounce compares these). */
    public boolean sameAs(Detection o) {
        return o != null && o.stereo == stereo && (o.source == Source.UNKNOWN) == (source == Source.UNKNOWN);
    }

    @Override public String toString() { return stereo + "/" + source + (vsifRead ? "" : "(no vsif)"); }
}
