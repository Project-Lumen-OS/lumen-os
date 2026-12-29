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
import org.lumen.menu.Answer;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.FeatureStore.Origin;
import org.lumen.menu.FormerIds;
import org.lumen.menu.Known;
import org.lumen.menu.LampOff;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ResultKind;
import org.lumen.control.Projector;
import org.lumen.projector.R;
import org.lumen.source.Opened;
import org.lumen.source.SourceKey;
import org.lumen.stats.Device;
import org.lumen.ui.TvFocus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The projector for callers without a screen (Lumen Core with the Store modules and the network API): the {@link FeatureStore}
 * with its values, refusals and writes, the remote's keys and volume (lumen-control), Turn off screen ({@link LampOff}), the
 * Source key's input switch (lumen-source), and sleep and autofocus as requests from outside (SHOW_PANEL, answered by the family's
 * own receiver). A row that had another id in a released build answers to that one too ({@link FormerIds}). No HAL call and no
 * view of its own. Called on the caller's threads; the store works on the main thread and is
 * waited for at most {@link #WAIT_MS}, once for the values and once for the write.
 */
public final class MenuRemote implements Projector {
    private static final String TAG = "LumenNetApi";
    static final long WAIT_MS = 5_000;
    /** Values this old are read again before a rule is asked. */
    static final long FRESH_MS = 1_000;
    static final String HOME = "home", HDMI = "hdmi", WHY = "netapi";
    /** The reason of a refusal: the projector asks for the password of the child lock, and the input opens after the right one. */
    static final String CHILD_LOCK = "child_lock";
    private static final List<String> SHIFTS = List.of(ProjectorFeatures.LensSteps.SHIFT, ProjectorFeatures.LensSteps.SHIFT_FINE);

    private final Context app;
    private final FeatureStore store;
    private final ProjectorFeatures dev;
    private final MenuProfile profile;
    private final Predicate<FeatureId> page;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AndroidSink sink;

    /** {@code page} opens the menu on the page of a row whose screen is a page of the menu, false when it has none. */
    public MenuRemote(Context app, FeatureStore store, Predicate<FeatureId> page) {
        this.app = app;
        this.store = store;
        this.dev = store.device();
        this.profile = store.profile();
        this.page = page;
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

    /** What this projector can do now: asked each time, a unit can gain or lose a feature (a home screen, a receiver). */
    @Override public List<Feature> features() {
        List<Feature> out = onMain(this::offered);
        return out == null ? Collections.emptyList() : out;
    }

    private List<Feature> offered() {
        List<Feature> out = new ArrayList<>();
        for (FeatureId f : profile.features()) {
            String kind = kind(profile.kind(f));
            if (kind == null) continue;
            if (f != FeatureId.PICTURE_PQ) {
                if (offers(f)) out.add(feature(f, kind));
                continue;
            }
            for (String item : profile.items(f)) if (offers(FeatureId.pq(item))) out.add(feature(FeatureId.pq(item), SLIDER));
        }
        FormerIds.ALL.forEach((id, f) -> {
            if (profile.has(f) && offers(f)) out.add(new Feature(id, TOGGLE, Collections.emptyList(), 0, 0));
        });
        return out;
    }

    private boolean offers(FeatureId f) { return store.offers(f, Origin.API); }

    private Feature feature(FeatureId f, String kind) {
        List<String> options = CHOICE.equals(kind) ? profile.options(f) : Collections.emptyList();
        int min = 0, max = 0;
        if (SLIDER.equals(kind)) {
            boolean lamp = f == FeatureId.LAMP;                  // the menu's light range defaults (MenuController)
            min = profile.number(f.row(), "min", lamp ? 1 : 0);     // a picture slider: its row's range, as the menu
            max = profile.max(f, lamp ? 10 : 100);
        }
        return new Feature(f.id, kind, options, min, max);
    }

    /** The API kind of a menu kind; null for tiles and pages (they hold rows, nothing to set). */
    static String kind(FeatureKind of) {
        switch (of) {
            case TOGGLE: return TOGGLE;
            case CHOICE: return CHOICE;
            case SLIDER: return SLIDER;
            case ACTION: return ACTION;
            case SCREEN: return SCREEN;
            case INFO: return INFO;
            default: return null;
        }
    }

    @Override public Map<String, String> read() { return reading().values; }

    /** The values as the projector answers now. When it does not, there are none: the caller cannot see how old one is. */
    @Override public Reading reading() {
        Reading got = this.<Reading>answer(done -> store.fresh(0, WAIT_MS, read -> {
            Reading r = new Reading(new LinkedHashMap<>(), new LinkedHashSet<>());
            for (Feature f : offered()) {
                FeatureId of = FeatureId.of(FormerIds.now(f.id));            // a picture slider too (picture.pq.contrast)
                String v = read ? store.now().get(of) : null;
                if (v != null) r.values.put(f.id, FormerIds.ALL.containsKey(f.id) ? FormerIds.turned(v) : v);
                else if (f.readable() && (!read || store.known(of, Origin.API) != Known.ABSENT)) r.unread.add(f.id);
            }
            done.accept(r);
        }));
        return got == null ? new Reading(new LinkedHashMap<>(), new LinkedHashSet<>()) : got;
    }

    @Override public Outcome set(String id, String value) {
        FeatureId f = FeatureId.of(FormerIds.now(id));               // a picture slider writes as the menu's own slider
        boolean former = FormerIds.ALL.containsKey(id);
        if (f == null || value == null) return Outcome.FAILED;
        Outcome o = write(f, cb -> store.set(f, former ? FormerIds.turned(value) : value, Origin.API, cb));
        return former && o.now != null ? Outcome.done(FormerIds.turned(o.now)) : o;
    }

    @Override public Outcome run(String id) {
        FeatureId f = FeatureId.known(id);
        return f == null || f.kind != FeatureKind.ACTION ? Outcome.FAILED : write(f, cb -> store.run(f, Origin.API, cb));
    }

    /** A write past values just read, as the menu's own while it is open. */
    private Outcome write(FeatureId f, Consumer<Consumer<Answer>> call) {
        if (!current(f)) return Outcome.TIMEOUT;
        Outcome o = answer(done -> call.accept(a -> done.accept(outcome(a))));
        return o == null ? Outcome.TIMEOUT : o;
    }

    /**
     * The values that the rules of {@code f} ask are read. False: the projector has not answered within {@link #WAIT_MS}, and nothing
     * is decided by what it said some time ago. A row that the app keeps itself goes on without it, and to a projector that is not
     * there the store itself says no.
     */
    private boolean current(FeatureId f) {
        if (store.own(f)) return answer(done -> store.fresh(FRESH_MS, () -> done.accept(true))) != null;
        return Boolean.TRUE.equals(this.<Boolean>answer(done -> store.fresh(FRESH_MS, WAIT_MS, read -> done.accept(read || !store.device().ready()))));
    }

    /** A screen of this row: the projector's own, else its page in the menu. */
    @Override public Outcome open(String id) {
        FeatureId f = FeatureId.known(id);
        if (f == null) return Outcome.FAILED;
        if (!current(f)) return Outcome.TIMEOUT;
        Outcome o = answer(done -> {
            Answer no = store.check(f, null, Origin.API);
            if (no != null) done.accept(outcome(no));
            else done.accept(store.open(f, () -> { }) || page.test(f) ? Outcome.DONE : Outcome.refused("cannot_open_now"));
        });
        return o == null ? Outcome.TIMEOUT : o;
    }

    private static Outcome outcome(Answer a) {
        switch (a.kind) {
            case DONE: return Outcome.done(a.now);
            case REFUSED: return Outcome.refused(a.reason != null ? a.reason : "refused");
            case NOT_READY: return Outcome.NOT_READY;
            case ASK: return Outcome.refused("confirm_on_projector");
            default: return Outcome.FAILED;
        }
    }

    /** {@code call} on the main thread and what it answers there, null when it did not within {@link #WAIT_MS}. */
    private <T> T answer(Consumer<Consumer<T>> call) {
        AtomicReference<T> got = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        main.post(() -> {
            try {
                call.accept(v -> {
                    got.set(v);
                    done.countDown();
                });
            } catch (RuntimeException e) {
                Log.w(TAG, "call: " + e);
                done.countDown();
            }
        });
        await(done);
        return got.get();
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

    /** Without the row there is no focus motor behind it: said, not sent to nobody. */
    @Override public Outcome autofocus() { return has(FeatureId.FOCUS_AF_NOW) ? panel("autofocus") : Outcome.FAILED; }

    /** The request that is no page (SHOW_PANEL action): the receiver of the app runs it, with its gates. */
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

    private boolean has(FeatureId f) { return Boolean.TRUE.equals(onMain(() -> offers(f))); }

    /**
     * Home and the HDMI ports of this unit as the Source key steps through them (the TV input list, hdmi1 ...). Not the
     * power-on source row: some menus have none, and one names its port "hdmi".
     */
    @Override public List<String> inputs() {
        List<String> out = new ArrayList<>();
        out.add(HOME);
        for (int p : SourceKey.ports(app)) out.add(HDMI + p);
        return out;
    }

    @Override public String input() {
        Integer v = this.<Integer>answer(dev::readInput);
        return v == null ? null : v == 0 ? HOME : HDMI + v;
    }

    /** Done says that the input opens. While the projector asks for the password of the child lock it is refused, for nobody may be there to type it. */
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
        Opened end = this.<Opened>answer(done -> SourceKey.openPort(app, port, WHY, done));
        if (end == null) return Outcome.TIMEOUT;
        switch (end) {
            case DONE: return Outcome.DONE;
            case ASKED: return Outcome.refused(CHILD_LOCK);
            case UNKNOWN: return Outcome.NOT_READY;
            default: return Outcome.FAILED;
        }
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
     * with the zoom screen, the lens shift, also in small steps, with the zoom or the screen displacement row (the family puts its shift
     * page on one of them).
     */
    @Override public java.util.Set<String> lensMotors() {
        ProjectorFeatures.LensSteps st = steps();
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        if (st == null) return out;
        for (String m : st.lensMotors()) {
            boolean row = ProjectorFeatures.LensSteps.FOCUS.equals(m) ? has(FeatureId.FOCUS_MANUAL)
                    : ProjectorFeatures.LensSteps.ZOOM.equals(m) ? has(FeatureId.ZOOM)
                    : SHIFTS.contains(m) && (has(FeatureId.ZOOM) || has(FeatureId.ZOOM_MOVE));
            if (row) out.add(m);
        }
        return out;
    }

    /** The steps on this (the API's move) thread, blocking until the motor stopped; whoever shows the values reads again. */
    @Override public Outcome lensStep(String motor, String dir, int steps) {
        ProjectorFeatures.LensSteps st = steps();
        if (st == null || !lensMotors().contains(motor)) return Outcome.FAILED;
        return moved(() -> st.lensStep(motor, dir, steps));
    }

    /** The move on this (the API's move) thread, blocking until the vendor answered; whoever shows the values reads again. */
    @Override public Outcome lensRecall(int id) {
        ProjectorFeatures.LensPositions l = lens();
        return l == null ? Outcome.FAILED : moved(() -> l.lensRecall(id));
    }

    // ------------------------------------------------------------------ the four corners of the picture

    /** The adapter's corners where the menu offers the manual keystone on this unit, else null. */
    private ProjectorFeatures.CornerMoves cornerMoves() { return has(FeatureId.KEYSTONE_MANUAL) ? dev.corners() : null; }

    @Override public boolean hasCorners() { return cornerMoves() != null; }

    @Override public Corners corners() {
        ProjectorFeatures.CornerMoves c = cornerMoves();
        return c == null ? null : c.corners();
    }

    @Override public Outcome cornerStep(String corner, String dir, int steps) {
        ProjectorFeatures.CornerMoves c = cornerMoves();
        return c == null ? Outcome.FAILED : moved(() -> c.cornerStep(corner, dir, steps));
    }

    /** Whoever asks: nothing moves while the projector says that it may not ({@link #lensBusy}). */
    private Outcome moved(Supplier<ProjectorFeatures.Result> move) {
        String why = lensBusy();
        if (why != null) return Outcome.refused(why);
        ProjectorFeatures.Result r = move.get();
        if (r == null) return Outcome.FAILED;
        if (r.kind == ResultKind.DONE) main.post(store::refresh);
        switch (r.kind) {
            case DONE: return Outcome.DONE;
            case REFUSED: return Outcome.refused(r.reason != null ? r.reason : "refused");
            case NOT_READY: return Outcome.NOT_READY;
            default: return Outcome.FAILED;
        }
    }

    private interface MainCall<T> {
        T call();
    }

    /** {@code c} on the main thread, its answer within {@link #WAIT_MS}, else null. */
    private <T> T onMain(MainCall<T> c) {
        return Looper.myLooper() == Looper.getMainLooper() ? c.call() : this.<T>answer(done -> done.accept(c.call()));
    }

    private static void await(CountDownLatch done) {
        try {
            done.await(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
