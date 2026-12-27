// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

import org.junit.Test;

import org.lumen.system.ScreensaverShow;

/**
 * The screensaver one-shot (sky/DreamDefault): which Settings.Secure values get the Gallery (the
 * default) and which stay (an installed dream the user may have picked is never replaced; the
 * living sky, the previous default, becomes the Gallery once).
 */
public final class DreamDefaultTest {
    private static final String SKY = "org.lumen.home/org.lumen.home.sky.SkyDreamService";
    private static final String GALLERY = "org.lumen.home/org.lumen.home.photos.GalleryDreamService";
    private static final String CLOCK = "org.lumen.projector/org.lumen.projector.dream.ClockDream";
    private static final String COLORS = "com.android.dreams.basic/com.android.dreams.basic.Colors";
    private static final String BACKDROP = "com.google.android.backdrop/com.google.android.backdrop.Backdrop";

    @Test
    public void theGalleryInPlaceOfAnOldDefault() {
        // what this image has installed as dreams
        Set<String> dreams = new HashSet<>(Arrays.asList(SKY, GALLERY, CLOCK, "org.lumen.projector/org.lumen.projector.dream.StandbyIdleDream"));
        Predicate<String> installed = dreams::contains;

        // screensaver_default_component: unset or an old default -> gallery; a usable dream stays
        assertWithMessage("default unset -> gallery").that(DreamDefault.newDefault(null, installed)).isTrue();
        assertWithMessage("default empty -> gallery").that(DreamDefault.newDefault("", installed)).isTrue();
        assertWithMessage("default BasicDreams Colors -> gallery").that(DreamDefault.newDefault(COLORS, installed)).isTrue();
        assertWithMessage("default short form -> gallery").that(DreamDefault.newDefault("com.android.dreams.basic/.Colors", installed)).isTrue();
        assertWithMessage("default Backdrop -> gallery").that(DreamDefault.newDefault(BACKDROP, installed)).isTrue();
        assertWithMessage("default missing dream -> gallery").that(DreamDefault.newDefault("com.example.gone/.Dream", installed)).isTrue();
        assertWithMessage("default unreadable -> gallery").that(DreamDefault.newDefault("garbage", installed)).isTrue();
        assertWithMessage("default the living sky (the previous default) -> gallery").that(DreamDefault.newDefault(SKY, installed)).isTrue();
        assertWithMessage("default already the gallery: kept").that(DreamDefault.newDefault(GALLERY, installed)).isFalse();
        assertWithMessage("the default is Lumen Home's Gallery screensaver").that(DreamDefault.GALLERY).isEqualTo(GALLERY);
        assertWithMessage("default an installed dream: kept").that(DreamDefault.newDefault(CLOCK, installed)).isFalse();

        // screensaver_components: only old defaults / missing dreams are replaced; empty stays empty
        assertWithMessage("active unset: left to the fallback and LumenProjector").that(DreamDefault.newActive(null, installed)).isFalse();
        assertWithMessage("active blank: left alone").that(DreamDefault.newActive("  ", installed)).isFalse();
        assertWithMessage("active BasicDreams Colors -> gallery").that(DreamDefault.newActive(COLORS, installed)).isTrue();
        assertWithMessage("active list of old defaults -> gallery").that(DreamDefault.newActive(COLORS + "," + BACKDROP, installed)).isTrue();
        assertWithMessage("active missing dream -> gallery").that(DreamDefault.newActive("com.example.gone/.Dream", installed)).isTrue();
        assertWithMessage("active projector clock (or the user's pick): kept").that(DreamDefault.newActive(CLOCK, installed)).isFalse();
        assertWithMessage("active screensaver-off dream: kept")
                .that(DreamDefault.newActive("org.lumen.projector/.dream.StandbyIdleDream", installed)).isFalse();
        assertWithMessage("active list with an installed dream: kept").that(DreamDefault.newActive(COLORS + "," + CLOCK, installed)).isFalse();
        assertWithMessage("active the living sky (the previous default) -> gallery").that(DreamDefault.newActive(SKY, installed)).isTrue();
        assertWithMessage("active sky + an old default -> gallery").that(DreamDefault.newActive(SKY + "," + COLORS, installed)).isTrue();
        assertWithMessage("active already the gallery: kept").that(DreamDefault.newActive(GALLERY, installed)).isFalse();
        assertWithMessage("active sky with an installed dream: kept").that(DreamDefault.newActive(SKY + "," + CLOCK, installed)).isFalse();

        // the deskclock default is an old default even if some image had it installed
        Predicate<String> all = n -> true;
        assertWithMessage("active deskclock default -> gallery")
                .that(DreamDefault.newActive("com.google.android.deskclock/com.android.deskclock.Screensaver", all)).isTrue();

        assertWithMessage("normalize short class").that(ScreensaverShow.normalize("a.b/.C")).isEqualTo("a.b/a.b.C");

        // the Gallery is what DreamManager starts: the first entry, else the default while the list names nothing
        assertWithMessage("active list = the Gallery: running").that(DreamDefault.galleryActive(GALLERY, null)).isTrue();
        assertWithMessage("the Gallery first in the list: running").that(DreamDefault.galleryActive(GALLERY + "," + CLOCK, CLOCK)).isTrue();
        assertWithMessage("another dream first: not the Gallery").that(DreamDefault.galleryActive(CLOCK + "," + GALLERY, GALLERY)).isFalse();
        assertWithMessage("empty list, default the Gallery: running (its photos must come)").that(DreamDefault.galleryActive(null, GALLERY)).isTrue();
        assertWithMessage("blank list, short default: running")
                .that(DreamDefault.galleryActive("  ", "org.lumen.home/.photos.GalleryDreamService")).isTrue();
        assertWithMessage("empty list, another default: not the Gallery").that(DreamDefault.galleryActive(null, COLORS)).isFalse();
        assertWithMessage("nothing at all: not the Gallery").that(DreamDefault.galleryActive(null, null)).isFalse();
        assertWithMessage("normalize trims").that(ScreensaverShow.normalize(" a.b/x.Y ")).isEqualTo("a.b/x.Y");
        assertWithMessage("normalize no package").that(ScreensaverShow.normalize("/x.Y")).isNull();
        assertWithMessage("normalize no class").that(ScreensaverShow.normalize("a.b/")).isNull();
    }
}
