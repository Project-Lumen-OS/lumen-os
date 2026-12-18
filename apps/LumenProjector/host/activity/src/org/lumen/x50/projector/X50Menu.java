// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hal.HashRule;
import org.lumen.projector.cec.EarcLink;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.ui.ActivityPanelHost;
import org.lumen.projector.ui.CoverLayers;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.PagedPanel;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.ScreenReturnActivity;
import org.lumen.ui.TvFocus;

import java.util.List;
import java.util.function.Consumer;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The X50 side of the shared quick menu D (apps/core/lumen-menu): the core's
 * panel/ProjectorMenu owns the one MenuController (Family.menuFeatures / menuPages / menuHost name this class) with the X50 adapter (Mt9681Features over Gmpf on its own HAL thread), the X50 pages inside the menu (X50MenuPages:
 * sleep timer, remote pairing) and the ACTIVITY host (ActivityPanelHost + org.lumen.projector.ui.PanelActivity: the
 * same views in a translucent activity of this app, never an overlay window: LumenEyeGuard's black cover stays the top
 * window). Keys, Lumen Home and the screens' BACK reach it through KeyReceiver.openMenu / KeyReceiver.gear, which open
 * the old MenuActivity instead while the cover is in front (Menu.menuOver). The shared game menu lives in the same host
 * (installGameMenu). Main thread only.
 *
 * <p>Screens the menu opens (corners, zoom and shift, manual focus) come back to it with their own BACK
 * (KeyReceiver.openMenu on their row, Menu.sectionOf), so the menu's {@code back} callback is not kept here.
 */
public final class X50Menu {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** The menu's HAL thread (Gmpf refuses the main thread); one call at a time, in order. */
    private static final ExecutorService HAL = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-menu-d"));

    private static Mt9681Features sFeatures;

    private X50Menu() {}

    /** The menu's HAL thread: the app's light (X50LampOff) runs its calls in the same order as the menu's. */
    static Executor halThread() { return HAL; }

    static Executor mainThread() { return MAIN::post; }

    /** The menu's adapter (built with the menu): the serial console's writes go through the menu's own rows. */
    static org.lumen.menu.ProjectorFeatures features(Context c) {
        get(c);
        return sFeatures;
    }

    /** Shows a change made outside the menu (the serial console) when the menu is open. */
    static void refreshIfShowing() {
        MenuController m = ProjectorMenu.built();
        if (m != null) m.refreshIfShowing();
    }

    /**
     * The menu: the core's panel/ProjectorMenu, built on first use and again after a locale change (its texts are read
     * when it is built) with this family's adapter, pages and window host (Family.menuFeatures, menuPages, menuHost).
     */
    static MenuController get(Context c) {
        return ProjectorMenu.get(c);
    }

    /** Family.menuFeatures: the X50 adapter on the menu's HAL thread with the Android side of this app. */
    public static org.lumen.menu.ProjectorFeatures newFeatures(Context app) {
        Gmpf g = new Gmpf();
        AndroidSide side = new AndroidSide(app);
        Mt9681Features f = new Mt9681Features(g, g, g, g, g, g, g, SystemProperties::set, App.bootModel(),
                SystemProperties.get(HashRule.FIRMWARE_PROP, ""), HAL, MAIN::post, side,
                MenuController.profile(app).options(FeatureId.EYE));      // the eye switch or its modes: the menu layer
        sFeatures = f;
        Log.i(App.TAG, "quick menu D built (activity host, " + App.bootModel() + ")");
        return f;
    }

    /**
     * The one activity host of the app (the quick menu D and the game menu): every new panel past the same front check
     * as the keys, never over LumenEyeGuard's cover, nothing when the activity in front is unknown (also for paths that
     * do not start at a key, e.g. the game menu's first show).
     */
    public static ActivityPanelHost host(Context c) {
        Context app = c.getApplicationContext();
        ActivityPanelHost h = ActivityPanelHost.install(app, (ctx, text) -> TvFocus.toast(ctx, text, false), new ActivityPanelHost.Gate() {
            @Override public boolean mayShow() { return Menu.menuOver(KeyReceiver.topPackage(app)) == GearOpen.QUICK; }

            /** The app in front, so a menu over the HDMI input survives the input's own restart (lumen-menu Rehost). */
            @Override public String front() { return KeyReceiver.topPackage(app); }

            /** The home screen: a menu over it closes on HOME instead of coming back (lumen-menu Rehost). */
            @Override public String home() { return KeyReceiver.homePackage(app); }
        });
        if (!h.hasStaticLayers()) h.setLayers(new CoverLayers(app, () -> eyeCoverUp(KeyReceiver.topPackage(app))));
        return h;
    }

    /** LumenEyeGuard's package: its black CoverActivity is the eye-protection blank (no layer may stay over it). */
    static final String EYE_GUARD = "org.lumen.x50.eyeguard";

