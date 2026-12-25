// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.Intent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.lumen.testkit.AppProcess;
import org.robolectric.util.ReflectionHelpers;

/**
 * The EDID of the HDMI inputs of one projector, over the real calls of its family: a source reads it again, and whatever comes
 * in between, each input keeps the HDMI mode that its user has chosen. The vendor stores it for good and for the original
 * system too, and with Compatible (HDMI 1.4) a source sends no HDR10.
 */
public final class RelinkSession {
    /** The name of no package, for {@code @Config(instrumentedPackages)}: no other test shares the static fields of the app with these. */
    public static final String OWN_CLASSES = "classes.of.the.relink";

    private static final int APPS = InputWindow.MEDIA, HDMI_1 = 1, HDMI_2 = 2, COMPATIBLE = 0, ENHANCED = 1;
    /** Within the time that the other version stays. */
    private static final long SOON = 1_000;

    /** One projector and its app. */
    public interface World {
        /** The app starts: its input window and its relink. */
        void starts();

        void pass(long ms);

        /** From now on the vendor answers {@code source} for the input on its window, and {@code edid} for the EDID version. */
        void answers(int source, int edid);
    }

    private final Application app;
    private final World world;
    private final AppProcess process;
    /** The vendor's EDID version for each source. It has one for the apps as well, which stands for no input. */
    private final Map<Integer, Integer> stored = new HashMap<>();
    private final List<String> order = new ArrayList<>();
    private int source = APPS;

    /** {@code process}: the static fields of {@link HdmiRelink}, seen before its first start. */
    public RelinkSession(Application app, World world, AppProcess process) {
        this.app = app;
        this.world = world;
        this.process = process;
    }

    /** The vendor gets switchInputSource. */
    public void switched(int to) {
        source = to;
        order.add("source " + to);
        world.answers(source, stored.get(source));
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
        world.starts();
        shows();
        order.clear();
    }

    /** Nothing is left of this process. */
    public void stop() {
        ReflectionHelpers.<List<?>>getField(InputWindow.get(), "listeners").clear();
        HdmiApp.forget();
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
