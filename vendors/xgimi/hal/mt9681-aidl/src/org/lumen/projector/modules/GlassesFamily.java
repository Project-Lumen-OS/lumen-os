// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;

import org.lumen.core.GlassesCap;
import org.lumen.core.android.LumenCore;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.rf3d.Glasses;
import org.lumen.rf3d.GlassesEngine;
import org.lumen.ui.theme.Overlays;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Lumen Core's Bluetooth 3D glasses (Core API 20, lumen-core GlassesCap) on the engine of lumen-rf3d, with the calibration of the model. Only on a model that has one
 * ({@link ModelMenu#glassesShift}): on any other no engine is made, and no add-on is offered the glasses.
 */
public final class GlassesFamily implements GlassesCap.Unit {
    /** So long the way down waits for the chip to fall silent. ShutdownThread gives all receivers 10 s together. */
    private static final long QUIET_MS = 1_500L;

    private final PowerManager power;
    private final Glasses glasses;
    /** Microseconds from a vsync to the first picture of a pair, measured on this model. */
    private final int shiftUs;
    /** The projector goes down. */
    private volatile boolean ends;

    GlassesFamily(Context app, Glasses glasses, int shiftUs) {
        power = app.getSystemService(PowerManager.class);
        this.glasses = glasses;
        this.shiftUs = shiftUs;
    }

    /** Before Lumen Core starts, which binds the module. */
    public static void install(Context app) {
        Integer shift = ModelMenu.glassesShift(Unit.model());
        if (shift != null) install(app, shift, heard -> GlassesEngine.on(app, () -> Overlays.layer("lumen:rf3d", 2), heard));
    }

    /** {@code engine}: makes the engine, for a listener that hears each of its states. */
    static void install(Context app, int shiftUs, Function<Consumer<Glasses.Look>, Glasses> engine) {
        HandlerThread t = new HandlerThread("lumen-glasses");
        t.start();
        Handler worker = new Handler(t.getLooper());
        AtomicReference<GlassesCap> core = new AtomicReference<>();
        Glasses glasses = engine.apply(look -> {
            GlassesCap cap = core.get();
            if (cap != null) cap.changed(said(look));
        });
        GlassesFamily unit = new GlassesFamily(app, glasses, shiftUs);
        GlassesCap cap = new GlassesCap(unit, LumenCore::event, worker::postDelayed);
        core.set(cap);
        IntentFilter dark = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        dark.addAction(Intent.ACTION_SHUTDOWN);                                       // before VendorHalt, which is the last one to hear it and may take the chip off the bus
        app.registerReceiver(unit.dark(cap), dark, null, worker, Context.RECEIVER_NOT_EXPORTED);
        glasses.repair();                                                             // an earlier process of this app may have ended between Android and the vendor, and the remote with it
        LumenCore.capability(CoreProtocol.CAP_GLASSES, cap);
    }

    /** The picture goes, so there is nothing to tell the glasses any more. */
    private BroadcastReceiver dark(GlassesCap cap) {
        return new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                boolean down = Intent.ACTION_SHUTDOWN.equals(i.getAction());
                if (down) ends = true;
                cap.asleep();
                if (down) glasses.quiet(QUIET_MS);
            }
        };
    }

    @Override public void want(GlassesCap.Wish w) {
        glasses.want(w.place() ? new Glasses.Wish(true, w.broadcast(), shiftUs + w.trimUs(), w.swap(), w.guardUs()) : Glasses.Wish.NOTHING);
    }

    @Override public GlassesCap.Look look() { return said(glasses.look()); }

    @Override public boolean awake() { return power.isInteractive(); }

    @Override public boolean leaves() { return ends; }

    /** The state of the engine in the words of Core. */
    static GlassesCap.Look said(Glasses.Look l) {
        return new GlassesCap.Look(switch (l.state()) {
            case OFF -> CoreProtocol.GLASSES_OFF;
            case STARTING -> CoreProtocol.GLASSES_STARTING;
            case READY -> CoreProtocol.GLASSES_READY;
            case ON -> CoreProtocol.GLASSES_ON;
            case OTHER_FIRMWARE -> CoreProtocol.GLASSES_OTHER_FIRMWARE;
            case FAILED -> CoreProtocol.GLASSES_FAILED;
        }, l.fault() == null ? null : switch (l.fault()) {
            case NO_CHIP -> CoreProtocol.GLASSES_NO_CHIP;
            case RESTART -> CoreProtocol.GLASSES_RESTART;
            case CHIP -> CoreProtocol.GLASSES_CHIP;
            case SERVICE -> CoreProtocol.GLASSES_SERVICE;
            case BLUETOOTH -> CoreProtocol.GLASSES_BLUETOOTH;
        });
    }
}
