// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.ContentResolver;
import android.content.ContextWrapper;
import android.os.SystemProperties;
import android.provider.Settings;

import java.lang.reflect.Proxy;
import java.util.List;

import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Model;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.HalThread;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** The eye protection of an MT9681 projector from its row: only after a question, with the stock's calls, and the installer hears of it. */
public final class EyeRowTest extends Mt9681Evening {
    private static final FeatureId EYE = FeatureId.EYE;
    /** What the stock keeps for its own services, and what the installer reads. */
    private static final String STOCK = "persist.sys.humandetect.enable", INSTALLER = "sys.lumen.eye";
    private static final int FOLLOW = 0, FULL = 1;

    private static void watches(boolean on, int mode) {
        FakeVendor.answers("getHumanDetectOnOff", on ? 1 : 0);
        FakeVendor.answers("getHumanDetectMode", mode);
    }

    private void asks(String value, String title, String stays) {
        Result r = choose(EYE, value);
        assertThat(r.kind).isEqualTo(ResultKind.ASK);
        assertThat(r.confirm.title).isEqualTo(title);
        assertThat(r.after.get(EYE)).isEqualTo(stays);
        assertThat(sent()).isEmpty();
    }

    @Test public void offAndOnAskFirst() {
        on("g0111");
        watches(true, FOLLOW);
        asks("off", "eye_off_title", "follow");
        assertThat(SystemProperties.get(INSTALLER)).isEqualTo("1");
        done("", yes(EYE, "off"), "setHumanDetectOnOff 0");
        assertThat(SystemProperties.get(STOCK)).isEqualTo("false");
        assertThat(SystemProperties.get(INSTALLER)).isEqualTo("0");
        done("off already, so no question", choose(EYE, "off"), "setHumanDetectOnOff 0");
        asks("follow", "eye_on_title", "off");
        assertThat(SystemProperties.get(INSTALLER)).isEqualTo("0");
        done("", yes(EYE, "follow"), "setHumanDetectOnOff 1", "setHumanDetectMode 0");
        assertThat(SystemProperties.get(STOCK)).isEqualTo("true");
        assertThat(SystemProperties.get(INSTALLER)).isEqualTo("1");
    }

    @Test public void aModeWhileItIsOnIsNoQuestion() {
        on("h0062");
        watches(true, FOLLOW);
        Result r = choose(EYE, "rest");
        assertThat(r.after.get(EYE)).isEqualTo("rest");
        done("", r, "setHumanDetectMode 1");
        watches(false, FOLLOW);
        done("from off", yes(EYE, "rest"), "setHumanDetectOnOff 1", "setHumanDetectMode 1");
        failed("on is no word of this model", choose(EYE, "on"));
    }

    @Test public void aSwitchThatCannotBeReadIsAskedFor() {
        on("g0111");
        FakeVendor.loses("getHumanDetectOnOff", true);
        assertThat(choose(EYE, "off").kind).isEqualTo(ResultKind.ASK);
        assertThat(choose(EYE, "follow").kind).isEqualTo(ResultKind.ASK);
        assertThat(sent()).isEmpty();
    }

    /**
     * The switch is the vendor's and stays with the projector, the property of the stock lies in the data of each system. Switched on again in
     * the stock, Lumen would go on saying off.
     */
    @Test public void afterTheBootThePropertySaysWhatTheVendorSays() throws Exception {
        on("g0111");
        for (Object[] boot : new Object[][] {{true, "false", "true"}, {true, "", "true"}, {false, "true", "false"}, {true, "true", "true"}}) {
            watches((boolean) boot[0], FOLLOW);
            ShadowSystemProperties.override(STOCK, (String) boot[1]);
            theAppStarts();
            assertThat(SystemProperties.get(STOCK)).isEqualTo(boot[2]);
            assertThat(SystemProperties.get(INSTALLER)).isEqualTo((boolean) boot[0] ? "1" : "0");
            assertWithMessage("it only reads the switch").that(sent()).isEmpty();
        }
    }

