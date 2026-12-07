// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

/**
 * Host check of the screensaver one-shot (DreamSettings.applyDefaultsOnce, marker dream_defaults_v3; decisions in
 * {@link DreamDefaults}): which screensaver_components values become the Gallery (the default since 2026-12-07;
 * the living sky of 1.0.1 is an earlier default now) and which stay the user's choice. sh test/dream/run.sh
 */
public final class DreamDefaultsTest {
    private static int failed, passed;

    private static final String SKY = DreamDefaults.SKY, CLOCK = DreamDefaults.CLOCK, IDLE = DreamDefaults.IDLE;
    private static final String PHOTOS = DreamDefaults.PHOTOS, GALLERY = DreamDefaults.GALLERY;
    private static final String COLORS = "com.android.dreams.basic/com.android.dreams.basic.Colors";
    private static final String BACKDROP = "com.google.android.backdrop/com.google.android.backdrop.Backdrop";
    private static final String DESKCLOCK = "com.google.android.deskclock/com.android.deskclock.Screensaver";
    private static final String USERS = "com.example.photos/com.example.photos.PhotoDream";

    private static void eq(String what, Object want, Object got) {
        if (want.equals(got)) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    public static void main(String[] a) {
        // ---- screensaver on: unset or an earlier default -> the sky
        eq("unset", DreamActive.DEFAULT, DreamDefaults.active(null, true));
        eq("blank", DreamActive.DEFAULT, DreamDefaults.active("  ", true));
        eq("v1 clock", DreamActive.DEFAULT, DreamDefaults.active(CLOCK, true));
        eq("v1 clock, short form", DreamActive.DEFAULT,
                DreamDefaults.active("org.lumen.projector/.dream.ClockDream", true));
        eq("BasicDreams Colors", DreamActive.DEFAULT, DreamDefaults.active(COLORS, true));
        eq("Colors, short form", DreamActive.DEFAULT, DreamDefaults.active("com.android.dreams.basic/.Colors", true));
        eq("Backdrop", DreamActive.DEFAULT, DreamDefaults.active(BACKDROP, true));
        eq("DeskClock", DreamActive.DEFAULT, DreamDefaults.active(DESKCLOCK, true));
        eq("list of earlier defaults", DreamActive.DEFAULT, DreamDefaults.active(COLORS + "," + CLOCK, true));
        eq("unreadable", DreamActive.DEFAULT, DreamDefaults.active("garbage", true));
        // ---- already the sky
        eq("sky (the 1.0.1 default) -> gallery", DreamActive.DEFAULT, DreamDefaults.active(SKY, true));
        eq("sky, short form -> gallery", DreamActive.DEFAULT, DreamDefaults.active("org.lumen.home/.sky.SkyDreamService", true));
        eq("sky first in a list of earlier defaults -> gallery", DreamActive.DEFAULT, DreamDefaults.active(SKY + "," + CLOCK, true));
        eq("gallery", DreamActive.ALREADY, DreamDefaults.active(GALLERY, true));
        eq("gallery, short form", DreamActive.ALREADY, DreamDefaults.active("org.lumen.home/.photos.GalleryDreamService", true));
        eq("sky with the user's dream: kept", DreamActive.KEEP, DreamDefaults.active(SKY + "," + USERS, true));
        // ---- the user's own choice is never replaced
        eq("user's dream", DreamActive.KEEP, DreamDefaults.active(USERS, true));
        eq("user's dream in a list", DreamActive.KEEP, DreamDefaults.active(COLORS + "," + USERS, true));
        eq("standby dream (off) is not an earlier default", DreamActive.KEEP, DreamDefaults.active(IDLE, true));
        // ---- the sky not installed: v1 rule for unset, everything else stays
        eq("unset, no sky", DreamActive.CLOCK, DreamDefaults.active(null, false));
        eq("v1 clock, no sky", DreamActive.KEEP, DreamDefaults.active(CLOCK, false));
        eq("Colors, no sky", DreamActive.KEEP, DreamDefaults.active(COLORS, false));
        eq("user's dream, no sky", DreamActive.KEEP, DreamDefaults.active(USERS, false));

        // ---- screensaver off (blank standby dream active): what "on" brings back
        eq("off, nothing saved", true, DreamDefaults.savedToDefault("", true));
        eq("off, saved null", true, DreamDefaults.savedToDefault(null, true));
        eq("off, saved v1 clock", true, DreamDefaults.savedToDefault(CLOCK, true));
        eq("off, saved Colors", true, DreamDefaults.savedToDefault(COLORS, true));
        eq("off, saved standby dream", true, DreamDefaults.savedToDefault(IDLE, true));
        eq("off, saved sky (an earlier default)", true, DreamDefaults.savedToDefault(SKY, true));
        eq("off, saved gallery", false, DreamDefaults.savedToDefault(GALLERY, true));
        eq("off, saved user's dream", false, DreamDefaults.savedToDefault(USERS, true));
        eq("off, no sky", false, DreamDefaults.savedToDefault("", false));
        eq("standby dream active", true, DreamDefaults.isIdle(IDLE));
        eq("standby dream, short form", true, DreamDefaults.isIdle("org.lumen.projector/.dream.StandbyIdleDream"));
        eq("sky is not the standby dream", false, DreamDefaults.isIdle(SKY));
        eq("unset is not the standby dream", false, DreamDefaults.isIdle(null));

        // ---- 1.0.1 quick panel "Show" row: which of the sky / the clock is active
        eq("show sky", DreamShown.SKY, DreamDefaults.shown(SKY));
        eq("show sky, short form", DreamShown.SKY, DreamDefaults.shown("org.lumen.home/.sky.SkyDreamService"));
        eq("show clock", DreamShown.CLOCK, DreamDefaults.shown(CLOCK));
        eq("show clock first in a list", DreamShown.CLOCK, DreamDefaults.shown(CLOCK + "," + SKY));
        eq("show user's dream", DreamShown.OTHER, DreamDefaults.shown(USERS));
        eq("show standby dream (off)", DreamShown.OTHER, DreamDefaults.shown(IDLE));
        eq("show unset", DreamShown.OTHER, DreamDefaults.shown(null));

        // ---- 1.1 the Photos screensaver (Lumen Home): a choice of the Show row, never a default
        eq("photos is Lumen Home's", "org.lumen.home/org.lumen.home.photos.PhotoDreamService", PHOTOS);
        eq("show photos", DreamShown.PHOTOS, DreamDefaults.shown(PHOTOS));
        eq("show photos, short form", DreamShown.PHOTOS, DreamDefaults.shown("org.lumen.home/.photos.PhotoDreamService"));
        eq("photos chosen stays", DreamActive.KEEP, DreamDefaults.active(PHOTOS, true));
        eq("photos chosen, off: returns as photos", false, DreamDefaults.savedToDefault(PHOTOS, true));
        eq("gallery is Lumen Home's", "org.lumen.home/org.lumen.home.photos.GalleryDreamService", DreamDefaults.GALLERY);
        eq("show gallery", DreamShown.GALLERY, DreamDefaults.shown(DreamDefaults.GALLERY));
        eq("show gallery, short form", DreamShown.GALLERY, DreamDefaults.shown("org.lumen.home/.photos.GalleryDreamService"));
        eq("gallery chosen stays", DreamActive.ALREADY, DreamDefaults.active(DreamDefaults.GALLERY, true));
        eq("gallery chosen, off: returns as gallery", false, DreamDefaults.savedToDefault(DreamDefaults.GALLERY, true));
        eq("show choices: sky, gallery, photos, clock", "[SKY, GALLERY, PHOTOS, CLOCK]",
                java.util.Arrays.toString(DreamDefaults.showChoices(true, true, true)));
        eq("show choices: no gallery", "[SKY, PHOTOS, CLOCK]", java.util.Arrays.toString(DreamDefaults.showChoices(true, false, true)));
        eq("show choices: no photos", "[SKY, GALLERY, CLOCK]", java.util.Arrays.toString(DreamDefaults.showChoices(true, true, false)));
        eq("show choices: no Home", "[CLOCK]", java.util.Arrays.toString(DreamDefaults.showChoices(false, false, false)));
        eq("show choices: photos without the sky", "[PHOTOS, CLOCK]",
                java.util.Arrays.toString(DreamDefaults.showChoices(false, false, true)));
        eq("show choices: gallery without the sky", "[GALLERY, CLOCK]",
                java.util.Arrays.toString(DreamDefaults.showChoices(false, true, false)));
        eq("selected gallery", 1, DreamDefaults.indexOf(DreamDefaults.showChoices(true, true, true), DreamShown.GALLERY));
        eq("selected photos", 2, DreamDefaults.indexOf(DreamDefaults.showChoices(true, true, true), DreamShown.PHOTOS));
        eq("selected clock", 3, DreamDefaults.indexOf(DreamDefaults.showChoices(true, true, true), DreamShown.CLOCK));
        eq("selected another dream: none", -1, DreamDefaults.indexOf(DreamDefaults.showChoices(true, true, true), DreamShown.OTHER));
        eq("selected photos while not listed: none", -1,
                DreamDefaults.indexOf(DreamDefaults.showChoices(true, true, false), DreamShown.PHOTOS));

        // ---- component names
        eq("normalize short", SKY, DreamDefaults.normalize(" org.lumen.home/.sky.SkyDreamService "));
        eq("normalize full", CLOCK, DreamDefaults.normalize(CLOCK));
        eq("normalize no class", "null", String.valueOf(DreamDefaults.normalize("org.lumen.home/")));
        eq("normalize no package", "null", String.valueOf(DreamDefaults.normalize("/.Dream")));

        System.out.println((failed == 0 ? "OK" : "FAILED") + ": " + passed + " passed, " + failed + " failed");
        if (failed != 0) System.exit(1);
    }
}
