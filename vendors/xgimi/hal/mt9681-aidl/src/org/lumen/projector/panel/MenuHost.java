// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.audio.OutputState;
import org.lumen.audio.SoundOutput;
import org.lumen.hal.HashRule;
import org.lumen.hdmi.InputWindow;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.Mt9681Keys;
import org.lumen.projector.Mt9681Parts;
import org.lumen.projector.audio.Mt9681Peq;
import org.lumen.projector.cec.EarcLink;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.game.GameWrites;
import org.lumen.projector.game.Mt9681Game;
import org.lumen.projector.geometry.FitGuideActivity;
import org.lumen.projector.geometry.FocusPanel;
import org.lumen.projector.geometry.Focuser;
import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.hal.Clients;
import org.lumen.projector.hal.SoundGmpf;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.projector.picture.NarrowLight;
import org.lumen.projector.power.Mt9681LampOff;
import org.lumen.projector.ui.ActivityPanelHost;
import org.lumen.projector.ui.CoverLayers;
import org.lumen.projector.ui.ScreenReturnActivity;
import org.lumen.ui.TvFocus;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The MT9681 side of the shared menu (apps/core/lumen-menu, {@code Mt9681Menu}): the adapter Mt9681Features over Gmpf on a HAL
 * thread of the menu's own, the Android side of it, and the activity host of its windows (ActivityPanelHost +
 * org.lumen.projector.ui.PanelActivity: the same views in a translucent activity of this app, never an overlay window, so
 * LumenEyeGuard's black cover stays the top window). The game menu lives in the same host. Main thread only.
 */
public final class MenuHost {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** The menu's HAL thread (Gmpf refuses the main thread); one call at a time, in order. */
    private static final ExecutorService HAL = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-menu-hal"));

    private MenuHost() {}

    /** The menu's HAL thread: the app's light (Mt9681LampOff) runs its calls in the same order as the menu's. */
    public static Executor halThread() { return HAL; }

    public static Executor mainThread() { return MAIN::post; }

    /** The adapter on the menu's HAL thread with the Android side of this app. */
    public static ProjectorFeatures newFeatures(Context app) {
        return new Mt9681Features(new Clients(), SystemProperties::set, Unit.model(),
                SystemProperties.get(HashRule.FIRMWARE_PROP, ""), HAL, MAIN::post, new AndroidSide(app),
                MenuController.profile(app).options(FeatureId.EYE));      // the eye switch or its modes: the menu layer
    }

    /**
     * The one activity host of the app (the quick menu and the game menu): every new panel asks the eye cover rule
     * ({@link EyeCover}), also one that does not start at a key, e.g. the game menu's first show.
     */
    public static ActivityPanelHost host(Context c) {
        Context app = c.getApplicationContext();
        ActivityPanelHost h = ActivityPanelHost.install(app, (ctx, text) -> TvFocus.toast(ctx, text, false), new ActivityPanelHost.Gate() {
            @Override public boolean mayShow() { return EyeCover.allows(app, "menu window"); }

            /** The app in front, so a menu over the HDMI input survives the input's own restart (lumen-menu Rehost). */
            @Override public String front() {
                List<String> tops = EyeCover.tops(app);
                return tops == null || tops.isEmpty() ? null : tops.get(0);
            }

            /** The home screen: a menu over it closes on HOME instead of coming back (lumen-menu Rehost). */
            @Override public String home() { return homePackage(app); }
        });
        if (!h.hasStaticLayers()) h.setLayers(new CoverLayers(app, () -> EyeCover.up(EyeCover.front(app))));
        return h;
    }

    /** The package of the default home screen (Lumen Home), null when none resolves. */
    private static String homePackage(Context c) {
        try {
            ResolveInfo r = c.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
            return r == null || r.activityInfo == null ? null : r.activityInfo.packageName;
        } catch (RuntimeException e) {
            Log.w(Unit.TAG, "home screen: " + e);
            return null;
        }
    }

    /** The Android side of Mt9681Features: screens, Android pages, the sound output path. */
    static final class AndroidSide implements Mt9681Features.Host {
        private final Context app;

        AndroidSide(Context app) {
            this.app = app;
        }

        @Override public List<Mt9681Rows> sections(RowsEnv env) { return Mt9681Parts.rows(env); }

