// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.os.PowerManager;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.geometry.NetworkSteps;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.ui.theme.Theme;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.shadows.ShadowWindowManagerImpl;
import org.robolectric.util.ReflectionHelpers;

/**
 * Evenings with somebody in front of the lens, on any gmpf projector. The detector of the vendor is played as its library does it:
 * the command in its pipe, which the reader puts into a property before it answers, then the focus event (EyeRequest).
 */
final class Eyes {
    /** The projector of a family. */
    interface World {
        /** The vendor reports a focus event. */
        void event(int type, String value);

        /** {@code ms} go by. */
        void pass(long ms);

        /** The vendor process dies. The next one answers once {@link Vendor#up} is true again. */
        void die();

        /** What the vendor was sent since the last look. */
        List<String> sent();

        /** Its calls for the eye protection: a pattern of all, and of them: the light comes back, the switch goes off, is it on? */
        String calls();
        String light();
        String off();
        String isOn();
    }

    private static final String READER = "sys.lumen.nui_fifo", HEARD = "sys.lumen.eyecard", CUTOUT = "humdet_by_multtof_cutout";
    /** As quick as the vendor's own events, and as slow as one look at the reader. */
    private static final long AT_ONCE = 100, A_LOOK = 1_100;

    private final Application app;
    private final World world;

    /** Nobody is there yet. */
    Eyes(Application app, World world) {
        this.app = app;
        this.world = world;
        prop(READER, "ready");
        prop(HEARD, "");
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(true);
        newProcess();
        sent();
    }

    /** What the vendor was sent for the eye protection since the last look. */
    private List<String> sent() {
        List<String> out = new ArrayList<>(world.sent());
        out.removeIf(call -> !call.matches(world.calls()));
        return out;
    }

    private static void prop(String key, String value) { ShadowSystemProperties.override(key, value); }

    /** The app starts, and nothing is left of the process before. */
    private void newProcess() {
        View old = ReflectionHelpers.getStaticField(EyeGuard.class, "sView");
        if (old != null) OverlayHost.get(app).removeStatic(old);
        Ui.main().removeCallbacks(ReflectionHelpers.<Runnable>getStaticField(EyeGuard.class, "LOOK"));
        for (String nothing : new String[] {"sApp", "sView", "sOn", "sGearOff"}) ReflectionHelpers.setStaticField(EyeGuard.class, nothing, null);
        ReflectionHelpers.setStaticField(EyeGuard.class, "sAsking", false);
        ReflectionHelpers.setStaticField(EyeGuard.class, "sRestoreAtLampOn", false);
        setStart("sRequest", "org.lumen.projector.eye.EyeRequest");
        ReflectionHelpers.setStaticField(EyeGuard.class, "sShown", ReflectionHelpers.getStaticField(cover(), "NONE"));
        EyeGuard.install(app);
        world.pass(AT_ONCE);
    }

