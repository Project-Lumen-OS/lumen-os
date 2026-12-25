// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.projector.device.BatteryFacts;
import org.lumen.projector.host.KeyActions;
import org.lumen.projector.host.MenuParts;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.panel.JmgoFeatures;
import org.lumen.projector.panel.MenuController;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * What the JMGO HIDL family (the shark HAL vendor.hardware.jmgohwmanager@1.0, KD11CN) answers where a class of the core or of
 * a part that its recipe takes asks its family. A feature that JMGO's stock has but Lumen does not drive yet answers
 * "none" here (no row, no key action), never another brand's.
 */
public final class Family {
    private Family() {}

    private static final ProjectorModules MODULES = new JmgoModules();
    private static final KeyActions KEYS = new JmgoKeys();
    private static final MenuParts MENU = JmgoFeatures::new;

    /** The parts of the app in their start order. */
    public static ProjectorModules modules() { return MODULES; }

    /** What the keys of the remote do. */
    public static KeyActions keys() { return KEYS; }

    /** What the shared menu has here: the projector under it, no page of its own, and no screen of the four corners. */
    public static MenuParts menu() { return MENU; }

    /** The prefix of the core classes' log tags. */
    public static final String TAG_PREFIX = "Lumen";

    /** mem.MemoryGuard: this boot's id (its once-per-boot work is stored with it), null when unreadable. */
    public static String bootId() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))) {
            String s = r.readLine();
            return s == null ? null : s.trim();
        } catch (IOException e) {
            return null;
        }
    }

    /** device.DeviceStateProvider: no battery of its own (stock jmgo.value.battery=0). */
    public static BatteryFacts battery() { return BatteryFacts.NONE; }

    /** device.DeviceStateProvider: the tiles of Lumen Home whose row the menu of this model does not have. */
    public static String[] unsupportedHomeTiles(Context c) {
        MenuSpec menu = MenuSpec.of(MenuController.profile(c));
        List<String> off = new ArrayList<>();
        for (String page : new String[] {MenuSpec.KEYSTONE, MenuSpec.PICTURE, MenuSpec.SOUND, MenuSpec.EYE}) if (!menu.hasSection(page)) off.add("section:" + page);
        if (!menu.profile.has(FeatureId.FOCUS_AF_NOW)) off.add("action:autofocus");
        return off.toArray(new String[0]);
    }

    /** Lumen has no window of the eye protection here. */
    public static boolean eyeCovered(Context c) { return false; }

    /** power.StandbyStateProvider "cec_wake": none (that request comes only during a lamp-only standby). */
    public static Bundle cecWake(Context c, Bundle extras) { return null; }

    /** game.HdmiEventReceiver: no HDMI event of Lumen's TV input is acted on by this family yet. */
    public static void hdmiEvent(Context c, Intent i) {}

    // ---- ak.AkOverlay: no auto keystone screen on this family yet
    public static void akInstall(Context c) {}

    public static void akLocaleChanged() {}

    public static boolean akActive() { return false; }

    public static boolean akEvent(int type, String value) { return false; }
}
