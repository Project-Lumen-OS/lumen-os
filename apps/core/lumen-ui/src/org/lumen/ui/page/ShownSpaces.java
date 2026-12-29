// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.page;

import android.text.method.ReplacementTransformationMethod;
import android.widget.TextView;

/**
 * A field that shows each space as its sign, for a text in which one counts: the name and the password of a network. The text itself stays
 * as it was typed. {@link TextView#setInputType} takes it away, so it comes after that.
 */
public final class ShownSpaces extends ReplacementTransformationMethod {
    private static final ShownSpaces ONE = new ShownSpaces();
    /** A field of one line: what would end the line is drawn as Android's own field of one line does it. */
    private static final char[] TYPED = {' ', '\n', '\r'}, DRAWN = {'\u2423', ' ', '\uFEFF'};

    private ShownSpaces() {}

    public static void in(TextView field) { field.setTransformationMethod(ONE); }

    @Override protected char[] getOriginal() { return TYPED; }

    @Override protected char[] getReplacement() { return DRAWN; }
}
