// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;

/**
 * The values of every feature of the projector and the one way to change them, one per process. The menu, the game menu, a
 * remote key, the serial port, the network and the Store modules all read {@link #now} and write through {@link #set} and
 * {@link #run}, so a rule, a question, "Same settings on all inputs" and the event for modules hold for each of them. It has no
 * views. Main thread only; the callbacks come there too.
 */
public final class FeatureStore {
    /** Who asks for a change. */
    public enum Origin {
        MENU, GAME_MENU, KEY, SERIAL, API, MODULE;

        /** Somebody looks at the projector and can answer the stock question. The others go on without it. */
        boolean asked() { return this == MENU || this == GAME_MENU || this == KEY; }

        /** It comes from outside the projector's own menus and remote. */
        boolean outside() { return this == SERIAL || this == API || this == MODULE; }
    }

    public interface Listener {
        /** The values as they are now, null when the device does not answer. */
        void changed(MenuState now);
    }

    /** The main thread, one worker thread for the settings of Android, and a clock. */
    public interface Threads {
        void main(Runnable r);

        void later(Runnable r, long ms);

        /** One after the other, in this order. */
        void work(Runnable r);

        long now();
    }

    /** A read that has not come by then is given up: the next one starts, and a key that waited goes on without it. */
    static final long LOST_MS = 5_000, WAIT_MS = 1_500;

    private final ProjectorFeatures dev;
    private final MenuProfile profile;
    private final List<ValueSource> sources;
    private final Threads threads;
    private final BiConsumer<String, String> written;
    private final Map<FeatureId, ValueSource> owners = new EnumMap<>(FeatureId.class);
    private final List<Listener> listeners = new ArrayList<>();
    private final List<Runnable> waiting = new ArrayList<>();

    private MenuState now;
    /** When the values were read last; below 0: not yet, or something changed since. */
    private long readAt = -1;
    /** The read on its way: its number, when it began, and whether a newer one is wanted. */
    private int reading, reads;
    private long readingSince;
    private boolean again;

    /** {@code own}: the sources of the app beside the device's own ({@link ProjectorFeatures#sources}); {@code written}: feature and value of every write that was taken. */
    public FeatureStore(ProjectorFeatures dev, MenuProfile profile, List<ValueSource> own, Threads threads, BiConsumer<String, String> written) {
        this.dev = dev;
        this.profile = profile;
        this.threads = threads;
        this.written = written;
        this.sources = new ArrayList<>(dev.sources());
        this.sources.addAll(own);
        for (ValueSource s : sources) for (FeatureId f : s.features()) owners.put(f, s);
    }

    // ================================================================== what is there

    /** The values read last, the only copy; null before the first read and while the device does not answer. */
    public MenuState now() { return now; }

    public MenuProfile profile() { return profile; }

    /** The device's side: its pages, its footers, its motors. Values and writes go through the store. */
    public ProjectorFeatures device() { return dev; }

    /** {@code f} (a picture slider too) is there on this unit for {@code who}: by the profile, by its owner and by the unit. */
    public boolean offers(FeatureId f, Origin who) {
        if (f == null || who.outside() && (f.is(Trait.LOCAL_ONLY) || f.is(Trait.WINDOW))) return false;
        FeatureId row = f.row();
        if (!row.is(Trait.EVERY_MODEL) && !profile.has(row)) return false;
        if (row != f && !profile.items(row).contains(f.item)) return false;
        ValueSource own = owners.get(row);
        try {
            return own != null ? own.available(row) : !row.own() && dev.implemented().contains(row) && dev.available(row);
        } catch (RuntimeException e) {
            return false;                                     // a unit that cannot say has none
        }
    }

    /** The app keeps {@code f} itself: the device has no part in its value. */
    public boolean own(FeatureId f) { return owners.containsKey(f.row()); }

    // ================================================================== reading

    public void listen(Listener l) { if (!listeners.contains(l)) listeners.add(l); }

    public void unlisten(Listener l) { listeners.remove(l); }

    /** Reads every value again and tells the listeners once. Asked for again on the way, it reads once more and shows that answer. */
    public void refresh() {
        if (!dev.ready()) { publish(null); return; }
        if (reading != 0 && threads.now() - readingSince < LOST_MS) { again = true; return; }
        again = false;
        final int mine = reading = ++reads;
        readingSince = threads.now();
        dev.read(st -> {
            if (mine != reading) return;                      // given up long ago
            reading = 0;
            if (again) refresh();
            else complete(st, null);
        });
    }

    /**
     * Runs {@code then} with values not older than {@code maxAgeMs}, after a read when they are: for a key that comes while no
     * menu is open. A device that does not answer holds nobody up for long, {@link #now} is what it said last then.
     */
    public void fresh(long maxAgeMs, Runnable then) { fresh(maxAgeMs, WAIT_MS, read -> then.run()); }

    /** The same for a caller that needs the true values: it waits {@code waitMs} and hears whether {@link #now} is not older than that. */
    public void fresh(long maxAgeMs, long waitMs, Consumer<Boolean> then) {
        if (readAt >= 0 && threads.now() - readAt <= maxAgeMs) { then.accept(true); return; }
        Runnable read = () -> then.accept(true);
        waiting.add(read);
        refresh();
        threads.later(() -> { if (waiting.remove(read)) then.accept(false); }, waitMs);
    }

    /** Values that change by themselves while a page is open ({@link ProjectorFeatures.Live}): kept, nobody is told. */
    public void live(MenuState part) { if (part != null) now = now == null ? part : now.with(part); }

    /** The vendor changed the input, the signal or the picture mode, or a menu opened on them: the sources follow. */
    public void moved() { for (ValueSource s : sources) s.moved(); }

