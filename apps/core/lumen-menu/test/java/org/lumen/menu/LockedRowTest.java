// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Collections;
import java.util.Set;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

/** LockedRow: a row that the stock keeps closed now is drawn as its disabled cells (text alpha 110 of 255). Only the hook of the adapter and the iris close one. */
final class LockedRowTest {
    private static class Device implements ProjectorFeatures {
        @Override public Set<FeatureId> implemented() { return Collections.emptySet(); }
        @Override public boolean ready() { return true; }
        @Override public void read(Consumer<MenuState> cb) { }
        @Override public void set(FeatureId feature, String value, Consumer<Result> cb) { }
        @Override public void run(FeatureId action, Consumer<Result> cb) { }
        @Override public boolean open(FeatureId screen, Runnable back) { return false; }
    }

    /** An adapter whose locked hook is the shared picture rule on fixed reads (the HB shape). */
    private static ProjectorFeatures dev(Boolean game, Integer mode, Integer hdr) {
        return new Device() {
            @Override public Note locked(FeatureId f, MenuState now) {
                return PictureSettingsRule.blocked(PictureSettingsRule.ONE_PAGE, f, game, mode, hdr);
            }
        };
    }

    @Test void aRowThatTheDeviceKeepsClosedLooksClosed() {
        assertWithMessage("the stock disabled alpha 110 of 255").that(Math.abs(LockedRow.ALPHA - 110f / 255f) < 1e-6).isTrue();
        assertWithMessage("an open row is drawn full").that(LockedRow.alpha(false) == 1f).isTrue();
        assertWithMessage("a closed row is drawn at the stock disabled alpha").that(LockedRow.alpha(true)).isEqualTo(LockedRow.ALPHA);
        MenuState read = MenuState.builder().build();
        ProjectorFeatures ai = dev(false, 10, 0), sport = dev(false, 9, 0), game = dev(true, 9, 0);
        for (FeatureId f : new FeatureId[]{FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST, FeatureId.PQ_SATURATION,
                FeatureId.PQ_SHARPNESS, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_PRO,
                FeatureId.PICTURE_RESET}) {
            assertWithMessage(f + " closed in AI").that(LockedRow.locked(ai, f, read)).isTrue();
            boolean slow = PictureSettingsRule.gameLatency(f);    // TITAN testers 2026-11-19: only the rows that add delay
            assertWithMessage(f + (slow ? " closed" : " open") + " while the game mode runs").that(LockedRow.locked(game, f, read) == slow).isTrue();
            assertWithMessage(f + " open in sport").that(LockedRow.locked(sport, f, read)).isFalse();
        }
        for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_MODE, FeatureId.LAMP, FeatureId.PICTURE_RESET_ALL,
                FeatureId.PICTURE_ASPECT}) {
            assertWithMessage(f + " open in AI (outside the stock page)").that(LockedRow.locked(ai, f, read)).isFalse();
        }
    }

    @Test void whatIsNotKnownClosesNoRow() {
        MenuState read = MenuState.builder().build();
        ProjectorFeatures ai = dev(false, 10, 0);
        assertWithMessage("nothing read: open").that(LockedRow.locked(ai, FeatureId.PQ_BRIGHTNESS, null)).isFalse();
        assertWithMessage("no adapter: open").that(LockedRow.locked(null, FeatureId.PQ_BRIGHTNESS, read)).isFalse();
        assertWithMessage("no feature: open").that(LockedRow.locked(ai, null, read)).isFalse();
        assertWithMessage("an adapter without the hook: open").that(LockedRow.locked(new Device(), FeatureId.PQ_BRIGHTNESS, read)).isFalse();
    }

    @Test void theIrisAddsToTheLockOfTheDevice() {
        // the light rows: the iris rule adds to the device's own lock, never replaces it
        MenuProfile iris = Model.made("\"lamp\": {\"min\": 1, \"max\": 10}, \"picture.iris\": {\"options\": [\"dynamic\", \"f2\"]}");
        MenuState f2 = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f2").number(FeatureId.LAMP, 7).build();
        ProjectorFeatures lampLocked = new Device() {
            @Override public Note locked(FeatureId f, MenuState now) { return f == FeatureId.LAMP ? Note.of("x") : null; }
        };
        assertWithMessage("light row: the device's own lock stays with an open iris").that(LockedRow.locked(lampLocked, iris, FeatureId.LAMP, f2)).isTrue();
        assertWithMessage("light row: open iris, no device lock: open").that(LockedRow.locked(dev(false, 10, 0), iris, FeatureId.LAMP, f2)).isFalse();
    }
}
