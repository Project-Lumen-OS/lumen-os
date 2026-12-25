// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmireport.android;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import java.io.File;
import java.util.function.BooleanSupplier;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.privacy.NoContact;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.FakeCore;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.R;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The screen of the HDMI report on the projector: everything that goes is on it before the press, and nothing goes with No contact. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {NamedResources.class, NoVirtualDevices.class})
public final class ReportScreenTest {
    private static final String EDID = "00ffffffffffff00" + "5a".repeat(120), OFF = "Off: No contact with Lumen servers is on. Turn it off in the settings to send.";

    @Before public void aProjectorWithCore() throws Exception {
        NamedResources.use(R.class);
        NamedResources.texts(AppTexts.of(new File(System.getProperty("report.res")), "lumen_hdmi_report_strings.xml", ""));
        assertThat(NoContact.set(RuntimeEnvironment.getApplication(), false)).isTrue();
        FakeCore.install();
        Bundle info = new Bundle();
        info.putString("model", "G0111");
        info.putString("lumen", "x50-1.0.10");
        FakeCore.answers("info", info);
        Bundle edid = new Bundle();
        edid.putStringArray("names", new String[] {"edid20_1.bin"});
        edid.putIntArray("ports", new int[] {1});
        edid.putIntArray("sizes", new int[] {128});
        edid.putStringArray("data", new String[] {EDID});
        FakeCore.answers("edid.read", edid);
    }

    private static void until(BooleanSupplier done) throws InterruptedException {
        for (int i = 0; i < 6_000 && !done.getAsBoolean(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertThat(done.getAsBoolean()).isTrue();
    }

    private static String texts(View v) {
        if (v instanceof TextView) return ((TextView) v).getText() + "\n";
        StringBuilder all = new StringBuilder();
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) all.append(texts(((ViewGroup) v).getChildAt(i)));
        return all.toString();
    }

    private static Button send(View v) {
        if (v instanceof Button) return (Button) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) if (send(((ViewGroup) v).getChildAt(i)) != null) return send(((ViewGroup) v).getChildAt(i));
        return null;
    }

    @Test public void everyValueIsThereBeforeThePress() throws Exception {
        View page = Robolectric.setupActivity(ReportScreen.class).findViewById(android.R.id.content);
        until(() -> send(page).isEnabled());
        String shown = texts(page);
        assertThat(shown).contains("Model: g0111");
        assertThat(shown).contains("Lumen OS version: x50-1.0.10");
        assertThat(shown).contains("EDID of HDMI 1 (edid20_1.bin, 128 bytes)");
        assertThat(shown.replace(" ", "").replace("\n", "")).contains(EDID);
        assertThat(shown).contains("Never sent: the serial number, network addresses, accounts, other logs.");
    }

    @Test public void withNoContactCoreIsNotAskedAndSendIsOff() throws Exception {
        NoContact.set(RuntimeEnvironment.getApplication(), true);
        View page = Robolectric.setupActivity(ReportScreen.class).findViewById(android.R.id.content);
        until(() -> texts(page).contains(OFF));
        assertThat(send(page).isEnabled()).isFalse();
        assertThat(FakeCore.asked()).isEmpty();
    }

    @Test public void noContactThatComesBeforeThePressStopsTheSend() throws Exception {
        View page = Robolectric.setupActivity(ReportScreen.class).findViewById(android.R.id.content);
        until(() -> send(page).isEnabled());
        NoContact.set(RuntimeEnvironment.getApplication(), true);
        send(page).performClick();
        until(() -> texts(page).contains(OFF));
        assertThat(send(page).isEnabled()).isFalse();
    }
}
