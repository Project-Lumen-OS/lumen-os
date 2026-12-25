// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** Which screensaver an update replaces with the Gallery of Lumen Home, once: every earlier default, and never the choice of the user. */
public final class DreamDefaultsTest {
    private static final String SKY = DreamDefaults.SKY, CLOCK = DreamDefaults.CLOCK, IDLE = DreamDefaults.IDLE;
    private static final String PHOTOS = DreamDefaults.PHOTOS, GALLERY = DreamDefaults.GALLERY;
    private static final String COLORS = "com.android.dreams.basic/com.android.dreams.basic.Colors";
    private static final String BACKDROP = "com.google.android.backdrop/com.google.android.backdrop.Backdrop";
    private static final String DESKCLOCK = "com.google.android.deskclock/com.android.deskclock.Screensaver";
    private static final String USERS = "com.example.photos/com.example.photos.PhotoDream";

    @Test void anEarlierDefaultBecomesTheGallery() {
        assertWithMessage("unset").that(DreamDefaults.active(null, true)).isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("blank").that(DreamDefaults.active("  ", true)).isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("v1 clock").that(DreamDefaults.active(CLOCK, true)).isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("v1 clock, short form")
                .that(DreamDefaults.active("org.lumen.projector/.dream.ClockDream", true))
                .isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("BasicDreams Colors").that(DreamDefaults.active(COLORS, true)).isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("Colors, short form").that(DreamDefaults.active("com.android.dreams.basic/.Colors", true)).isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("Backdrop").that(DreamDefaults.active(BACKDROP, true)).isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("DeskClock").that(DreamDefaults.active(DESKCLOCK, true)).isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("list of earlier defaults").that(DreamDefaults.active(COLORS + "," + CLOCK, true)).isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("unreadable").that(DreamDefaults.active("garbage", true)).isEqualTo(DreamActive.DEFAULT);
    }

    @Test void theSkyOfLumenHomeWasADefaultToo() {
        assertWithMessage("sky (the 1.0.1 default) -> gallery").that(DreamDefaults.active(SKY, true)).isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("sky, short form -> gallery").that(DreamDefaults.active("org.lumen.home/.sky.SkyDreamService", true)).isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("sky first in a list of earlier defaults -> gallery").that(DreamDefaults.active(SKY + "," + CLOCK, true)).isEqualTo(DreamActive.DEFAULT);
        assertWithMessage("gallery").that(DreamDefaults.active(GALLERY, true)).isEqualTo(DreamActive.ALREADY);
        assertWithMessage("gallery, short form")
                .that(DreamDefaults.active("org.lumen.home/.photos.GalleryDreamService", true))
                .isEqualTo(DreamActive.ALREADY);
        assertWithMessage("sky with the user's dream: kept").that(DreamDefaults.active(SKY + "," + USERS, true)).isEqualTo(DreamActive.KEEP);
    }

    @Test void theChoiceOfTheUserIsNeverReplaced() {
        assertWithMessage("user's dream").that(DreamDefaults.active(USERS, true)).isEqualTo(DreamActive.KEEP);
        assertWithMessage("user's dream in a list").that(DreamDefaults.active(COLORS + "," + USERS, true)).isEqualTo(DreamActive.KEEP);
        assertWithMessage("standby dream (off) is not an earlier default").that(DreamDefaults.active(IDLE, true)).isEqualTo(DreamActive.KEEP);
    }

    /** Only a projector without any gets the clock. */
    @Test void withoutLumenHomeTheOldRuleStays() {
        assertWithMessage("unset, no sky").that(DreamDefaults.active(null, false)).isEqualTo(DreamActive.CLOCK);
        assertWithMessage("v1 clock, no sky").that(DreamDefaults.active(CLOCK, false)).isEqualTo(DreamActive.KEEP);
        assertWithMessage("Colors, no sky").that(DreamDefaults.active(COLORS, false)).isEqualTo(DreamActive.KEEP);
        assertWithMessage("user's dream, no sky").that(DreamDefaults.active(USERS, false)).isEqualTo(DreamActive.KEEP);
    }

    /** What comes back when it is switched on again. */
    @Test void withTheScreensaverOffTheSavedOneIsReplaced() {
        assertWithMessage("off, nothing saved").that(DreamDefaults.savedToDefault("", true)).isTrue();
        assertWithMessage("off, saved null").that(DreamDefaults.savedToDefault(null, true)).isTrue();
        assertWithMessage("off, saved v1 clock").that(DreamDefaults.savedToDefault(CLOCK, true)).isTrue();
        assertWithMessage("off, saved Colors").that(DreamDefaults.savedToDefault(COLORS, true)).isTrue();
        assertWithMessage("off, saved standby dream").that(DreamDefaults.savedToDefault(IDLE, true)).isTrue();
        assertWithMessage("off, saved sky (an earlier default)").that(DreamDefaults.savedToDefault(SKY, true)).isTrue();
        assertWithMessage("off, saved gallery").that(DreamDefaults.savedToDefault(GALLERY, true)).isFalse();
        assertWithMessage("off, saved user's dream").that(DreamDefaults.savedToDefault(USERS, true)).isFalse();
        assertWithMessage("off, no sky").that(DreamDefaults.savedToDefault("", false)).isFalse();
        assertWithMessage("standby dream active").that(DreamDefaults.isIdle(IDLE)).isTrue();
        assertWithMessage("standby dream, short form").that(DreamDefaults.isIdle("org.lumen.projector/.dream.StandbyIdleDream")).isTrue();
        assertWithMessage("sky is not the standby dream").that(DreamDefaults.isIdle(SKY)).isFalse();
        assertWithMessage("unset is not the standby dream").that(DreamDefaults.isIdle(null)).isFalse();
    }

    @Test void photosAreOnlyEverChosenByTheUser() {
        assertWithMessage("photos is Lumen Home's").that(PHOTOS).isEqualTo("org.lumen.home/org.lumen.home.photos.PhotoDreamService");
        assertWithMessage("photos chosen stays").that(DreamDefaults.active(PHOTOS, true)).isEqualTo(DreamActive.KEEP);
        assertWithMessage("photos chosen, off: returns as photos").that(DreamDefaults.savedToDefault(PHOTOS, true)).isFalse();
        assertWithMessage("gallery is Lumen Home's").that(DreamDefaults.GALLERY).isEqualTo("org.lumen.home/org.lumen.home.photos.GalleryDreamService");
        assertWithMessage("gallery chosen stays").that(DreamDefaults.active(DreamDefaults.GALLERY, true)).isEqualTo(DreamActive.ALREADY);
        assertWithMessage("gallery chosen, off: returns as gallery").that(DreamDefaults.savedToDefault(DreamDefaults.GALLERY, true)).isFalse();
    }

    @Test void theNamesOfTheScreensavers() {
        assertWithMessage("normalize short").that(DreamDefaults.normalize(" org.lumen.home/.sky.SkyDreamService ")).isEqualTo(SKY);
        assertWithMessage("normalize full").that(DreamDefaults.normalize(CLOCK)).isEqualTo(CLOCK);
        assertWithMessage("normalize no class").that(String.valueOf(DreamDefaults.normalize("org.lumen.home/"))).isEqualTo("null");
        assertWithMessage("normalize no package").that(String.valueOf(DreamDefaults.normalize("/.Dream"))).isEqualTo("null");
    }
}
