// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

/**
 * Lumen Core's health line for the image's Core watchdog (platform/image/lumen_core_watch.sh, 2026-12-13: Core
 * updates through the Store with an automatic rollback). When Core's start went through (LumenCore.start), it sets
 * {@value #PROP} to {@link #line}: its package and version code. A Store update of Core that does not write this line in
 * time after a boot, or keeps crashing, is taken away by the watchdog and never offered on that unit again (apps/store
 * CoreUpdate). The image's own Core writes it too (the watchdog ignores the image's copy). Plain Java.
 */
public final class CoreHealth {
    private CoreHealth() {}

    /** The property the watchdog reads (sys.lumen.* is system_prop; Core is a system or platform app). */
    public static final String PROP = "sys.lumen.core.health";

    /** "PACKAGE VERSION_CODE", the exact text the watchdog compares with what PackageManager says is running. */
    public static String line(String pkg, long versionCode) {
        if (pkg == null || pkg.isEmpty() || versionCode < 1) return "";
        return pkg + " " + versionCode;
    }

    /** Where the watchdog counts the boots of an update that it has not confirmed yet: "PACKAGE VERSION_CODE BOOTS". */
    public static final String PROP_TRIAL = "persist.lumen.core.trial";

    /** A Core that has run this long and is then turned off by the user was no failed start. */
    public static final long SETTLED_MS = 180_000;

    /**
     * True when {@code trial} counts the boots of the Core with this health {@code line}. Core clears it when the user
     * turns the projector off after {@link #SETTLED_MS} or later: the watchdog itself does so only after ten minutes
     * awake, so that four short evenings in a row took a healthy update away. A Core that makes the unit restart is
     * never turned off first, so its boots still count. The watchdog reads the count once, right after the boot.
     */
    public static boolean counts(String trial, String line) {
        return names(trial, "", line);
    }

    // ---- what a Core from the Store does for itself: the watchdog of the images until 2026-12-19 takes a bad one away and
    // leaves the projector without a menu, for Android gives the process its old record back, whose code is gone.

    /** What the watchdog is about: "watching", "good", "rolled-back" or "failed", then "PACKAGE VERSION_CODE", then a reason. */
    public static final String PROP_WATCH = "sys.lumen.core.watch";

    /**
     * How often this Core has started since the boot, or since the last verdict of the watchdog: "PACKAGE VERSION_CODE STARTS".
     * The watchdog runs again whenever Android's own services have restarted, and then counts from nothing too.
     */
    public static final String PROP_STARTS = "sys.lumen.core.starts";

    /** The watchdog takes a Core away at the start after this many (MAX_RESTARTS + 1 of lumen_core_watch.sh). */
    public static final int STARTS = 4;

    /** The watchdog has taken this very Core away. */
    public static boolean rolledBack(String watch, String line) {
        return names(watch, "rolled-back ", line);
    }

    /** The watchdog is through with this Core for this boot, and it stays. */
    public static boolean judged(String watch, String line) {
        return watch != null && (watch.equals("good " + line) || names(watch, "failed ", line));
    }

    /** The number of a start that finds {@code count} and {@code watch}: the first one after a verdict is number 1. */
    public static int start(String count, String watch, String line) {
        return judged(watch, line) ? 1 : starts(count, line) + 1;
    }

    /**
     * Whether a restart or a turn-off proves that this Core works, so that its boots are no failed starts. {@code
     * requested} is sys.shutdown.requested: "0" or "1" for turn-off or restart, then the reason. "1userrequested" comes from
     * the power menu alone, so menu and remote work. A turn-off, a change of the menu's resolution and an update of the
     * system count once Core has {@code settled}. A Core that turns the projector off by itself again and again is not
     * caught by this, nor can a pulled plug be told from a crash of the unit.
     */
    public static boolean proves(String requested, boolean settled) {
        if (requested == null) return false;
        if (requested.equals("1userrequested")) return true;
        return settled && (requested.startsWith("0") || requested.startsWith("1lumen-uires") || requested.startsWith("1lumen-ota"));
    }

    /** The number in {@link #PROP_STARTS}, 0 for another Core or none. */
    public static int starts(String count, String line) {
        if (!names(count, "", line)) return 0;
        try {
            return Math.max(0, Integer.parseInt(count.substring(line.length() + 1)));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Whether start number {@code start} must do nothing but wait for the watchdog. It has come up more often than a good
     * Core does, so it would only fail again, and somebody has to be alive when the watchdog has taken the update away.
     * Only where a watchdog is at it, or will be once the unit is up ({@code booted}): an image without one would never
     * give a verdict.
     */
    public static boolean quiet(int start, String watch, String line, boolean booted) {
        return start > STARTS && (("watching " + line).equals(watch) || !booted && (watch == null || watch.isEmpty()));
    }

    /** Where the watchdog writes "PACKAGE VERSION_CODE REASON" before it takes a Core away. */
    public static final String PROP_ROLLBACK = "persist.lumen.core.rollback";

    /** The watchdog is just taking this Core away. The verdict comes when Android is through with it. */
    public static boolean condemned(String rollback, String line) {
        return names(rollback, "", line);
    }

    private static boolean names(String value, String before, String line) {
        return value != null && line != null && !line.isEmpty() && value.startsWith(before + line + " ");
    }
}
