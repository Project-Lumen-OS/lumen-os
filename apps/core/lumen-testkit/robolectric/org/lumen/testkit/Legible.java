// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.robolectric.util.ReflectionHelpers;

/** What a person can read in a window that has been laid out (GraphicsMode NATIVE: with real letters). */
public final class Legible {
    private Legible() {}

    /**
     * The face of the Lumen look, which an app has in its assets and a test has not: every weight and size of {@code font} for
     * org.lumen.ui.Inter. Letters that the font lacks (Arabic, Chinese, Japanese, Korean) come from the Android fonts of Robolectric.
     */
    public static void inter(File font) throws Exception {
        android.util.SparseArray<Typeface> faces = ReflectionHelpers.getStaticField(Class.forName("org.lumen.ui.Inter"), "FACES");
        for (int weight : new int[] {400, 420, 450, 480, 500, 520, 540, 550, 560, 600, 620, 650, 660, 680, 700}) {
            for (int size = 14; size <= 32; size++) {
                faces.put(weight * 100 + size, new Typeface.Builder(font)
                        .setFontVariationSettings("'wght' " + weight + ", 'opsz' " + size).setWeight(weight).build());
            }
        }
    }

    /** The texts on screen below {@code v}. */
    public static List<TextView> texts(View v) {
        List<TextView> out = new ArrayList<>();
        if (v instanceof TextView && v.isShown() && ((TextView) v).length() > 0) out.add((TextView) v);
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) out.addAll(texts(((ViewGroup) v).getChildAt(i)));
        return out;
    }

    /** Every text of {@code window} that is not all there, with the reason: past the edge, cut, or a word broken in two. */
    public static List<String> faults(ViewGroup window) {
        List<String> out = new ArrayList<>();
        for (TextView t : texts(window)) {
            String why = fault(window, t);
            if (why != null) out.add("\"" + t.getText() + "\" " + why);
        }
        return out;
    }

    /** Where {@code v} stands in {@code window}. */
    public static Rect place(ViewGroup window, View v) {
        Rect r = new Rect(v.getScrollX(), v.getScrollY(), v.getScrollX() + v.getWidth(), v.getScrollY() + v.getHeight());
        window.offsetDescendantRectToMyCoords(v, r);
        return r;
    }

    private static String fault(ViewGroup window, TextView t) {
        Layout l = t.getLayout();
        if (l == null) return "has no place";
        Rect r = place(window, t);
        if (r.left < 0 || r.right > window.getWidth()) return "goes past the edge: " + r.left + ".." + r.right + " of " + window.getWidth();
        int width = t.getWidth() - t.getTotalPaddingLeft() - t.getTotalPaddingRight();
        int height = t.getHeight() - t.getTotalPaddingTop() - t.getTotalPaddingBottom();
        if (l.getHeight() > height + 1) return "is cut: " + l.getHeight() + " px in " + height;
        CharSequence s = t.getText();
        for (int i = 0; i < l.getLineCount(); i++) {
            if (l.getEllipsisCount(i) > 0) return "is shortened";
            if (l.getLineMax(i) > width + 1) return "is wider than its place: " + l.getLineMax(i) + " px in " + width;
            int start = l.getLineStart(i);
            if (i > 0 && alphabet(s.charAt(start - 1)) && alphabet(s.charAt(start))) return "is broken inside a word, before \"" + s.subSequence(start, l.getLineEnd(i)) + "\"";
        }
        return null;
    }

    /** A letter or digit of a script that puts spaces between its words. */
    private static boolean alphabet(char c) {
        if (!Character.isLetterOrDigit(c)) return false;
        Character.UnicodeScript s = Character.UnicodeScript.of(c);
        return s != Character.UnicodeScript.HAN && s != Character.UnicodeScript.HIRAGANA && s != Character.UnicodeScript.KATAKANA
                && s != Character.UnicodeScript.HANGUL;
    }
}
