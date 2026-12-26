// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

/** The arguments of ResetPictureToDefault that the stock sends, no other ones. The Z9X HB has more of them (aidl-gmpf). */
public enum PictureReset {
    BASIC(0, 0, 1), PROFESSIONAL(0, 0, 2), ALL(0, -8, 0);
    final int a, b, c;
    PictureReset(int a, int b, int c) { this.a = a; this.b = b; this.c = c; }
}
