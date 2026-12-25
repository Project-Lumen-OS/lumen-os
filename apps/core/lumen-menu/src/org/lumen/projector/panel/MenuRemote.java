// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

import org.lumen.control.Command;
import org.lumen.control.KeyAction;
import org.lumen.control.RemoteKey;
import org.lumen.control.android.AndroidSink;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.LampOff;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.netapi.Projector;
import org.lumen.projector.R;
import org.lumen.projector.ui.LampOffHost;
import org.lumen.source.SourceKey;
import org.lumen.stats.Device;
import org.lumen.ui.TvFocus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * The menu's engine without its windows, for the network API (apps/core/lumen-netapi): the same features, values,
 * stock refusals, writes, actions and screens the menu uses (the family's {@link ProjectorFeatures} and the module rows
 * of {@link ModuleScreens}), the remote's keys and volume (lumen-control), Turn off screen ({@link LampOff}), the Source
 * key's input switch (lumen-source) and Lumen Home's Sleep and Autofocus requests (SHOW_PANEL, answered by the
 * family's own receiver). No HAL call of its own. Called on the API's threads; device calls go to the main thread and
 * are waited for at most {@link #WAIT_MS}.
 */
final class MenuRemote implements Projector {
    private static final String TAG = "LumenNetApi";
    static final long WAIT_MS = 5_000;
    static final String HOME = "home", HDMI = "hdmi", WHY = "netapi";

    private final Context app;
    private final ProjectorFeatures dev;
    private final MenuProfile profile;
    private final Runnable refresh;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AndroidSink sink;
    private List<Feature> features;

    MenuRemote(Context app, ProjectorFeatures dev, MenuProfile profile, Runnable refresh) {
        this.app = app;
        this.dev = dev;
        this.profile = profile;
        this.refresh = refresh;
        this.sink = new AndroidSink(app);
    }

    @Override public Map<String, String> info() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("model", profile.model());                           // the model code of the menu's profile
        m.put("name", android.os.Build.MODEL);
        String device = Settings.Global.getString(app.getContentResolver(), Settings.Global.DEVICE_NAME);
        m.put("device", device == null ? "" : device);
        m.put("build", Device.release().version);
        return m;
    }

    @Override public synchronized List<Feature> features() {
        if (features == null) {
            List<Feature> out = onMain(this::readFeatures);
            if (out == null) return Collections.emptyList();
            features = Collections.unmodifiableList(out);
        }
        return features;
    }

    /** The features the menu offers on this unit: the profile's, implemented by the adapter or a module, usable here. */
    private List<Feature> readFeatures() {
        List<Feature> out = new ArrayList<>();
        for (FeatureId f : profile.features()) {
            String kind = kind(f);
            if (kind == null || !usable(f)) continue;
            if (f == FeatureId.PICTURE_PQ) {
                for (FeatureId item : FeatureId.values()) {
                    if (item.parent == f && profile.items(f).contains(item.item)) out.add(feature(item, SLIDER));
                }
                continue;
            }
            out.add(feature(f, kind));
        }
        return out;
    }

    /**
     * Rows the network never reaches (they stay on the projector's own remote): network debugging, the hotspot and its
     * password, usage statistics, parental controls and the Android developer and update screens. The API's own switch
     * is the row of its app (netapi of lumen-modules), a Store module's row, which the API never lists.
     */
    static final java.util.Set<FeatureId> LOCAL_ONLY = java.util.Collections.unmodifiableSet(java.util.EnumSet.of(
            FeatureId.DEV_NETWORK_ADB, FeatureId.NETWORK_HOTSPOT,
            FeatureId.NETWORK_HOTSPOT_NAME, FeatureId.NETWORK_HOTSPOT_PASSWORD, FeatureId.NETWORK_HOTSPOT_RESET,
            FeatureId.SETTINGS_STATS, FeatureId.SETTINGS_PARENTAL, FeatureId.DEV_ANDROID, FeatureId.SETTINGS_UPDATE,
            FeatureId.SETTINGS_SYSTEM));

    private boolean usable(FeatureId f) {
        if (LOCAL_ONLY.contains(f)) return false;
        if (MenuSpec.module(f)) return ModuleScreens.available(app, profile, f);
        return ProjectorFeatures.offers(dev.implemented(), f) && dev.available(f);
    }

    private Feature feature(FeatureId f, String kind) {
        List<String> options = f.kind == FeatureKind.CHOICE ? profile.options(f) : Collections.emptyList();
        int min = 0, max = 0;
        if (SLIDER.equals(kind)) {
            boolean lamp = f == FeatureId.LAMP;                  // the menu's light range defaults (MenuController)
            min = profile.number(f.row(), "min", lamp ? 1 : 0);     // a picture slider: its row's range, as the menu
            max = f == FeatureId.SOUND_VOLUME ? ModuleScreens.max(app, f) : profile.number(f.row(), "max", lamp ? 10 : 100);
        }
        return new Feature(f.id, kind, options, min, max);
    }

    /** The API kind of a menu kind; null for tiles and pages (they hold rows, nothing to set). */
    static String kind(FeatureId f) {
        switch (f.kind) {
            case TOGGLE: return TOGGLE;
            case CHOICE: return CHOICE;
            case SLIDER: return SLIDER;
            case ACTION: return ACTION;
            case SCREEN: return SCREEN;
            case INFO: return INFO;
            default: return null;
        }
    }

    @Override public Map<String, String> read() {
        MenuState st = state();
        Map<String, String> m = new LinkedHashMap<>();
        if (st == null) return m;
        for (Feature f : features()) {
            FeatureId id = FeatureId.of(f.id);                       // a picture slider too (picture.pq.contrast)
            String v = id == null ? null : st.get(id);
            if (v != null) m.put(f.id, v);
        }
        return m;
    }

    /** One read of the device with the module rows on top, as the menu reads when it opens. */
    private MenuState state() {
        AtomicReference<MenuState> got = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        main.post(() -> {
            try {
                dev.read(st -> {
                    got.set(ModuleScreens.merge(app, profile, st, false));
                    done.countDown();
                });
            } catch (RuntimeException e) {
                Log.w(TAG, "read: " + e);
                done.countDown();
            }
        });
        await(done);
        return got.get();
    }

    @Override public Outcome set(String id, String value) {
        FeatureId f = FeatureId.of(id);                              // a picture slider writes as the menu's own slider
        if (f == null) return Outcome.FAILED;
        if (MenuSpec.module(f.row())) {
            Boolean ok = onMain(() -> ModuleScreens.set(app, f, value));
            return after(ok == null ? Outcome.TIMEOUT : ok ? Outcome.DONE : Outcome.FAILED);
        }
        MenuState now = state();
        return device(cb -> {
            ProjectorFeatures.Note n = refusal(f, value, now);
            if (n != null) cb.accept(Outcome.refused(n.res != null ? n.res : "refused"));
            else dev.setConfirmed(f, value, r -> {
                Outcome o = outcome(r);
                if (o.kind == Outcome.Kind.DONE) FeatureWatch.changed(f, value);   // an event for Lumen Core's modules
                cb.accept(o);
            });
        });
    }

    @Override public Outcome run(String id) {
        FeatureId f = FeatureId.known(id);
        if (f == null) return Outcome.FAILED;
        MenuState now = state();
        return device(cb -> {
            ProjectorFeatures.Note n = refusal(f, null, now);
            if (n != null) cb.accept(Outcome.refused(n.res != null ? n.res : "refused"));
            else dev.runConfirmed(f, r -> cb.accept(outcome(r)));
        });
    }

    @Override public Outcome open(String id) {
        FeatureId f = FeatureId.known(id);
        if (f == null) return Outcome.FAILED;
        Boolean ok = onMain(() -> f == FeatureId.SETTINGS_SLEEP_TIMER ? ModuleScreens.open(app, f, null)
                : dev.open(f, () -> { }));                           // no menu to come back to
        return ok == null ? Outcome.TIMEOUT : ok ? Outcome.DONE : Outcome.refused("cannot_open_now");
    }

    /** The stock refusal of the menu before anything moves: a blocked press or a locked row. */
    private ProjectorFeatures.Note refusal(FeatureId f, String value, MenuState now) {
        ProjectorFeatures.Note n = dev.blocked(f, value, now);
        return n != null ? n : dev.locked(f, now);
    }

    private static Outcome outcome(ProjectorFeatures.Result r) {
        if (r == null) return Outcome.FAILED;
        switch (r.kind) {
            case DONE: return Outcome.DONE;
            case REFUSED: return Outcome.refused(r.reason != null ? r.reason : r.note != null ? r.note.res : "refused");
            case NOT_READY: return Outcome.NOT_READY;
            case ASK: return Outcome.refused("confirm_on_projector");
            default: return Outcome.FAILED;
        }
    }

    /** Runs a device call on the main thread and waits for its answer; the open menu shows the new value. */
    private Outcome device(Consumer<Consumer<Outcome>> call) {
        AtomicReference<Outcome> got = new AtomicReference<>(Outcome.TIMEOUT);
        CountDownLatch done = new CountDownLatch(1);
        main.post(() -> {
            try {
                if (!dev.ready()) {
                    got.set(Outcome.NOT_READY);
                    done.countDown();
                    return;
                }
                call.accept(o -> {
                    got.set(o);
                    done.countDown();
                });
            } catch (RuntimeException e) {
                Log.w(TAG, "device call: " + e);
                got.set(Outcome.FAILED);
                done.countDown();
            }
        });
        await(done);
        return after(got.get());
    }

    private Outcome after(Outcome o) {
        if (o == Outcome.DONE) main.post(refresh);
        return o;
    }

    @Override public boolean key(String key, String action) {
        try {
            RemoteKey k = RemoteKey.valueOf(key.toUpperCase(Locale.ROOT));
            KeyAction a = KeyAction.valueOf(action.toUpperCase(Locale.ROOT));
            return sink.run(Command.key(k, a));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override public int[] volume() { return sink.volume(); }

    @Override public boolean setVolume(int step) { return sink.run(Command.volume(step)); }

    @Override public Boolean muted() { return sink.muted(); }

    @Override public boolean awake() {
        PowerManager pm = app.getSystemService(PowerManager.class);
        return pm == null || pm.isInteractive();
    }

    @Override public Outcome standby() { return panel("lamp_standby"); }

    @Override public Outcome autofocus() { return panel("autofocus"); }

    /** Lumen Home's tile request (SHOW_PANEL action): the family's own receiver runs it as the tile does. */
    private Outcome panel(String action) {
        app.sendBroadcast(new Intent(MenuRequest.SHOW_PANEL).setPackage(app.getPackageName()).putExtra("action", action));
        return Outcome.DONE;
    }

    @Override public Boolean pictureOff() {
        if (!has(FeatureId.LAMP_OFF)) return null;
        LampOff l = LampOffHost.current();
        return l != null && l.isOff();
    }

    @Override public Outcome pictureOff(boolean off) {
        if (off) return run(FeatureId.LAMP_OFF.id);
        LampOff l = LampOffHost.current();
        if (l == null) return Outcome.FAILED;
        Boolean ok = onMain(() -> {
            l.turnOn();
            return true;
        });
        return ok == null ? Outcome.TIMEOUT : Outcome.DONE;
    }

    private boolean has(FeatureId f) {
        for (Feature x : features()) if (x.id.equals(f.id)) return true;
        return false;
    }

    /**
     * Home and the HDMI ports of this unit as the Source key steps through them (the TV input list, hdmi1 ...). Not the
     * power-on source row: the MT9681 menu has none (hdmi1..3 were refused there) and Play 6 names its port "hdmi".
     */
    @Override public List<String> inputs() {
        List<String> out = new ArrayList<>();
        out.add(HOME);
        for (int p : SourceKey.ports(app)) out.add(HDMI + p);
        return out;
    }

    @Override public String input() {
        AtomicReference<Integer> got = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        main.post(() -> dev.readInput(v -> {
            got.set(v);
            done.countDown();
        }));
        await(done);
        Integer v = got.get();
        return v == null ? null : v == 0 ? HOME : HDMI + v;
    }

    @Override public Outcome input(String input) {
        if (HOME.equals(input)) {
            main.post(() -> SourceKey.goHome(app));
            return Outcome.DONE;
        }
        int port;
        try {
            port = Integer.parseInt(input.substring(HDMI.length()));
        } catch (RuntimeException e) {
            return Outcome.FAILED;
        }
        Boolean ok = onMain(() -> SourceKey.openPort(app, port, WHY));
        return ok == null ? Outcome.TIMEOUT : ok ? Outcome.DONE : Outcome.FAILED;
    }

    @Override public void notice(String what, String arg) {
        int res = NOTICE_PAIRED.equals(what) ? R.string.lumen_m_netapi_paired
                : NOTICE_PAIRED_LINK.equals(what) ? R.string.lumen_m_netapi_paired_link : R.string.lumen_m_netapi_code_toast;
        main.post(() -> TvFocus.toast(app, app.getString(res, arg), true));
    }

    // ------------------------------------------------------------------ stored lens positions (the stock lens memory)

    /** The adapter's stored lens positions where the menu offers the lens memory row on this unit, else null. */
    private ProjectorFeatures.LensPositions lens() {
        return dev instanceof ProjectorFeatures.LensPositions && has(FeatureId.ZOOM_MEMORY)
                ? (ProjectorFeatures.LensPositions) dev : null;
    }

    @Override public boolean hasLensMemory() { return lens() != null; }

    /** The list page's reads, on this (the API's) thread: the adapter's HAL client refuses the main thread. */
    @Override public LensMemory lensMemory() {
        ProjectorFeatures.LensPositions l = lens();
        ProjectorFeatures.LensList got = l == null ? null : l.lensList();
        if (got == null) return null;
        List<LensSlot> slots = new ArrayList<>();
        for (int i = 0; i < got.ids.size(); i++) slots.add(new LensSlot(got.ids.get(i), got.names.get(i)));
        return new LensMemory(slots, got.current, got.moving);
    }

    /** The adapter's screens check on the main thread; a main thread that does not answer refuses too. */
    @Override public String lensBusy() {
        ProjectorFeatures.LensPositions l = lens();
        ProjectorFeatures.LensSteps st = steps();
        if (l == null && st == null) return null;
        String why = onMain(() -> {
            String b = l != null ? l.lensBusy() : st.lensBusy();
            return b == null ? "" : b;
        });
        return why == null ? "not_ready" : why.isEmpty() ? null : why;
    }

    // ------------------------------------------------------------------ lens steps (one call moves a motor)

    /** The adapter's lens steps, or null. */
    private ProjectorFeatures.LensSteps steps() {
        return dev instanceof ProjectorFeatures.LensSteps ? (ProjectorFeatures.LensSteps) dev : null;
    }

    /**
     * The motors the adapter steps whose screen row the menu offers on this unit: the focus with manual focus, the zoom
     * with the zoom screen, the lens shift with the zoom or the screen displacement row (the family puts its shift
     * page on one of them).
     */
    @Override public java.util.Set<String> lensMotors() {
        ProjectorFeatures.LensSteps st = steps();
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        if (st == null) return out;
        for (String m : st.lensMotors()) {
            boolean row = ProjectorFeatures.LensSteps.FOCUS.equals(m) ? has(FeatureId.FOCUS_MANUAL)
                    : ProjectorFeatures.LensSteps.ZOOM.equals(m) ? has(FeatureId.ZOOM)
                    : ProjectorFeatures.LensSteps.SHIFT.equals(m) && (has(FeatureId.ZOOM) || has(FeatureId.ZOOM_MOVE));
            if (row) out.add(m);
        }
        return out;
    }

    /** The steps on this (the API's move) thread, blocking until the motor stopped; the open menu reads again. */
    @Override public Outcome lensStep(String motor, String dir, int steps) {
        ProjectorFeatures.LensSteps st = steps();
        if (st == null || !lensMotors().contains(motor)) return Outcome.FAILED;
        return after(outcome(st.lensStep(motor, dir, steps)));
    }

    /** The move on this (the API's move) thread, blocking until the vendor answered; the open menu reads again. */
    @Override public Outcome lensRecall(int id) {
        ProjectorFeatures.LensPositions l = lens();
        return l == null ? Outcome.FAILED : after(outcome(l.lensRecall(id)));
    }

    private interface MainCall<T> {
        T call();
    }

    /** {@code c} on the main thread, its answer within {@link #WAIT_MS}, else null. */
    private <T> T onMain(MainCall<T> c) {
        if (Looper.myLooper() == Looper.getMainLooper()) return c.call();
        AtomicReference<T> got = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        main.post(() -> {
            try {
                got.set(c.call());
            } catch (RuntimeException e) {
                Log.w(TAG, "main call: " + e);
            } finally {
                done.countDown();
            }
        });
        await(done);
        return got.get();
    }

    private static void await(CountDownLatch done) {
        try {
            done.await(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
