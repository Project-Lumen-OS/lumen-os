// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.lumen.signal.ReceiverLooks;
import org.lumen.testkit.AppProcess;
import org.robolectric.util.ReflectionHelpers;

/**
 * The EDID of the HDMI inputs of one projector, over the real calls of its family: a source reads it again, and whatever comes
 * in between, each input keeps the HDMI mode that its user has chosen. The vendor stores it for good and for the original
 * system too, and with Compatible (HDMI 1.4) a source sends no HDR10. And what the HDMI app hears of a source that sends nothing.
 */
public final class RelinkSession {
    /** The name of no package, for {@code @Config(instrumentedPackages)}: no other test shares the static fields of the app with these. */
    public static final String OWN_CLASSES = "classes.of.the.relink";

    private static final int APPS = InputWindow.MEDIA, HDMI_1 = 1, HDMI_2 = 2, COMPATIBLE = 0, ENHANCED = 1;
    /** Within the time that the other version stays. */
    private static final long SOON = 1_000;
    /** getSignalStatus. */
    private static final int NONE = 1, UNSTABLE = 2;

    /** One projector and its app. */
    public interface World {
        /** The app starts: its input window, and its relink as the app itself starts it. */
        void starts();

        void pass(long ms);

        /** From now on the vendor answers {@code source} for the input on its window, and {@code edid} for the EDID version. */
        void answers(int source, int edid);

        /** From now on the vendor answers {@code status} for the signal of the input on its window. */
        void signal(int status);
    }

    private final Application app;
    private final World world;
    private final AppProcess process;
    /** The vendor's EDID version for each source. It has one for the apps as well, which stands for no input. */
    private final Map<Integer, Integer> stored = new HashMap<>();
    private final List<String> order = new ArrayList<>();
    private int source = APPS;
    /** The vendor takes no other source. */
    private boolean refuses;
    /** What the receiver was asked for the problem report, through the signal panel of the app. */
    private ReceiverLooks receiver;

    /** {@code process}: the static fields of {@link HdmiRelink}, seen before its first start. */
    public RelinkSession(Application app, World world, AppProcess process) {
        this.app = app;
        this.world = world;
        this.process = process;
    }

    /** The vendor gets switchInputSource. False when it does not take it. */
    public boolean switched(int to) {
        if (!refuses) source = to;
        order.add("source " + to + (refuses ? " refused" : ""));
        world.answers(source, stored.get(source));
        return !refuses;
    }

    /** The vendor gets setEdidVersion. */
    public void edid(int version) {
        stored.put(source, version);
        order.add("source " + source + " has EDID " + version);
        world.answers(source, version);
    }

    private void evening() {
        app.getSharedPreferences("hdmi_relink", Application.MODE_PRIVATE).edit().clear().commit();
        for (int s : new int[] {APPS, HDMI_1, HDMI_2}) stored.put(s, ENHANCED);
        starts();
    }

    private void starts() {
        stop();
        source = APPS;
        world.answers(source, stored.get(source));
        HdmiApp.install(app);
        receiver = new ReceiverLooks(app);
        world.starts();
        shows();
        order.clear();
    }

    /** Nothing is left of this process. */
    public void stop() {
        ReflectionHelpers.<List<?>>getField(InputWindow.get(), "listeners").clear();
        HdmiApp.forget();
        ReceiverLooks.gone();
        process.end();
    }

    private void shows(int... ports) {
        HdmiApp.shows(app, ports);
        InputWindow.get().onShown(ports);
        world.pass(500);
    }

    /** The source of HDMI 1 has to read the EDID again. */
    private void flip() {
        assertWithMessage("HDMI 1 is on screen").that(HdmiRelink.reloadShown(HDMI_1, "test")).isTrue();
        world.pass(100);
        assertWithMessage("the other version, for a moment").that(stored.get(HDMI_1)).isEqualTo(COMPATIBLE);
    }

    private void everyInputHasItsVersion() {
        assertWithMessage("" + order).that(stored).containsExactly(APPS, ENHANCED, HDMI_1, ENHANCED, HDMI_2, ENHANCED);
    }

    public void aRelinkGivesTheVersionBack() {
        evening();
        shows(HDMI_1);
        order.clear();
        flip();
        world.pass(SOON);
        assertWithMessage("not too early for the source").that(stored.get(HDMI_1)).isEqualTo(COMPATIBLE);
        world.pass(10_000);
        assertWithMessage("once").that(order).containsExactly("source 1 has EDID 0", "source 1 has EDID 1").inOrder();
        everyInputHasItsVersion();
    }

