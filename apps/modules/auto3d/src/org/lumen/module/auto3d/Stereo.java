// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.auto3d;

/**
 * The 3D layout of a picture, with the HDMI 3D_Structure code where HDMI has one (HDMI 1.4b section 8.2.3, the
 * HDMI Vendor Specific InfoFrame PB5 bits 7..4; the HDMI Forum VSIF 3D_F_Structure uses the same codes).
 */
public enum Stereo {
    /** an ordinary 2D picture */
    NONE(-1),
    /** both eyes full size in one tall frame with an active space between them (1920x2205 for 1080p) */
    FRAME_PACKING(0),
    FIELD_ALTERNATIVE(1),
    LINE_ALTERNATIVE(2),
    /** both eyes full size side by side (3840 wide for 1080p) */
    SIDE_BY_SIDE_FULL(3),
    L_DEPTH(4),
    L_DEPTH_GRAPHICS(5),
    /** each eye half height, left on top (the usual broadcast and Blu-ray-player TB) */
    TOP_AND_BOTTOM(6),
    /** each eye half width, left on the left (the usual broadcast and Blu-ray-player SBS) */
    SIDE_BY_SIDE_HALF(8);

    /** HDMI 3D_Structure, -1 for NONE */
    public final int code;

    Stereo(int code) { this.code = code; }

    /** The layout of an HDMI 3D_Structure code; null for a reserved code. */
    public static Stereo ofHdmiCode(int code) {
        for (Stereo s : values()) if (s.code == code && s != NONE) return s;
        return null;
    }

    /** True for every 3D layout. */
    public boolean is3d() { return this != NONE; }

    /**
     * The projector 3D mode that shows this layout (the stock enable3D formats), or null when no projector 3D mode takes
     * it. Full side by side is shown by the side by side mode: the video path scales the 3840 wide frame to 1920 first.
     */
    public Mode3d projectorMode() {
        switch (this) {
            case FRAME_PACKING: return Mode3d.FRAME_PACKING;
            case TOP_AND_BOTTOM: return Mode3d.TB;
            case SIDE_BY_SIDE_HALF:
            case SIDE_BY_SIDE_FULL: return Mode3d.SBS;
            default: return null;
        }
    }
}
