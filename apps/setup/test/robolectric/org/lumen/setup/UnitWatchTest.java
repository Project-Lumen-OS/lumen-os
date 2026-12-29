// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.setup.steps.PictureStep;
import org.lumen.setup.steps.RemoteStep;
import org.lumen.setup.steps.Step;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowSystemProperties;

/** The first start of a projector: its projector app is still busy when the wizard asks for it the first time. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "en-w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class UnitWatchTest {
    @Before
    public void theWizard() throws Exception {
        NamedResources.use(R.class);
        NamedResources.texts(AppTexts.shown("", new File(System.getProperty("shared.res")), new File(System.getProperty("setup.res"))));
        Busy.there = false;
        Busy.picture = null;
        Robolectric.setupContentProvider(Busy.class, Bridge.AUTHORITY);
    }

    private static void until(BooleanSupplier there) throws Exception {
        for (long end = System.nanoTime() + 60_000_000_000L; !there.getAsBoolean() && System.nanoTime() < end; Thread.sleep(1)) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
        }
        assertThat(there.getAsBoolean()).isTrue();
    }

    /** Without the second question the picture of this projector could not be set up in the wizard at all. */
    @Test
    public void aProjectorAppThatIsLateIsFound() throws Exception {
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get();
        Step picture = new PictureStep(a);
        until(() -> Boolean.FALSE.equals(a.unit.bridgeOk));
        assertThat(picture.available()).isFalse();
        Busy.there = true;
        until(() -> Boolean.TRUE.equals(a.unit.bridgeOk) && a.unit.remoteConnected && a.unit.alice != null);
        assertThat(picture.available()).isTrue();
        assertThat(a.state.remoteSeen()).isTrue();
    }

    /** The step had five tiles there, and each of them would have answered that it cannot be done. */
    @Test
    public void aProjectorWhosePictureLumenDoesNotMoveHasNoStepForIt() throws Exception {
        Busy.there = true;
        Busy.picture = false;
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get();
        until(() -> Boolean.TRUE.equals(a.unit.bridgeOk));
        assertThat(new PictureStep(a).available()).isFalse();
    }

    private static View tile(View page, String name) {
        ArrayList<View> found = new ArrayList<>();
        page.findViewsWithText(found, name, View.FIND_VIEWS_WITH_TEXT);
        found.removeIf(v -> !name.contentEquals(((TextView) v).getText()));
        assertWithMessage(name).that(found).hasSize(1);
        return (View) found.get(0).getParent();
    }

    /** A projector that adjusts its focus and no corners: the two tiles of the keystone could only answer that it cannot be done. */
    @Test
    public void aProjectorWithoutAKeystoneHasNoTilesForIt() {
        PictureStep step = new PictureStep(Robolectric.buildActivity(SetupActivity.class).setup().get());
        View page = step.createContent(), auto = tile(page, "Auto keystone"), manual = tile(page, "Manual keystone"), focus = tile(page, "Manual focus");
        for (Boolean keystone : new Boolean[] {null, false, true}) {
            Bundle said = new Bundle();
            said.putString("what", "hal");
            said.putBoolean("ready", true);
            if (keystone != null) said.putBoolean("keystone", keystone);
            step.onBridgeEvent(said);
            for (View tile : new View[] {auto, manual}) assertWithMessage("told " + keystone).that(tile.getVisibility()).isEqualTo(Boolean.FALSE.equals(keystone) ? View.GONE : View.VISIBLE);
            assertThat(focus.getVisibility()).isEqualTo(View.VISIBLE);
        }
    }

    /** The remote of another maker is paired with other keys, and nobody finds that out from the ones that are not told. */
    @Test
    public void theKeysToHoldAreThoseOfTheRemoteOfThisProjector() {
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get();
        assertThat(new RemoteStep(a).subtitle().toString()).contains("Back and Home");
        ShadowSystemProperties.override("ro.lumen.remote.pair", "settings_menu");
        assertThat(new RemoteStep(a).subtitle().toString()).contains("Settings and Menu");
    }

    public static final class Busy extends ContentProvider {
        static volatile boolean there;
        /** What the app says about the picture, null as one that says nothing. */
        static volatile Boolean picture;

        @Override public boolean onCreate() { return true; }

        @Override public Bundle call(String method, String arg, Bundle extras) {
            if (!there) return null;
            Bundle b = new Bundle();
            b.putBoolean("ok", true);
            b.putInt("version", Bridge.API);
            b.putBoolean("connected", true);
            b.putBoolean("enabled", true);
            if (picture != null) b.putBoolean("picture", picture);
            return b;
        }

        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

        @Override public String getType(Uri u) { return null; }

        @Override public Uri insert(Uri u, ContentValues v) { return null; }

        @Override public int delete(Uri u, String s, String[] a) { return 0; }

        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }
}
