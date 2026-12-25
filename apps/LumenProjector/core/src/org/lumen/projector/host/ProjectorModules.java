// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.host;

import android.content.Context;

import org.lumen.about.UsageHours;
import org.lumen.projector.App;
import org.lumen.system.LegacyPrefs;

import java.util.List;

/**
 * What the persistent process of the projector app runs on a family of projectors: its parts in their start order, and what
 * they do at the end of a boot and when the display goes off and on. The process itself is the same everywhere ({@link App},
 * BootReceiver); Family.modules() names the family's. The order of the steps was proven on projectors. Main thread, but
 * where it says so.
 */
public interface ProjectorModules {
    /** Before the providers of the app: the tables that they answer from. */
    default void tables(Context app) {}

    /**
     * What the vendor waits for within seconds of the power-on: before anything else, and also in a process that only waits
     * for the watchdog of the image (RollbackWatch).
     */
    default void vendorStart(Context app) {}

    /** This is one of the family's projectors. Else nothing starts, and no key of the remote does anything. */
    default boolean ours(Context app) { return true; }

    /** The preference files of images before the names of today, before anybody opens one ({@link LegacyPrefs}). */
    default void oldPreferences(Context app) { LegacyPrefs.migrate(app); }

    /** The process starts: what waits for nobody. The user may still be locked. */
    void processStart(App app);

    /** Runs {@code start} (the steps) as soon as the family's parts may start, on the thread that they start on. */
    default void whenReady(App app, Runnable start) { start.run(); }

    /** The parts, in the order in which they start. */
    List<ModuleStep> steps(App app);

    /** Every step ran, and the app hears of the display. */
    default void started(App app) {}

    /** Android's boot broadcasts, the one before the unlock too: the vendor's start, should it still wait for them. */
    default void bootHeard(Context c) {}

    /** BOOT_COMPLETED. */
    void bootCompleted(Context c);

    /** SCREEN_OFF. */
    void screenOff(Context c);

    /** SCREEN_ON. */
    void screenOn(Context c);

    /** Settings > About: the hours of the projector and of its light, NONE where the vendor counts none. A binder thread. */
    default UsageHours usageHours(Context app) { return UsageHours.NONE; }

    /** Settings > About: the vendor's line about the light engine, null without one. A binder thread. */
    default String dlpImageLine() { return null; }
}
