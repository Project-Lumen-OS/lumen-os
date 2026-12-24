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

    /** A Core that has run this long did not make the unit restart: its boots so far are no boot loop. */
    public static final long SETTLED_MS = 180_000;

    /**
     * True when {@code trial} counts the boots of the Core with this health {@code line}. Core clears it after
     * {@link #SETTLED_MS}: the watchdog itself does so only after ten minutes awake, so that four short evenings in a
     * row took a healthy update away. It reads the count once, right after the boot.
     */
    public static boolean counts(String trial, String line) {
        return trial != null && line != null && !line.isEmpty() && trial.startsWith(line + " ");
    }
}
