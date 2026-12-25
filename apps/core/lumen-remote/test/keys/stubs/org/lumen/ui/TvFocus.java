// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/** The notice of every Lumen app without Android: what the user was told, for the tests. */
public final class TvFocus {
    public static final List<String> SHOWN = new ArrayList<>();

    private TvFocus() {}

    public static void toast(Context c, int text, boolean longer) { toast(c, c.getString(text), longer); }

    public static void toast(Context c, CharSequence text, boolean longer) { SHOWN.add(text.toString()); }
}
