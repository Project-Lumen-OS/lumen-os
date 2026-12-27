// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Test;
import org.lumen.hdmi.HdmiApp;
import org.lumen.hdmi.SwitchBlank;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.audio.Mt9681AudioPath;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.testkit.AppProcess;
import org.lumen.xgimi.audio.MediaPath;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** A console on HDMI: what an MT9681 vendor gets when its picture comes on screen and goes again, in the order of the stock player. */
@Config(qualifiers = "w1920dp-h1080dp-mdpi")
public final class Mt9681InputTest extends Mt9681Evening {
    private static final int BLANK = 0, SHOWN = 1;

    private void projector(String model) {
        nothingIsShown();
        on(model);
        HdmiApp.install(app);
        area(1920, 1080);
        Mt9681InputWindow.install(app);
        shows();
    }

    @After public void nothingIsShown() {
        HdmiApp.forget();
        blanks(false);
    }

    /** The feature file of a model may ask for a dark screen around the switch. */
    private static void blanks(boolean on) {
        ReflectionHelpers.setStaticField(Mt9681SwitchBlank.class, "sRule", new SwitchBlank(on));
        ReflectionHelpers.setStaticField(Mt9681SwitchBlank.class, "sRead", true);
    }

    private static void area(int width, int height) {
        FakeVendor.answersStruct("getOutputTimingInfo", 6, 1920, 1080, 6, 1920, 1080, 60);
        FakeVendor.answersStruct("getDisplayArea", 0, 0, width, height);
    }

    /** What went to the vendor when these inputs came on screen. */
    private List<String> shows(int... ports) {
        FakeVendor.asked();
        HdmiApp.shows(app, ports);
        for (int i = 0; i < 5; i++) {
            AppProcess.settle();
            pass(100);
        }
        return sentOf("switchInputSource", "setScreenOnOffWithAction", "restoreWinByAspRatio");
    }

    @Test public void theVendorFollowsWhatIsOnScreen() {
        for (String m : MODELS) {
            projector(m);
            for (int port = 1; port <= 3; port++) assertWithMessage(m).that(shows(port)).containsExactly("switchInputSource " + port);
            assertWithMessage(m + ", the same again").that(shows(3)).isEmpty();
            assertWithMessage(m + ", back in Lumen Home").that(shows()).containsExactly("switchInputSource 0");
        }
    }

    /** A picture that was moved or made smaller stays so until the next player: that of an input starts with the full one. */
    @Test public void aPictureThatWasMovedIsWholeAgain() {
        projector("g0111");
        FakeVendor.answers("getAspectRatio", 5);
        area(1600, 900);
        assertThat(shows(1)).containsExactly("restoreWinByAspRatio 5", "switchInputSource 1").inOrder();
        assertWithMessage("from one input to the other").that(shows(2)).containsExactly("switchInputSource 2");
    }

    @Test public void theScreenIsDarkWhileTheInputChanges() {
        projector("g0111");
        blanks(true);
        assertThat(shows(2)).containsExactly("setScreenOnOffWithAction " + BLANK + "," + SwitchBlank.ACTION_SWITCH_SOURCE, "switchInputSource 2").inOrder();
        pass(SwitchBlank.NO_SIGNAL_ON_MS);
        assertThat(sentOf("setScreenOnOffWithAction")).containsExactly("setScreenOnOffWithAction " + SHOWN + "," + SwitchBlank.ACTION_SWITCH_SOURCE);
        shows(1);
        Mt9681SwitchBlank.onTvEvent(0, "status:3");
        settle();
        pass(SwitchBlank.SIGNAL_ON_MS);
        assertWithMessage("with the signal").that(sentOf("setScreenOnOffWithAction")).containsExactly("setScreenOnOffWithAction " + SHOWN + "," + SwitchBlank.ACTION_SWITCH_SOURCE);
    }

    /** The vendor's process starts again in between: nothing else lights the screen. */
    @Test public void aScreenThatDidNotComeBackIsAskedForAgain() {
        projector("g0111");
        blanks(true);
        shows(2);
        String on = "setScreenOnOffWithAction " + SHOWN + "," + SwitchBlank.ACTION_SWITCH_SOURCE;
        FakeVendor.loses("setScreenOnOffWithAction", true);
        pass(SwitchBlank.NO_SIGNAL_ON_MS + 1_000);
        FakeVendor.loses("setScreenOnOffWithAction", false);
        FakeVendor.asked();
        pass(5_000);
        assertThat(sentOf("setScreenOnOffWithAction")).containsExactly(on);
    }

    /** The app dies in the middle of a switch: the next one lights the screen, once, and an ordinary start sends nothing. */
    @Test public void aScreenThatADeadAppHasLeftDarkComesBack() {
        projector("g0111");
        blanks(true);
        shows(2);
        FakeVendor.asked();
        blanks(false);                                                  // the new process has not read the rule yet
        Mt9681SwitchBlank.onStart(app);
        settle();
        pass(1_000);
        assertThat(sentOf("setScreenOnOffWithAction")).contains("setScreenOnOffWithAction " + SHOWN + "," + SwitchBlank.ACTION_SWITCH_SOURCE);
        pass(SwitchBlank.NO_SIGNAL_ON_MS);
        FakeVendor.asked();
        Mt9681SwitchBlank.onStart(app);
        settle();
        pass(1_000);
        assertThat(sentOf("setScreenOnOffWithAction")).isEmpty();
    }

    /** The vendor switches its sound in two steps, and then says where it goes. */
    @Test public void theSoundGoesThroughTheSwitchToItsPath() {
        on("h0063");
        FakeVendor.answers("getAudioOutput", MediaPath.OPTICAL);
        List<Integer> read = new ArrayList<>();
        ReflectionHelpers.<Mt9681AudioPath>getStaticField(Mt9681AudioPath.class, "VENDOR").post("path", out -> {
            out.select(MediaPath.SWITCHING);
            out.select(MediaPath.OPTICAL);
            read.add(out.read());
        }, null);
        settle();
        assertThat(FakeVendor.asked()).containsExactly("setAudioOutput 100", "setAudioOutput 1", "getAudioOutput").inOrder();
        assertThat(read).containsExactly(MediaPath.OPTICAL);
    }
}
