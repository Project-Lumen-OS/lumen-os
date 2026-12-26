// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import android.content.Context;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.aipq.BlackFrame;
import org.lumen.core.CoreCalls;
import org.lumen.core.LightGovernor;
import org.lumen.core.android.LumenCore;
import org.lumen.menu.FeatureId;
import org.lumen.menu.IrisRule;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.dream.GovernedLight;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.hal.PictureGmpf;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.MenuTokens;
import org.lumen.projector.picture.PicturePageHal;
import org.lumen.projector.picture.PicturePageSequences;
import org.lumen.projector.power.Mt9681LampOff;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import java.util.function.LongSupplier;

/**
 * The light under Lumen Core: Turn off light on black frames and Dynamic laser are Lumen Store modules whose algorithms run in
 * their own processes; Core holds the family's light ({@link CoreLight}: DM 116 runtime dim, picture mute off and on) with
 * its limits, the RAM marks of what a module left off or dimmed (a restart of this app gives it back; a reboot brings the stored
 * light back by itself) and the kill switch, and the one frame capture ({@link ModuleCaps} over VssFrames). The modules
 * declare their own rows (installed = on); Core binds a module while its run row is on and Android is awake (ModuleRuns) and
 * gives it this family's light; Dynamic laser holds the vendor's dynamic black off through the dble lease.
 */
public final class Mt9681Core {
    /** "1" while Dynamic laser left the light dimmed in this boot (RAM). */
    private static final String DYNAMIC_LIGHT_DIM = "sys.lumen.dynamic_light.dim";
    /** The vendor's DBLE before Dynamic laser took it off: "1" / "0", "" none (RAM; the vendor keeps DBLE itself). */
    private static final String DYNAMIC_LIGHT_DBLE = "sys.lumen.dynamic_light.dble";
    /** "1" while Full frame to black left the light off in this boot. */
    private static final String BLACK_FRAME_OFF = "sys.lumen.black_frame.off";
    /** "1" once this boot's first App start ran (a RAM property: a restart of the app in the same boot keeps it). */
    private static final String BLACK_FRAME_BOOT = "sys.lumen.black_frame.boot";

    private Mt9681Core() {}

