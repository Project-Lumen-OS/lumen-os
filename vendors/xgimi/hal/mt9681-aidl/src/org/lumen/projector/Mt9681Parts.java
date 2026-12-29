// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;
import org.lumen.projector.picture.NarrowLight;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** The optional parts that this app has ({@code Parts.ALL}), for the code that every model shares. A row whose part is not here is not offered. */
public final class Mt9681Parts {
    private Mt9681Parts() {}

    public static Set<FeatureId> screens() {
        Set<FeatureId> all = EnumSet.noneOf(FeatureId.class);
        for (Mt9681Part p : Parts.ALL) all.addAll(p.screens());
        return all;
    }

    /** Opens {@code screen}; {@code back} brings the menu back, null when it was not opened from the menu. */
    public static boolean open(Context c, FeatureId screen, Runnable back) {
        for (Mt9681Part p : Parts.ALL) if (p.screens().contains(screen)) return p.open(c.getApplicationContext(), screen, back);
        return false;
    }

    public static List<Mt9681Rows> rows(RowsEnv env) {
        List<Mt9681Rows> all = new ArrayList<>();
        for (Mt9681Part p : Parts.ALL) {
            Mt9681Rows r = p.rows(env);
            if (r != null) all.add(r);
        }
        return all;
    }

    public static void start(Context app) {
        for (Mt9681Part p : Parts.ALL) {
            try {
                p.start(app);
            } catch (Throwable t) {
                Log.e(Unit.TAG, "part " + p.getClass().getSimpleName(), t);
            }
        }
    }

    static void screenOn() { for (Mt9681Part p : Parts.ALL) p.screenOn(); }

    static List<OwedCalls.Close> owed() {
        List<OwedCalls.Close> all = new ArrayList<>();
        for (Mt9681Part p : Parts.ALL) all.addAll(p.owed());
        return all;
    }

    public static ProjectorFeatures.Result lensStep(String motor, String dir, int steps, BooleanSupplier may) {
        ProjectorFeatures.Result r = first(p -> p.lensStep(motor, dir, steps, may));
        return r == null ? ProjectorFeatures.Result.failed(null) : r;
    }

    public static ProjectorFeatures.CornerMoves corners(Context app) { return first(p -> p.corners(app)); }

    public static ProjectorFeatures.LensPositions lens(Context app) { return first(p -> p.lens(app)); }

    public static NarrowLight narrowLight() { return first(Mt9681Part::narrowLight); }

    private static <T> T first(Function<Mt9681Part, T> of) {
        for (Mt9681Part p : Parts.ALL) {
            T t = of.apply(p);
            if (t != null) return t;
        }
        return null;
    }

    /** Starts a page of a part in a task of its own. */
    public static boolean show(Context app, Intent page) {
        try {
            app.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            Log.w(Unit.TAG, "start " + page + ": " + e);
            return false;
        }
    }
}
