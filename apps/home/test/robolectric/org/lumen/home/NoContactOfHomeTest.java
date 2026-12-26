// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import static com.google.common.truth.Truth.assertThat;

import android.provider.Settings;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.img.ImageLoader;
import org.lumen.home.photos.GalleryOfTest;
import org.lumen.privacy.NoContact;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** The switch "No contact with Lumen servers", asked by Home itself: its pictures and the photos of the Gallery. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = App.class)
public final class NoContactOfHomeTest {
    private static final String LUMEN = "photos.lumen-os.net";
    private final App app = (App) RuntimeEnvironment.getApplication();
    private final AskedHosts net = new AskedHosts();

    @Before
    public void theGalleryAsksALumenServerFirst() throws Exception {
        File assets = File.createTempFile("gallery", ".zip", app.getCacheDir());
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(assets))) {
            z.putNextEntry(new ZipEntry("assets/gallery/unsplash.conf"));
            z.write(("api=https://" + LUMEN + "/unsplash/").getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertThat(app.getAssets().addAssetPath(assets.getPath())).isNotEqualTo(0);
        Settings.Secure.putString(app.getContentResolver(), "screensaver_components", GalleryOfTest.component());
    }

    @After
    public void close() { net.close(); }

    private void picture(String url) {
        try {
            ReflectionHelpers.callInstanceMethod(new ImageLoader(app), "download", ClassParameter.from(String.class, url));
        } catch (RuntimeException e) {
            // no server behind the names of this test
        }
    }

    @Test
    public void withTheSwitchOnNoPictureComesFromALumenServer() {
        assertThat(NoContact.set(app, true)).isTrue();
        picture("https://" + LUMEN + "/art.jpg");
        picture("https://example.org/art.jpg");
        assertThat(net.asked()).containsExactly("example.org");
        assertThat(NoContact.set(app, false)).isTrue();
        picture("https://" + LUMEN + "/art.jpg");
        assertThat(net.asked()).containsExactly(LUMEN);
    }

    @Test
    public void withTheSwitchOnTheGalleryAsksNoLumenServer() {
        assertThat(NoContact.set(app, true)).isTrue();
        GalleryOfTest.refresh(app, new AtomicBoolean());
        assertThat(net.asked()).containsExactly("commons.wikimedia.org");
        assertThat(NoContact.set(app, false)).isTrue();
        GalleryOfTest.refresh(app, new AtomicBoolean());
        assertThat(net.asked()).containsExactly(LUMEN);
    }
}
