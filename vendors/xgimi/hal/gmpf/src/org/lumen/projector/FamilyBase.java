// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import org.lumen.projector.ak.AkScreen;
import org.lumen.projector.ak.ControllerAkHost;
import org.lumen.projector.cec.CecPolicy;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.game.HdmiEvents;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.host.KeyActions;
import org.lumen.projector.picture.PictureModes;

import java.util.function.IntConsumer;

/** What both gmpf families of XGIMI answer alike where the core, a part or gmpf-base asks its {@link Family}. */
abstract class FamilyBase {
    private static final KeyActions KEYS = new GmpfKeys();
    private static volatile String sModel = "";

    /** What the keys of the remote do. */
    public static KeyActions keys() { return KEYS; }

    // ------------------------------------------------------------------ the unit

    /** Before {@link HalController}: the model code of the unit, whose feature list says how its auto keystone looks, and its picture modes. */
    static void unit(Context app, String model) {
        sModel = model == null ? "" : model;
        PictureModes.load(() -> app.getAssets().open(PictureModes.ASSET));
    }

    /** The model code of the unit, "" when unknown. */
    public static String model() { return sModel; }

    /**
     * The stock of this model has the step of the light above the slider (feature.xml support_brightness_boost). Without it the vendor holds lens mode 1 as
     * the normal state of most picture modes: no refusal for Boost then, and no end of Boost before a light step.
     */
    public static boolean boostStep() { return GmpfFeatureList.boostStepForModel(sModel); }

    // ------------------------------------------------------------------ cec.EarcLink

    public static final String EARC_TAG = "LumenEarc", EARC_THREAD = "lumen-earc";

    /** One read of the eARC status, answered on the HAL thread. */
    public static void earcStatus(IntConsumer status) { Hal.run((g, g2) -> status.accept(g.getEarcStatus())); }

    public static void whenHalConnected(Runnable r) { Hal.addConnectedListener(r); }

    public static boolean halReady() { return Hal.isReady(); }

    /** Null when it cannot be read. */
    public static String bootId() { return Hal.bootId(); }

    // ------------------------------------------------------------------ gmpf-base: the manual focus, the eye protection, the setup

    /** The beginning of the log tags, and of the names of threads and preference files. */
    public static final String TAG_PREFIX = "Lumen", THREAD_PREFIX = "z9x";

    /** The manual focus does not open while the vendor is away, and the user reads why. */
    static boolean focusOpenRefused(Context ctx) {
        HalController hc = HalController.get(ctx);
        if (hc.isConnected()) return false;
        hc.sayNotReady();
        return true;
    }

    /** Nothing closes the window again once it is up. */
    static boolean focusResumeRefused(Context ctx) { return false; }

    static MotorController focusMotor(Context ctx) { return HalController.get(ctx).motor(); }

    /** The reader of the vendor's fifo, without which the calls of the eye protection would block. */
    public static final String NUI_READY_PROP = GmpfClient.NUI_READY_PROP;

    public static boolean nuiReaderReady() { return GmpfClient.nuiReaderReady(); }

    /** The window of the eye protection is over the picture. */
    public static boolean eyeCovered(Context c) { return EyeGuard.isActive(); }

    /** The module of the remote starts with the app. */
    public static final boolean REMOTE_STARTS_LATE = false;

    // ------------------------------------------------------------------ the core

    /** The CEC wake request of org.lumen.tvinput. */
    public static Bundle cecWake(Context ctx, Bundle extras) { return CecPolicy.onWakeRequest(extras); }

    /** The standby, the HDMI source, the relink and the game mode hear of it. */
    public static void hdmiEvent(Context ctx, Intent intent) { HdmiEvents.onEvent(ctx, intent); }

    /** The stock draws the screens of its auto keystone in the pattern that the feature list of the unit names. */
    public static void akInstall(Context ctx) { AkScreen.install(ctx, ControllerAkHost.forFeatures(GmpfFeatureList.read(sModel))); }

    public static void akLocaleChanged() { AkScreen.onLocaleChanged(); }

    public static boolean akActive() { return AkScreen.isActive(); }

    public static boolean akEvent(int type, String value) { return AkScreen.onFocusEvent(type, value); }
}
