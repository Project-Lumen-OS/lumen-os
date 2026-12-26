// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.DreamManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.ServiceInfo;
import android.provider.Settings;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** The screensavers of the image: which of them are installed, their names, and the choice through Android's dream manager. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = ScreensaverDreamsTest.Dreams.class)
public final class ScreensaverDreamsTest {
    private static final String SKY = "org.lumen.home/org.lumen.home.sky.SkyDreamService", GALLERY = "org.lumen.home/org.lumen.home.photos.GalleryDreamService",
            PHOTOS = "org.lumen.home/org.lumen.home.photos.PhotoDreamService", CLOCK = "org.lumen.projector/org.lumen.projector.dream.ClockDream";

    /** Android's dream manager writes the setting, refuses, or answers without having written. */
    @Implements(DreamManager.class)
    public static final class Dreams {
        enum Does { WRITE, REFUSE, NOTHING }

        static Does does;
        static int asked;

        @Implementation protected void __constructor__(Context c) {}

        @Implementation protected void setActiveDream(ComponentName dream) {
            asked++;
            if (does == Does.REFUSE) throw new SecurityException("no WRITE_DREAM_STATE");
            if (does == Does.WRITE) store(dream.flattenToString());
        }
    }

    private boolean manager = true;
    private final Context app = new ContextWrapper(RuntimeEnvironment.getApplication()) {
        @Override public String getPackageName() { return "org.lumen.projector"; }

        @Override public Object getSystemService(String name) {
            if (!name.equals("dream")) return super.getSystemService(name);
            return manager ? ReflectionHelpers.callConstructor(DreamManager.class, ClassParameter.from(Context.class, getBaseContext())) : null;
        }
    };

    private static void store(String dream) {
        Settings.Secure.putString(RuntimeEnvironment.getApplication().getContentResolver(), "screensaver_components", dream);
    }

    private String stored() { return Settings.Secure.getString(app.getContentResolver(), "screensaver_components"); }

    private void install(String flat, String label, boolean dream) {
        ComponentName name = ComponentName.unflattenFromString(flat);
        ServiceInfo s = new ServiceInfo();
        s.packageName = name.getPackageName();
        s.name = name.getClassName();
        s.permission = dream ? "android.permission.BIND_DREAM_SERVICE" : null;
        s.nonLocalizedLabel = label;
        s.enabled = true;
        s.applicationInfo = new ApplicationInfo();
        s.applicationInfo.packageName = s.packageName;
        s.applicationInfo.enabled = true;
        s.applicationInfo.flags = ApplicationInfo.FLAG_INSTALLED;
        shadowOf(app.getPackageManager()).addOrUpdateService(s);
    }

    @Before public void threeDreamsAndAServiceThatIsNone() {
        Dreams.does = Dreams.Does.WRITE;
        Dreams.asked = 0;
        install(SKY, "Live landscape", true);
        install(GALLERY, "Gallery", true);
        install(PHOTOS, "Photos", true);
        install(CLOCK, "Clock", false);
    }

    @Test public void onlyAnInstalledDreamIsOffered() {
        assertThat(ScreensaverDreams.options(app)).containsExactly("sky", "gallery", "photos").inOrder();
        assertThat(ScreensaverDreams.installed(app, SKY)).isTrue();
        for (String none : new String[] {CLOCK, "x/y", "garbage", null}) assertWithMessage("%s", none).that(ScreensaverDreams.installed(app, none)).isFalse();
    }

    @Test public void aDreamHasItsOwnName() {
        assertThat(ScreensaverDreams.label(app, GALLERY).toString()).isEqualTo("Gallery");
        assertThat(ScreensaverDreams.label(app, "x/y")).isNull();
        assertThat(ScreensaverDreams.label(app, null)).isNull();
        install(PHOTOS, "", true);
        assertWithMessage("an empty name is none").that(ScreensaverDreams.label(app, PHOTOS)).isNull();
    }

    @Test public void theChoiceGoesThroughTheDreamManagerAndIsReadBack() {
        assertThat(ScreensaverDreams.get(app)).isNull();
        store(SKY);
        assertThat(ScreensaverDreams.get(app)).isEqualTo("sky");
        assertThat(ScreensaverDreams.set(app, "gallery")).isTrue();
        assertThat(stored()).isEqualTo(GALLERY);
        assertThat(Dreams.asked).isEqualTo(1);
        Dreams.does = Dreams.Does.NOTHING;
        assertWithMessage("a write that did not stick").that(ScreensaverDreams.set(app, "sky")).isFalse();
        assertThat(stored()).isEqualTo(GALLERY);
    }

    @Test public void withoutTheDreamManagerTheSettingIsWritten() {
        Dreams.does = Dreams.Does.REFUSE;
        assertThat(ScreensaverDreams.set(app, "sky")).isTrue();
        assertThat(stored()).isEqualTo(SKY);
        manager = false;
        assertThat(ScreensaverDreams.set(app, "gallery")).isTrue();
        assertThat(stored()).isEqualTo(GALLERY);
    }

    @Test public void anythingElseWritesNothing() {
        store(GALLERY);
        shadowOf(app.getPackageManager()).removeService(ComponentName.unflattenFromString(PHOTOS));
        for (String bad : new String[] {"clock", "other", null, "", "Sky", "photos"}) {
            assertWithMessage("%s", bad).that(ScreensaverDreams.set(app, bad)).isFalse();
            assertThat(stored()).isEqualTo(GALLERY);
        }
        assertThat(Dreams.asked).isEqualTo(0);
    }

    @Test public void settingsThatRefuseAreNoValue() {
        manager = false;
        Context refusing = new Refusing(app);
        assertThat(ScreensaverDreams.set(refusing, "sky")).isFalse();
        assertThat(ScreensaverDreams.get(refusing)).isNull();
        assertThat(ScreensaverDreams.active(refusing)).isNull();
    }
}
