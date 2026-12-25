// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManagerGlobal;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The windows that the app has on screen without an activity, by their titles. */
public final class OwnWindows {
    private OwnWindows() {}

    /** The window called {@code title}, null when it is not there. */
    public static View of(String title) {
        WindowManagerGlobal g = WindowManagerGlobal.getInstance();
        for (String name : g.getViewRootNames()) if (name.startsWith(title)) return g.getRootView(name);
        return null;
    }

    /** The texts to be seen in {@code v}, none in no window. */
    public static List<TextView> shown(View v) {
        List<TextView> out = new ArrayList<>();
        if (v == null || v.getVisibility() != View.VISIBLE) return out;
        if (v instanceof TextView) out.add((TextView) v);
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) out.addAll(shown(((ViewGroup) v).getChildAt(i)));
        }
        return out;
    }

    /** What the window called {@code title} says, from the top. */
    public static List<String> words(String title) {
        List<String> out = new ArrayList<>();
        for (TextView t : shown(of(title))) out.add(t.getText().toString());
        return out;
    }
}
