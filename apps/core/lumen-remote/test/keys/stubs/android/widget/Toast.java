// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.widget;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

public class Toast {
    public static final int LENGTH_SHORT = 0, LENGTH_LONG = 1;
    /** Not Android: every text shown, for the tests. */
    public static final List<String> SHOWN = new ArrayList<>();
    private final String text;

    private Toast(String t) { text = t; }

    public static Toast makeText(Context c, int id, int len) { return new Toast(c.getString(id)); }

    public static Toast makeText(Context c, CharSequence t, int len) { return new Toast(t.toString()); }

    public void show() { SHOWN.add(text); }
}