    public void anInputThatIsLeftMeanwhileGetsItBefore() {
        for (int[] next : new int[][] {{}, {HDMI_2}}) {
            evening();
            shows(HDMI_1);
            order.clear();
            flip();
            shows(next);
            world.pass(10_000);
            assertWithMessage("before the switch").that(order)
                    .containsExactly("source 1 has EDID 0", "source 1 has EDID 1", "source " + (next.length == 0 ? APPS : HDMI_2)).inOrder();
            everyInputHasItsVersion();
        }
    }

    public void aRestartInBetweenLeavesItOwedToThatInput() {
        evening();
        shows(HDMI_1);
        flip();
        starts();
        world.pass(10_000);
        shows(HDMI_2);
        world.pass(10_000);
        shows();
        assertWithMessage("no other input is written").that(order).containsExactly("source 2", "source 0").inOrder();
        shows(HDMI_1);
        world.pass(10_000);
        assertWithMessage("and this one once").that(order).containsExactly("source 2", "source 0", "source 1", "source 1 has EDID 1").inOrder();
        everyInputHasItsVersion();
    }

    /** From Lumen OS Live every restart leads into the original system, which reads the same version. */
    public void aRestartThatAndroidTellsGetsItBefore() {
        evening();
        shows(HDMI_1);
        flip();
        app.sendBroadcast(new Intent(Intent.ACTION_SHUTDOWN));
        world.pass(100);
        everyInputHasItsVersion();
    }

    /** The vendor takes nothing for a while: it is asked again, and not for ever. */
    public void whatTheVendorDidNotTakeIsTriedAgainOnScreen() {
        evening();
        shows(HDMI_1);
        flip();
        source = APPS;                                          // for the vendor another input is on its window
        world.answers(source, ENHANCED);
        world.pass(3_000);
        assertWithMessage("not told as done").that(stored.get(HDMI_1)).isEqualTo(COMPATIBLE);
        source = HDMI_1;
        world.answers(source, stored.get(source));
        world.pass(4_000);
        everyInputHasItsVersion();
    }

    /** The vendor's answer changes, and it says so. */
    private void signal(int status) {
        world.signal(status);
        HdmiRelink.onTvEvent(TvEvents.SIGNAL, "status:" + status);
        world.pass(100);
    }

    /** What the HDMI app was told since the last look. */
    private static List<String> told() {
        List<String> out = new ArrayList<>(HdmiApp.TOLD);
        HdmiApp.TOLD.clear();
        return out;
    }

    /** HDMI 1 is on screen, its source sends nothing, and the HDMI app knows it. */
    private void nothingComes() {
        evening();
        world.signal(NONE);
        shows(HDMI_1);
        world.pass(7_000);
        assertWithMessage("a source needs its time").that(told()).doesNotContain("1 none");
        world.pass(4_000);
        assertWithMessage("5 V and no signal").that(told()).contains("1 none");
    }

    public void theHdmiAppHearsThatNothingComes() {
        nothingComes();
        world.pass(10_000);
        List<String> again = told();
        assertWithMessage("it forgets it after 7 s").that(again.size()).isAtLeast(4);
        assertThat(new HashSet<>(again)).containsExactly("1 none");
        signal(HdmiLink.STABLE);
        assertWithMessage("at once").that(told()).containsExactly("1 signal");
        world.pass(60_000);
        assertWithMessage("a picture").that(told()).isEmpty();
    }

    /** One question can hold the receiver for a moment: once in a session, and never while something comes. */
    public void theReceiverIsAskedOnceWhenNothingComes() {
        nothingComes();
        assertThat(receiver.ports).containsExactly(0);
        world.pass(30_000);
        signal(HdmiLink.STABLE);
        signal(NONE);
        world.pass(12_000);
        assertWithMessage("once in a session").that(receiver.ports).containsExactly(0);
        shows();
        shows(HDMI_2);
        world.pass(12_000);
        assertWithMessage("the next session").that(receiver.ports).containsExactly(0, 1).inOrder();
        signal(HdmiLink.STABLE);
        shows(HDMI_1);
        world.pass(30_000);
        assertWithMessage("a picture").that(receiver.ports).hasSize(2);
    }

    /** The cable of {@code source} goes in or out, as the vendor tells it. */
    private void cable(int source, boolean in) {
        HdmiRelink.onTvEvent(TvEvents.HOT_PLUG, "deviceId:" + source + ",state:" + (in ? 1 : 0));
        world.pass(100);
    }

