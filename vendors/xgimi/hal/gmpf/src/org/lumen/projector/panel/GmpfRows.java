// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.game.GmpfGame;
import org.lumen.projector.game.GmpfGameHal;
import org.lumen.projector.game.PictureResets;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.PictureReset;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * One section of the menu of a gmpf projector ({@link GmpfFeatures}): its rows and actions, named in the order in which the vendor is asked for them. A
 * section never sends a call for a row of another one.
 */
abstract class GmpfRows {
    static final String TAG = GmpfFeatures.TAG;
    /** Written only for the input on the window, so not without one. */
    static final Result HDMI_ONLY = Result.refusedWith(Note.of("panel_game_hdmi_only"), null);

    /** One question to the vendor, whose answer goes into the read that is being made. One that fails leaves its value out. */
    interface Reading { void into(Snapshot in, GmpfClient g, Gmpf2Client g2) throws Exception; }

    /** An action of the menu, begun on the main thread. */
    interface Action { void run(Consumer<Result> cb); }

    final GmpfFeatures menu;
    final GmpfStock stock;
    final Context app;
    final SharedPreferences prefs;
    private final List<Reading> readings = new ArrayList<>();
    private final Map<FeatureId, GmpfRow<?>> rows = new EnumMap<>(FeatureId.class);
    private final Map<FeatureId, Action> actions = new EnumMap<>(FeatureId.class);

    GmpfRows(GmpfFeatures menu) {
        this.menu = menu;
        this.stock = menu.stock;
        this.app = menu.app;
        this.prefs = menu.prefs;
    }

    // ------------------------------------------------------------------ what a section says of itself

    /** {@code values}: the value of a word of the menu, null for a word that is none of the row's. */
    final <T> GmpfRow<T> row(FeatureId f, Function<String, T> values) {
        GmpfRow<T> r = new GmpfRow<>(this, f, values);
        rows.put(f, r);
        return r;
    }

    final GmpfRow<Boolean> toggle(FeatureId f) { return row(f, GmpfRows::onOff); }

    final GmpfRow<Integer> choice(GmpfTables.Table options) { return row(options.feature, options::wire); }

    final GmpfRow<Integer> slider(FeatureId f, int min, int max) { return row(f, word -> number(word, min, max)); }

    /** An answer that is no row of its own. */
    final void reads(Reading r) { readings.add(r); }

    final void action(FeatureId f, Action a) { actions.put(f, a); }

    // ------------------------------------------------------------------ what the menu does with it

    /** HAL thread. Never throws. */
    void read(Snapshot in, GmpfClient g, Gmpf2Client g2) { for (Reading r : readings) read(r, in, g, g2); }

    static void read(Reading r, Snapshot in, GmpfClient g, Gmpf2Client g2) {
        try {
            r.into(in, g, g2);
        } catch (Throwable t) {
            Log.d(TAG, "read: " + t);
        }
    }

    /** Writes {@code f}; false when it is no row of this section, or {@code v} is no value of it: nothing is sent then. */
    boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        GmpfRow<?> r = rows.get(f);
        return r != null && r.press(v, cb);
    }

    /** Runs the action {@code a}; false when it is none of this section. */
    final boolean run(FeatureId a, Consumer<Result> cb) {
        Action x = actions.get(a);
        if (x == null) return false;
        x.run(cb);
        return true;
    }

    // ------------------------------------------------------------------ what several of them need

    final String text(String name, Object... args) { return menu.text(name, args); }

    /** HAL thread, right before {@code write}. */
    static boolean onHdmi(GmpfClient g, String write) { return InputWindow.get().onHdmi(g::getCurrentInputSource, write); }

    /** The answer of a setter as the outcome of a write: done, or failed. */
    static Result took(boolean yes) {
        if (!yes) throw new IllegalStateException("the vendor said no");
        return null;
    }

    /** What was sent, or stored, is there afterwards: done, or failed. */
    static Result kept(boolean yes) { return yes ? null : Result.failed(null); }

    /** An action whose calls run on the HAL thread. */
    final Action calls(String what, GmpfFeatures.Write w) { return cb -> menu.write(null, what, w, cb); }

    /** A reset of this section: the {@code calls} of the stock, and what the vendor leaves wrong after them ({@link PictureResets}). */
    final Action reset(PictureResets.Part part, PictureReset... calls) {
        return calls("reset of the picture, " + part, (g, g2) -> took(PictureResets.run(part, new GmpfGameHal(app, g, g2), GmpfGame.writes(app), () -> {
            for (PictureReset c : calls) if (!g2.resetPicture(c)) return false;
            return true;
        })));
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
