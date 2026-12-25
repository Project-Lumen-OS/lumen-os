// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.hal.GmpfClient;

import java.util.function.Consumer;

/**
 * One section of the menu of a gmpf projector ({@link GmpfFeatures}): what the vendor is sent for the user's choice. A section
 * never sends a call for a row of another one.
 */
abstract class GmpfRows {
    static final String TAG = GmpfFeatures.TAG;
    /** Written only for the input on the window, so not without one. */
    static final Result HDMI_ONLY = Result.refusedWith(Note.of("panel_game_hdmi_only"), null);

    final GmpfFeatures menu;
    final GmpfStock stock;
    final Context app;
    final SharedPreferences prefs;

    GmpfRows(GmpfFeatures menu) {
        this.menu = menu;
        this.stock = menu.stock;
        this.app = menu.app;
        this.prefs = menu.prefs;
    }

    /** Writes {@code f}; false when it is no row of this section, or {@code v} is no value of it: nothing is sent then. */
    abstract boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb);

    /** Runs the action {@code a}; false when it is none of this section. */
    boolean run(FeatureId a, Consumer<Result> cb) { return false; }

    final String text(String name, Object... args) { return menu.text(name, args); }

    /** HAL thread, right before {@code write}. */
    static boolean onHdmi(GmpfClient g, String write) { return InputWindow.get().onHdmi(g::getCurrentInputSource, write); }

    /** The answer of a setter as the outcome of a write: done, or failed. */
    static Result took(boolean yes) {
        if (!yes) throw new IllegalStateException("the vendor said no");
        return null;
    }

    /** The value of a switch, null for any other text. */
    static Boolean onOff(String v) { return "on".equals(v) ? Boolean.TRUE : "off".equals(v) ? Boolean.FALSE : null; }

    /** A whole number from {@code min} to {@code max}, else null. */
    static Integer number(String v, int min, int max) {
        try {
            int n = Integer.parseInt(v.trim());
            return n < min || n > max ? null : n;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
