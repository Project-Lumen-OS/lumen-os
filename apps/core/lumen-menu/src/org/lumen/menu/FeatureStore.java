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
import org.lumen.ui.Newest;

/**
 * The values of every feature of the projector and the one way to change them, one per process. The menu, the game menu, a
 * remote key, the serial port, the network and the Store modules all read {@link #now} and write through {@link #set} and
 * {@link #run}, so a rule, a question, "Same settings on all inputs" and the event for modules hold for each of them. It has no
 * views. Main thread only; the callbacks come there too.
 *
 * <p>The answers come later, and meanwhile the user, the vendor or another caller goes on. So every read, every write and every change that
 * the vendor tells has a number ({@link #moment}), and values count only for what was before they were asked for: a read that something has
 * overtaken is done again, a projector that has gone has no values until it is back, and who needs true values ({@link #fresh}) hears yes only
 * for those that were read after his question. FeatureStoreOrdersTest plays every order in which the answers can come.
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

        /** Somebody sees them now. For nobody else is anything read that has moved by itself: the next question reads it. */
        default boolean shows() { return true; }
    }

    /** What the store needs of Android: the main thread, one worker thread for the settings, a clock, and whether the first setup is over. */
    public interface Threads {
        void main(Runnable r);

        void later(Runnable r, long ms);

        /** One after the other, in this order. */
        void work(Runnable r);

        long now();

        /** False while the first setup runs: nothing that leaves the menu for another screen opens over it ({@link Trait#SETUP_GATED}). */
        boolean setupDone();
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
    private final List<Waiter> waiting = new ArrayList<>();

    private MenuState now;
    /** When the values were read last; below 0: not yet, or something changed since. */
    private long readAt = -1;

    /** Goes up with every question to the device and with every change: which of two was first. */
    private long moment;
    /** The one read on its way, from the question to the device until its values are {@link #now}: its moment, 0 for none, and the time. */
    private final Newest answers = new Newest();
    private long reading, readingSince;
    /** When somebody wanted newer values last, or was told that they have changed: a read from before that is done again. */
    private long wanted;
    /** When the device was found gone last: what it was asked before that is no news of the one that comes back. */
    private long gone;
    /** The features with a write on its way, until {@link #now} has the values read back; once for each write. */
    private final List<FeatureId> writing = new ArrayList<>();

    /** Who waits for values that were asked for after {@code since}. */
    private static final class Waiter {
        final long since;
        final Consumer<Boolean> then;

        Waiter(long since, Consumer<Boolean> then) {
            this.since = since;
            this.then = then;
        }
    }

    /** {@code own}: the sources of the app beside the device's own ({@link ProjectorFeatures#sources}); {@code written}: feature and value of every write that was taken, the value as it was read after it. */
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

    /** What is known of the value of {@code f} for {@code who}, by the values of {@link #now}. Who needs new ones asks {@link #fresh} first. */
    public Known known(FeatureId f, Origin who) { return !offers(f, who) ? Known.ABSENT : now == null ? Known.UNKNOWN : now.known(f); }

    // ================================================================== reading

    public void listen(Listener l) { if (!listeners.contains(l)) listeners.add(l); }

    public void unlisten(Listener l) { listeners.remove(l); }

    /** Reads every value again and tells the listeners once. Asked for again on the way, it reads once more and shows that answer. */
    public void refresh() {
        wanted = ++moment;
        if (reading == 0 || !dev.ready() || threads.now() - readingSince >= LOST_MS) ask();
    }

    private void ask() {
        if (!dev.ready()) { lost(); return; }
        reading = ++moment;
        readingSince = threads.now();
        dev.read(answers.only(device -> {
            if (overtaken()) return;
            withOwn(device, answers.only(all -> {
                if (overtaken()) return;
                long asked = reading;
                reading = 0;
                publish(all, asked);
            }));
        }));
    }

    /** Nobody wants the values that the read on its way has brought: the device has gone since, or they may have changed. Then the next one begins. */
    private boolean overtaken() {
        if (wanted < reading && dev.ready()) return false;
        ask();
        return true;
    }

    /** The device does not answer. It has no values, and none that it was asked for before come after this. */
    private void lost() {
        answers.drop();
        reading = 0;
        gone = ++moment;
        publish(null, gone);
    }

    /**
     * Runs {@code then} with values not older than {@code maxAgeMs}, after a read when they are: for a key that comes while no
     * menu is open. A device that does not answer holds nobody up for long, {@link #now} is what it said last then.
     */
    public void fresh(long maxAgeMs, Runnable then) { fresh(maxAgeMs, WAIT_MS, read -> then.run()); }

    /**
     * The same for a caller that needs the true values: it waits {@code waitMs} and hears whether {@link #now} is there and not older than
     * that. No, and at once, from a device that is not there.
     */
    public void fresh(long maxAgeMs, long waitMs, Consumer<Boolean> then) {
        if (readAt >= 0 && threads.now() - readAt <= maxAgeMs) { then.accept(true); return; }
        Waiter w = new Waiter(++moment, then);
        waiting.add(w);
        refresh();
        threads.later(() -> { if (waiting.remove(w)) then.accept(false); }, waitMs);
    }

    /** Values that change by themselves while a page is open ({@link ProjectorFeatures.Live}): kept, nobody is told. */
    public void live(MenuState part) { if (part != null && now != null) now = now.with(part); }

    /** The vendor changed the input, the signal or the picture mode, or a menu opened on them: the sources follow. */
    public void moved() { for (ValueSource s : sources) s.moved(); }

    /** {@code device} with the values of every source on it, null for a device that said nothing. */
    private void withOwn(MenuState device, Consumer<MenuState> cb) {
        if (device == null) { cb.accept(null); return; }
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
            threads.main(() -> cb.accept(done));
        });
    }

    /** {@code st} was asked for at the moment {@code asked}: old already for whoever wanted newer values since. */
    private void publish(MenuState st, long asked) {
        now = st;
        readAt = st == null || asked < wanted ? -1 : threads.now();
        for (Listener l : new ArrayList<>(listeners)) l.changed(st);
        List<Waiter> go = new ArrayList<>(waiting);
        go.removeIf(w -> st != null && w.since > asked);
        waiting.removeAll(go);
        for (Waiter w : go) w.then.accept(st != null);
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
        if (value != null && f.is(Trait.SKIP_SAME) && holds(f, value)) return Answer.same(f, value, who);
        if (value != null && SignalRule.greyed(profile, f, now).contains(value)) return Answer.refused(f, value, who, null, Answer.NOT_NOW);
        if (now != null && now.disabled(f)) return Answer.refused(f, value, who, null, Answer.NOT_NOW);
        if (f.is(Trait.SETUP_GATED) && !threads.setupDone()) {
            return Answer.refused(f, value, who, Note.toast("lumen_m_toast_setup_running"), Answer.SETUP);
        }
        Note n = refusal(f, value);
        if (n != null) return Answer.refused(f, value, who, n, n.res != null ? n.res : "refused");
        Confirm c = !who.asked() ? null : own != null ? own.confirm(f, value, now) : dev.confirm(f, value, now);
        return c == null ? null : Answer.ask(f, value, who, c);
    }

    /** The device has {@code value} already. Not when that was read before the last change, or while it takes another one. */
    private boolean holds(FeatureId f, String value) { return readAt >= 0 && !writing.contains(f) && value.equals(now.get(f)); }

    /**
     * {@link #check}, then the write. {@code cb} hears what became of it: where the device read its values after the write, once
     * {@link #now} holds them, else at once, and a read follows.
     */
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
        outdated();
        for (Listener l : listeners) if (l.shows()) { refresh(); return; }
    }

    /**
     * The vendor told of another input, signal or picture mode: what was read before, and what is being read now, is that of the one before.
     * Who needs a value reads it again.
     */
    public void outdated() {
        wanted = ++moment;
        readAt = -1;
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
        final long sent = ++moment;
        if (value != null) writing.add(f);
        Consumer<Result> back = r -> after(f, value, who, sent, r == null ? Result.failed(null) : r, cb);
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

    /** The answer to what was sent at the moment {@code sent}. */
    private void after(FeatureId f, String value, Origin who, long sent, Result r, Consumer<Answer> cb) {
        Answer a = Answer.of(f, value, who, r);
        if (a.done()) taken(f, a.now != null ? a.now : value, r.after);
        if (r.after == null) {
            writing.remove(f);
            outdated();
            refresh();
            cb.accept(a);
            return;
        }
        if (reading != 0 && wanted < sent) {                  // that read is from before the write, and nobody has asked since
            answers.drop();
            reading = 0;
        }
        withOwn(r.after, all -> {
            writing.remove(f);
            if (!dev.ready()) lost();
            else if (gone < sent) publish(all, sent);
            cb.accept(a);
        });
    }

    /** {@code value}: what the projector has now; what it was sent, while nobody has read it yet. */
    private void taken(FeatureId f, String value, MenuState after) {
        if (value != null && f.kind != FeatureKind.ACTION) written.accept(f.id, value);
        for (ValueSource s : sources) s.wrote(f, value, after);
    }

    /** The first setup is over: the same answer for the menu, for a caller from outside and for the pages of every adapter. */
    public boolean setupDone() { return threads.setupDone(); }

    /** Opens the screen {@code f}, {@code back} brings the menu back on BACK. False when it cannot open now. */
    public boolean open(FeatureId f, Runnable back) {
        if (f.is(Trait.SETUP_GATED) && !setupDone()) return false;
        ValueSource own = owners.get(f.row());
        return own != null ? own.open(f, back) : dev.open(f, back);
    }

}
