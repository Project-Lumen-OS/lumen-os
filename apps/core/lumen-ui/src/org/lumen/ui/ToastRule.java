// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

/**
 * Where a Lumen notice ({@link TvFocus#toast}) is drawn. Android 11+ drops an app's own toast view when the app has no
 * resumed activity at the moment it posts it (NotificationManagerService "Blocking custom toast ... not in the
 * foreground", compat change 128611929); only a system caller (the system or phone uid) is let through. The projector
 * app of the gmpf models (org.lumen.projector on Z9X, HB, Play 6) is platform signed but not the system uid and posts
 * most notices from its overlay panels, with no activity of its own in front, so every such notice was lost (a test
 * Z9X, wall colour 2026-11-29). The X50 family's app runs as the system uid and keeps the toast.
 *
 * <p>An app that may draw overlay windows shows the same card in an overlay window of its own instead
 * ({@link ToastCard}), whether one of its screens is in front or not: the system's test (a resumed activity at the
 * moment of the post) cannot be read reliably from inside the app, and the card shows in both cases, in the same place
 * for the same time. An app without that right shows its view while one of its screens has the keys. Is that not so, or
 * not known, the words go into the system's text toast: it looks different, but nobody misses them. Plain Java, host-tested
 * (ToastRuleTest).
 */
public final class ToastRule {
    /** How the notice is shown. */
    public enum Way {
        /** the system's toast with our view (the system uid, or an app without the overlay right) */
        TOAST,
        /** the same view in an overlay window of the app, never focusable */
        CARD,
        /** the system's own text toast: the only one that the system shows from an app with nothing on screen */
        TEXT
    }

    /** How long the system holds a toast: NotificationManagerService SHORT_DELAY and LONG_DELAY. */
    public static final long SHORT_MS = 2_000, LONG_MS = 3_500;
    /** Process.ROOT_UID, SYSTEM_UID and PHONE_UID: the callers whose toast the system treats as a system toast. */
    static final int ROOT_UID = 0, SYSTEM_UID = 1000, PHONE_UID = 1001;
    /** UserHandle.PER_USER_RANGE: the app id is the uid within one user. */
    static final int PER_USER_RANGE = 100_000;

    private ToastRule() {}

    /**
     * The way for an app of {@code uid}; {@code canOverlay} = it may draw overlay windows (Settings.canDrawOverlays),
     * {@code inFront} = a screen of the app has the keys, so the system shows a view of the app.
     */
    public static Way way(int uid, boolean canOverlay, boolean inFront) {
        if (systemToast(uid)) return Way.TOAST;
        if (canOverlay) return Way.CARD;
        return inFront ? Way.TOAST : Way.TEXT;
    }

    /** True when the system shows this caller's own toast view from the background too (isCallerSystemOrPhone). */
    public static boolean systemToast(int uid) {
        int appId = uid % PER_USER_RANGE;
        return uid == ROOT_UID || appId == SYSTEM_UID || appId == PHONE_UID;
    }

    /** How long the card stays: the toast's own time. */
    public static long ms(boolean longer) {
        return longer ? LONG_MS : SHORT_MS;
    }
}
