// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import org.lumen.projector.hal.SoundGmpf;
import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;

/** The sound page of an MT9681 projector, and the two rows of its About page that ask the vendor. */
public final class Mt9681SoundRowsTest extends Mt9681Evening {
    @Test public void everySoundModeIsItsNumberOfTheStock() {
        Map<String, Integer> modes = Map.of("ai", 3, "music", 2, "movie", 1, "karaoke", 4, "sports", 12, "standard", 20);
        everyModelWith(FeatureId.SOUND_MODE, m -> {
            for (String option : org.lumen.menu.Model.of(m).menu.options(FeatureId.SOUND_MODE)) {
                FakeVendor.answers("getSoundeffect", option.equals("standard") ? 1 : 20);
                assertWithMessage(m).that(modes).containsKey(option);
                Result r = choose(FeatureId.SOUND_MODE, option);
                assertWithMessage(m).that(r.after.get(FeatureId.SOUND_MODE)).isEqualTo(option);
                done(m + option, r, "setSoundeffect " + modes.get(option));
            }
            for (int none : new int[] {0, 5, 6, 21, 22, 99}) {
                FakeVendor.answers("getSoundeffect", none);
                assertWithMessage(m + none).that(shows(FeatureId.SOUND_MODE)).isEmpty();
            }
        });
    }

    /** DTS alone and one of the two processes exclude each other, so the switch goes off before the choice. */
    @Test public void theStrongEffectTurnsDtsOffFirst() {
        everyModelWith(FeatureId.SOUND_ENHANCEMENT, m -> {
            Result r = choose(FeatureId.SOUND_ENHANCEMENT, "dts_vx");
            assertWithMessage(m).that(FakeVendor.between("setSoundProcessType 5", "getSoundProcessType")).isAtLeast(SoundGmpf.READ_BACK_MS);
            done(m, r, "setDtsEffectsEnable 0", "setSoundProcessType 5");
            done(m, choose(FeatureId.SOUND_ENHANCEMENT, "dts_vx"));
            done(m, choose(FeatureId.SOUND_ENHANCEMENT, "harman"), "setDtsEffectsEnable 0", "setSoundProcessType 2");
            failed(m, choose(FeatureId.SOUND_ENHANCEMENT, "dolby"));
            FakeVendor.stubborn("setSoundProcessType", true);
            failed(m, choose(FeatureId.SOUND_ENHANCEMENT, "dts_vx"), "setDtsEffectsEnable 0", "setSoundProcessType 5");
        });
    }

    @Test public void theEffectIsReadAsTheStockShowsIt() {
        on("g0155");
        int[] types = {5, 2, 0, 3, 7};
        String[] shown = {"dts_vx", "harman", "harman", "", ""};
        for (int i = 0; i < types.length; i++) {
            FakeVendor.answers("getSoundProcessType", types[i]);
            assertWithMessage("" + types[i]).that(shows(FeatureId.SOUND_ENHANCEMENT)).isEqualTo(shown[i]);
        }
        FakeVendor.answers("getDtsEffectsEnable", 1);
        FakeVendor.answers("getSoundProcessType", 5);
        FakeVendor.asked();
        assertThat(shows(FeatureId.SOUND_ENHANCEMENT)).isEmpty();
        assertWithMessage("with DTS alone the type means nothing").that(sentOf("getSoundProcessType")).isEmpty();
    }

    @Test public void theVolumeBalanceAndEarcAreSwitches() {
        everyModelWith(FeatureId.SOUND_LEVELING, m -> {
            done(m, choose(FeatureId.SOUND_LEVELING, "on"), "setVolumeBalanceEnable 1");
            FakeVendor.stubborn("setVolumeBalanceEnable", true);
            failed(m, choose(FeatureId.SOUND_LEVELING, "off"), "setVolumeBalanceEnable 0");
            done(m, choose(FeatureId.SOUND_EARC, "on"), "setEARCEnable 1");
            done(m, choose(FeatureId.SOUND_EARC, "off"), "setEARCEnable 0");
        });
    }

    // ------------------------------------------------------------------ the system
    @Test public void theTemperatureIsAByteOfTheVendor() {
        everyModelWith(FeatureId.SETTINGS_TEMPERATURE, m -> {
            assertWithMessage(m).that(shows(FeatureId.SETTINGS_TEMPERATURE)).isEqualTo("41 °C");
            refused(m, choose(FeatureId.SETTINGS_TEMPERATURE, "20 °C"), "unavailable");
        });
        FakeVendor.answers("getSystemTemperature", (byte) 200);
        assertThat(shows(FeatureId.SETTINGS_TEMPERATURE)).isEqualTo("200 °C");
    }

    @Test public void highAltitudeIsASwitchWhereTheStockHasIt() { fans(FeatureId.SETTINGS_HIGH_ALTITUDE, "HighAltitudeMode", "g0111", "g0100", "h0062"); }

    @Test public void theQuietModeIsASwitchWhereTheStockHasIt() { fans(FeatureId.SETTINGS_QUIET, "SilentMode", "g0104", "g0109", "g0110"); }

    /** A switch of the fans: read, sent and read again on {@code some}, and on every other model that has it. Nobody else is asked. */
    private void fans(FeatureId row, String call, String... some) {
        for (String m : MODELS) {
            on(m);
            FakeVendor.answers("get" + call, 1);
            FakeVendor.asked();
            if (!menu.implemented().contains(row)) {
                assertWithMessage(m).that(shows(row)).isNull();
                assertWithMessage(m).that(sentOf("get" + call)).isEmpty();
                refused(m, choose(row, "off"), "unavailable");
                continue;
            }
            assertWithMessage(m).that(shows(row)).isEqualTo("on");
            done(m, choose(row, "off"), "set" + call + " 0");
            done(m, choose(row, "on"), "set" + call + " 1");
            FakeVendor.stubborn("set" + call, true);
            Result r = choose(row, "off");
            assertWithMessage(m).that(r.after.get(row)).isEqualTo("on");
            failed(m, r, "set" + call + " 0");
        }
        for (String m : some) {
            on(m);
            assertThat(menu.implemented()).contains(row);
        }
    }
}
