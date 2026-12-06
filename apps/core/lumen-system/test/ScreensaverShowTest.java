// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.app.DreamManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.provider.Settings;

import java.util.Arrays;
import java.util.List;

/**
 * ScreensaverShow (the Show choice: tokens, dreams, the active token, the list) and ScreensaverDreams (installed
 * dreams, their names, the read and the write) against map-backed Settings.Secure, PackageManager and DreamManager.
 */
public final class ScreensaverShowTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failed++;
    }

    static final String SKY = "org.lumen.home/org.lumen.home.sky.SkyDreamService";
    static final String GALLERY = "org.lumen.home/org.lumen.home.photos.GalleryDreamService";
    static final String PHOTOS = "org.lumen.home/org.lumen.home.photos.PhotoDreamService";
    static final String CLOCK = "org.lumen.projector/org.lumen.projector.dream.ClockDream";

    private static void install(String flat, String label, boolean dream) {
        ServiceInfo si = new ServiceInfo();
        si.permission = dream ? "android.permission.BIND_DREAM_SERVICE" : null;
        si.label = label;
        PackageManager.SERVICES.put(flat, si);
    }

    private static String comps() { return Settings.Secure.STRINGS.get("screensaver_components"); }

    public static void main(String[] a) {
        // ---- the shared list (Lumen OS 1.0.1 sky and clock, 1.1 Gallery and Photos between them)
        check(Arrays.equals(ScreensaverShow.TOKENS, new String[]{"sky", "gallery", "photos", "clock"}), "the Show order: sky, Gallery, Photos, clock");
        check(SKY.equals(ScreensaverShow.dream("sky")) && GALLERY.equals(ScreensaverShow.dream("gallery"))
                && PHOTOS.equals(ScreensaverShow.dream("photos")) && CLOCK.equals(ScreensaverShow.dream("clock")),
                "each token's dream: Lumen Home's sky, Gallery and Photos, the projector app's clock");
        check(ScreensaverShow.dream("other") == null && ScreensaverShow.dream(null) == null && ScreensaverShow.dream("Sky") == null,
                "no dream for another text");
        check("sky".equals(ScreensaverShow.token(SKY)) && "gallery".equals(ScreensaverShow.token(GALLERY))
                && "photos".equals(ScreensaverShow.token(PHOTOS)) && "clock".equals(ScreensaverShow.token(CLOCK)), "the token of each dream");
        check("clock".equals(ScreensaverShow.token("org.lumen.projector/.dream.ClockDream")), "the short form pkg/.Cls");
        check("gallery".equals(ScreensaverShow.token(" " + GALLERY + " ," + SKY)), "a list: the first entry, trimmed");
        check(ScreensaverShow.token(SKY.replace("Sky", "Sun")) == null && ScreensaverShow.token("com.android.dreams.basic/.Colors") == null,
                "another dream: none of the choices");
        check(ScreensaverShow.token(null) == null && ScreensaverShow.token("  ") == null && ScreensaverShow.token("garbage") == null
                && ScreensaverShow.token("/x") == null && ScreensaverShow.token("x/") == null, "unset or unreadable: none");
        check(ScreensaverShow.token("com.android.dreams.basic/.Colors," + SKY) == null, "only the first entry counts");
        check(ScreensaverShow.options(d -> true).equals(Arrays.asList(ScreensaverShow.TOKENS)), "every dream installed: all four");
        check(ScreensaverShow.options(d -> !d.equals(GALLERY) && !d.equals(CLOCK)).equals(List.of("sky", "photos")),
                "only the installed ones, in the row's order");
        check(ScreensaverShow.options(d -> false).isEmpty(), "none installed: no choice");
        check(ScreensaverShow.normalize("a/.B").equals("a/a.B") && ScreensaverShow.normalize(" a/b ").equals("a/b")
                && ScreensaverShow.normalize("ab") == null && ScreensaverShow.normalize(null) == null, "normalize as ComponentName");

        // ---- Android: the dreams of this unit (the X50 family has no clock dream: its app is not org.lumen.projector)
        Context c = new Context();
        install(SKY, "Live landscape", true);
        install(GALLERY, "Gallery", true);
        install(PHOTOS, "Photos", true);
        install(CLOCK, "Clock", false);                     // a service, but not a dream
        check(ScreensaverDreams.options(c).equals(List.of("sky", "gallery", "photos")), "installed dreams only: " + ScreensaverDreams.options(c));
        check(ScreensaverDreams.installed(c, SKY) && !ScreensaverDreams.installed(c, CLOCK) && !ScreensaverDreams.installed(c, "x/y")
                && !ScreensaverDreams.installed(c, null) && !ScreensaverDreams.installed(c, "garbage"), "installed: a bindable dream only");
        check("Gallery".contentEquals(ScreensaverDreams.label(c, GALLERY)) && ScreensaverDreams.label(c, "x/y") == null
                && ScreensaverDreams.label(c, null) == null, "the dream's own name, none when not installed");
        install(PHOTOS, "", true);
        check(ScreensaverDreams.label(c, PHOTOS) == null, "an empty name: none (the row's own fallback)");
        install(PHOTOS, "Photos", true);
        check(ScreensaverDreams.get(c) == null, "nothing stored: no choice");
        Settings.Secure.STRINGS.put("screensaver_components", SKY);
        check("sky".equals(ScreensaverDreams.get(c)), "the sky stored: sky");
        // the write: DreamManager first, then the read back
        DreamManager.calls = 0;
        check(ScreensaverDreams.set(c, "gallery") && GALLERY.equals(comps()) && DreamManager.calls == 1, "Gallery through DreamManager, read back");
        check(ScreensaverDreams.set(c, "photos") && PHOTOS.equals(comps()), "Photos, read back");
        DreamManager.IGNORE = true;
        check(!ScreensaverDreams.set(c, "sky") && PHOTOS.equals(comps()), "a write that did not stick: false (the read back)");
        DreamManager.IGNORE = false;
        DreamManager.REFUSE = true;
        check(ScreensaverDreams.set(c, "sky") && SKY.equals(comps()), "DreamManager refuses: the setting itself, read back");
        DreamManager.REFUSE = false;
        Context.DREAMS = null;
        check(ScreensaverDreams.set(c, "gallery") && GALLERY.equals(comps()), "no DreamManager: the setting itself");
        Context.DREAMS = new DreamManager();
        DreamManager.calls = 0;
        for (String bad : new String[]{"clock", "other", null, "", "Sky"}) {
            check(!ScreensaverDreams.set(c, bad) && GALLERY.equals(comps()) && DreamManager.calls == 0, "refused, nothing written: " + bad);
        }
        PackageManager.SERVICES.remove(PHOTOS);
        check(!ScreensaverDreams.set(c, "photos") && GALLERY.equals(comps()), "a dream that went: refused, nothing written");
        Settings.Secure.FAIL = true;
        check(!ScreensaverDreams.set(c, "sky") && ScreensaverDreams.get(c) == null && ScreensaverDreams.active(c) == null,
                "the provider refuses: false and no value");
        Settings.Secure.FAIL = false;
        System.out.println(failed == 0 ? "ScreensaverShowTest: all ok" : "ScreensaverShowTest: " + failed + " FAILED");
        if (failed != 0) System.exit(1);
    }
}