    private static void setStart(String field, String type) {
        try {
            java.lang.reflect.Constructor<?> made = Class.forName(type).getDeclaredConstructor();
            made.setAccessible(true);
            ReflectionHelpers.setStaticField(EyeGuard.class, field, made.newInstance());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Class<?> cover() {
        try {
            return Class.forName("org.lumen.projector.eye.EyeRequest$Cover");
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    // ------------------------------------------------------------------ the detector that wants a silhouette

    private void detectorStarts() {
        prop(HEARD, "clear");
        world.pass(A_LOOK);
        uncovered("nobody is there");
    }

    private void somebodyComes(int people) {
        prop(HEARD, "mask");
        world.event(502, CUTOUT);
        count("trigger", people);
    }

    private void count(String action, int people) {
        world.event(501, "{\"ev_describe\":\"ChildEyeProtectionFromHardware\",\"classify_code\":99,\"attribute\":[{\"key\":\"action\",\"value\":\"" + action
                + "\"},{\"key\":\"detect_num_ppl\",\"value\":" + people + "},{\"key\":\"error_code\",\"value\":null}]}");
        world.pass(AT_ONCE);
    }

    private void everybodyGoes() {
        prop(HEARD, "clear");
        world.event(602, CUTOUT);
        world.pass(AT_ONCE);
    }

    // ------------------------------------------------------------------ the picture

    private static View window() { return ReflectionHelpers.getStaticField(EyeGuard.class, "sView"); }

    /** The windows of the app on the screen. */
    private int attached() {
        return ((ShadowWindowManagerImpl) Shadow.extract(app.getSystemService(WindowManager.class))).getViews().size();
    }

    private static String words(View v) {
        if (v instanceof TextView) return ((TextView) v).getText() + "\n";
        StringBuilder out = new StringBuilder();
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) out.append(words(((ViewGroup) v).getChildAt(i)));
        return out.toString();
    }

    private void covered(String when, String text) {
        assertWithMessage(when).that(EyeGuard.isActive()).isTrue();
        assertWithMessage(when).that(window().isAttachedToWindow()).isTrue();
        assertWithMessage(when).that(words(window())).contains(text);
    }

    private void covered(String when) { covered(when, "lumen_eye_person"); }

    private void uncovered(String when) { assertWithMessage(when).that(EyeGuard.isActive()).isFalse(); }

    private void press(int code) {
        View w = window();
        w.dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0));
        w.dispatchKeyEvent(new KeyEvent(0, 10, KeyEvent.ACTION_UP, code, 0));
        world.pass(AT_ONCE);
    }

    private void screen(boolean on) {
        shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(on);
        app.sendBroadcast(new Intent(on ? Intent.ACTION_SCREEN_ON : Intent.ACTION_SCREEN_OFF));
        world.pass(AT_ONCE);
    }

    /** The network API steps the focus, as always on a thread of its own. */
    private ProjectorFeatures.Result focusStep() {
        ProjectorFeatures.Result[] got = new ProjectorFeatures.Result[1];
        Thread caller = new Thread(() -> got[0] = MotorSteps.step(app, ProjectorFeatures.LensSteps.FOCUS, ProjectorFeatures.LensSteps.NEAR, 1));
        caller.start();
        try {
            caller.join();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        return got[0];
    }

    // ------------------------------------------------------------------ the evenings

    void somebodyIsCoveredUntilEverybodyHasGone() {
        detectorStarts();
        somebodyComes(1);
        covered("somebody is there");
        world.pass(20_000);
        covered("and stays");
        assertWithMessage("the network API moves nothing now").that(NetworkSteps.busy(app)).isEqualTo(ProjectorFeatures.LensPositions.EYE_PROTECTION);
        assertWithMessage("asked by a move on its own thread").that(focusStep().reason).isEqualTo(ProjectorFeatures.LensPositions.EYE_PROTECTION);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        covered("another key");
        everybodyGoes();
        uncovered("nobody is there any more");
        world.pass(5_000);
        uncovered("later");
        assertWithMessage("and may again").that(NetworkSteps.busy(app)).isNotEqualTo(ProjectorFeatures.LensPositions.EYE_PROTECTION);
        somebodyComes(1);
        covered("the next one");
        assertWithMessage("the stock sends nothing here").that(sent()).isEmpty();
    }

    void thePictureThatTheUserTookBackStaysUntilSomebodyElseComes() {
        detectorStarts();
        for (int key : new int[] {KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_CENTER}) {
            somebodyComes(1);
            press(key);
            uncovered("the user wants the picture");
            world.pass(20_000);
            count("trigger", 1);
            uncovered("the same person");
            count("trigger", 2);
            covered("a second one");
            press(key);
            count("trigger", 1);
            uncovered("one of them has gone");
            everybodyGoes();
        }
        somebodyComes(1);
        covered("the next one");
        assertWithMessage("the light was on all the time").that(sent()).isEmpty();
    }

    void theHeldGearTurnsTheProtectionOff() {
        detectorStarts();
        somebodyComes(1);
        EyeGuard.onGlobalKey(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU));
        world.pass(AT_ONCE);
        uncovered("switched off");
        assertThat(sent()).containsExactly(world.off());
    }

    void theReaderIsEnoughWithoutTheEvent() {
        detectorStarts();
        prop(HEARD, "mask");
        world.pass(A_LOOK);
        covered("the event was lost");
        newProcess();
        covered("the app started again");
        prop(HEARD, "clear");
        world.pass(A_LOOK);
        uncovered("nobody is there any more");
        assertThat(sent()).isEmpty();
    }

    void nobodyIsLeftAloneWithADeadReader() {
        detectorStarts();
        Vendor.ANSWERS.put(world.isOn(), 1);
        prop(READER, "down");
        world.pass(2 * A_LOOK);
        covered("the vendor may be asking", "eye_unavailable");
        press(KeyEvent.KEYCODE_BACK);
        world.pass(20_000);
        uncovered("the user wants the picture");
        prop(READER, "ready");
        world.pass(2 * A_LOOK);
        prop(READER, "down");
        world.pass(2 * A_LOOK);
        covered("it dies again", "eye_unavailable");
        int[] windows = {-1};                                       // how many are there when this one has gone
        window().addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}

            @Override public void onViewDetachedFromWindow(View v) { windows[0] = attached(); }
        });
        prop(HEARD, "mask");
        prop(READER, "ready");
        world.pass(2 * A_LOOK);
        covered("the reader is back, and somebody is there");
        assertWithMessage("no picture between the two windows").that(windows[0]).isEqualTo(1);
        prop(READER, "down");
        world.pass(2 * A_LOOK);
        covered("it dies meanwhile");
        prop(READER, "ready");
        prop(HEARD, "clear");
        world.pass(2 * A_LOOK);
        uncovered("nobody is there");
        sent();

        Vendor.ANSWERS.put(world.isOn(), 0);
        prop(READER, "down");
        world.pass(20_000);
        uncovered("the eye protection is off");
        assertWithMessage("read once").that(sent()).hasSize(1);

        prop(READER, "ready");
        world.pass(2 * A_LOOK);
        world.die();
        prop(READER, "down");
        world.pass(2 * A_LOOK);
        covered("the vendor has died with its reader", "eye_unavailable");
        Vendor.up = true;
        world.pass(20_000);
        uncovered("it is back and says that the eye protection is off");

        prop(READER, "ready");
        world.pass(2 * A_LOOK);
        Vendor.lose(world.isOn() + "()", 100);
        prop(READER, "down");
        world.pass(3 * A_LOOK);
        covered("nobody knows whether it is on", "eye_unavailable");
        for (String other : new String[] {"", "0", "1"}) {
            prop(HEARD, other);
            world.pass(2 * A_LOOK);
            uncovered("a vendor that turns its own light down (" + other + ")");
        }
    }

    void whoeverIsThereWhenThePictureComesBackIsCovered() {
        detectorStarts();
        somebodyComes(1);
        press(KeyEvent.KEYCODE_BACK);
        screen(false);
        uncovered("there is no picture");
        screen(true);
        covered("the picture is back");
        screen(false);
        everybodyGoes();
        somebodyComes(1);
        uncovered("no picture yet");
        screen(true);
        covered("somebody came while it was off");
        screen(false);
        everybodyGoes();
        screen(true);
        uncovered("nobody is there");
        assertThat(sent()).isEmpty();
    }

    /** The other kind of detector. */
    void theVendorThatTurnsItsLightDownIsAskedForIt() {
        prop(HEARD, "1");
        world.event(500, "humDetByMultTof");
        world.pass(AT_ONCE);
        covered("somebody is there");
        prop(HEARD, "0");
        world.event(601, "humDetByMultTof");
        world.pass(AT_ONCE);
        uncovered("nobody is there any more");
        sent();
        world.event(500, "humDetByMultTof");
        world.pass(AT_ONCE);
        press(KeyEvent.KEYCODE_BACK);
        uncovered("the user wants the picture");
        assertThat(sent()).contains(world.light());
        world.event(503, "setHumanDetectScreenOnOff");
        world.pass(AT_ONCE);
        assertThat(EyeGuard.isActive()).isTrue();
        assertWithMessage("the light is off already").that(words(window())).isEmpty();
        press(KeyEvent.KEYCODE_BACK);
        uncovered("the user wants the picture");
        assertThat(sent()).contains(world.light());
    }

    /** A camera that sees nobody in the dark gives the light back into the eyes: its window is grey as the second card of the stock, that of the sensor black. */
    void theCameraOfTheVendorCanSeeWhoIsThere() {
        world.event(500, "humDetByMultTof");
        world.pass(AT_ONCE);
        assertThat(ground()).isEqualTo(Theme.Color.BLACK);
        world.event(500, "setHumanDetectScreenOnOffCamera");
        world.event(500, "ResultByCamera");
        world.pass(AT_ONCE);
        covered("the camera has seen somebody, too");
        assertThat(ground()).isEqualTo(Theme.Color.EYE_MASK_SEEN);
        sent();
        press(KeyEvent.KEYCODE_BACK);
        uncovered("the user wants the picture");
        assertThat(sent()).contains(world.light());
        world.event(500, "ResultByCamera");
        world.pass(AT_ONCE);
        covered("somebody else comes");
        world.event(601, "ResultByCamera");
        world.pass(AT_ONCE);
        uncovered("nobody is there any more");
    }

    private int ground() { return ((ColorDrawable) ((ViewGroup) window()).getChildAt(0).getBackground()).getColor(); }

    /** An app from the Store on an older image. */
    void anImageThatRefusesTheVendorHasNoSwitch() {
        assertThat(EyeGuard.offered()).isTrue();
        prop(READER, "refused");
        assertThat(EyeGuard.offered()).isFalse();
        world.event(502, CUTOUT);
        world.pass(AT_ONCE);
        covered("and still nobody is left alone");
        world.pass(5_000);
        covered("nor later");
        world.event(602, CUTOUT);
        world.pass(AT_ONCE);
        uncovered("nobody is there any more");
        assertThat(sent()).isEmpty();
    }
}
