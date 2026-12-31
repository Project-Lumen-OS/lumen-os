// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.projector.panel.MenuOnScreen.OK;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.graphics.drawable.ColorDrawable;
import android.provider.Settings;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.projector.R;
import org.lumen.remote.keys.KeyApps;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.util.ReflectionHelpers;

/** The installed apps as tiles of the quick menu. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class AppTilesTest {
    private static final String STORED = "{\"v\": 1, \"density\": \"tiles\", \"items\": [{\"id\": \"edit\", \"as\": \"round\"}, {\"id\": \"general\", \"as\": \"round\"},"
            + " {\"id\": \"app:a.film\", \"as\": \"wide\"}, {\"id\": \"picture\", \"as\": \"wide\"}], \"seen\": []}";

    private final TestProjector device = new TestProjector(FeatureId.PICTURE_MODE);
    private Application app;
    private MenuOnScreen screen;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}");
        device.holds.put(FeatureId.PICTURE_MODE, "movie");
        ReflectionHelpers.setStaticField(AppTiles.class, "known", Map.of());
        ReflectionHelpers.setStaticField(KeyApps.class, "door", (Executor) Runnable::run);
        install("a.film", "Films");
        install("b.music", "Music");
        install("org.lumen.setup", "Setup");
    }

    private void install(String pkg, String name) throws Exception {
        ActivityInfo a = new ActivityInfo();
        a.packageName = pkg;
        a.name = pkg + ".Main";
        a.exported = true;
        a.applicationInfo = new ApplicationInfo();
        a.applicationInfo.packageName = pkg;
        a.nonLocalizedLabel = name;                            // Lumen Home shows this one
        a.applicationInfo.nonLocalizedLabel = name + " for Android";
        a.applicationInfo.flags = ApplicationInfo.FLAG_INSTALLED;
        PackageInfo p = new PackageInfo();
        p.packageName = pkg;
        p.applicationInfo = a.applicationInfo;
        ShadowPackageManager pm = shadowOf(app.getPackageManager());
        pm.installPackage(p);
        pm.addOrUpdateActivity(a);
        pm.setApplicationIcon(pkg, new ColorDrawable(0xFF102030));
        IntentFilter f = new IntentFilter(Intent.ACTION_MAIN);
        f.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        f.addCategory(Intent.CATEGORY_DEFAULT);
        pm.addIntentFilterForActivity(new ComponentName(pkg, a.name), f);
    }

    private void start(String stored) throws Exception {
        Settings.Secure.putString(app.getContentResolver(), "lumen_quick_menu", stored);
        screen = new MenuOnScreen(app, AppStore.of(app, device, new OneThread())).show(null);
        read();
    }

    private static void read() throws Exception {
        ReflectionHelpers.<ExecutorService>getStaticField(AppTiles.class, "BG").submit(() -> { }).get();
        MenuOnScreen.idle(500);
    }

    private void open() throws Exception {
        screen.menu.dismiss();
        MenuOnScreen.idle(2_000);
        screen.show(null);
        read();
    }

    @After
    public void close() { screen.close(); }

    private List<String> card() {
        List<String> out = new ArrayList<>();
        for (CardTile t : MenuOnScreen.all(screen.root(), CardTile.class)) out.add(t.key);
        return out;
    }

    @Test
    public void okOpensTheAppOnceTheMenuIsGone() throws Exception {
        start(STORED);
        assertThat(screen.tile("app:a.film").title().toString()).isEqualTo("Films");
        assertThat(screen.menu.quick.icon("app:a.film").coloured()).isTrue();
        assertThat(screen.tile("app:a.film").requestFocus()).isTrue();
        screen.press(OK);
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
        MenuOnScreen.idle(2_000);
        assertThat(screen.menu.isShowing()).isFalse();
        assertThat(shadowOf(app).getNextStartedActivity().getComponent().getPackageName()).isEqualTo("a.film");
    }

    /** The app goes, and its tile with it. Its place is kept in the stored menu, and an app that is installed again stands there again. */
    @Test
    public void anAppThatIsGoneLeavesItsPlace() throws Exception {
        start(STORED);
        assertThat(card()).containsExactly("edit", "general", "app:a.film", "picture").inOrder();
        shadowOf(app.getPackageManager()).removePackage("a.film");
        open();
        assertThat(card()).containsExactly("edit", "general", "picture").inOrder();
        assertThat(Settings.Secure.getString(app.getContentResolver(), "lumen_quick_menu")).isEqualTo(STORED);
        install("a.film", "Films");
        open();
        assertThat(card()).containsExactly("edit", "general", "app:a.film", "picture").inOrder();
    }

    /** The pencil reads them all, without the helpers of the system, and lets go of what is not on the card. Nobody else pays for them. */
    @Test
    public void theEditorOffersEveryAppThatCanBeOpened() throws Exception {
        start(STORED.replace("app:a.film", "sound"));
        assertThat(ReflectionHelpers.<Map<?, ?>>getStaticField(AppTiles.class, "known")).isEmpty();
        assertThat(screen.tile("edit").requestFocus()).isTrue();
        CountDownLatch answer = new CountDownLatch(1);
        ReflectionHelpers.<ExecutorService>getStaticField(AppTiles.class, "BG").submit(() -> answer.await(1, TimeUnit.MINUTES));
        screen.press(OK);
        QuickEditSheet sheet = MenuOnScreen.all(screen.root(), QuickEditSheet.class).get(0);
        assertThat(sheet.pick("app:a.film")).isNull();
        View mode = sheet.pick("picture.mode");
        assertThat(mode).isNotNull();
        answer.countDown();
        read();
        assertWithMessage("the apps have come, and no other line was made again for them").that(sheet.pick("picture.mode")).isSameInstanceAs(mode);
        assertThat(sheet.pick("app:a.film")).isNotNull();
        assertThat(sheet.pick("app:b.music")).isNotNull();
        assertThat(sheet.pick("app:org.lumen.setup")).isNull();
        assertWithMessage("the short group is for the rest").that(sheet.pick("often.app:a.film")).isNull();
        assertThat(sheet.focused()).startsWith("often.");
        assertThat(sheet.pick("app:b.music").requestFocus()).isTrue();
        screen.press(OK, OK, MenuOnScreen.BACK);
        read();
        assertThat(card()).contains("app:b.music");
        assertThat(ReflectionHelpers.<Map<?, ?>>getStaticField(AppTiles.class, "known").keySet()).containsExactly("app:b.music");
    }
}
