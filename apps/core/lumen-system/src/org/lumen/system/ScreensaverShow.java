// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Which screensaver the projector shows: the Show choice of the menu's General page (settings.screensaver_show): Lumen
 * Home's living sky, Gallery and Photos and the projector app's clock, each offered only while installed as a dream. Plain Java (dreams as "pkg/cls" strings, no
 * Android call): the components, the token of the active one and the list; ScreensaverDreams reads and writes Android. The clock is a
 * part of the projector app, whose package is not the same on every projector: {@code app} below.
 */
public final class ScreensaverShow {
    public static final String SKY = "sky", GALLERY = "gallery", PHOTOS = "photos", CLOCK = "clock";
    /** The choices in the row's order (Lumen OS 1.0.1: the sky and the clock; 1.1: Gallery and Photos between them). */
    public static final String[] TOKENS = {SKY, GALLERY, PHOTOS, CLOCK};
    /** Their dreams in the order of TOKENS, as ComponentName.flattenToString writes them; the clock without its package. */
    private static final String[] DREAMS = {"org.lumen.home/org.lumen.home.sky.SkyDreamService",
            "org.lumen.home/org.lumen.home.photos.GalleryDreamService",
            "org.lumen.home/org.lumen.home.photos.PhotoDreamService",
            "/org.lumen.projector.dream.ClockDream"};

    private ScreensaverShow() { }

    /** The dream of a token ("pkg/cls") where the projector app is {@code app}, null for any other text. */
    public static String dream(String token, String app) {
        for (int i = 0; i < TOKENS.length; i++) if (TOKENS[i].equals(token)) return DREAMS[i].startsWith("/") ? app + DREAMS[i] : DREAMS[i];
        return null;
    }

    /**
     * The token of the active dream: the first entry of Settings.Secure screensaver_components (comma-separated, the
     * one Android starts), null for another dream, none, or an unreadable entry.
     */
    public static String token(String components) {
        if (components == null || components.trim().isEmpty()) return null;
        String first = normalize(components.split(",")[0]);
        if (first == null) return null;
        for (int i = 0; i < DREAMS.length; i++) if (DREAMS[i].startsWith("/") ? first.endsWith(DREAMS[i]) : DREAMS[i].equals(first)) return TOKENS[i];
        return null;
    }

    /** The choices whose dream {@code installed} accepts, in the row's order (the row has none when none is). */
    public static List<String> options(String app, Predicate<String> installed) {
        List<String> out = new ArrayList<>();
        for (String token : TOKENS) if (installed.test(dream(token, app))) out.add(token);
        return out;
    }

    /** "pkg/cls" as ComponentName.unflattenFromString reads it ("pkg/.Cls" = "pkg/pkg.Cls"); null if none. */
    public static String normalize(String flat) {
        if (flat == null) return null;
        String s = flat.trim();
        int i = s.indexOf('/');
        if (i <= 0 || i == s.length() - 1) return null;
        String pkg = s.substring(0, i), cls = s.substring(i + 1);
        if (cls.startsWith(".")) cls = pkg + cls;
        return pkg + "/" + cls;
    }
}
