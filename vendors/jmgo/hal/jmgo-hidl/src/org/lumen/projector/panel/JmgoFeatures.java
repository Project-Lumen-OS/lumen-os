// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import java.util.EnumSet;
import java.util.Set;
import java.util.function.Consumer;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;

/**
 * The shared menu's adapter on the JMGO HIDL family. No hardware row yet: each JMGO row comes with its stock call
 * sequence (devices/kd11cn/README.md "Features") and is refused until then; the menu's own rows (settings, about,
 * remotes) need no adapter.
 */
public final class JmgoFeatures implements ProjectorFeatures {
    public JmgoFeatures(Context app) {
    }

    @Override
    public Set<FeatureId> implemented() {
        return EnumSet.noneOf(FeatureId.class);
    }

    @Override
    public boolean ready() {
        return true;
    }

    @Override
    public void read(Consumer<MenuState> cb) {
        cb.accept(MenuState.builder().build());
    }

    @Override
    public void set(FeatureId feature, String value, Consumer<Result> cb) {
        cb.accept(Result.notReady());
    }

    @Override
    public void run(FeatureId action, Consumer<Result> cb) {
        cb.accept(Result.notReady());
    }

    @Override
    public boolean open(FeatureId screen, Runnable back) {
        return false;
    }
}
