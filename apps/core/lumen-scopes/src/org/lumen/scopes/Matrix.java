// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

/**
 * The luma weights of a colour encoding (ITU-R BT.709 and BT.2020 non-constant luminance): R', G', B' (0..1) to
 * Y' (0..1), Cb and Cr (-0.5..0.5) and back. The vectorscope plots Cb and Cr of the matrix the user picks; Lumen Core's
 * feed gives them as BT.709 of the captured R', G', B', so a BT.2020 view decodes with {@link #BT709} and encodes again
 * with {@link #BT2020}. Plain Java.
 */
public final class Matrix {
    public static final Matrix BT709 = new Matrix("bt709", 0.2126, 0.0722);
    public static final Matrix BT2020 = new Matrix("bt2020", 0.2627, 0.0593);

    /** The token of the encoding, as the module's row and the signal's colorimetry name it. */
    public final String name;
    public final double kr, kg, kb;

    private Matrix(String name, double kr, double kb) {
        this.name = name;
        this.kr = kr;
        this.kb = kb;
        this.kg = 1.0 - kr - kb;
    }

    /** Y', Cb, Cr of R', G', B'. */
    public double[] encode(double r, double g, double b) {
        double y = kr * r + kg * g + kb * b;
        return new double[] {y, (b - y) / (2.0 * (1.0 - kb)), (r - y) / (2.0 * (1.0 - kr))};
    }

    /** R', G', B' of Y', Cb, Cr. */
    public double[] decode(double y, double cb, double cr) {
        double r = y + 2.0 * (1.0 - kr) * cr;
        double b = y + 2.0 * (1.0 - kb) * cb;
        return new double[] {r, (y - kr * r - kb * b) / kg, b};
    }

    /** The encoding of a token (bt709, bt2020; the receiver's bt2020cl counts as bt2020), null for anything else. */
    public static Matrix of(String token) {
        if (token == null) return null;
        if (token.startsWith("bt2020")) return BT2020;
        if (token.equals("bt709")) return BT709;
        return null;
    }
}
