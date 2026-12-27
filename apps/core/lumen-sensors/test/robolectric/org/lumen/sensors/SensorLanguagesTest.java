// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sensors;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.signal.PanelMode;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

/** The sensor card and the full sheet in every language: each label has its text and can be read beside its value. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class SensorLanguagesTest {
    private static final File RES = new File(System.getProperty("sensors.res"));

    private final Application app = RuntimeEnvironment.getApplication();

    private static SensorValues everything() {
        SensorValues v = new SensorValues();
        v.tempSystem = 41;
        v.tempLight = 52;
        v.tempDmd = 47;
        v.tempSoc = 63;
        v.tofMm = 2350;
        v.accel = new int[] {-12, 998, -103};
        v.gyro = new int[] {-120, 35, 7};
        v.cpuPercent = 100;
        v.ramPercent = 78;
        return v;
    }

    @Test
    public void nothingIsCutAndNoRowNeedsMoreThanTwoLines() throws Exception {
        Legible.inter(new File(System.getProperty("inter")));
        app.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;          // as its manifest says
        List<String> faults = new ArrayList<>(), languages = AppTexts.languages(RES, "lumen_sensors_strings.xml");
        assertThat(languages).hasSize(18);
        for (String language : languages) {
            RuntimeEnvironment.setQualifiers((language.isEmpty() ? "en" : language) + "-w1920dp-h1080dp-mdpi");
            NamedResources.use(R.class);
            NamedResources.texts(AppTexts.shown(language, new File(System.getProperty("shared.res")), new File(System.getProperty("signal.res")), RES));
            for (SensorValues v : new SensorValues[] {everything(), new SensorValues()}) {
                SensorSheet s = new SensorSheet(v, EnumSet.allOf(SensorItem.class), SensorPanel.words(app));
                for (SensorSheet.Row r : s.rows) if (r.label().equals(r.key())) faults.add(language + ": no text for " + r.key());
                for (PanelMode mode : new PanelMode[] {PanelMode.COMPACT, PanelMode.DETAIL}) {
                    SensorWindow w = new SensorWindow(app, () -> {}, () -> {});
                    w.show(mode, s, false);
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
                    ViewGroup root = ReflectionHelpers.getField(ReflectionHelpers.getField(w, "w"), "root");
                    for (String f : Legible.faults(root)) faults.add(language + " " + mode + ": " + f);
                    for (TextView t : Legible.texts(root)) if (t.getLineCount() > 2) faults.add(language + " " + mode + ": \"" + t.getText() + "\" takes " + t.getLineCount() + " lines");
                    w.hide();
                }
            }
        }
        assertWithMessage(String.join("\n", faults)).that(faults).isEmpty();
    }
}