    public static void install(Context app) {
        BlackFrame.Tuning capture = BlackFrame.Tuning.parse(tuning(app, "lumen_aipq/black_frame.tsv"), problems());
        DimHal hal = CoreLight.dimHal();
        CoreLight.Off off = Mt9681LampOff.blackFrameLight(app);
        LightGovernor light = LumenCore.light(
                new CoreLight(new RuntimeLight.Light(hal, () -> "1".equals(SystemProperties.get(BLACK_FRAME_OFF, ""))), off),
                CoreLight.LIMITS, new LightGovernor.Journal() {
                    @Override public boolean owed(String kind) { return "1".equals(SystemProperties.get(mark(kind), "")); }

                    @Override public void owe(String kind, boolean held) { SystemProperties.set(mark(kind), held ? "1" : "0"); }
                });
        CoreLight.governedBy(light);
        PictureGmpf vendor = new PictureGmpf();
        // a model whose light calls nobody has read has no light row, and its light stays as it is
        Screensaver.install(app, StockLight.has(Unit.model(), FeatureId.LAMP)
                ? new GovernedLight(app, light, MenuHost.halThread(), () -> screensaverStays(vendor)) : null);
        LumenCore.lightThread(MenuHost.halThread(), firstStartOfBoot());
        RuntimeLight.install(hal, new RuntimeLight.Mark() {
            @Override public String get() { return SystemProperties.get(DYNAMIC_LIGHT_DBLE, ""); }

            @Override public void set(String v) { SystemProperties.set(DYNAMIC_LIGHT_DBLE, v); }
        }, MenuHost.halThread());
        // what Store modules may ask beyond the menu: the frame numbers of one capture thread, a DBLE lease per module
        // and the user's DBLE strength (the firmware's level row, else the vendor's own dynamicBlack.ini)
        LongSupplier clock = SystemClock::uptimeMillis;
        FrameHub frames = new FrameHub(new VssFrames(capture), clock, FrameHub.thread(), FrameHub.WAIT_MS);
        DbleLease lease = new DbleLease(ModuleCaps.vendorDble(), MenuHost.halThread(), clock);
        DbleStrength strength = new DbleStrength(hal::dynamicBlackLevel, () -> DbleStrength.vendorIni(Unit.model()), clock);
        ModuleCaps caps = new ModuleCaps(frames, lease, clock, light::renew, off::userOff, strength,
                LumenCore::transfer);                           // the feed's transfer: Core's last signal read
        LumenCore.capability(CoreProtocol.CAP_FRAMES, new CoreCalls.Capability() {
            @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
                return caps.frames(verb, args, client);
            }

            @Override public void clientGone(Object client) { caps.closeFor(client); }

            @Override public String[] verbs() { return ModuleCaps.frameVerbs(); }

            @Override public Map<String, String> limits() { return caps.frameLimits(); }
        });
        LumenCore.capability(CoreProtocol.CAP_DBLE, new CoreCalls.Capability() {
            @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
                return caps.dble(verb, args, client);
            }

            @Override public void clientGone(Object client) { caps.dbleGone(client); }

            @Override public String[] verbs() { return new String[] {"off", "back"}; }
        });
        new Timer("LumenModuleCaps", true).schedule(new TimerTask() {
            @Override public void run() { caps.tick(); }
        }, 1000L, 1000L);
    }

    /**
     * Why a screensaver leaves the light as it is, null when it may lower it. The Boost and the vendor's dynamic black drive the lasers by
     * themselves, and the dynamic black is stored by the vendor, so nobody takes it off for this. With the dynamic iris and at the small stops
     * the vendor holds a level of its own (the stock refuses the light row there, IrisRule), and the call that gives the user's level back
     * would leave another light than before.
     */
    static String screensaverStays(PictureGmpf g) throws Exception {
        String model = Unit.model();
        if (!g.screenOn()) return "it is off";
        if (StockLight.boost(model) && g.lensDispMode() == PicturePageHal.LENS_DISP_BOOST) return "Boost is on";
        if (StockLight.has(model, FeatureId.PICTURE_DYNAMIC_BLACK) && PicturePageSequences.dynamicBlackOn(g.dynamicBlack())) return "the dynamic black is on";
        boolean held = StockLight.has(model, FeatureId.PICTURE_IRIS) && IrisRule.heldNote(MenuTokens.irisToken(g.irisLevel())) != null;
        return held ? "the iris holds it" : null;
    }

    /** The RAM mark of what a module holds: off (Turn off light on black frames) or dimmed (Dynamic laser). */
    private static String mark(String kind) { return LightGovernor.OFF.equals(kind) ? BLACK_FRAME_OFF : DYNAMIC_LIGHT_DIM; }

    /** The rows of a tuning asset of lumen-aipq (empty when missing: the defaults). */
    private static List<String> tuning(Context app, String asset) {
        List<String> rows = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(app.getAssets().open(asset), StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) rows.add(l);
        } catch (IOException e) {
            Log.w(Unit.TAG, asset + ": " + e + ", the defaults");
        }
        return rows;
    }

    /** A list whose rows go to the log (a tuning's problems). */
    private static List<String> problems() {
        return new ArrayList<String>() {
            @Override public boolean add(String line) {
                Log.w(Unit.TAG, line);
                return true;
            }
        };
    }

    /** True on this boot's first start (the boot-time light restore of Full frame to black), then never again. */
    private static boolean firstStartOfBoot() {
        if ("1".equals(SystemProperties.get(BLACK_FRAME_BOOT, ""))) return false;
        try {
            SystemProperties.set(BLACK_FRAME_BOOT, "1");
        } catch (RuntimeException e) {
            Log.w(Unit.TAG, "black frame boot mark: " + e);
        }
        return true;
    }
}
