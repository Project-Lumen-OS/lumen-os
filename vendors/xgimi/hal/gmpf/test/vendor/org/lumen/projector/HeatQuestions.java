// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.Context;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.lumen.menu.Model;
import org.lumen.projector.power.HeatEnd;
import org.lumen.projector.power.HeatEvents;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.power.SleepRule;
import org.lumen.testkit.AndroidCalls;
import org.lumen.testkit.AppProcess;
import org.robolectric.util.ReflectionHelpers;

/**
 * What every adapter of a vendor that guards over the heat by itself has to do with its events, asked through the callback that the vendor of the test got. The words are those of the
 * finished app of the model. Needs {@code AndroidCalls.Power} among the shadows of the test.
 */
final class HeatQuestions {
    interface World {
        /** The vendor calls the callback that it got. */
        void says(int type, String text);

        void go(long ms);
    }

    private HeatQuestions() {}

    /** A process that has heard of no heat yet. Before the adapter installs what listens to it. */
    static void newProcess(Application app) {
        AppProcess.quit("lumen-heat");
        app.createDeviceProtectedStorageContext().getSharedPreferences("heat_end", Context.MODE_PRIVATE).edit().clear().commit();
        ReflectionHelpers.setStaticField(HeatEnd.class, "sEnd", null);
        ReflectionHelpers.setStaticField(SleepRule.class, "sEnd", null);
        ReflectionHelpers.setStaticField(HeatEvents.class, "sCallback", "nobody has asked");
        ReflectionHelpers.<Map<?, ?>>getStaticField(HeatEvents.class, "CAME").clear();
        // a projector whose power module has not started: Android is asked directly
        ReflectionHelpers.setStaticField(PowerActions.class, "sPath", null);
        AndroidCalls.reset();
    }

    static void wordsOf(String model) { HeatEvents.load(() -> Files.newInputStream(Model.of(model).asset(HeatEvents.ASSET))); }

    private static List<String> off() { return AndroidCalls.calls().stream().filter(c -> c.contains("shutdown")).collect(Collectors.toList()); }

    /** Each word of the stock, repeated as the vendor does it, after its seconds. */
    static void everyWordEndsInItsTime(Application app, String model, World w) {
        Object[][] words = {{4, "HightPowernDown", 15}, {4, "TempException", 30}, {4, "fan_status_err", 15}, {0, "1", 15}};
        for (Object[] c : words) {
            newProcess(app);
            HeatEvents.install(app);
            wordsOf(model);
            for (int ms = 0; ms < (int) c[2] * 1000 - 500; ms += 500) {
                w.says((int) c[0], (String) c[1]);
                w.go(500);
            }
            assertWithMessage(c[1] + " too early").that(off()).isEmpty();
            w.go(600);
            assertWithMessage((String) c[1]).that(off()).hasSize(1);
            assertThat(HeatEvents.describe()).contains("Event " + c[0] + " \"" + c[1] + "\", " + ((int) c[2] * 2 - 1) + " times");
        }
    }

    /** What the vendor says beside them, and what it might say one day. */
    static void noOtherEventEndsAnything(Application app, String model, World w) {
        newProcess(app);
        HeatEvents.install(app);
        wordsOf(model);
        Object[][] others = {{2, "1"}, {2, "58"}, {3, "HightAlarm"}, {4, "envTempAbnormal"}, {5, "{\"fan\":1}"}, {6, "1"}, {7, "1"}, {7, "0"}, {0, "0"}, {0, ""}, {4, "HighPowerDown"}, {4, "hightpowerndown"},
                {99, "1"}};
        for (Object[] o : others) w.says((int) o[0], (String) o[1]);
        w.go(60_000);
        assertThat(off()).isEmpty();
        assertThat(HeatEvents.describe()).contains("Event 4 \"hightpowerndown\", 3 times");
    }
}
