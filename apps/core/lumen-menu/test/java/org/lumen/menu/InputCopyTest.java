// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

/**
 * InputCopy over a vendor that keeps every value for each input, picture mode and kind of signal, as the XGIMI stores do (xgimipq.db), and
 * that writes only for the input on screen.
 */
final class InputCopyTest {
    private static final String PROFILE = "{\"schema\": 1, \"device\": \"test\", \"model\": \"T0001\", \"features\": {"
            + "\"picture.mode\": {\"options\": [\"movie\", \"game\", \"ai\"]},"
            + "\"picture.pq\": {\"items\": [\"brightness\", \"contrast\"], \"min\": 0, \"max\": 100},"
            + "\"picture.memc\": {\"options\": [\"off\", \"low\", \"high\"]},"
            + "\"picture.color_temp\": {\"options\": [\"standard\", \"warm\", \"user\"]},"
            + "\"picture.wb\": {}, \"picture.wb2\": {}, \"picture.wb2.red_gain\": {\"min\": 0, \"max\": 100},"
            + "\"picture.wb11\": {}, \"picture.cc\": {},"
            + "\"picture.wb11.level\": {\"options\": [\"5\", \"50\", \"100\"]},"
            + "\"picture.wb11.red\": {\"min\": 0, \"max\": 100}, \"picture.wb11.green\": {\"min\": 0, \"max\": 100},"
            + "\"picture.cc.color\": {\"options\": [\"red\", \"skin\"]},"
            + "\"picture.cc.hue\": {\"min\": 0, \"max\": 100},"
            + "\"picture.noise\": {\"options\": [\"off\", \"low\"]}, \"picture.dynamic_black\": {},"
            + "\"lamp\": {\"min\": 0, \"max\": 100},"
            + "\"picture.ultra120\": {},"
            + "\"picture.inputs\": {}, \"picture.inputs.same\": {}, \"picture.inputs.copy\": {}, \"picture.inputs.undo\": {}, \"picture.inputs.game\": {}"
            + "}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}";

