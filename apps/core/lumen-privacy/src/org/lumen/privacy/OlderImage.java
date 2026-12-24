// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.privacy;

import android.os.SystemProperties;

import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * The image around a Lumen Core that came through the Store, where that image is one of the betas of 2026-12-13. They
 * have the Store, the updater and the TV input of that day, which know neither the one choice for the statistics
 * ({@link StatisticsConsent}) nor "No contact with Lumen servers" ({@link NoContact}). The mark is the list of the apps
 * that take part, {@link StatisticsConsent#APPS_PROP}: every later image has it, and no image of that day.
 *
 * <p>Such an updater keeps the switch for its daily ping itself and only answers for it (content://org.lumen.updater,
 * "stats" and "stats_set"). Lumen Core asks it off the main thread and leaves the answer here.
 */
public final class OlderImage {
    /** What the updater of the image says about its own ping. UNKNOWN: nobody has asked yet, or it did not answer. */
    public enum Updater { UNKNOWN, NONE, ON, OFF }

    private static final Pattern CORE = Pattern.compile("org\\.lumen\\.(?:[a-z0-9]+\\.)?projector");
    private static volatile Updater sUpdater = Updater.UNKNOWN;
    private static volatile Consumer<Boolean> sTell;

    private OlderImage() {}

    /** True inside an image without the list. A list that is there and cannot be read is no older image. */
    public static boolean here() {
        String v = SystemProperties.get(StatisticsConsent.APPS_PROP, "");
        return v == null || v.isEmpty();
    }

    /** Whether {@code pkg} is Lumen Core, the only app that can be newer than such an image and still answer for it. */
    public static boolean core(String pkg) {
        return pkg != null && CORE.matcher(pkg).matches();
    }

    /** Lumen Core has asked the updater, or it has answered a change. */
    public static void updater(Updater answer) {
        sUpdater = answer == null ? Updater.UNKNOWN : answer;
    }

    /** How a change reaches the updater: asynchronous, the answer comes to {@link #updater}. */
    public static void teller(Consumer<Boolean> tell) {
        sTell = tell;
    }

    /** The updater pings, as far as anybody knows: then the switch of the menu must not say Off. */
    public static boolean updaterOn() {
        return here() && sUpdater == Updater.ON;
    }

    /** Nobody has refused in the updater: only then the default of this app holds. Not known yet is no yes. */
    static boolean agrees() {
        return sUpdater == Updater.NONE || sUpdater == Updater.ON;
    }

    /** What is left to do after the updater has said how its switch stands. */
    public enum Step { NOTHING, SWITCH_OFF, STORE_OFF, ASK_AGAIN }

    /**
     * {@code said}: the updater's answer; {@code chosen}: the user's stored choice, null without one; {@code waiting}: a
     * change of his has not reached the updater yet. A stored no always wins and is repeated until the updater has it. A
     * stored yes is never pushed: an updater that is off then was switched off elsewhere, after a return to the old Core.
     */
    public static Step next(Updater said, Boolean chosen, boolean waiting) {
        if (said == Updater.UNKNOWN) return Step.ASK_AGAIN;
        if (said == Updater.ON && Boolean.FALSE.equals(chosen)) return Step.SWITCH_OFF;
        if (said == Updater.OFF && Boolean.TRUE.equals(chosen) && !waiting) return Step.STORE_OFF;
        return Step.NOTHING;
    }

    /** The user's choice for the updater as well. It counts from now on, and its answer corrects it. */
    public static void tell(boolean on) {
        if (!here() || sUpdater == Updater.NONE) return;
        Consumer<Boolean> tell = sTell;
        if (tell == null) return;
        sUpdater = on ? Updater.ON : Updater.OFF;
        tell.accept(on);
    }
}
