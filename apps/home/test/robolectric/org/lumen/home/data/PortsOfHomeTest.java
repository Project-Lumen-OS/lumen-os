// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;

import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.home.R;
import org.lumen.testkit.FakePorts;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The HDMI ports on the chips of Lumen Home, over the one HDMI app that the menu asks too (SourcePageTest of lumen-menu has the same list). */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = NamedResources.class)
public final class PortsOfHomeTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Before public void aProjector() {
        NamedResources.use(R.class);
        FakePorts.install(app);
    }

    /** The cards of the inputs, read on a worker. */
    private List<Card> cards(Map<String, String> names) throws Exception {
        List<?>[] out = new List<?>[1];
        Thread t = new Thread(() -> out[0] = InputSource.inputs(app, names));
        t.start();
        t.join();
        @SuppressWarnings("unchecked") List<Card> cards = (List<Card>) out[0];
        return cards;
    }

    @Test public void theChipsSayWhatTheHdmiAppSays() throws Exception {
        List<Card> cards = cards(Map.of());
        assertThat(cards).hasSize(FakePorts.SAID.length);
        for (int i = 0; i < FakePorts.SAID.length; i++) {
            String[] said = FakePorts.SAID[i];
            Card k = cards.get(i);
            String state = HdmiPorts.words(app, k.state);
            PortChip.lines(k, s -> HdmiPorts.words(app, s));
            assertWithMessage(said[1]).that(k.title).isEqualTo(said[1]);
            assertWithMessage(said[1]).that(state).isEqualTo(said[3]);
            assertWithMessage(said[1]).that(k.meta).isEqualTo(said[2].isEmpty() ? said[3] : said[2]);
            assertWithMessage(said[1]).that(k.showing).isEqualTo(!said[4].isEmpty());
        }
    }

    @Test public void theNameOfTheUserComesFirst() throws Exception {
        Card k = cards(Map.of("org.lumen.tvinput/.HdmiInputService/HW2", "Living room")).get(1);
        PortChip.lines(k, s -> HdmiPorts.words(app, s));
        assertThat(k.title).isEqualTo("HDMI 2");
        assertThat(k.meta).isEqualTo("Living room");
    }
}
