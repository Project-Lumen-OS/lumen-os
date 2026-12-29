// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.projector.Screen.GUARD;
import static org.lumen.projector.Screen.HOME;
import static org.lumen.projector.Screen.INSTALLER;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.ProjectorFeatures.LensPositions;
import org.lumen.projector.Family;
import org.lumen.projector.Screen;
import org.lumen.projector.eye.EyeCover.Front;
import org.lumen.projector.geometry.FocusPanel;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.NetworkSteps;
import org.lumen.projector.home.PanelRequestReceiver;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.projector.parts.uniformity.ColorUniformityActivity;
import org.lumen.projector.ui.ActivityPanelHost;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelActivity;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.x50.projector.SourceReceiver;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/**
 * What opens while LumenEyeGuard covers the picture of an MT9681 projector: the eye card and nothing else, whoever asks. While the app
 * in front cannot be read, nothing opens at all. The keys: Mt9681KeysTest.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class EyeCoverTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final String own = app.getPackageName();

    @Before public void aProjector() {
        Screen.ofX50();
    }

    private void screen(String... packages) { Screen.show(app, packages); }

    private List<String> started() { return Screen.started(app); }

    private static Front front(String own, String... tops) {
        List<String> l = new ArrayList<>();
        for (String t : tops) l.add(t);
        return EyeCover.of(l, own);
    }

    // ------------------------------------------------------------------ the rule
    @Test public void aKnownAppInFrontIsOpen() {
        assertThat(front(own, HOME)).isEqualTo(Front.OPEN);
        assertThat(front(own, "com.android.tv.settings", HOME)).isEqualTo(Front.OPEN);
        assertThat(front(own, INSTALLER, HOME)).isEqualTo(Front.OPEN);
    }

    @Test public void theEyeProtectionInFrontIsTheCover() {
        assertThat(front(own, GUARD, HOME)).isEqualTo(Front.COVER);
        assertThat(front(own, GUARD, INSTALLER)).isEqualTo(Front.COVER);
    }

    /** The cover shows through the eye card and through a page that asks while it starts. */
    @Test public void aWindowOfThisAppIsLookedThrough() {
        assertThat(front(own, own, GUARD, HOME)).isEqualTo(Front.COVER);
        assertThat(front(own, own, own, GUARD)).isEqualTo(Front.COVER);
        assertThat(front(own, own, HOME, GUARD)).isEqualTo(Front.OPEN);
    }

    @Test public void whatCannotBeReadIsUnknown() {
        assertThat(front(own, own)).isEqualTo(Front.UNKNOWN);                     // nobody says what is under it
        assertThat(EyeCover.of(null, own)).isEqualTo(Front.UNKNOWN);
        assertThat(front(own)).isEqualTo(Front.UNKNOWN);
        assertThat(front(own, (String) null)).isEqualTo(Front.UNKNOWN);
        assertThat(front(own, "", HOME)).isEqualTo(Front.UNKNOWN);
        assertThat(front(own, own, null, HOME)).isEqualTo(Front.UNKNOWN);
    }

    /** The recent apps ask while they are in front themselves: what counts is under them. */
    @Test public void theRecentAppsAndTheVoiceSeeTheCover() {
        screen(own, GUARD, HOME);
        assertThat(Family.eyeCovered(app)).isTrue();
        screen(own, HOME);
        assertThat(Family.eyeCovered(app)).isFalse();
        screen(own);
        assertThat(Family.eyeCovered(app)).isTrue();
    }

    /** What the network API moves without a screen: the picture stays as it is while it covers somebody near the lens. */
    @Test public void nothingMovesUnderTheCover() {
        screen(GUARD, HOME);
        assertThat(NetworkSteps.busy(app)).isEqualTo(LensPositions.EYE_PROTECTION);
        screen(own);
        assertThat(NetworkSteps.busy(app)).isEqualTo(LensPositions.EYE_PROTECTION);      // nobody knows
        screen(HOME);
        assertThat(NetworkSteps.busy(app)).isNull();
        GeometryOwner.opened(GeometryOwner.Tool.CORNERS, this);
        assertThat(NetworkSteps.busy(app)).isEqualTo(LensPositions.SCREEN_OPEN);
        GeometryOwner.closed(this);
    }

    @Test public void theLayersOverAGameGoUnderTheCoverAndUnderAnythingUnknown() {
        assertThat(EyeCover.up(Front.COVER)).isTrue();
        assertThat(EyeCover.up(Front.OPEN)).isFalse();
        assertThat(EyeCover.up(Front.UNKNOWN)).isNull();
    }

    @Test public void theFrontIsReadFromTheRunningTasks() {
        assertThat(EyeCover.front(app)).isEqualTo(Front.UNKNOWN);                 // Android names no task
        screen(GUARD, HOME);
        assertThat(EyeCover.front(app)).isEqualTo(Front.COVER);
        assertThat(EyeCover.allows(app, "a page")).isFalse();
        screen(own, GUARD, HOME);
        assertThat(EyeCover.front(app)).isEqualTo(Front.COVER);
        screen(HOME);
        assertThat(EyeCover.allows(app, "a page")).isTrue();
        screen((String) null);
        assertThat(EyeCover.front(app)).isEqualTo(Front.UNKNOWN);
        assertThat(EyeCover.allows(app, "a page")).isFalse();
    }

    /** The rule names another app of the image: under any other name its cover would be an app like any other. */
    @Test public void theCoverIsLumenEyeGuard() throws Exception {
        String manifest = Files.readString(Path.of(System.getProperty("lumen.root"), "vendors/xgimi/apps/eyeguard/AndroidManifest.xml"));
        assertThat(manifest).contains("package=\"" + EyeCover.GUARD + "\"");
    }

    // ------------------------------------------------------------------ requests and pages
    private void request(String extra, String value) {
        new PanelRequestReceiver().onReceive(app, new Intent(MenuRequest.SHOW_PANEL).putExtra(extra, value));
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** They open only from their row, which knows whether the model has them. */
    @Test public void theCornersAreOnTheKeystonePageOfTheMenu() {
        screen(HOME);
        QuickPanel.show(app, QuickPanel.MANUAL_KEYSTONE);
        assertThat(started()).containsExactly("PanelActivity");
    }

    @Test public void aMenuRequestOverTheCoverIsTheEyeCard() {
        screen(GUARD, HOME);
        request("section", "picture");
        assertThat(started()).containsExactly("EyeCardActivity");
        QuickPanel.show(app, null);
        assertThat(started()).containsExactly("EyeCardActivity");
        QuickPanel.show(app, FeatureId.INPUT.id);
        request("action", "autofocus");
        new SourceReceiver().onReceive(app, new Intent(SourceReceiver.ACTION));
        assertThat(FocusPanel.open(app, null)).isFalse();
        assertThat(started()).isEmpty();
    }

    @Test public void aRequestOverAnUnknownAppOpensNothing() {
        screen((String) null);
        request("section", "eye");
        new SourceReceiver().onReceive(app, new Intent(SourceReceiver.ACTION));
        assertThat(started()).isEmpty();
    }

    /** A page is on top of the tasks when it asks, so the cover is the second one. */
    @Test public void aPageClosesAtOnceOverTheCover() {
        screen(own, HOME);
        assertThat(Robolectric.buildActivity(ColorUniformityActivity.class).create().get().isFinishing()).isFalse();
        screen(own, GUARD, HOME);
        assertThat(Robolectric.buildActivity(ColorUniformityActivity.class).create().get().isFinishing()).isTrue();
    }

    @Test public void theMenuWindowAsksTheSameRule() {
        Panel menu = menu();
        screen(GUARD, HOME);
        assertThat(MenuHost.host(app).show(menu)).isFalse();
        assertThat(started()).isEmpty();
        screen(HOME);
        assertThat(MenuHost.host(app).show(menu)).isTrue();
        assertThat(started()).containsExactly("PanelActivity");
    }

    /** Who cannot say what is in front must not open the way over the cover. */
    @Test public void aRuleThatFailsShowsNothing() {
        ActivityPanelHost host = ActivityPanelHost.install(app, (c, text) -> { }, () -> { throw new IllegalStateException("the tasks cannot be read"); });
        assertThat(host.show(menu())).isFalse();
        assertThat(host.current()).isNull();
        assertThat(started()).isEmpty();
    }

    // ------------------------------------------------------------------ windows over all others
    /** The windows of the app that Android draws over every activity, and with them over the cover. */
    private static List<Integer> overEverything() {
        List<Integer> out = new ArrayList<>();
        for (WindowManager.LayoutParams lp : ReflectionHelpers.<List<WindowManager.LayoutParams>>getField(WindowManagerGlobal.getInstance(), "mParams")) {
            if (lp.type >= WindowManager.LayoutParams.FIRST_SYSTEM_WINDOW) out.add(lp.type);
        }
        return out;
    }

    private static Panel menu() {
        return new Panel() {
            @Override public View onCreateView(Context c) { return new View(c); }
        };
    }

    @Test public void theMenuIsAnActivityThatTheCoverCanLieOver() {
        screen(HOME);
        assertThat(MenuHost.host(app).show(menu())).isTrue();
        assertThat(started()).containsExactly("PanelActivity");
        PanelActivity window = Robolectric.buildActivity(PanelActivity.class).setup().get();
        assertThat(MenuHost.host(app).current().isShowing()).isTrue();
        assertThat(window.isFinishing()).isFalse();
        assertThat(overEverything()).isEmpty();
    }

    /** The crosshair and the frame counter of a game are the only layers over other apps, and they go before anybody is blinded by them. */
    @Test public void theLayersOverAGameLeaveTheScreenForTheCoverAndForAnythingUnknown() {
        View crosshair = new View(app), counter = new View(app);
        screen(HOME);
        MenuHost.host(app).addStatic(crosshair, layer());
        assertThat(overEverything()).hasSize(1);
        screen(GUARD, HOME);
        MenuHost.host(app).addStatic(counter, layer());
        assertThat(overEverything()).isEmpty();
        screen((String) null);
        MenuHost.host(app).addStatic(counter, layer());
        assertThat(overEverything()).isEmpty();
        screen(HOME);
        MenuHost.host(app).addStatic(counter, layer());
        assertThat(overEverything()).hasSize(2);
        MenuHost.host(app).removeStatic(crosshair);
        MenuHost.host(app).removeStatic(counter);
        assertThat(overEverything()).isEmpty();
    }

    private static WindowManager.LayoutParams layer() { return new WindowManager.LayoutParams(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY); }
}