    /** The cover rule of the layers over the game: the eye guard in front = up, unknown front = null (layers off). */
    static Boolean eyeCoverUp(String top) { return top == null ? null : EYE_GUARD.equals(top); }

    /**
     * App.onCreate (X50 only): the shared game menu with the X50 calls (X50GameIo) in this host. Its watcher ticks every
     * 3 s and reads the HAL and CEC only while an HDMI session is on screen (GameBridge.activePort, no call); the held
     * gear reaches it through MenuController.onGearLong (profile keys.gear_long game_menu).
     */
    static void installGameMenu(Context c) {
        Context app = c.getApplicationContext();
        ProjectorMenu.installGameMenu(app);                     // X50GameIo in the activity host (Family)
        org.lumen.signal.SignalPanel.install(app, new X50SignalReader(), new org.lumen.projector.panel.MenuSignalText());
        org.lumen.sensors.SensorPanel.install(app, new X50SensorReader());
        org.lumen.wallcolor.WallColor.install(app, new X50WallColor());
        Log.i(App.TAG, "game menu installed (activity host, HDMI 1..3)");
    }

    /** The menu on a section (lumen-menu MenuSpec key; null = the card, "general" = All settings, "lamp" = light bar). */
    static void show(Context c, String section) {
        get(c).show(section);
    }

    /** The whole page of a section above its popup (lumen-menu MenuController.showPage; the RS30 PRO_SETTING key). */
    static void showPage(Context c, String section) {
        get(c).showPage(section);
    }

    /** Gear short press: the user's choice, the card or Picture settings (MenuController.onGearShort), or closes it. */
    static void gearShort(Context c) {
        get(c).onGearShort();
    }

    /** Gear long press: the profile's long gear action (the game menu while game mode runs), else {@code fallback}. */
    static void gearLong(Context c, Runnable fallback) {
        ProjectorMenu.gearLong(c, fallback);
    }

    /** The Android side of Mt9681Features: screens, Android pages, the sound output path, the stock questions. */
    static final class AndroidSide implements Mt9681Features.Host {
        private final Context app;
        /** The menu of a walk that builds its own (test/ui); the app's menu is the core's ProjectorMenu. */
        MenuController menu;

        AndroidSide(Context app) {
            this.app = app;
        }

        /** The lens memory's own copies and options in the app's preferences, shared with the list page. */
        @Override public LensMemory.Store lensStore() {
            return LensMemoryActivity.store(app);
        }

        @Override public boolean open(FeatureId screen, Runnable back) {
            switch (screen) {
                case KEYSTONE_MANUAL:
                    return start(new Intent(app, CornerActivity.class).putExtra(CornerActivity.EXTRA_FROM_MENU, true));
                case ZOOM:
                    return start(new Intent(app, LensActivity.class).putExtra(LensActivity.EXTRA_FROM_MENU, true));
                case ZOOM_MOVE:
                    MoveActivity.sBack = back;
                    return start(new Intent(app, MoveActivity.class));
                case KEYSTONE_ROTATION:
                    RotateActivity.sBack = back;
                    return start(new Intent(app, RotateActivity.class));
                case ZOOM_MEMORY:
                    LensMemoryActivity.sBack = back;
                    return start(new Intent(app, LensMemoryActivity.class));
                case PICTURE_DB_SUBTITLE_TOP:
                case PICTURE_DB_SUBTITLE_BOTTOM:
                    SubtitleMaskActivity.sBack = back;
                    return start(new Intent(app, SubtitleMaskActivity.class).putExtra(SubtitleMaskActivity.EXTRA_REGION,
                            screen == FeatureId.PICTURE_DB_SUBTITLE_TOP ? SubtitleMask.TOP : SubtitleMask.BOTTOM));
                case KEYSTONE_COLOR_UNIFORMITY:
                    ColorUniformityActivity.sBack = back;
                    return start(new Intent(app, ColorUniformityActivity.class));
                case FOCUS_MANUAL:
                    return FocusActivity.openFromMenu(app);
                case SETTINGS_SYSTEM:
                    return ScreenReturnActivity.androidSettings(app, back);
                case MIRRORING:
                    return false;                                // the menu's own popup over the receiver, not a screen
                default:
                    return false;                                // sleep timer, remote, HDMI-CEC: pages in the menu
            }
        }

        @Override public int hdmiPort() { return GameBridge.activePort(); }

        @Override public void autoFocus() {
            KeyReceiver.focusNotice(app);
            KeyReceiver.autoFocus(app);
        }

        @Override public List<String> soundOutputs() { return AudioOutput.rows(app); }

        @Override public String soundOutput() { return AudioOutput.kind(app); }

        @Override public void soundOutputSet(String kind) { AudioOutput.choose(app, kind); }

        @Override public String soundFormat() { return AudioOutput.format(app); }

        @Override public void soundFormatSet(String wire) { AudioOutput.chooseFormat(app, wire); }

