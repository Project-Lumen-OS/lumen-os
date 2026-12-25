// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.geometry.OwedCalls;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** The optional parts that this app has ({@code Parts.ALL}), for the code that every model shares. A row whose part is not here is not offered. */
final class ModelParts {
    private ModelParts() {}

    static Set<FeatureId> screens() {
        Set<FeatureId> all = EnumSet.noneOf(FeatureId.class);
        for (ModelPart p : Parts.ALL) all.addAll(p.screens());
        return all;
    }

    /** Opens {@code screen}; {@code back} brings the menu back, null when it was not opened from the menu. */
    static boolean open(Context c, FeatureId screen, Runnable back) {
        for (ModelPart p : Parts.ALL) if (p.screens().contains(screen)) return p.open(c.getApplicationContext(), screen, back);
        return false;
    }

    static Mt9681Rows[] rows(RowsEnv env) {
        List<Mt9681Rows> all = new ArrayList<>();
        for (ModelPart p : Parts.ALL) {
            Mt9681Rows r = p.rows(env);
            if (r != null) all.add(r);
        }
        return all.toArray(new Mt9681Rows[0]);
    }

    static void start(Context app) {
        for (ModelPart p : Parts.ALL) {
            try {
                p.start(app);
            } catch (Throwable t) {
                Log.e(Unit.TAG, "part " + p.getClass().getSimpleName(), t);
            }
        }
    }

    static void screenOn() { for (ModelPart p : Parts.ALL) p.screenOn(); }

    static List<OwedCalls.Close> owed() {
        List<OwedCalls.Close> all = new ArrayList<>();
        for (ModelPart p : Parts.ALL) all.addAll(p.owed());
        return all;
    }

    static ProjectorFeatures.Result lensStep(String motor, String dir, int steps) {
        ProjectorFeatures.Result r = first(p -> p.lensStep(motor, dir, steps));
        return r == null ? ProjectorFeatures.Result.failed(null) : r;
    }

    static ProjectorFeatures.LensPositions lens(Context app) { return first(p -> p.lens(app)); }

    static NarrowLight narrowLight() { return first(ModelPart::narrowLight); }

    private static <T> T first(Function<ModelPart, T> of) {
        for (ModelPart p : Parts.ALL) {
            T t = of.apply(p);
            if (t != null) return t;
        }
        return null;
    }

    /** Starts a page of a part in a task of its own. */
    static boolean show(Context app, Intent page) {
        try {
            app.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            Log.w(Unit.TAG, "start " + page + ": " + e);
            return false;
        }
    }
}