        @Override public Set<FeatureId> screens() {
            Set<FeatureId> all = Mt9681Parts.screens();
            all.addAll(EnumSet.of(FeatureId.FOCUS_MANUAL, FeatureId.SETTINGS_SYSTEM, FeatureId.SETTINGS_CEC));   // every model's
            return all;
        }

        @Override public ProjectorFeatures.LensPositions lens() { return Mt9681Parts.lens(app); }

        @Override public NarrowLight narrowLight() { return Mt9681Parts.narrowLight(); }

        @Override public boolean open(FeatureId screen, Runnable back) {
            switch (screen) {
                case FOCUS_MANUAL:
                    return FocusPanel.open(app, back);
                case SETTINGS_SYSTEM:
                    return ScreenReturnActivity.androidSettings(app, back);
                default:
                    return Mt9681Parts.open(app, screen, back);   // HDMI-CEC, the sleep timer and mirroring are pages in the menu, no screens
            }
        }

        @Override public int hdmiPort() {
            int port = InputWindow.get().port();
            return port == InputWindow.NONE ? -1 : port;
        }

        @Override public GameWrites game() { return Mt9681Game.writes(app); }

        @Override public void gameChosen(int mode) { Mt9681Game.chosen(mode); }

        @Override public Set<Integer> userModes() { return CustomPictures.ids(app); }

        @Override public void userModeMade(int id) { CustomPictures.made(id); }

        @Override public void autoFocus() { Mt9681Keys.autoFocus(app, true); }

        @Override public OutputState sound() { return SoundOutput.state(); }

        @Override public boolean chooseOutput(String kind) { return SoundOutput.choose(kind); }

        @Override public boolean chooseFormat(String format) { return SoundOutput.chooseFormat(format); }

        @Override public String equalizer(int mode, int process) { return PeqPage.value(app, mode, process, process == SoundGmpf.PROCESS_DTS); }

        @Override public void soundChanged(String why) { Mt9681Peq.afterRow(why); }

        @Override public void fitGuide() { FitGuideActivity.open(app); }

        @Override public void earcChanged(boolean on) { EarcLink.userChanged(on); }

        @Override public void pause(long ms) { SystemClock.sleep(ms); }

        @Override public void later(Runnable r, long ms) { MAIN.postDelayed(r, ms); }

        @Override public String text(int res) { return app.getString(res); }

        @Override public void lampOff(Consumer<Result> cb) { Mt9681LampOff.get(app).run(cb); }

        @Override public void menuChanged() { ProjectorMenu.moved(); }

        /**
         * Neither a stored lens position nor a step of the network API moves anything while a page of the app has the
         * remote or the motors, while an auto keystone runs, or while a motor whose stop got lost may still run.
         */
        @Override public String lensBusy() {
            return GeometryOwner.taken() ? ProjectorFeatures.LensPositions.SCREEN_OPEN : null;
        }

        @Override public java.util.Set<String> lensMotors() { return ModelMenu.of(Unit.model()).lensMotors(); }

        /** The focus steps on Focuser's thread (the stock settings' pulse), zoom and shift on the thread of their part (Mt9681Parts). */
        @Override public Result lensStep(String motor, String dir, int steps) {
            Object run = new Object();
            if (!GeometryOwner.take(GeometryOwner.Tool.STEPS, run)) {
                return Result.refused(ProjectorFeatures.LensPositions.SCREEN_OPEN, null);
            }
            try {
                return steps(motor, dir, steps);
            } finally {
                GeometryOwner.closed(run);
            }
        }

        private static Result steps(String motor, String dir, int steps) {
            if (ProjectorFeatures.LensSteps.FOCUS.equals(motor)) {
                int d = ProjectorFeatures.LensSteps.NEAR.equals(dir) ? GeometryHal.FOCUS_NEAR
                        : ProjectorFeatures.LensSteps.FAR.equals(dir) ? GeometryHal.FOCUS_FAR : -1;
                if (d < 0) return Result.failed(null);
                return Focuser.pulse(d, steps) == steps ? Result.done(null) : Result.failed(null);
            }
            return Mt9681Parts.lensStep(motor, dir, steps);
        }
    }
}
