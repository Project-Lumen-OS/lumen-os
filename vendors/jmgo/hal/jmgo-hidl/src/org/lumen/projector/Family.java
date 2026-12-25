// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import org.lumen.projector.host.KeyActions;
import org.lumen.projector.host.MenuParts;
import org.lumen.projector.host.ProjectorModules;
import org.lumen.projector.panel.JmgoFeatures;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

/**
 * What the JMGO HIDL family (the shark HAL vendor.hardware.jmgohwmanager@1.0, KD11CN) answers where a class of the core asks its
 * family (the list devices/kd11cn/app/LumenProjector.core). A feature that JMGO's stock has but Lumen does not drive yet answers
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

    /** What the shared menu has here: the projector under it, no page of its own, and no screen of the four corners yet. */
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
