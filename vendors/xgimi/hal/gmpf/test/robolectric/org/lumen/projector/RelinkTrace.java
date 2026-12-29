// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.hdmi.HdmiRelink;
import org.lumen.hdmi.RelinkSession;
import org.lumen.hdmi.TvEvents;
import org.lumen.menu.Model;
import org.lumen.projector.GmpfFamily.Get;
import org.lumen.projector.source.GmpfInputWindow;
import org.lumen.testkit.AppProcess;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** {@link RelinkSession} on the real clients of a gmpf family. */
public abstract class RelinkTrace extends MenuSession {
    private static final AppProcess RELINK = new AppProcess(HdmiRelink.class);

    private final String model, edid, input;
    private RelinkSession relink;

    /** {@code edid} and {@code input}: the vendor's setEdidVersion and switchInputSource. */
    RelinkTrace(GmpfFamily family, String model, String edid, String input) {
        super(family);
        this.model = model;
        this.edid = edid;
        this.input = input;
    }

    @Before public final void session() throws Exception {
        relink = new RelinkSession(app, new RelinkSession.World() {
            @Override public void starts() {
                family.boot(RelinkTrace.this);
                GmpfInputWindow.install(app, ReflectionHelpers.callStaticMethod(GmpfModules.class, "ports", ClassParameter.from(Context.class, app)));
                AppStep.run(app, "HdmiRelink");
                hal.runLateConnectHooks();
            }

            @Override public void pass(long ms) { run(ms); }

            @Override public void answers(int source, int version) {
                answer(Get.SOURCE, source);
                answer(Get.EDID, version);
            }

            @Override public void signal(int status) { answer(Get.SIGNAL, status); }
        }, RELINK);
        family.tables(Model.of(model));
        Vendor.effect = call -> {
            if (call.startsWith(edid + "(")) relink.edid(GmpfFamily.argument(call, 0));
            else if (call.startsWith(input + "(")) Vendor.ANSWERS.put(input, relink.switched(GmpfFamily.argument(call, 0)) ? 1 : 0);
        };
    }

    @After public final void gone() {
        relink.stop();
        ReflectionHelpers.<List<?>>getStaticField(TvEvents.class, "SINKS").clear();
    }

    @Test public final void aRelinkGivesTheVersionBack() { relink.aRelinkGivesTheVersionBack(); }

    @Test public final void anInputThatIsLeftMeanwhileGetsItBefore() { relink.anInputThatIsLeftMeanwhileGetsItBefore(); }

    @Test public final void aRestartInBetweenLeavesItOwedToThatInput() { relink.aRestartInBetweenLeavesItOwedToThatInput(); }

    @Test public final void aRestartThatAndroidTellsGetsItBefore() { relink.aRestartThatAndroidTellsGetsItBefore(); }

    @Test public final void whatTheVendorDidNotTakeIsTriedAgainOnScreen() { relink.whatTheVendorDidNotTakeIsTriedAgainOnScreen(); }

    @Test public final void theHdmiAppHearsThatNothingComes() { relink.theHdmiAppHearsThatNothingComes(); }

    @Test public final void theReceiverIsAskedOnceWhenNothingComes() { relink.theReceiverIsAskedOnceWhenNothingComes(); }

    @Test public final void theReceiverIsAskedAgainAfterAPlugAndAfterAnotherMode() { relink.theReceiverIsAskedAgainAfterAPlugAndAfterAnotherMode(); }

    @Test public final void inDoubtThereIsAPicture() { relink.inDoubtThereIsAPicture(); }

    @Test public final void theStatusOfAnotherSourceSaysNothing() { relink.theStatusOfAnotherSourceSaysNothing(); }

    @Test public final void aChangeOfTheModeIsNoLostSignal() { relink.aChangeOfTheModeIsNoLostSignal(); }

    @Test public final void whatAnOlderBuildOwesGoesToTheInputThatMissesIt() { relink.whatAnOlderBuildOwesGoesToTheInputThatMissesIt(); }
}
