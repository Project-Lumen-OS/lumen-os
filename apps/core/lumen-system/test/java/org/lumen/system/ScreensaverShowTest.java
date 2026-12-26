// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** What the row Show of the screensaver offers, and which choice a stored screensaver is. */
final class ScreensaverShowTest {
    private static final String APP = "org.lumen.projector";
    private static final String SKY = "org.lumen.home/org.lumen.home.sky.SkyDreamService", GALLERY = "org.lumen.home/org.lumen.home.photos.GalleryDreamService",
            PHOTOS = "org.lumen.home/org.lumen.home.photos.PhotoDreamService", CLOCK = "org.lumen.projector/org.lumen.projector.dream.ClockDream";

    private static void check(boolean ok, String what) {
        assertWithMessage(what).that(ok).isTrue();
    }

    @Test void theChoicesAndTheirDreams() {
        check(Arrays.equals(ScreensaverShow.TOKENS, new String[]{"sky", "gallery", "photos", "clock"}), "the Show order: sky, Gallery, Photos, clock");
        check(SKY.equals(ScreensaverShow.dream("sky", APP)) && GALLERY.equals(ScreensaverShow.dream("gallery", APP))
                && PHOTOS.equals(ScreensaverShow.dream("photos", APP)) && CLOCK.equals(ScreensaverShow.dream("clock", APP)),
                "each token's dream: Lumen Home's sky, Gallery and Photos, the projector app's clock");
        check(ScreensaverShow.dream("other", APP) == null && ScreensaverShow.dream(null, APP) == null && ScreensaverShow.dream("Sky", APP) == null,
                "no dream for another text");
        check("sky".equals(ScreensaverShow.token(SKY)) && "gallery".equals(ScreensaverShow.token(GALLERY))
                && "photos".equals(ScreensaverShow.token(PHOTOS)) && "clock".equals(ScreensaverShow.token(CLOCK)), "the token of each dream");
        check("clock".equals(ScreensaverShow.token("org.lumen.projector/.dream.ClockDream")), "the short form pkg/.Cls");
        check("clock".equals(ScreensaverShow.token("org.other.projector/org.lumen.projector.dream.ClockDream")), "the clock of another projector app");
        check("gallery".equals(ScreensaverShow.token(" " + GALLERY + " ," + SKY)), "a list: the first entry, trimmed");
        check(ScreensaverShow.token(SKY.replace("Sky", "Sun")) == null && ScreensaverShow.token("com.android.dreams.basic/.Colors") == null,
                "another dream: none of the choices");
        check(ScreensaverShow.token(null) == null && ScreensaverShow.token("  ") == null && ScreensaverShow.token("garbage") == null
                && ScreensaverShow.token("/x") == null && ScreensaverShow.token("x/") == null, "unset or unreadable: none");
        check(ScreensaverShow.token("com.android.dreams.basic/.Colors," + SKY) == null, "only the first entry counts");
        check(ScreensaverShow.options(APP, d -> true).equals(Arrays.asList(ScreensaverShow.TOKENS)), "every dream installed: all four");
        check(ScreensaverShow.options(APP, d -> !d.equals(GALLERY) && !d.equals(CLOCK)).equals(List.of("sky", "photos")),
                "only the installed ones, in the row's order");
        check(ScreensaverShow.options(APP, d -> false).isEmpty(), "none installed: no choice");
        check(ScreensaverShow.normalize("a/.B").equals("a/a.B") && ScreensaverShow.normalize(" a/b ").equals("a/b")
                && ScreensaverShow.normalize("ab") == null && ScreensaverShow.normalize(null) == null, "normalize as ComponentName");
    }
}
