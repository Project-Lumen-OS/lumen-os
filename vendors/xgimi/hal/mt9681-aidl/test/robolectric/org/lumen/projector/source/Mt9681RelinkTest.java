// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import org.junit.After;
import org.junit.Test;
import org.lumen.hdmi.HdmiRelink;
import org.lumen.hdmi.RelinkSession;
import org.lumen.projector.AppStep;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.Mt9681Unit;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.hal.VendorEvents;
import org.lumen.testkit.AppProcess;
import org.robolectric.annotation.Config;

import java.util.function.Consumer;

/** The HDMI mode of the inputs of every MT9681 projector. */
@Config(qualifiers = "w1920dp-h1080dp-mdpi", instrumentedPackages = RelinkSession.OWN_CLASSES)
public final class Mt9681RelinkTest extends Mt9681Evening {
    private static final AppProcess RELINK = new AppProcess(HdmiRelink.class, HalThread.class);

    private RelinkSession relink;

    private void everywhere(Consumer<RelinkSession> evening) {
        for (String model : MODELS) {
            on(model);
            relink = new RelinkSession(app, new RelinkSession.World() {
                @Override public void starts() {
                    Mt9681Unit.newProcess();
                    Mt9681InputWindow.install(app);
                    AppStep.run(app, "HdmiRelink");
                    VendorEvents.install();
                }

                @Override public void pass(long ms) {
                    AppProcess.settle();
                    Mt9681Evening.pass(ms);
                    AppProcess.settle();
                }

                @Override public void answers(int source, int edid) {
                    input(source);
                    FakeVendor.answers("getEdidVersion", edid);
                }

                @Override public void signal(int status) { FakeVendor.answers("getSignalStatus", status); }
            }, RELINK);
            FakeVendor.effect = call -> {
                String[] w = call.split("[ ,]");
                if (w[0].equals("switchInputSource")) FakeVendor.answers(w[0], relink.switched(Integer.parseInt(w[1])) ? 1 : 0);
                else if (w[0].equals("setEdidVersion")) relink.edid(Integer.parseInt(w[1]));
            };
            evening.accept(relink);
            relink.stop();
        }
    }

    @After public void gone() { relink.stop(); }

    @Test public void aRelinkGivesTheVersionBack() { everywhere(RelinkSession::aRelinkGivesTheVersionBack); }

    @Test public void anInputThatIsLeftMeanwhileGetsItBefore() { everywhere(RelinkSession::anInputThatIsLeftMeanwhileGetsItBefore); }

    @Test public void aRestartInBetweenLeavesItOwedToThatInput() { everywhere(RelinkSession::aRestartInBetweenLeavesItOwedToThatInput); }

    @Test public void aRestartThatAndroidTellsGetsItBefore() { everywhere(RelinkSession::aRestartThatAndroidTellsGetsItBefore); }

    @Test public void whatTheVendorDidNotTakeIsTriedAgainOnScreen() { everywhere(RelinkSession::whatTheVendorDidNotTakeIsTriedAgainOnScreen); }

    @Test public void theHdmiAppHearsThatNothingComes() { everywhere(RelinkSession::theHdmiAppHearsThatNothingComes); }

    @Test public void theReceiverIsAskedOnceWhenNothingComes() { everywhere(RelinkSession::theReceiverIsAskedOnceWhenNothingComes); }

    @Test public void theReceiverIsAskedAgainAfterAPlugAndAfterAnotherMode() { everywhere(RelinkSession::theReceiverIsAskedAgainAfterAPlugAndAfterAnotherMode); }

    @Test public void inDoubtThereIsAPicture() { everywhere(RelinkSession::inDoubtThereIsAPicture); }

    @Test public void theStatusOfAnotherSourceSaysNothing() { everywhere(RelinkSession::theStatusOfAnotherSourceSaysNothing); }

    @Test public void aChangeOfTheModeIsNoLostSignal() { everywhere(RelinkSession::aChangeOfTheModeIsNoLostSignal); }

    @Test public void whatAnOlderBuildOwesGoesToTheInputThatMissesIt() { everywhere(RelinkSession::whatAnOlderBuildOwesGoesToTheInputThatMissesIt); }
}