    private void theAppStarts() throws InterruptedException {
        ReflectionHelpers.setStaticField(EyeSwitch.class, "sFollowed", false);
        ReflectionHelpers.setStaticField(EyeSwitch.class, "sFirst", null);
        EyeSwitch.follow(app, "start");
        for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().equals("lumen-eye-sync")) t.join(20_000);
    }

    private void setup(boolean over) { Settings.Secure.putInt(app.getContentResolver(), Settings.Secure.USER_SETUP_COMPLETE, over ? 1 : 0); }

    /** What somebody has switched off in another system is no answer to Lumen: at its own first start it switches the protection on, once. */
    @Test public void theFirstStartOfLumenSwitchesItOnOnce() throws Exception {
        on("g0111");
        watches(false, FOLLOW);
        setup(false);
        theAppStarts();
        assertThat(sent()).containsExactly("setHumanDetectOnOff 1");
        assertThat(SystemProperties.get(STOCK)).isEqualTo("true");
        assertThat(SystemProperties.get(INSTALLER)).isEqualTo("1");
        watches(false, FOLLOW);
        theAppStarts();
        assertWithMessage("the user has switched it off since, still in the setup").that(sent()).isEmpty();
        assertThat(SystemProperties.get(STOCK)).isEqualTo("false");
    }

    @Test public void aLumenThatIsOnlyUpdatedLeavesItOff() throws Exception {
        on("g0111");
        watches(false, FOLLOW);
        setup(true);
        theAppStarts();
        setup(false);
        theAppStarts();
        assertThat(sent()).isEmpty();
        assertThat(SystemProperties.get(INSTALLER)).isEqualTo("0");
    }

    /** A setup that cannot be read is not the first start: nothing is switched, and the next start asks again. */
    @Test public void aSetupThatCannotBeReadChangesNothing() throws Exception {
        on("g0111");
        watches(false, FOLLOW);
        setup(false);
        ReflectionHelpers.setStaticField(EyeSwitch.class, "sFollowed", false);
        ReflectionHelpers.setStaticField(EyeSwitch.class, "sFirst", null);
        EyeSwitch.follow(new ContextWrapper(app) {
            @Override public ContentResolver getContentResolver() { throw new SecurityException("no settings"); }
        }, "start");
        for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().equals("lumen-eye-sync")) t.join(20_000);
        assertThat(sent()).isEmpty();
        theAppStarts();
        assertThat(sent()).containsExactly("setHumanDetectOnOff 1");
    }

    @Test public void aProtectionThatIsOnIsLeftAsItIs() throws Exception {
        on("g0111");
        watches(true, FULL);
        setup(false);
        theAppStarts();
        assertThat(sent()).isEmpty();
    }

    @Test public void aVendorThatDoesNotTakeItIsAskedAgainAtTheNextStart() throws Exception {
        on("g0111");
        watches(false, FOLLOW);
        setup(false);
        FakeVendor.stubborn("setHumanDetectOnOff", true);
        theAppStarts();
        assertThat(SystemProperties.get(INSTALLER)).isEqualTo("0");
        FakeVendor.stubborn("setHumanDetectOnOff", false);
        sent();
        theAppStarts();
        assertThat(sent()).containsExactly("setHumanDetectOnOff 1");
        assertThat(SystemProperties.get(INSTALLER)).isEqualTo("1");
    }

    /** The detector of these models follows nobody: with a mode the vendor would turn the picture off with a card of its own. */
    @Test public void aProjectorWithoutModesHasASwitch() {
        int seen = 0;
        for (String m : MODELS) {
            if (!Model.of(m).menu.options(EYE).equals(List.of("off", "on"))) continue;
            on(m);
            watches(true, FULL);
            read();
            assertWithMessage(m).that(sentOf("getHumanDetectMode")).isEmpty();
            assertWithMessage(m).that(shows(EYE)).isEqualTo("on");
            for (String mode : new String[] {"follow", "rest"}) failed(m + mode, yes(EYE, mode));
            watches(false, FOLLOW);
            done(m, yes(EYE, "on"), "setHumanDetectOnOff 1");
            seen++;
        }
        assertThat(seen).isAtLeast(8);
    }

    /** The installer may be no reader of this projector: its copy never stands in the way of the switch. */
    @Test public void theEyeProtectionIsNotLostOverACopy() {
        EyeHal vendor = (EyeHal) Proxy.newProxyInstance(EyeHal.class.getClassLoader(), new Class<?>[] {EyeHal.class}, (p, m, a) -> m.getName().equals("eyeSwitch"));
        try {
            assertThat(EyeSequences.eyeSwitch(vendor, (key, value) -> { throw new IllegalStateException("denied"); })).isTrue();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    // ------------------------------------------------------------------ the start of a system beside the stock
    /** Each system has a /data of its own: the property of the stock follows its vendor, and never the other way round. */
    @Test public void atTheStartThePropertyFollowsTheVendor() {
        on("g0111");
        Object[][] boots = {{true, "false", "true"}, {true, "", "true"}, {true, "true", null}, {true, " true ", null}, {false, "true", "false"}, {false, "false", null}};
        for (Object[] b : boots) {
            watches((boolean) b[0], FOLLOW);
            ShadowSystemProperties.override(STOCK, (String) b[1]);
            FakeVendor.asked();
            HalThread.post("eye", g -> EyeSequences.eyePropFollow(g.eye, SystemProperties::set, (String) b[1]));
            settle();
            assertWithMessage(b[0] + " over " + b[1]).that(FakeVendor.asked()).containsExactly("getHumanDetectOnOff");
            assertWithMessage(b[0] + " over " + b[1]).that(SystemProperties.get(STOCK)).isEqualTo(b[2] == null ? b[1] : b[2]);
            assertThat(SystemProperties.get(INSTALLER)).isEqualTo((boolean) b[0] ? "1" : "0");
        }
    }
}