        @Override public void earcChanged(boolean on) { EarcLink.userChanged(on); }

        @Override public void pause(long ms) { SystemClock.sleep(ms); }

        @Override public void later(Runnable r, long ms) { MAIN.postDelayed(r, ms); }

        @Override public void lampOff(Consumer<Result> cb) { X50LampOff.get(app).run(cb); }

        @Override public void menuChanged() {
            MAIN.post(() -> { MenuController menu = menu(); if (menu != null) menu.refreshIfShowing(); });
        }

        /**
         * A stored lens position may not be recalled while a tool screen of the app owns the remote (zoom and shift,
         * corners, rotation, manual focus: KeyTools), while a geometry page still owes the vendor its close
         * (GeometryOwed: the screen displacement page after its first key) or while the focus motor may move.
         */
        @Override public String lensBusy() {
            boolean busy = org.lumen.menu.KeyTools.front() != null || GeometryOwed.any() || Focuser.isMoving();
            return busy ? org.lumen.menu.ProjectorFeatures.LensPositions.SCREEN_OPEN : null;
        }

        /**
         * The motors the app's screens move here: the focus (FocusActivity), the zoom (LensActivity's zoom page, where
         * the menu has the zoom row) and the lens shift of its shift page, the stock zoom_and_optical_shift screen of the
         * X50 and TITAN trees; the RS30 trees put the screen displacement with the pan-tilt head there instead (zoom.move,
         * MoveActivity), which moves the picture and the head, not a lens: no shift steps.
         */
        @Override public java.util.Set<String> lensMotors() {
            ModelMenu m = ModelMenu.of(App.bootModel());
            boolean zoom = !m.absent().contains(FeatureId.ZOOM);           // the family's row, absent on the MIRA line
            java.util.Set<String> out = new java.util.LinkedHashSet<>();
            out.add(org.lumen.menu.ProjectorFeatures.LensSteps.FOCUS);
            if (zoom) out.add(org.lumen.menu.ProjectorFeatures.LensSteps.ZOOM);
            if (zoom && !m.has(FeatureId.ZOOM_MOVE)) out.add(org.lumen.menu.ProjectorFeatures.LensSteps.SHIFT);
            return out;
        }

        /** The focus steps on Focuser's thread (the stock settings' pulse), zoom and shift on LensActivity's (DirectLens). */
        @Override public Result lensStep(String motor, String dir, int steps) {
            if (org.lumen.menu.ProjectorFeatures.LensSteps.FOCUS.equals(motor)) {
                int d = org.lumen.menu.ProjectorFeatures.LensSteps.NEAR.equals(dir) ? Hal.FOCUS_NEAR
                        : org.lumen.menu.ProjectorFeatures.LensSteps.FAR.equals(dir) ? Hal.FOCUS_FAR : -1;
                if (d < 0) return Result.failed(null);
                return Focuser.pulse(d, steps) == steps ? Result.done(null) : Result.failed(null);
            }
            return LensActivity.direct(motor, dir, steps);
        }

        /**
         * The stock question inside the open menu (the old menu's dialog texts, MenuController.confirm: focus on
         * Cancel, or on OK where the stock dialog starts there, Menu.okFirst); no open menu = no. Cancel only goes
         * back: the section page reads its values again when it shows.
         */
        @Override public void confirm(String text, Runnable yes, Runnable no) {
            String[] q = Menu.question(text);
            MenuController m = menu();
            if (q == null || m == null || !m.isShowing()) {
                Log.i(App.TAG, "question " + text + " not asked: nothing written");
                no.run();
                return;
            }
            Panel shown = m.host().current();
            if (Menu.okFirst(text) && shown instanceof PagedPanel) {
                m.push(okFirstPage((PagedPanel) shown, str(q[0]), str(q[1]), str(q[2]), yes));
                return;
            }
            m.confirm(str(q[0]), str(q[1]), str(q[2]), yes);
        }

        /** The page MenuController.confirm pushes (message, OK, Cancel), with the focus on OK. */
        private Page okFirstPage(PagedPanel panel, String title, String msg, String ok, Runnable yes) {
            Page p = DialogPanel.confirmPage(app, panel, title, msg, ok, app.getString(R.string.lumen_m_cancel), () -> {
                try {
                    yes.run();
                } catch (RuntimeException e) {
                    Log.e(App.TAG, "question " + title + ": OK failed", e);
                }
            });
            return p.setInitialFocus(msg != null ? 1 : 0);
        }

        private MenuController menu() {
            return menu != null ? menu : ProjectorMenu.built();
        }

        private String str(String name) {
            int id = app.getResources().getIdentifier(name, "string", app.getPackageName());
            return id == 0 ? name : app.getString(id);
        }

        private boolean start(Intent i) {
            try {
                app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (RuntimeException e) {
                Log.w(App.TAG, "menu: start " + i + ": " + e);
                return false;
            }
        }
    }
}
