// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.auto3d;

/**
 * The projector's 3D modes as Lumen Core's capability stereo names them (the menu's 3D tokens). Which modes a model has
 * is Core's answer (stereo.info), never a model check here.
 */
public enum Mode3d {
    OFF("off"), SBS("sbs"), TB("tb"), FRAME_PACKING("frame_packing"),
    /** A mode Auto 3D never sends: a 3D layout shown as 2D (sbs_2d, tb_2d). It counts as on (Auto 3D never switches
     *  over it) and never equals a mode Auto 3D owns (a switch to it is the user's). */
    OTHER(null);

    /** Core's token, null for OTHER. */
    public final String token;

    Mode3d(String token) { this.token = token; }

    /** The mode of Core's token; another 3D token is OTHER, null (unknown) stays null. */
    public static Mode3d of(String token) {
        if (token == null) return null;
        for (Mode3d m : values()) if (token.equals(m.token)) return m;
        return OTHER;
    }

    public boolean on() { return this != OFF; }
}
