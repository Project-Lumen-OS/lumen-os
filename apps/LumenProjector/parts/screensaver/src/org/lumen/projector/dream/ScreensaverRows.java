// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.IrisRule;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ValueSource;
import org.lumen.system.ScreensaverDelay;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The rows of the screensaver that need this module: the switch, the light while it runs, when the standby comes, and the
 * photos of Lumen Home's Photos screensaver. When it starts, which one shows and Start now are Android's own settings, the
 * same on every projector (lumen-menu ModuleScreens).
 */
final class ScreensaverRows implements ValueSource {
    private static final Set<FeatureId> ROWS = Collections.unmodifiableSet(EnumSet.of(FeatureId.SETTINGS_SCREENSAVER,
            FeatureId.SETTINGS_SCREENSAVER_LIGHT, FeatureId.SETTINGS_SCREENSAVER_STANDBY, FeatureId.SETTINGS_SCREENSAVER_PHOTOS));
    /** The light levels by their number in {@link DreamSettings}. */
    private static final String[] LIGHTS = {"unchanged", "lowest", "low"};

    private final Context app;
    private final boolean light;

    /** {@code light}: Lumen can lower the light of this projector. */
    ScreensaverRows(Context app, boolean light) {
        this.app = app;
        this.light = light;
    }

    @Override public Set<FeatureId> features() { return ROWS; }

    @Override public boolean available(FeatureId f) {
        if (f == FeatureId.SETTINGS_SCREENSAVER_LIGHT) return light;
        return f != FeatureId.SETTINGS_SCREENSAVER_PHOTOS || DreamSettings.photosInstalled(app);
    }

    @Override public void read(MenuState now, MenuState.Builder b) {
        boolean on = DreamSettings.isEnabled(app);
        b.on(FeatureId.SETTINGS_SCREENSAVER, on);
        b.put(FeatureId.SETTINGS_SCREENSAVER_LIGHT, LIGHTS[DreamSettings.lampLevel()]);
        // where the iris holds the light the row of the light itself is closed too
        if (!on || IrisRule.heldNote(now.get(FeatureId.PICTURE_IRIS)) != null) b.disable(FeatureId.SETTINGS_SCREENSAVER_LIGHT);
        b.put(FeatureId.SETTINGS_SCREENSAVER_STANDBY, ScreensaverDelay.token(IdleOwner.turnOffMs()));
    }

    @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
        Runnable done = () -> {
            MenuState.Builder b = MenuState.builder();
            read(MenuState.builder().build(), b);
            String now = b.build().get(f);
            cb.accept(value.equals(now) ? Result.reads(now) : Result.failed(null));
        };
        Integer minutes = ScreensaverDelay.minutes(value);
        if (f == FeatureId.SETTINGS_SCREENSAVER) DreamSettings.setEnabled(app, "on".equals(value), done);
        else if (f == FeatureId.SETTINGS_SCREENSAVER_LIGHT && java.util.Arrays.asList(LIGHTS).contains(value)) {
            DreamSettings.setLampLevel(app, java.util.Arrays.asList(LIGHTS).indexOf(value));
            done.run();
        } else if (f == FeatureId.SETTINGS_SCREENSAVER_STANDBY && minutes != null && minutes > 0) {
            DreamSettings.setSleepMs(app, minutes * 60_000L, done);
        } else cb.accept(Result.failed(null));
    }

    @Override public boolean open(FeatureId f, Runnable back) {
        return f == FeatureId.SETTINGS_SCREENSAVER_PHOTOS && DreamSettings.openPhotos(app, back);
    }
}
