// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ValueSource;
import org.lumen.system.FirstSetup;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The home screen and the recent apps, the same rows on every projector: Android has both, so no device adapter has a part
 * in them. The projector app switches the one and shows the other ({@link Owner}, {@link AppStore#of}).
 */
public final class HomeRows implements ValueSource {
    /** What the projector app does for the rows. {@link #choice} and {@link #classic} on any thread, the rest on the main one. */
    public interface Owner {
        /** Two home screens are installed (the classic one comes with the Google add-on), so there is something to choose. */
        boolean choice();

        /** The classic home screen is the one in use. Null: Android does not say which one is. */
        Boolean classic();

        /** The question before the home screen changes. */
        Confirm question(boolean classic);

        /** Switches the home screen. {@code done} hears on the main thread whether Android has the new one; the app has said why not. */
        void choose(boolean classic, Consumer<Boolean> done);

        void openRecents();
    }

    static final Set<FeatureId> ROWS = Collections.unmodifiableSet(EnumSet.of(FeatureId.SETTINGS_LAUNCHER, FeatureId.SETTINGS_RECENTS));
    private static final String CLASSIC = "classic", LUMEN = "lumen";

    private final Context app;
    private final Owner owner;

    HomeRows(Context app, Owner owner) {
        this.app = app;
        this.owner = owner;
    }

    @Override public Set<FeatureId> features() { return ROWS; }

    @Override public boolean available(FeatureId f) { return f != FeatureId.SETTINGS_LAUNCHER || owner.choice(); }

    @Override public void read(MenuState now, MenuState.Builder b) {
        if (!owner.choice()) return;
        Boolean classic = owner.classic();
        if (classic != null) b.put(FeatureId.SETTINGS_LAUNCHER, classic ? CLASSIC : LUMEN);
    }

    /** The first setup has its own step for the home screen, and nothing opens over it. */
    @Override public Note blocked(FeatureId f, String value, MenuState now) {
        return FirstSetup.done(app) ? null : Note.toast("lumen_m_toast_setup_running");
    }

    @Override public Confirm confirm(FeatureId f, String value, MenuState now) {
        return f == FeatureId.SETTINGS_LAUNCHER ? owner.question(CLASSIC.equals(value)) : null;
    }

    @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
        if (f != FeatureId.SETTINGS_LAUNCHER || !CLASSIC.equals(value) && !LUMEN.equals(value)) cb.accept(Result.failed(null));
        else owner.choose(CLASSIC.equals(value), ok -> cb.accept(ok ? Result.reads(value) : Result.refused(null, null)));
    }

    @Override public boolean open(FeatureId f, Runnable back) {
        if (f != FeatureId.SETTINGS_RECENTS) return false;
        owner.openRecents();
        return true;
    }
}