    /** The values a fresh store has (the same for every input: the factory tables are equal per input). */
    private static Map<String, String> factory() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(FeatureId.PQ_BRIGHTNESS.id, "50");
        m.put(FeatureId.PQ_CONTRAST.id, "50");
        m.put(FeatureId.PICTURE_MEMC.id, "low");
        m.put(FeatureId.PICTURE_COLOR_TEMP.id, "standard");
        m.put(FeatureId.PICTURE_WB2_RED_GAIN.id, "50");
        m.put(FeatureId.PICTURE_NOISE.id, "off");
        for (String l : Arrays.asList("5", "50", "100")) {
            m.put(FeatureId.PICTURE_WB11_RED.id + "@" + l, "50");
            m.put(FeatureId.PICTURE_WB11_GREEN.id + "@" + l, "50");
        }
        for (String c : Arrays.asList("red", "skin")) m.put(FeatureId.PICTURE_CC_HUE.id + "@" + c, "50");
        return m;
    }

    /** A vendor: per (input, mode, format) values; writes go to the input on screen only. */
    private static class Fake implements ProjectorFeatures {
        int input = 1;
        String mode = "movie";
        HdrFormat format = HdrFormat.SDR;
        String wbLevel = "5", ccColor = "red";
        int lamp = 70;
        boolean locked, refuseNoise, askNoise, readInputNull;
        final Set<FeatureId> hidden = new HashSet<>();
        final Map<String, Map<String, String>> stores = new HashMap<>();
        final List<String> writes = new ArrayList<>();
        int reads, inputReads;

        Map<String, String> here() { return stores.computeIfAbsent(input + "|" + mode + "|" + format, k -> factory()); }

        Map<String, String> of(int in, String m, HdrFormat f) { return stores.computeIfAbsent(in + "|" + m + "|" + f, k -> factory()); }

        MenuState state() {
            Map<String, String> v = here();
            MenuState.Builder b = MenuState.builder().format(format);
            b.put(FeatureId.PICTURE_MODE, mode);
            b.put(FeatureId.LAMP, Integer.toString(lamp));
            b.put(FeatureId.PICTURE_ULTRA120, "off");
            for (FeatureId f : InputCopy.VALUES) if (v.containsKey(f.id)) b.put(f, v.get(f.id));
            b.put(FeatureId.PICTURE_WB11_LEVEL, wbLevel);
            b.put(FeatureId.PICTURE_WB11_RED, v.get(FeatureId.PICTURE_WB11_RED.id + "@" + wbLevel));
            b.put(FeatureId.PICTURE_WB11_GREEN, v.get(FeatureId.PICTURE_WB11_GREEN.id + "@" + wbLevel));
            b.put(FeatureId.PICTURE_CC_COLOR, ccColor);
            b.put(FeatureId.PICTURE_CC_HUE, v.get(FeatureId.PICTURE_CC_HUE.id + "@" + ccColor));
            for (FeatureId f : hidden) b.hide(f);
            return b.build();
        }

        @Override public Set<FeatureId> implemented() { return EnumSet.allOf(FeatureId.class); }
        @Override public boolean ready() { return true; }
        @Override public void read(Consumer<MenuState> cb) { reads++; cb.accept(state()); }
        @Override public void readInput(Consumer<Integer> cb) { inputReads++; cb.accept(readInputNull ? null : input); }

        @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
            writes.add(input + " " + f.id + "=" + value);
            if (f == FeatureId.PICTURE_WB11_LEVEL) wbLevel = value;
            else if (f == FeatureId.PICTURE_CC_COLOR) ccColor = value;
            else if (f == FeatureId.LAMP) lamp = Integer.parseInt(value);
            else if (f == FeatureId.PICTURE_MODE) mode = value;
            else if (InputCopy.levelGroup(f) == 0) here().put(f.id + "@" + wbLevel, value);
            else if (InputCopy.levelGroup(f) == 1) here().put(f.id + "@" + ccColor, value);
            else {
                here().put(f.id, value);
                if (f == FeatureId.PICTURE_COLOR_TEMP) here().put(FeatureId.PICTURE_WB2_RED_GAIN.id, "50");   // the stock link
            }
            cb.accept(Result.done(state()));
        }

        @Override public void run(FeatureId action, Consumer<Result> cb) { cb.accept(Result.done(state())); }
        @Override public boolean open(FeatureId screen, Runnable onClosed) { return false; }

        @Override public Note blocked(FeatureId feature, String value, MenuState now) {
            if (refuseNoise && feature == FeatureId.PICTURE_NOISE && value != null) return Note.of("lumen_m_toast_failed");
            return locked ? Note.of("lumen_m_toast_failed") : null;
        }

        @Override public Note locked(FeatureId feature, MenuState now) { return locked ? Note.of("lumen_m_toast_failed") : null; }

        @Override public Confirm confirm(FeatureId feature, String value, MenuState now) {
            return askNoise && feature == FeatureId.PICTURE_NOISE && value != null ? new Confirm("t", "m", "ok") : null;
        }
    }

    /** The vendor answers later (a HAL thread): every read waits until drain. */
    private static final class Slow extends Fake {
        final List<Runnable> later = new ArrayList<>();
        @Override public void read(Consumer<MenuState> cb) { reads++; later.add(() -> cb.accept(state())); }
        @Override public void readInput(Consumer<Integer> cb) { inputReads++; later.add(() -> cb.accept(input)); }
        void drain() { while (!later.isEmpty()) later.remove(0).run(); }
    }

    private static final class Mem implements InputCopy.Store {
        /** What lies on the disk. */
        String text = "";
        int saves;
        /** The disk takes nothing; nobody can read it; it takes its time, until {@link #works}. */
        boolean refuses, unreadable, slow;
        final List<Runnable> later = new ArrayList<>();

        @Override public String load() { return unreadable ? null : text; }

        @Override public void save(String t, Consumer<Boolean> kept) {
            saves++;
            Runnable write = () -> {
                if (!refuses) text = t;
                kept.accept(!refuses);
            };
            if (slow) later.add(write);
            else write.run();
        }

        void works() { while (!later.isEmpty()) later.remove(0).run(); }
    }

    private static final MenuProfile p = MenuProfile.parse(PROFILE);

    private Fake d = new Fake();
    private Mem m = new Mem();
    private InputCopy c = new InputCopy(d, p, m);
    private InputCopy.Done last;

    private static void user(Fake d, FeatureId f, String v, InputCopy c) {            // a press in the menu, then its hook
        d.set(f, v, r -> c.afterWrite(f, r.after));
    }

    /** The rows that a copy may write. */
    private static Set<String> copied() {
        Set<String> out = new HashSet<>();
        for (FeatureId f : InputCopy.VALUES) out.add(f.id);
        for (FeatureId[] g : InputCopy.LEVELS) for (FeatureId f : g) out.add(f.id);
        return out;
    }

    @Test void nothingStoredIsTheStock() {
        // stock: nothing stored, nothing read, nothing written
        c.check(x -> last = x);
        assertWithMessage("nothing stored: NONE").that(last.outcome).isEqualTo(InputCopy.Outcome.NONE);
        assertWithMessage("nothing stored: no read, no input read, no write").that(d.reads == 0 && d.inputReads == 0 && d.writes.isEmpty()).isTrue();
        assertWithMessage("nothing stored: nothing saved").that(m.saves == 0 && !c.active() && !c.same()).isTrue();
        user(d, FeatureId.PQ_BRIGHTNESS, "61", c);
        assertWithMessage("switch off: a change stays on its input (stock)").that(m.text.isEmpty() && d.inputReads == 0).isTrue();
        d.input = 2;
        c.check(x -> last = x);
        assertWithMessage("switch off: input 2 keeps its own value").that(d.here().get(FeatureId.PQ_BRIGHTNESS.id)).isEqualTo("50");
    }

    /** An error in the middle of an action: whoever asked hears of it, and the next action does not wait for an end that never comes. */
    @Test void anActionThatBreaksEnds() {
        boolean[] breaks = {true};
        d = new Fake() {
            @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
                if (breaks[0]) throw new IllegalStateException("the vendor's answer does not fit");
                super.set(f, value, cb);
            }
        };
        c = new InputCopy(d, p, m);
        assertThrows(IllegalStateException.class, () -> c.copy(x -> last = x));
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.FAILED);
        assertThat(m.text).isEmpty();
        breaks[0] = false;
        c.copy(x -> last = x);
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.DONE);
        assertThat(c.canUndo(d.state())).isTrue();
    }

    /** The vendor sends its events in heaps: however many come while it is asked, one more look answers them all. */
    @Test void manyEventsAreOneLook() {
        Slow slow = new Slow();
        InputCopy copies = new InputCopy(slow, p, m);
        copies.copy(x -> last = x);
        slow.drain();
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.DONE);
        slow.input = 2;
        slow.of(1, "movie", HdrFormat.SDR);
        slow.of(2, "movie", HdrFormat.SDR).put(FeatureId.PQ_BRIGHTNESS.id, "33");
        int before = slow.inputReads;
        List<InputCopy.Done> told = new ArrayList<>();
        for (int i = 0; i < 50; i++) copies.check(told::add);
        slow.drain();
        // two looks, and the one that writes asks whether it is still that input: after its reads, once the disk has what was there before, before
        // its one value and at the end
        assertThat(slow.inputReads - before).isEqualTo(6);
        assertThat(told).hasSize(50);
        assertThat(told.get(0).outcome).isEqualTo(InputCopy.Outcome.DONE);
        assertThat(told.get(49).outcome).isEqualTo(InputCopy.Outcome.NONE);
        assertThat(slow.here().get(FeatureId.PQ_BRIGHTNESS.id)).isEqualTo("50");
    }

    /** Goes to another picture right before one of the calls that it gets. */
    private static final class Restless extends Fake {
        int calls, at = Integer.MAX_VALUE;
        Runnable goes;

        private void call() { if (++calls == at) goes.run(); }

        @Override public void read(Consumer<MenuState> cb) {
            call();
            super.read(cb);
        }
        @Override public void readInput(Consumer<Integer> cb) {
            call();
            super.readInput(cb);
        }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
            call();
            super.set(f, value, cb);
        }
    }

    /**
     * An input takes its copy, and at any one of the calls the film changes to HDR, or the user goes to the next input. The values are not
     * those of the picture that has come, and the input that was left does not count as one that has them.
     */
    @Test void aPassEndsWithItsPicture() {
        for (boolean film : new boolean[] {true, false}) {
            boolean went = true;
            for (int at = 1; went; at++) {
                String when = (film ? "HDR" : "the next input") + " at call " + at;
                Restless d = new Restless();
                InputCopy c = new InputCopy(d, p, new Mem());
                Map<String, String> one = d.of(1, "movie", HdrFormat.SDR), two = d.of(2, "movie", HdrFormat.SDR);
                one.put(FeatureId.PQ_BRIGHTNESS.id, "62");
                one.put(FeatureId.PICTURE_MEMC.id, "high");
                one.put(FeatureId.PICTURE_WB11_RED.id + "@50", "44");
                two.put(FeatureId.PQ_BRIGHTNESS.id, "33");
                Map<String, String> own = new HashMap<>(two);
                c.copy(x -> last = x);
                d.input = 2;
                d.calls = 0;
                d.at = at;
                d.goes = () -> {
                    if (film) d.format = HdrFormat.HDR10;
                    else d.input = 3;
                };
                c.check(x -> last = x);
                went = d.calls >= at;
                assertWithMessage(when + ": the levels where the user left them").that(d.wbLevel + " " + d.ccColor).isEqualTo("5 red");
                // the one value that was on its way while the picture changed
                assertWithMessage(when).that(changed(d.of(2, "movie", HdrFormat.HDR10))).isAtMost(1);
                Map<String, String> three = d.of(3, "movie", HdrFormat.SDR);
                // at the first call nothing has begun yet, so the copy is that input's own then
                if (film || at > 1) assertWithMessage(when).that(changed(three)).isAtMost(1);
                else assertWithMessage(when).that(three).isEqualTo(one);
                d.at = Integer.MAX_VALUE;
                d.format = HdrFormat.SDR;
                d.input = 2;
                c.check(x -> last = x);
                assertWithMessage(when).that(two).isEqualTo(one);
                c.undo(x -> last = x);
                assertWithMessage(when).that(two).isEqualTo(own);
            }
        }
    }

    /** How many values of an input are not those of the factory. */
    private static long changed(Map<String, String> of) {
        Map<String, String> fresh = factory();
        return of.keySet().stream().filter(k -> !of.get(k).equals(fresh.get(k))).count();
    }

    /**
     * The power goes at any one of the calls of an input that takes its copy. After the next start it takes it again, and Undo has the values
     * from before the first try, not those that this one had written.
     */
    @Test void aPowerCutLosesNoValueOfTheInput() {
        boolean cut = true;
        for (int at = 1; cut; at++) {
            String when = "power cut at call " + at;
            Restless d = new Restless();
            Mem m = new Mem();
            Map<String, String> one = d.of(1, "movie", HdrFormat.SDR), two = d.of(2, "movie", HdrFormat.SDR);
            one.put(FeatureId.PQ_BRIGHTNESS.id, "62");
            one.put(FeatureId.PICTURE_MEMC.id, "high");
            one.put(FeatureId.PICTURE_WB11_RED.id + "@50", "44");
            two.put(FeatureId.PQ_BRIGHTNESS.id, "33");
            Map<String, String> own = new HashMap<>(two);
            InputCopy before = new InputCopy(d, p, m);
            before.copy(x -> last = x);
            d.input = 2;
            d.calls = 0;
            d.at = at;
            d.goes = () -> { throw new IllegalStateException("no power"); };
            cut = false;
            try {
                before.check(x -> last = x);
            } catch (IllegalStateException e) {
                cut = true;
            }
            d.at = Integer.MAX_VALUE;
            InputCopy next = new InputCopy(d, p, m);
            next.check(x -> last = x);
            assertWithMessage(when).that(two).isEqualTo(one);
            next.undo(x -> last = x);
            assertWithMessage(when).that(two).isEqualTo(own);
        }
    }

    /** Input 1 has values of its own, input 2 another brightness, and input 1's are copied. */
    private static void twoInputs(Fake d, InputCopy c) {
        Map<String, String> one = d.of(1, "movie", HdrFormat.SDR);
        one.put(FeatureId.PQ_BRIGHTNESS.id, "62");
        one.put(FeatureId.PICTURE_MEMC.id, "high");
        one.put(FeatureId.PICTURE_WB11_RED.id + "@50", "44");
        d.of(2, "movie", HdrFormat.SDR).put(FeatureId.PQ_BRIGHTNESS.id, "33");
        c.copy(x -> { });
    }

    /** The power goes at any one of the calls, and after the next start the user wants none of it: Undo gives back what was there before. */
    @Test void undoRightAfterAPowerCut() {
        boolean cut = true;
        for (int at = 1; cut; at++) {
            String when = "power cut at call " + at;
            Restless d = new Restless();
            Mem m = new Mem();
            InputCopy before = new InputCopy(d, p, m);
            twoInputs(d, before);
            Map<String, String> two = d.of(2, "movie", HdrFormat.SDR), own = new HashMap<>(two);
            d.input = 2;
            d.calls = 0;
            d.at = at;
            d.goes = () -> { throw new IllegalStateException("no power"); };
            cut = false;
            try {
                before.check(x -> last = x);
            } catch (IllegalStateException e) {
                cut = true;
            }
            d.at = Integer.MAX_VALUE;
            InputCopy next = new InputCopy(d, p, m);
            next.undo(x -> last = x);
            assertWithMessage(when).that(last.outcome).isEqualTo(InputCopy.Outcome.DONE);
            assertWithMessage(when).that(two).isEqualTo(own);
        }
    }

    /** Nothing goes to the projector before the disk has what was there, and a power cut in that moment leaves the input as it was. */
    @Test void theProjectorWaitsForTheDisk() {
        twoInputs(d, c);
        Map<String, String> two = d.of(2, "movie", HdrFormat.SDR), own = new HashMap<>(two);
        d.input = 2;
        d.writes.clear();
        m.slow = true;
        last = null;
        c.check(x -> last = x);
        assertThat(two).isEqualTo(own);
        assertThat(last).isNull();
        String onDisk = m.text;                                 // the power goes now
        m.works();
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.DONE);
        assertThat(two).isEqualTo(d.of(1, "movie", HdrFormat.SDR));
        two.clear();
        two.putAll(own);
        m = new Mem();
        m.text = onDisk;
        c = new InputCopy(d, p, m);
        c.check(x -> last = x);
        assertThat(two).isEqualTo(d.of(1, "movie", HdrFormat.SDR));
        c.undo(x -> last = x);
        assertThat(two).isEqualTo(own);
    }

    /** The film changes, or the user goes to the next input, while the disk is busy: the values were for the one before. */
    @Test void anotherPictureWhileTheDiskIsBusy() {
        for (boolean film : new boolean[] {true, false}) {
            d = new Fake();
            m = new Mem();
            c = new InputCopy(d, p, m);
            twoInputs(d, c);
            d.input = 2;
            m.slow = true;
            c.check(x -> last = x);
            if (film) d.format = HdrFormat.HDR10;
            else d.input = 3;
            m.works();
            assertThat(last.outcome).isEqualTo(InputCopy.Outcome.FAILED);
            assertThat(changed(d.here())).isEqualTo(0);
            assertThat(d.of(2, "movie", HdrFormat.SDR).get(FeatureId.PQ_BRIGHTNESS.id)).isEqualTo("33");
        }
    }

    /** What the disk does not take was never done: nothing is written, nothing is on in the menu, and the next try does all of it. */
    @Test void aDiskThatRefusesLetsNothingBegin() {
        m.refuses = true;
        c.copy(x -> last = x);
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.FAILED);
        assertThat(c.canUndo(d.state())).isFalse();
        assertThat(c.active()).isFalse();
        c.setSame(true, x -> last = x);
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.FAILED);
        assertThat(c.same()).isFalse();
        c.copyToGame(x -> last = x);
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.FAILED);
        assertThat(c.active()).isFalse();
        assertThat(m.text).isEmpty();

        m.refuses = false;
        twoInputs(d, c);
        Map<String, String> two = d.of(2, "movie", HdrFormat.SDR), own = new HashMap<>(two);
        String copied = m.text;
        d.input = 2;
        m.refuses = true;
        c.check(x -> last = x);
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.FAILED);
        assertThat(two).isEqualTo(own);
        assertThat(m.text).isEqualTo(copied);
        m.refuses = false;
        c.check(x -> last = x);
        assertThat(two).isEqualTo(d.of(1, "movie", HdrFormat.SDR));

        m.refuses = true;
        c.undo(x -> last = x);
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.FAILED);
        assertThat(two).isEqualTo(d.of(1, "movie", HdrFormat.SDR));
        assertWithMessage("it can still be undone").that(c.canUndo(d.state())).isTrue();
        m.refuses = false;
        c.undo(x -> last = x);
        assertThat(two).isEqualTo(own);
    }

    /** Off that was not kept would be on again after the next start, so the row says on. */
    @Test void aSwitchThatTheDiskDoesNotTakeStaysAsItWas() {
        c.setSame(true, x -> last = x);
        m.refuses = true;
        c.setSame(false, x -> last = x);
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.FAILED);
        assertThat(c.same()).isTrue();
        m.refuses = false;
        c.setSame(false, x -> last = x);
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.DONE);
        assertThat(c.same()).isFalse();
        assertThat(new InputCopy(d, p, m).same()).isFalse();
    }

    /** The user switches it off while a copy that has switched it on waits for the disk, which then refuses: off it is. */
    @Test void offWhileTheDiskIsBusyIsOff() {
        c.setSame(true, x -> last = x);
        m.slow = true;
        c.copy(x -> last = x);
        c.setSame(false, x -> { });
        m.refuses = true;
        m.later.remove(0).run();
        assertThat(c.same()).isFalse();
        m.refuses = false;
        m.works();
        assertThat(c.same()).isFalse();
        assertThat(new InputCopy(d, p, m).same()).isFalse();
    }

    /** Before the first unlock nobody can read what is stored. That is not "nothing stored", and nothing is written over it. */
    @Test void whatCannotBeReadIsNotWrittenOver() {
        twoInputs(d, c);
        String stored = m.text;
        int saves = m.saves;
        m.unreadable = true;
        c = new InputCopy(d, p, m);
        assertThat(c.canUndo(d.state())).isFalse();
        c.copy(x -> last = x);
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.FAILED);
        c.setSame(true, x -> last = x);
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.FAILED);
        c.setSame(false, x -> last = x);
        assertThat(last.outcome).isEqualTo(InputCopy.Outcome.FAILED);
        assertThat(m.saves).isEqualTo(saves);
        m.unreadable = false;
        assertThat(m.text).isEqualTo(stored);
        assertThat(c.canUndo(d.state())).isTrue();
    }

    @Test void aCopyReachesTheOtherInputOnce() {
        // copy from HDMI 1, movie, SDR
        Map<String, String> one = d.of(1, "movie", HdrFormat.SDR);
        one.put(FeatureId.PQ_BRIGHTNESS.id, "62");
        one.put(FeatureId.PQ_CONTRAST.id, "41");
        one.put(FeatureId.PICTURE_MEMC.id, "high");
        one.put(FeatureId.PICTURE_COLOR_TEMP.id, "user");
        one.put(FeatureId.PICTURE_WB2_RED_GAIN.id, "47");
        one.put(FeatureId.PICTURE_WB11_RED.id + "@50", "44");
        one.put(FeatureId.PICTURE_WB11_GREEN.id + "@100", "53");
        one.put(FeatureId.PICTURE_CC_HUE.id + "@skin", "57");
        d.of(2, "movie", HdrFormat.SDR).put(FeatureId.PQ_BRIGHTNESS.id, "33");
        d.of(2, "movie", HdrFormat.HDR10).put(FeatureId.PQ_BRIGHTNESS.id, "70");
        d.of(2, "game", HdrFormat.SDR).put(FeatureId.PQ_BRIGHTNESS.id, "71");
        Map<String, String> copied = new LinkedHashMap<>(one);
        c.copy(x -> last = x);
        assertWithMessage("copy: DONE with the values of the page").that(last.outcome == InputCopy.Outcome.DONE && last.written == copied.size()).isTrue();
        assertWithMessage("copy: the level choices back on their levels").that("5".equals(d.wbLevel) && "red".equals(d.ccColor)).isTrue();
        assertWithMessage("copy: the input it came from is unchanged").that(copied).isEqualTo(d.of(1, "movie", HdrFormat.SDR));
        assertWithMessage("copy: nothing else written on the input it came from")
                .that(d.writes.stream().allMatch(w -> w.startsWith("1 picture.wb11.level=") || w.startsWith("1 picture.cc.color="))).isTrue();
        assertWithMessage("copy: Undo is offered").that(c.canUndo(d.state()) && c.active() && !c.same()).isTrue();
        assertWithMessage("copy: stored").that(m.text.startsWith(CopiedPictures.VERSION)).isTrue();
        d.writes.clear();
        d.input = 2;
        c.check(x -> last = x);
        Map<String, String> two = d.of(2, "movie", HdrFormat.SDR);
        assertWithMessage("input 2 took the copy").that(copied).isEqualTo(two);
        assertWithMessage("input 2: DONE with the written values").that(last.outcome == InputCopy.Outcome.DONE && last.written > 0).isTrue();
        assertWithMessage("input 2: its HDR10 values untouched").that(d.of(2, "movie", HdrFormat.HDR10).get(FeatureId.PQ_BRIGHTNESS.id)).isEqualTo("70");
        assertWithMessage("input 2: its game mode untouched").that(d.of(2, "game", HdrFormat.SDR).get(FeatureId.PQ_BRIGHTNESS.id)).isEqualTo("71");
        assertWithMessage("never the light, the mode, Ultra 120")
                .that(d.lamp == 70 && "movie".equals(d.mode)
                        && d.writes.stream().noneMatch(w -> w.contains(" lamp=") || w.contains(" picture.mode=") || w.contains("ultra120"))).isTrue();
        Set<String> allowed = copied();
        boolean only = true;
        for (String w : d.writes) only &= allowed.contains(w.substring(w.indexOf(' ') + 1, w.indexOf('=')));
        assertWithMessage("only the rows of VALUES and LEVELS are written").that(only).isTrue();
        int ct = -1, gain = -1;
        for (int i = 0; i < d.writes.size(); i++) {
            if (d.writes.get(i).contains("picture.color_temp=")) ct = i;
            if (d.writes.get(i).contains("picture.wb2.red_gain=")) gain = i;
        }
        assertWithMessage("the colour temperature before its white balance (the stock link)").that(ct >= 0 && gain > ct).isTrue();
        d.writes.clear();
        c.check(x -> last = x);
        assertWithMessage("taken once: a second check writes nothing").that(last.outcome == InputCopy.Outcome.NONE && d.writes.isEmpty()).isTrue();
    }

    @Test void undoGivesEveryInputItsOwnValuesBack() {
        // undo: input 2 gets its old values back, input 3 never took the copy and stays
        d.of(2, "movie", HdrFormat.SDR).put(FeatureId.PQ_BRIGHTNESS.id, "33");
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PQ_BRIGHTNESS.id, "62");
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PQ_CONTRAST.id, "41");
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_CC_HUE.id + "@skin", "57");
        c.copy(x -> last = x);
        d.input = 2;
        c.check(x -> last = x);
        assertWithMessage("input 2 took the copy").that(d.of(2, "movie", HdrFormat.SDR).get(FeatureId.PQ_BRIGHTNESS.id)).isEqualTo("62");
        d.input = 1;
        c.undo(x -> last = x);
        assertWithMessage("undo: DONE, nothing to write on the input it came from").that(last.outcome == InputCopy.Outcome.DONE && last.written == 0).isTrue();
        assertWithMessage("undo: no Undo row any more").that(c.canUndo(d.state())).isFalse();
        d.input = 2;
        c.check(x -> last = x);
        assertWithMessage("undo: input 2 has its own brightness back").that(d.of(2, "movie", HdrFormat.SDR).get(FeatureId.PQ_BRIGHTNESS.id)).isEqualTo("33");
        assertWithMessage("undo: input 2 has the factory values back")
                .that("50".equals(d.of(2, "movie", HdrFormat.SDR).get(FeatureId.PQ_CONTRAST.id))
                        && "50".equals(d.of(2, "movie", HdrFormat.SDR).get(FeatureId.PICTURE_CC_HUE.id + "@skin"))).isTrue();
        d.writes.clear();
        d.input = 3;
        c.check(x -> last = x);
        assertWithMessage("undo: input 3 never took it and is not written").that(d.writes.isEmpty()).isTrue();
        assertWithMessage("undo: everything done, nothing stored").that(m.text.isEmpty() && !c.active()).isTrue();
    }

    @Test void undoBeforeAnInputTookItLeavesThatInputAlone() {
        // undo before input 2 showed the mode: input 2 keeps its values and is never written
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PQ_CONTRAST.id, "12");
        d.of(2, "movie", HdrFormat.SDR).put(FeatureId.PQ_CONTRAST.id, "88");
        c.copy(x -> last = x);
        c.undo(x -> last = x);
        d.writes.clear();
        d.input = 2;
        c.check(x -> last = x);
        assertWithMessage("undo first: input 2 untouched")
                .that(d.writes.isEmpty() && "88".equals(d.of(2, "movie", HdrFormat.SDR).get(FeatureId.PQ_CONTRAST.id))).isTrue();
    }

    @Test void theSwitchSharesEveryChangeBothWays() {
        // Same settings on all inputs: a copy now, then each change is shared both ways
        c.setSame(true, x -> last = x);
        assertWithMessage("switch on: DONE and on").that(last.outcome == InputCopy.Outcome.DONE && c.same()).isTrue();
        user(d, FeatureId.PQ_BRIGHTNESS, "64", c);
        d.input = 2;
        c.check(x -> last = x);
        assertWithMessage("switch on: input 2 took the change").that(d.here().get(FeatureId.PQ_BRIGHTNESS.id)).isEqualTo("64");
        user(d, FeatureId.PICTURE_WB11_LEVEL, "100", c);
        user(d, FeatureId.PICTURE_WB11_RED, "39", c);
        user(d, FeatureId.PICTURE_COLOR_TEMP, "warm", c);
        d.input = 1;
        d.wbLevel = "5";
        c.check(x -> last = x);
        assertWithMessage("switch on: input 1 took the level value of input 2").that(d.here().get(FeatureId.PICTURE_WB11_RED.id + "@100")).isEqualTo("39");
        assertWithMessage("switch on: input 1 took the colour temperature").that(d.here().get(FeatureId.PICTURE_COLOR_TEMP.id)).isEqualTo("warm");
        assertWithMessage("switch on: the level choice back where it was").that(d.wbLevel).isEqualTo("5");
        d.mode = "game";
        user(d, FeatureId.PQ_CONTRAST, "22", c);
        d.input = 3;
        c.check(x -> last = x);
        assertWithMessage("switch on: a new mode is shared whole").that(d.here().get(FeatureId.PQ_CONTRAST.id)).isEqualTo("22");
        c.setSame(false, x -> last = x);
        d.input = 1;
        d.mode = "movie";
        user(d, FeatureId.PQ_BRIGHTNESS, "80", c);
        d.input = 2;
        c.check(x -> last = x);
        assertWithMessage("switch off again: a change stays on its input").that(d.here().get(FeatureId.PQ_BRIGHTNESS.id)).isEqualTo("64");
        assertWithMessage("switch on: the level choice itself is no shared value").that(m.text.contains(FeatureId.PICTURE_WB11_LEVEL.id + "@")).isFalse();
    }

    @Test void aClosedPageIsNeitherCopiedNorWritten() {
        // a locked page (AI, a running game): nothing is copied or written
        d.locked = true;
        c.copy(x -> last = x);
        assertWithMessage("locked: LOCKED with the stock note, nothing stored")
                .that(last.outcome == InputCopy.Outcome.LOCKED && last.note != null && m.text.isEmpty()).isTrue();
        d.locked = false;
        c.copy(x -> last = x);
        d.input = 2;
        d.locked = true;
        d.writes.clear();
        c.check(x -> last = x);
        assertWithMessage("locked input: LOCKED, no write, still to take")
                .that(last.outcome == InputCopy.Outcome.LOCKED && d.writes.isEmpty() && c.active()).isTrue();
        d.locked = false;
        c.check(x -> last = x);
        assertWithMessage("unlocked later: it takes the copy").that(last.outcome).isEqualTo(InputCopy.Outcome.DONE);
    }

    @Test void aRefusedRowIsLeftAndTheRestIsWritten() {
        // a write stock refuses now is left as it is, the rest is written
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_NOISE.id, "low");
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PQ_CONTRAST.id, "30");
        c.copy(x -> last = x);
        d.input = 2;
        d.refuseNoise = true;
        c.check(x -> last = x);
        assertWithMessage("refused row left as it is")
                .that("off".equals(d.here().get(FeatureId.PICTURE_NOISE.id)) && "30".equals(d.here().get(FeatureId.PQ_CONTRAST.id))).isTrue();
    }

    @Test void withoutAnInputNothingIsDone() {
        // no input read: nothing done
        d.readInputNull = true;
        c.copy(x -> last = x);
        assertWithMessage("no input: FAILED, nothing stored").that(last.outcome == InputCopy.Outcome.FAILED && m.text.isEmpty() && d.writes.isEmpty()).isTrue();
    }

    @Test void aSmallModelCopiesItsOwnRows() {
        // a profile without the level rows copies only its own rows
        MenuProfile small = MenuProfile.parse("{\"schema\": 1, \"device\": \"t2\", \"model\": \"T0002\", \"features\": {"
                + "\"picture.mode\": {\"options\": [\"movie\"]}, \"picture.pq\": {\"items\": [\"brightness\"], \"min\": 0, \"max\": 100},"
                + "\"picture.inputs\": {}, \"picture.inputs.copy\": {}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");
        assertWithMessage("small profile reads").that(small.ok()).isTrue();
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, small, m);
        c.copy(x -> last = x);
        assertWithMessage("small profile: only its brightness").that(last.written == 1 && d.writes.isEmpty()).isTrue();
    }

    @Test void whatIsStoredComesBackAndJunkIsTheStock() {
        // the store reads back what it wrote; anything else is stock
        CopiedPictures s = CopiedPictures.parse("inputs 1\nsame\nentry\tmovie|SDR\t3\t2\nval\tpicture.memc\t3\thigh\n"
                + "taken\t1\t3\nbefore\t2\tpicture.memc\toff\nback\t3\n");
        assertWithMessage("store: parsed")
                .that(s.same && s.entries.get("movie|SDR").ver == 3 && s.entries.get("movie|SDR").undo == 2
                        && "high".equals(s.entries.get("movie|SDR").vals.get("picture.memc")) && s.entries.get("movie|SDR").back.containsKey(3)).isTrue();
        assertWithMessage("store: round trip").that(s.text()).isEqualTo(CopiedPictures.parse(s.text()).text());
        assertWithMessage("store: another version is stock").that(CopiedPictures.parse("inputs 9\nsame\n").same).isFalse();
        assertWithMessage("store: broken text is stock")
                .that(CopiedPictures.parse("inputs 1\nentry\tx").entries.isEmpty()
                        && CopiedPictures.parse("inputs 1\nval\ta\t1\tb\n").entries.isEmpty()).isTrue();
        assertWithMessage("store: empty when nothing").that(new CopiedPictures().text().isEmpty()).isTrue();
    }

    @Test void theKeyIsAModeAndAFormat() {
        // the key: a mode and a format, else nothing
        Set<String> allowed = copied();
        assertWithMessage("key")
                .that("movie|SDR".equals(c.key(MenuState.builder().put(FeatureId.PICTURE_MODE, "movie").format(HdrFormat.SDR).build()))
                        && c.key(MenuState.builder().put(FeatureId.PICTURE_MODE, "movie").build()) == null && c.key(null) == null).isTrue();
        assertWithMessage("never copied: the light, Boost, the iris, Ultra 120, the mode")
                .that(!allowed.contains(FeatureId.LAMP.id) && !allowed.contains(FeatureId.PICTURE_ULTRA120.id)
                        && !allowed.contains(FeatureId.PICTURE_MODE.id) && !allowed.contains(FeatureId.BOOST.id)
                        && !allowed.contains(FeatureId.PICTURE_AUTO_SWITCH.id)).isTrue();
    }

    @Test void aLinkOfTheVendorIsWrittenAgain() {
        // a vendor link moves a value already right: the second pass writes it once more
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_COLOR_TEMP.id, "user");
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_WB2_RED_GAIN.id, "47");
        d.of(2, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_WB2_RED_GAIN.id, "47");
        c.copy(x -> last = x);
        d.input = 2;
        c.check(x -> last = x);
        assertWithMessage("link: the gain the colour temperature put back is written again")
                .that("47".equals(d.here().get(FeatureId.PICTURE_WB2_RED_GAIN.id)) && "user".equals(d.here().get(FeatureId.PICTURE_COLOR_TEMP.id))).isTrue();
    }

    @Test void onePassAtATime() {
        // one pass at a time: a press while a pass waits for the vendor runs after it
        Slow slow = new Slow();
        c = new InputCopy(slow, p, m);
        List<InputCopy.Done> got = new ArrayList<>();
        c.copy(got::add);
        c.copy(got::add);
        assertWithMessage("serial: the second waits (one input read)").that(slow.inputReads == 1 && got.isEmpty()).isTrue();
        slow.drain();
        assertWithMessage("serial: both done in order")
                .that(got.size() == 2 && got.get(0).outcome == InputCopy.Outcome.DONE && got.get(1).outcome == InputCopy.Outcome.DONE
                        && slow.inputReads == 4).isTrue();
    }

    @Test void whatElseIsNeverTaken() {
        // Undo turns the switch off; a row stock asks about first, a hidden row and the input a copy came from
        c.setSame(true, x -> last = x);
        c.undo(x -> last = x);
        assertWithMessage("undo: the switch goes off with it (it would share the copy again)").that(last.outcome == InputCopy.Outcome.DONE && !c.same()).isTrue();
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_NOISE.id, "low");
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PQ_CONTRAST.id, "30");
        c.copy(x -> last = x);
        d.writes.clear();
        c.check(x -> last = x);
        assertWithMessage("the input a copy came from takes nothing (no level pass)").that(last.outcome == InputCopy.Outcome.NONE && d.writes.isEmpty()).isTrue();
        d.input = 2;
        d.askNoise = true;
        c.check(x -> last = x);
        assertWithMessage("a row stock asks about first is left as it is")
                .that("off".equals(d.here().get(FeatureId.PICTURE_NOISE.id)) && "30".equals(d.here().get(FeatureId.PQ_CONTRAST.id))
                        && d.writes.stream().noneMatch(w -> w.contains("picture.noise="))).isTrue();
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_NOISE.id, "low");
        d.hidden.add(FeatureId.PICTURE_NOISE);
        c.copy(x -> last = x);
        assertWithMessage("a row the page hides now is not copied").that(last.outcome == InputCopy.Outcome.DONE && !m.text.contains("picture.noise")).isTrue();
    }

    @Test void theCopyIntoTheGamePicture() {
        // Copy into Game: the values of a mode go into the game picture of every input for its signal
        //     type, the rows that add delay and the dynamic black left out; the picture mode itself is never written
        d.format = HdrFormat.HDR10;
        Map<String, String> film = d.of(1, "movie", HdrFormat.HDR10);
        film.put(FeatureId.PQ_BRIGHTNESS.id, "44");
        film.put(FeatureId.PICTURE_COLOR_TEMP.id, "warm");
        film.put(FeatureId.PICTURE_MEMC.id, "high");
        film.put(FeatureId.PICTURE_NOISE.id, "low");
        film.put(FeatureId.PICTURE_DYNAMIC_BLACK.id, "on");
        film.put(FeatureId.PICTURE_WB11_RED.id + "@50", "41");
        Map<String, String> filmBefore = new LinkedHashMap<>(film);
        assertWithMessage("game copy: offered outside the game picture").that(c.canGame(d.state())).isTrue();
        assertWithMessage("game copy: not offered before the signal type is read").that(c.canGame(null)).isFalse();
        c.copyToGame(x -> last = x);
        assertWithMessage("game copy: DONE (" + last + ")").that(last.outcome == InputCopy.Outcome.DONE && last.written > 0).isTrue();
        assertWithMessage("game copy: stored for the game picture of HDR10")
                .that(m.text.contains("entry\tgame|HDR10\t") && !m.text.contains("entry\tmovie|")).isTrue();
        assertWithMessage("game copy: no row that adds delay, no dynamic black")
                .that(!m.text.contains("picture.memc") && !m.text.contains("picture.noise") && !m.text.contains("picture.dynamic_black")).isTrue();
        assertWithMessage("game copy: the mode it came from unchanged, no picture mode written")
                .that(filmBefore.equals(d.of(1, "movie", HdrFormat.HDR10)) && d.writes.stream().noneMatch(w -> w.contains("picture.mode="))).isTrue();
        assertWithMessage("game copy: no undo outside the game picture").that(c.canUndo(d.state())).isFalse();
        d.writes.clear();
        c.check(x -> last = x);
        assertWithMessage("game copy: the mode it came from takes nothing").that(last.outcome == InputCopy.Outcome.NONE && d.writes.isEmpty()).isTrue();
        d.format = HdrFormat.SDR;
        d.mode = "game";                                     // the game mode runs on input 1 with an SDR signal
        c.check(x -> last = x);
        assertWithMessage("game copy: the SDR game picture untouched")
                .that(last.outcome == InputCopy.Outcome.NONE && "50".equals(d.of(1, "game", HdrFormat.SDR).get(FeatureId.PQ_BRIGHTNESS.id))).isTrue();
        d.format = HdrFormat.HDR10;                          // and with HDR10
        assertWithMessage("game copy: not offered in the game picture").that(c.canGame(d.state())).isFalse();
        c.check(x -> last = x);
        Map<String, String> g1 = d.of(1, "game", HdrFormat.HDR10);
        assertWithMessage("game copy: input 1's game picture took it (" + last + ")")
                .that(last.outcome == InputCopy.Outcome.DONE && "44".equals(g1.get(FeatureId.PQ_BRIGHTNESS.id))
                        && "warm".equals(g1.get(FeatureId.PICTURE_COLOR_TEMP.id)) && "41".equals(g1.get(FeatureId.PICTURE_WB11_RED.id + "@50"))).isTrue();
        assertWithMessage("game copy: the game picture keeps its delay rows and dynamic black")
                .that("low".equals(g1.get(FeatureId.PICTURE_MEMC.id)) && "off".equals(g1.get(FeatureId.PICTURE_NOISE.id))
                        && !g1.containsKey(FeatureId.PICTURE_DYNAMIC_BLACK.id)).isTrue();
        assertWithMessage("game copy: the picture mode never written").that(d.writes.stream().noneMatch(w -> w.contains("picture.mode="))).isTrue();
        d.writes.clear();
        c.check(x -> last = x);
        assertWithMessage("game copy: taken once").that(last.outcome == InputCopy.Outcome.NONE && d.writes.isEmpty()).isTrue();
        String kept = m.text;
        c.copyToGame(x -> last = x);
        assertWithMessage("game copy: none from the game picture itself")
                .that(last.outcome == InputCopy.Outcome.NONE && d.writes.isEmpty() && kept.equals(m.text)).isTrue();
        d.input = 2;
        c.check(x -> last = x);
        assertWithMessage("game copy: input 2's game picture takes it").that(d.of(2, "game", HdrFormat.HDR10).get(FeatureId.PQ_BRIGHTNESS.id)).isEqualTo("44");
        assertWithMessage("game copy: undo offered in the game picture").that(c.canUndo(d.state())).isTrue();
        c.undo(x -> last = x);
        assertWithMessage("game copy: undo gives input 2's game picture back")
                .that(last.outcome == InputCopy.Outcome.DONE && "50".equals(d.of(2, "game", HdrFormat.HDR10).get(FeatureId.PQ_BRIGHTNESS.id))).isTrue();
        d.input = 1;
        c.check(x -> last = x);
        assertWithMessage("game copy: and input 1's when it shows the game picture")
                .that(d.of(1, "game", HdrFormat.HDR10).get(FeatureId.PQ_BRIGHTNESS.id)).isEqualTo("50");
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.locked = true;
        c.copyToGame(x -> last = x);
        assertWithMessage("game copy: a closed page gives the stock note").that(last.outcome == InputCopy.Outcome.LOCKED && m.text.isEmpty()).isTrue();
    }

    // ------------------------------------------------------------------ after an update that brings new rows

    /**
     * What the beta of 25 December stored on a Z9X: the switch turned on at input 1 with Movie in SDR, taken by input 2, whose brightness was
     * 33 before. Its menu had no row of the professional settings yet.
     */
    private static final String BETA = "inputs 1\nsame\nentry\tmovie|SDR\t1\t1\n"
            + "val\tpicture.pq.brightness\t1\t50\nval\tpicture.pq.contrast\t1\t50\nval\tpicture.memc\t1\tlow\nval\tpicture.color_temp\t1\tstandard\n"
            + "taken\t1\t1\ntaken\t2\t1\n"
            + "before\t2\tpicture.pq.brightness\t33\nbefore\t2\tpicture.pq.contrast\t50\nbefore\t2\tpicture.memc\tlow\n"
            + "before\t2\tpicture.color_temp\tstandard\n";
    private static final String GAIN = FeatureId.PICTURE_WB2_RED_GAIN.id, NOISE = FeatureId.PICTURE_NOISE.id, RED_50 = FeatureId.PICTURE_WB11_RED.id + "@50",
            SKIN = FeatureId.PICTURE_CC_HUE.id + "@skin", BRIGHTNESS = FeatureId.PQ_BRIGHTNESS.id;

    /** The first start after the update, and every later one. */
    private void start() { c = new InputCopy(d, p, m); }

    /** Input 2 has professional settings of its own in {@code f}. */
    private Map<String, String> ownOnTwo(HdrFormat f) {
        Map<String, String> two = d.of(2, "movie", f);
        two.put(GAIN, "43");
        two.put(NOISE, "low");
        two.put(RED_50, "44");
        two.put(SKIN, "57");
        return two;
    }

    private void show(int input) {
        d.input = input;
        c.check(x -> last = x);
    }

    private static void assertOwn(String when, Map<String, String> two) {
        assertWithMessage(when).that(List.of(two.get(GAIN), two.get(NOISE), two.get(RED_50), two.get(SKIN))).containsExactly("43", "low", "44", "57").inOrder();
    }

    @Test void anUpdateLeavesTheProfessionalSettingsOfEveryInput() {
        m.text = BETA;
        start();
        Map<String, String> two = ownOnTwo(HdrFormat.SDR), hdr = ownOnTwo(HdrFormat.HDR10);
        user(d, FeatureId.PQ_BRIGHTNESS, "51", c);
        show(2);
        assertWithMessage("the brightness is shared as before").that(two.get(BRIGHTNESS)).isEqualTo("51");
        assertOwn("another value was changed", two);
        d.input = 1;
        d.run(FeatureId.PICTURE_RESET, r -> c.afterWrite(FeatureId.PICTURE_RESET, r.after));
        show(2);
        assertOwn("the picture mode was reset", two);
        d.input = 1;
        d.format = HdrFormat.HDR10;                          // a kind of signal that nobody has shared yet
        user(d, FeatureId.PQ_BRIGHTNESS, "52", c);
        show(2);
        assertWithMessage("a new kind of signal is shared as before").that(hdr.get(BRIGHTNESS)).isEqualTo("52");
        assertOwn("a new kind of signal", hdr);
        start();
        d.input = 1;
        user(d, FeatureId.PQ_BRIGHTNESS, "53", c);
        show(2);
        assertWithMessage("after the next start").that(hdr.get(BRIGHTNESS)).isEqualTo("53");
        assertOwn("after the next start", hdr);
    }

    @Test void aNewRowIsSharedOnceTheUserChangesIt() {
        m.text = BETA;
        start();
        Map<String, String> two = ownOnTwo(HdrFormat.SDR);
        two.put(BRIGHTNESS, "50");                           // it has taken the copy
        user(d, FeatureId.PICTURE_WB2_RED_GAIN, "47", c);
        user(d, FeatureId.PICTURE_WB11_LEVEL, "50", c);
        user(d, FeatureId.PICTURE_WB11_RED, "39", c);
        user(d, FeatureId.PQ_BRIGHTNESS, "51", c);
        show(2);
        assertWithMessage("what the user changed").that(List.of(two.get(GAIN), two.get(RED_50), two.get(BRIGHTNESS))).containsExactly("47", "39", "51").inOrder();
        assertWithMessage("and nothing else").that(List.of(two.get(NOISE), two.get(SKIN))).containsExactly("low", "57").inOrder();
        start();
        d.input = 1;
        user(d, FeatureId.PQ_BRIGHTNESS, "52", c);
        show(2);
        assertWithMessage("one row does not bring the others along after the next start").that(List.of(two.get(NOISE), two.get(SKIN))).containsExactly("low", "57").inOrder();
        c.undo(x -> last = x);
        assertOwn("undo gives back what the input has taken since", two);
        assertWithMessage("undo gives back what the copy took").that(two.get(BRIGHTNESS)).isEqualTo("33");
    }

    /** The reset of a page of new rows changes each of them, and none of another page. */
    @Test void theResetOfANewPageIsSharedAndNoOtherPage() {
        m.text = BETA;
        start();
        Map<String, String> two = ownOnTwo(HdrFormat.SDR);
        c.afterWrite(FeatureId.PICTURE_CC_RESET, d.state());
        show(2);
        assertWithMessage("the page").that(two.get(SKIN)).isEqualTo("50");
        assertWithMessage("the others").that(List.of(two.get(GAIN), two.get(NOISE), two.get(RED_50))).containsExactly("43", "low", "44").inOrder();
        d.input = 1;
        c.afterWrite(FeatureId.PICTURE_PRO_RESET, d.state());
        show(2);
        assertWithMessage("all professional settings").that(List.of(two.get(GAIN), two.get(NOISE), two.get(RED_50))).containsExactly("50", "off", "50").inOrder();
        c.undo(x -> last = x);
        assertOwn("undo", two);
    }

    @Test void aNewYesIsForTheNewRowsToo() {
        m.text = BETA;
        start();
        Map<String, String> two = ownOnTwo(HdrFormat.SDR), hdr = ownOnTwo(HdrFormat.HDR10);
        c.setSame(false, x -> last = x);
        c.setSame(true, x -> last = x);
        show(2);
        assertWithMessage("the copy of the new yes").that(two).isEqualTo(d.of(1, "movie", HdrFormat.SDR));
        start();
        d.input = 1;
        d.format = HdrFormat.HDR10;
        user(d, FeatureId.PQ_BRIGHTNESS, "52", c);
        show(2);
        assertWithMessage("a new kind of signal goes over whole").that(hdr).isEqualTo(d.of(1, "movie", HdrFormat.HDR10));
        d.format = HdrFormat.SDR;
        c.undo(x -> last = x);
        assertOwn("undo", two);
    }

    /** An X50, a TITAN or an RS30 had the professional rows in that beta, and its yes was for them: nothing changes there. */
    @Test void aProjectorThatHasSharedThemGoesOn() {
        m.text = "inputs 1\nsame\nentry\tmovie|SDR\t1\t1\nval\tpicture.pq.brightness\t1\t50\nval\tpicture.wb2.red_gain\t1\t50\ntaken\t1\t1\n";
        start();
        Map<String, String> hdr = ownOnTwo(HdrFormat.HDR10);
        d.format = HdrFormat.HDR10;
        user(d, FeatureId.PQ_BRIGHTNESS, "52", c);
        show(2);
        assertWithMessage("a new kind of signal goes over whole").that(hdr).isEqualTo(d.of(1, "movie", HdrFormat.HDR10));
    }

    /** The input that a copy came from takes the changes of the others too, and Undo knows what it had. */
    @Test void undoGivesTheInputOfTheCopyBackWhatItTookLater() {
        d.of(1, "movie", HdrFormat.SDR).put(BRIGHTNESS, "62");
        c.setSame(true, x -> last = x);
        show(2);
        user(d, FeatureId.PQ_BRIGHTNESS, "64", c);
        show(1);
        assertThat(d.here().get(BRIGHTNESS)).isEqualTo("64");
        c.undo(x -> last = x);
        assertThat(d.here().get(BRIGHTNESS)).isEqualTo("62");
        show(2);
        assertThat(d.here().get(BRIGHTNESS)).isEqualTo("50");
    }
}
