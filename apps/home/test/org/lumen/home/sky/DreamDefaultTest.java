// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Host check of the screensaver one-shot (sky/DreamDefault): which Settings.Secure values get the Gallery (the
 * default since 2026-12-07) and which stay (an installed dream the user may have picked is never replaced; the
 * living sky, the previous default, becomes the Gallery once). Run by tools/run_tests.sh.
 */
public final class DreamDefaultTest {
    private static int failed, passed;

    private static final String SKY = "org.lumen.home/org.lumen.home.sky.SkyDreamService";
    private static final String GALLERY = "org.lumen.home/org.lumen.home.photos.GalleryDreamService";
    private static final String CLOCK = "org.lumen.projector/org.lumen.projector.dream.ClockDream";
    private static final String COLORS = "com.android.dreams.basic/com.android.dreams.basic.Colors";
    private static final String BACKDROP = "com.google.android.backdrop/com.google.android.backdrop.Backdrop";

    public static void main(String[] a) {
        // what this image has installed as dreams
        Set<String> dreams = new HashSet<>(Arrays.asList(SKY, GALLERY, CLOCK, "org.lumen.projector/org.lumen.projector.dream.StandbyIdleDream"));
        Predicate<String> installed = dreams::contains;

        // screensaver_default_component: unset or an old default -> gallery; a usable dream stays
        ok(DreamDefault.newDefault(null, installed), "default unset -> gallery");
        ok(DreamDefault.newDefault("", installed), "default empty -> gallery");
        ok(DreamDefault.newDefault(COLORS, installed), "default BasicDreams Colors -> gallery");
        ok(DreamDefault.newDefault("com.android.dreams.basic/.Colors", installed), "default short form -> gallery");
        ok(DreamDefault.newDefault(BACKDROP, installed), "default Backdrop -> gallery");
        ok(DreamDefault.newDefault("com.example.gone/.Dream", installed), "default missing dream -> gallery");
        ok(DreamDefault.newDefault("garbage", installed), "default unreadable -> gallery");
        ok(DreamDefault.newDefault(SKY, installed), "default the living sky (the previous default) -> gallery");
        ok(!DreamDefault.newDefault(GALLERY, installed), "default already the gallery: kept");
        eq(DreamDefault.GALLERY, GALLERY, "the default is Lumen Home's Gallery screensaver");
        ok(!DreamDefault.newDefault(CLOCK, installed), "default an installed dream: kept");

        // screensaver_components: only old defaults / missing dreams are replaced; empty stays empty
        ok(!DreamDefault.newActive(null, installed), "active unset: left to the fallback and LumenProjector");
        ok(!DreamDefault.newActive("  ", installed), "active blank: left alone");
        ok(DreamDefault.newActive(COLORS, installed), "active BasicDreams Colors -> gallery");
        ok(DreamDefault.newActive(COLORS + "," + BACKDROP, installed), "active list of old defaults -> gallery");
        ok(DreamDefault.newActive("com.example.gone/.Dream", installed), "active missing dream -> gallery");
        ok(!DreamDefault.newActive(CLOCK, installed), "active projector clock (or the user's pick): kept");
        ok(!DreamDefault.newActive("org.lumen.projector/.dream.StandbyIdleDream", installed), "active screensaver-off dream: kept");
        ok(!DreamDefault.newActive(COLORS + "," + CLOCK, installed), "active list with an installed dream: kept");
        ok(DreamDefault.newActive(SKY, installed), "active the living sky (the previous default) -> gallery");
        ok(DreamDefault.newActive(SKY + "," + COLORS, installed), "active sky + an old default -> gallery");
        ok(!DreamDefault.newActive(GALLERY, installed), "active already the gallery: kept");
        ok(!DreamDefault.newActive(SKY + "," + CLOCK, installed), "active sky with an installed dream: kept");

        // the deskclock default is an old default even if some image had it installed
        Predicate<String> all = n -> true;
        ok(DreamDefault.newActive("com.google.android.deskclock/com.android.deskclock.Screensaver", all),
                "active deskclock default -> gallery");

        eq(DreamDefault.normalize("a.b/.C"), "a.b/a.b.C", "normalize short class");

        // the Gallery is what DreamManager starts: the first entry, else the default while the list names nothing
        ok(DreamDefault.galleryActive(GALLERY, null), "active list = the Gallery: running");
        ok(DreamDefault.galleryActive(GALLERY + "," + CLOCK, CLOCK), "the Gallery first in the list: running");
        ok(!DreamDefault.galleryActive(CLOCK + "," + GALLERY, GALLERY), "another dream first: not the Gallery");
        ok(DreamDefault.galleryActive(null, GALLERY), "empty list, default the Gallery: running (its photos must come)");
        ok(DreamDefault.galleryActive("  ", "org.lumen.home/.photos.GalleryDreamService"), "blank list, short default: running");
        ok(!DreamDefault.galleryActive(null, COLORS), "empty list, another default: not the Gallery");
        ok(!DreamDefault.galleryActive(null, null), "nothing at all: not the Gallery");
        eq(DreamDefault.normalize(" a.b/x.Y "), "a.b/x.Y", "normalize trims");
        eq(DreamDefault.normalize("/x.Y"), null, "normalize no package");
        eq(DreamDefault.normalize("a.b/"), null, "normalize no class");

        System.out.println("dream default tests passed=" + passed + " failed=" + failed);
        System.exit(failed == 0 ? 0 : 1);
    }

    private static void ok(boolean c, String what) {
        if (c) passed++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    private static void eq(Object a, Object b, String what) {
        ok(a == null ? b == null : a.equals(b), what + " (got " + a + ", want " + b + ")");
    }
}