    /** The device's state with the values of every source on it, then the listeners, then {@code then}. */
    private void complete(MenuState device, Runnable then) {
        if (device == null) {
            publish(null);
            if (then != null) then.run();
            return;
        }
        threads.work(() -> {
            MenuState all = device;
            for (ValueSource s : sources) {
                MenuState.Builder b = MenuState.builder();
                try {
                    s.read(all, b);
                } catch (RuntimeException e) {
                    continue;                                 // its rows show no value, the others do
                }
                all = all.with(b.build());
            }
            final MenuState done = all;
            threads.main(() -> {
                publish(done);
                if (then != null) then.run();
            });
        });
    }

    private void publish(MenuState st) {
        now = st;
        readAt = st == null ? -1 : threads.now();
        for (Listener l : new ArrayList<>(listeners)) l.changed(st);
        List<Runnable> go = new ArrayList<>(waiting);
        waiting.clear();
        for (Runnable r : go) r.run();
    }

    // ================================================================== writing

    /** Why {@code f} cannot take {@code value} now (null: any change), or null. Nothing is sent. */
    public Note refusal(FeatureId f, String value) {
        ValueSource own = owners.get(f.row());
        if (own != null) return own.blocked(f, value, now);
        Note n = IrisRule.blocked(profile, f, now);
        if (n == null) n = dev.blocked(f, value, now);
        return n != null ? n : dev.locked(f, now);
    }

    /**
     * What stands between {@code who} and {@code f} set to {@code value} (null: the action {@code f}): a refusal, a question, a
     * value that is set already. Null: nothing, {@link #set} would write now. Nothing is sent.
     */
    public Answer check(FeatureId f, String value, Origin who) {
        if (!offers(f, who)) return Answer.refused(f, value, who, null, Answer.NOT_OFFERED);
        ValueSource own = owners.get(f.row());
        if (own == null && !dev.ready()) return Answer.of(ResultKind.NOT_READY, f, value, who);
        if (value != null && f.is(Trait.SKIP_SAME) && now != null && value.equals(now.get(f))) return Answer.same(f, value, who);
        if (value != null && SignalRule.greyed(profile, f, now).contains(value)) return Answer.refused(f, value, who, null, Answer.NOT_NOW);
        if (now != null && now.disabled(f)) return Answer.refused(f, value, who, null, Answer.NOT_NOW);
        if (f.is(Trait.SETUP_GATED) && !dev.setupDone()) {
            return Answer.refused(f, value, who, Note.toast("lumen_m_toast_setup_running"), Answer.SETUP);
        }
        Note n = refusal(f, value);
        if (n != null) return Answer.refused(f, value, who, n, n.res != null ? n.res : "refused");
        Confirm c = !who.asked() ? null : own != null ? own.confirm(f, value, now) : dev.confirm(f, value, now);
        return c == null ? null : Answer.ask(f, value, who, c);
    }

    /** {@link #check}, then the write. {@code cb} hears what became of it, once {@link #now} holds the values read back. */
    public void set(FeatureId f, String value, Origin who, Consumer<Answer> cb) { start(f, value, who, cb); }

    /** Runs an action the same way. */
    public void run(FeatureId action, Origin who, Consumer<Answer> cb) { start(action, null, who, cb); }

    /** The user said yes to {@code question} (an {@link ResultKind#ASK}): it goes on without another one. */
    public void yes(Answer question, Consumer<Answer> cb) { send(question.feature, question.value, question.who, true, cb); }

    /** A surface with a sequence of its own (the game menu) wrote {@code f}: everybody is told as after {@link #set}. */
    public void wrote(FeatureId f, String value, Origin who) {
        taken(f, value, null);
        stale();
    }

    /** Values have moved without a write of their rows: whoever shows them reads them again now, everybody else the next time. */
    public void stale() {
        readAt = -1;
        if (!listeners.isEmpty()) refresh();
    }

    private void start(FeatureId f, String value, Origin who, Consumer<Answer> cb) {
        Answer no = check(f, value, who);
        if (no != null) cb.accept(no);
        else send(f, value, who, !who.asked(), cb);
    }

    /** {@code confirmed}: past the question, whoever answered it. */
    private void send(FeatureId f, String value, Origin who, boolean confirmed, Consumer<Answer> cb) {
        ValueSource own = owners.get(f.row());
        if (own == null && !dev.ready()) { cb.accept(Answer.of(ResultKind.NOT_READY, f, value, who)); return; }
        Consumer<Result> back = r -> after(f, value, who, r == null ? Result.failed(null) : r, cb);
        if (own != null) {
            if (value == null) own.run(f, back);
            else own.set(f, value, back);
        } else if (value == null) {
            if (confirmed) dev.runConfirmed(f, back);
            else dev.run(f, back);
        } else {
            if (confirmed) dev.setConfirmed(f, value, back);
            else dev.set(f, value, back);
        }
    }

    private void after(FeatureId f, String value, Origin who, Result r, Consumer<Answer> cb) {
        Answer a = Answer.of(f, value, who, r);
        if (a.done()) taken(f, value, r.after);
        if (r.after != null) { complete(r.after, () -> cb.accept(a)); return; }
        readAt = -1;
        refresh();
        cb.accept(a);
    }

    private void taken(FeatureId f, String value, MenuState after) {
        if (value != null && f.kind != FeatureKind.ACTION) written.accept(f.id, value);
        for (ValueSource s : sources) s.wrote(f, value, after);
    }

    /** Opens the screen {@code f}, {@code back} brings the menu back on BACK. False when it cannot open now. */
    public boolean open(FeatureId f, Runnable back) {
        ValueSource own = owners.get(f.row());
        return own != null ? own.open(f, back) : dev.open(f, back);
    }

}