    /** The user chooses another HDMI mode in the menu: the vendor writes it, and Lumen hears of it only by its read. */
    private void mode(int version) {
        edid(version);
        world.pass(4_000);
    }

    /** What was seen before says nothing about a cable that came later, or about the source's answer to another EDID. */
    public void theReceiverIsAskedAgainAfterAPlugAndAfterAnotherMode() {
        nothingComes();
        world.pass(20_000);
        assertThat(receiver.ports).hasSize(1);
        cable(HDMI_1, false);
        cable(HDMI_2, true);
        world.pass(20_000);
        assertWithMessage("no cable came into this input").that(receiver.ports).hasSize(1);
        cable(HDMI_1, true);
        world.pass(7_000);
        assertWithMessage("its source needs its time").that(receiver.ports).hasSize(1);
        world.pass(5_000);
        assertWithMessage("the plug").that(receiver.ports).hasSize(2);
        world.pass(30_000);
        assertWithMessage("once for it").that(receiver.ports).hasSize(2);
        mode(COMPATIBLE);
        mode(ENHANCED);
        assertWithMessage("not in between").that(receiver.ports).hasSize(2);
        world.pass(12_000);
        assertWithMessage("another mode and back").that(receiver.ports).hasSize(3);
        world.pass(30_000);
        assertThat(receiver.ports).containsExactly(0, 0, 0);
        assertWithMessage("no version is written for it").that(stored.get(HDMI_1)).isEqualTo(ENHANCED);
    }

    /** What may be a picture is never covered: an unstable signal, one whose event was lost, a projector that sleeps, another input. */
    public void inDoubtThereIsAPicture() {
        nothingComes();
        signal(UNSTABLE);
        assertThat(told()).containsExactly("1 signal");
        nothingComes();
        world.signal(HdmiLink.STABLE);
        world.pass(3_000);
        assertWithMessage("the next read").that(told()).contains("1 signal");
        world.pass(10_000);
        assertThat(told()).isEmpty();
        nothingComes();
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(false);
        world.pass(3_000);
        assertThat(told()).contains("1 signal");
        world.pass(10_000);
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(true);
        world.pass(7_000);
        assertWithMessage("the time begins anew").that(told()).isEmpty();
        nothingComes();
        shows(HDMI_2);
        world.pass(7_000);
        assertWithMessage("the other input").that(told()).doesNotContain("2 none");
    }

    /** The vendor refuses the switch, so its status is that of the source that is still on its window, while the HDMI app shows HDMI 1. */
    public void theStatusOfAnotherSourceSaysNothing() {
        evening();
        world.signal(NONE);
        refuses = true;
        shows(HDMI_1);
        world.pass(15_000);
        assertWithMessage("HDMI 1 is not on the window").that(order).containsExactly("source 1 refused", "source 1 refused");
        assertThat(told()).doesNotContain("1 none");
        refuses = false;
        shows(HDMI_1);
        world.pass(7_000);
        assertWithMessage("now it is, and its source gets the whole time").that(told()).doesNotContain("1 none");
        world.pass(4_000);
        assertThat(told()).contains("1 none");
    }

    /** The vendor reports none for a while, as long as recorded ({@link HdmiLink#NO_SIGNAL_MS}), and once more when the picture is there already. */
    public void aChangeOfTheModeIsNoLostSignal() {
        evening();
        world.signal(HdmiLink.STABLE);
        shows(HDMI_1);
        world.pass(5_000);
        told();
        for (long pause : new long[] {3_400, 4_900, 7_500}) {
            signal(NONE);
            world.pass(pause);
            signal(HdmiLink.STABLE);
            world.pass(20_000);
        }
        HdmiRelink.onTvEvent(TvEvents.SIGNAL, "status:" + NONE);
        world.pass(20_000);
        assertThat(told()).isEmpty();
    }

    /** The app was updated while something was owed: the build until 2026-12-25 noted the version without its input. */
    public void whatAnOlderBuildOwesGoesToTheInputThatMissesIt() {
        evening();
        stored.put(HDMI_2, COMPATIBLE);
        app.getSharedPreferences("hdmi_relink", Application.MODE_PRIVATE).edit().putBoolean("pending", true).putInt("user", ENHANCED).commit();
        shows(HDMI_1);
        shows(HDMI_2);
        assertWithMessage("only HDMI 2 misses it").that(order).containsExactly("source 1", "source 2", "source 2 has EDID 1").inOrder();
        everyInputHasItsVersion();
    }
}
