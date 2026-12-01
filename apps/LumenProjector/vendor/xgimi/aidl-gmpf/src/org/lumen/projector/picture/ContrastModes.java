// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

/**
 * The Z9X HB rule of the option Same contrast and DBLE everywhere (ContrastFields.Modes): the HB stock refuses none of
 * the held rows in a picture mode (Family.proDynamicBlackRefused reads nothing and refuses nothing; local and dynamic
 * contrast only hide outside SDR, Family.PRO_HDR_HIDES, and the hold writes only in SDR and HDR10). Plain Java (the
 * wire trace runs it).
 */
public final class ContrastModes {
    private ContrastModes() {}

    public static boolean writable(String field, int pictureMode) {
        return true;
    }
}
