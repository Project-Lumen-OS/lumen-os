// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.model.ModelMenu;

/** The page of the serial port of an MT9681 projector, and what the port hears when somebody changes a value in the menu. */
public final class SerialPageTest extends Mt9681Evening {
    private static final Map<FeatureId, String> FLAGS = Map.of(FeatureId.SERIAL_ACK_GROUP, "ConsoleGroupAckEnable", FeatureId.SERIAL_ACK_ALL, "ConsoleAllAckEnable",
            FeatureId.SERIAL_MASTER, "ConsoleSeriesHost");

    /** "B,4" as the vendor gets it: the length of the letter, the letter, the number. */
    private static String id(char group, int number) { return "setConsoleID 1," + (int) group + "," + number; }

    private static List<String> reported() { return sentOf("setConsoleCmd"); }

    @Test public void theSwitchTheIdAndTheAnswers() {
        everyModelWith(FeatureId.SERIAL_SWITCH, m -> {
            FakeVendor.answers("getConsoleID", "C,7");
            MenuState now = read();
            assertWithMessage(m).that(now.get(FeatureId.SERIAL_SWITCH)).isEqualTo("off");
            assertWithMessage(m).that(now.get(FeatureId.SERIAL_ID_GROUP)).isEqualTo("c");
            assertWithMessage(m).that(now.get(FeatureId.SERIAL_ID_NUMBER)).isEqualTo("7");
            done(m, choose(FeatureId.SERIAL_SWITCH, "on"), "setConsoleEnable 1");
            FLAGS.forEach((f, call) -> {
                Result r = choose(f, "on");
                assertWithMessage(m + f).that(r.after.on(f)).isTrue();
                done(m + f, r, "set" + call + " 1");
            });
            assertWithMessage(m + ": the page itself is no news for the port").that(reported()).isEmpty();
        });
    }

    @Test public void aGroupKeepsTheNumberAndANumberTheGroup() {
        on("g0111");
        FakeVendor.answers("getConsoleID", "C,7");
        choose(FeatureId.SERIAL_ID_GROUP, "z");
        assertThat(sent()).containsExactly(id('Z', 7));
        choose(FeatureId.SERIAL_ID_NUMBER, "20");
        assertThat(sent()).containsExactly(id('Z', 20));
        for (String bad : new String[] {"21", "-1", "x"}) failed(bad, choose(FeatureId.SERIAL_ID_NUMBER, bad));
        for (String bad : new String[] {"aa", "1", ""}) failed(bad, choose(FeatureId.SERIAL_ID_GROUP, bad));
        for (String odd : new String[] {"", "A", "A,x", "A,21"}) {
            FakeVendor.answers("getConsoleID", odd);
            assertWithMessage(odd).that(shows(FeatureId.SERIAL_ID_GROUP)).isNull();
        }
    }

    /** Whoever controls the room by the port sees what the remote did. */
    @Test public void aChangeInTheMenuIsReportedToThePort() {
        everyModelWith(FeatureId.SERIAL_SWITCH, m -> {
            input(HDMI_2);
            choose(FeatureId.LAMP, "6");
            choose(FeatureId.SOUND_MODE, "music");
            assertWithMessage(m).that(reported()).containsExactly("setConsoleCmd 5,6", "setConsoleCmd 4,2").inOrder();
            ModelMenu table = ModelMenu.of(code(m));
            choose(FeatureId.PICTURE_MODE, table.pictureTokens().get(0));
            assertWithMessage(m).that(reported()).containsExactly("setConsoleCmd 3," + table.pictureId(table.pictureTokens().get(0)));
            FakeVendor.stubborn("setDlpLumensLevel", true);
            choose(FeatureId.LAMP, "3");
            assertWithMessage(m + ": nothing changed").that(reported()).isEmpty();
        });
    }

    @Test public void aProjectorWithoutThePortHearsNothingOfIt() {
        int seen = 0;
        for (String m : MODELS) {
            on(m);
            if (menu.implemented().contains(FeatureId.SERIAL_SWITCH)) continue;
            read();
            choose(FeatureId.LAMP, "6");
            choose(FeatureId.SOUND_MODE, "music");
            assertWithMessage(m).that(choose(FeatureId.SERIAL_SWITCH, "off").kind).isEqualTo(ResultKind.REFUSED);
            assertWithMessage(m).that(FakeVendor.asked().stream().filter(c -> c.contains("Console"))).isEmpty();
            seen++;
        }
        assertThat(seen).isAtLeast(8);
    }
}
