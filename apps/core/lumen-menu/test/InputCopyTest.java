// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * InputCopy over a fake vendor that keeps every value per input, picture mode and signal type as the XGIMI stores do
 * (xgimipq.db settings_field_info: owner window-input-mode-video_type) and writes only for the input on screen.
 * java org.lumen.menu.InputCopyTest
 */
public final class InputCopyTest {
    private static int pass, fail;

    private static void ok(String what, boolean cond) {
        if (cond) pass++;
        else { fail++; System.out.println("FAIL " + what); }
    }

    static final String PROFILE = "{\"schema\": 1, \"device\": \"test\", \"model\": \"T0001\", \"adapter\": \"test\", \"features\": {"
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
    static Map<String, String> factory() {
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
    static class Fake implements ProjectorFeatures {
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
    static final class Slow extends Fake {
        final List<Runnable> later = new ArrayList<>();
        @Override public void read(Consumer<MenuState> cb) { reads++; later.add(() -> cb.accept(state())); }
        @Override public void readInput(Consumer<Integer> cb) { inputReads++; later.add(() -> cb.accept(input)); }
        void drain() { while (!later.isEmpty()) later.remove(0).run(); }
    }

    static final class Mem implements InputCopy.Store {
        String text = "";
        int saves;
        @Override public String load() { return text; }
        @Override public void save(String t) { text = t; saves++; }
    }

    static InputCopy.Done last;

    static void user(Fake d, FeatureId f, String v, InputCopy c) {            // a press in the menu, then its hook
        d.set(f, v, r -> c.afterWrite(f, r.after));
    }

    public static void main(String[] a) {
        MenuProfile p = MenuProfile.parse(PROFILE);
        ok("the test profile reads: " + p.problems(), p.ok());

        // 1. stock: nothing stored, nothing read, nothing written
        Fake d = new Fake();
        Mem m = new Mem();
        InputCopy c = new InputCopy(d, p, m);
        c.check(x -> last = x);
        ok("nothing stored: NONE", last.outcome == InputCopy.Outcome.NONE);
        ok("nothing stored: no read, no input read, no write", d.reads == 0 && d.inputReads == 0 && d.writes.isEmpty());
        ok("nothing stored: nothing saved", m.saves == 0 && !c.active() && !c.same());
        user(d, FeatureId.PQ_BRIGHTNESS, "61", c);
        ok("switch off: a change stays on its input (stock)", m.text.isEmpty() && d.inputReads == 0);
        d.input = 2;
        c.check(x -> last = x);
        ok("switch off: input 2 keeps its own value", "50".equals(d.here().get(FeatureId.PQ_BRIGHTNESS.id)));

        // 2. copy from HDMI 1, movie, SDR
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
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
        ok("copy: DONE with the values of the page", last.outcome == InputCopy.Outcome.DONE && last.written == copied.size());
        ok("copy: the level choices back on their levels", "5".equals(d.wbLevel) && "red".equals(d.ccColor));
        ok("copy: the input it came from is unchanged", copied.equals(d.of(1, "movie", HdrFormat.SDR)));
        ok("copy: nothing else written on the input it came from",
                d.writes.stream().allMatch(w -> w.startsWith("1 picture.wb11.level=") || w.startsWith("1 picture.cc.color=")));
        ok("copy: Undo is offered", c.canUndo(d.state()) && c.active() && !c.same());
        ok("copy: stored", m.text.startsWith(InputCopy.VERSION));
        d.writes.clear();
        d.input = 2;
        c.check(x -> last = x);
        Map<String, String> two = d.of(2, "movie", HdrFormat.SDR);
        ok("input 2 took the copy", copied.equals(two));
        ok("input 2: DONE with the written values", last.outcome == InputCopy.Outcome.DONE && last.written > 0);
        ok("input 2: its HDR10 values untouched", "70".equals(d.of(2, "movie", HdrFormat.HDR10).get(FeatureId.PQ_BRIGHTNESS.id)));
        ok("input 2: its game mode untouched", "71".equals(d.of(2, "game", HdrFormat.SDR).get(FeatureId.PQ_BRIGHTNESS.id)));
        ok("never the light, the mode, Ultra 120", d.lamp == 70 && "movie".equals(d.mode)
                && d.writes.stream().noneMatch(w -> w.contains(" lamp=") || w.contains(" picture.mode=") || w.contains("ultra120")));
        Set<String> allowed = new HashSet<>();
        for (FeatureId f : InputCopy.VALUES) allowed.add(f.id);
        for (FeatureId[] g : InputCopy.LEVELS) for (FeatureId f : g) allowed.add(f.id);
        boolean only = true;
        for (String w : d.writes) only &= allowed.contains(w.substring(w.indexOf(' ') + 1, w.indexOf('=')));
        ok("only the rows of VALUES and LEVELS are written", only);
        int ct = -1, gain = -1;
        for (int i = 0; i < d.writes.size(); i++) {
            if (d.writes.get(i).contains("picture.color_temp=")) ct = i;
            if (d.writes.get(i).contains("picture.wb2.red_gain=")) gain = i;
        }
        ok("the colour temperature before its white balance (the stock link)", ct >= 0 && gain > ct);
        d.writes.clear();
        c.check(x -> last = x);
        ok("taken once: a second check writes nothing", last.outcome == InputCopy.Outcome.NONE && d.writes.isEmpty());

        // 3. undo: input 2 gets its old values back, input 3 never took the copy and stays
        d.input = 1;
        c.undo(x -> last = x);
        ok("undo: DONE, nothing to write on the input it came from", last.outcome == InputCopy.Outcome.DONE && last.written == 0);
        ok("undo: no Undo row any more", !c.canUndo(d.state()));
        d.input = 2;
        c.check(x -> last = x);
        ok("undo: input 2 has its own brightness back", "33".equals(d.of(2, "movie", HdrFormat.SDR).get(FeatureId.PQ_BRIGHTNESS.id)));
        ok("undo: input 2 has the factory values back", "50".equals(d.of(2, "movie", HdrFormat.SDR).get(FeatureId.PQ_CONTRAST.id))
                && "50".equals(d.of(2, "movie", HdrFormat.SDR).get(FeatureId.PICTURE_CC_HUE.id + "@skin")));
        d.writes.clear();
        d.input = 3;
        c.check(x -> last = x);
        ok("undo: input 3 never took it and is not written", d.writes.isEmpty());
        ok("undo: everything done, nothing stored", m.text.isEmpty() && !c.active());

        // 4. undo before input 2 showed the mode: input 2 keeps its values and is never written
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PQ_CONTRAST.id, "12");
        d.of(2, "movie", HdrFormat.SDR).put(FeatureId.PQ_CONTRAST.id, "88");
        c.copy(x -> last = x);
        c.undo(x -> last = x);
        d.writes.clear();
        d.input = 2;
        c.check(x -> last = x);
        ok("undo first: input 2 untouched", d.writes.isEmpty() && "88".equals(d.of(2, "movie", HdrFormat.SDR).get(FeatureId.PQ_CONTRAST.id)));

        // 5. Same settings on all inputs: a copy now, then each change is shared both ways
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        c.setSame(true, x -> last = x);
        ok("switch on: DONE and on", last.outcome == InputCopy.Outcome.DONE && c.same());
        user(d, FeatureId.PQ_BRIGHTNESS, "64", c);
        d.input = 2;
        c.check(x -> last = x);
        ok("switch on: input 2 took the change", "64".equals(d.here().get(FeatureId.PQ_BRIGHTNESS.id)));
        user(d, FeatureId.PICTURE_WB11_LEVEL, "100", c);
        user(d, FeatureId.PICTURE_WB11_RED, "39", c);
        user(d, FeatureId.PICTURE_COLOR_TEMP, "warm", c);
        d.input = 1;
        d.wbLevel = "5";
        c.check(x -> last = x);
        ok("switch on: input 1 took the level value of input 2", "39".equals(d.here().get(FeatureId.PICTURE_WB11_RED.id + "@100")));
        ok("switch on: input 1 took the colour temperature", "warm".equals(d.here().get(FeatureId.PICTURE_COLOR_TEMP.id)));
        ok("switch on: the level choice back where it was", "5".equals(d.wbLevel));
        d.mode = "game";
        user(d, FeatureId.PQ_CONTRAST, "22", c);
        d.input = 3;
        c.check(x -> last = x);
        ok("switch on: a new mode is shared whole", "22".equals(d.here().get(FeatureId.PQ_CONTRAST.id)));
        c.setSame(false, x -> last = x);
        d.input = 1;
        d.mode = "movie";
        user(d, FeatureId.PQ_BRIGHTNESS, "80", c);
        d.input = 2;
        c.check(x -> last = x);
        ok("switch off again: a change stays on its input", "64".equals(d.here().get(FeatureId.PQ_BRIGHTNESS.id)));
        ok("switch on: the level choice itself is no shared value", !m.text.contains(FeatureId.PICTURE_WB11_LEVEL.id + "@"));

        // 6. a locked page (AI, a running game): nothing is copied or written
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.locked = true;
        c.copy(x -> last = x);
        ok("locked: LOCKED with the stock note, nothing stored", last.outcome == InputCopy.Outcome.LOCKED && last.note != null
                && m.text.isEmpty());
        d.locked = false;
        c.copy(x -> last = x);
        d.input = 2;
        d.locked = true;
        d.writes.clear();
        c.check(x -> last = x);
        ok("locked input: LOCKED, no write, still to take", last.outcome == InputCopy.Outcome.LOCKED && d.writes.isEmpty() && c.active());
        d.locked = false;
        c.check(x -> last = x);
        ok("unlocked later: it takes the copy", last.outcome == InputCopy.Outcome.DONE);

        // 7. a write stock refuses now is left as it is, the rest is written
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_NOISE.id, "low");
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PQ_CONTRAST.id, "30");
        c.copy(x -> last = x);
        d.input = 2;
        d.refuseNoise = true;
        c.check(x -> last = x);
        ok("refused row left as it is", "off".equals(d.here().get(FeatureId.PICTURE_NOISE.id)) && "30".equals(d.here().get(FeatureId.PQ_CONTRAST.id)));

        // 8. no input read: nothing done
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.readInputNull = true;
        c.copy(x -> last = x);
        ok("no input: FAILED, nothing stored", last.outcome == InputCopy.Outcome.FAILED && m.text.isEmpty() && d.writes.isEmpty());

        // 9. a profile without the level rows copies only its own rows
        MenuProfile small = MenuProfile.parse("{\"schema\": 1, \"device\": \"t2\", \"model\": \"T0002\", \"adapter\": \"test\", \"features\": {"
                + "\"picture.mode\": {\"options\": [\"movie\"]}, \"picture.pq\": {\"items\": [\"brightness\"], \"min\": 0, \"max\": 100},"
                + "\"picture.inputs\": {}, \"picture.inputs.copy\": {}}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");
        ok("small profile reads", small.ok());
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, small, m);
        c.copy(x -> last = x);
        ok("small profile: only its brightness", last.written == 1 && d.writes.isEmpty());

        // 10. the store reads back what it wrote; anything else is stock
        InputCopy.Stored s = InputCopy.Stored.parse("inputs 1\nsame\nentry\tmovie|SDR\t3\t2\nval\tpicture.memc\t3\thigh\n"
                + "taken\t1\t3\nbefore\t2\tpicture.memc\toff\nback\t3\n");
        ok("store: parsed", s.same && s.entries.get("movie|SDR").ver == 3 && s.entries.get("movie|SDR").undo == 2
                && "high".equals(s.entries.get("movie|SDR").vals.get("picture.memc"))
                && s.entries.get("movie|SDR").back.containsKey(3));
        ok("store: round trip", s.text().equals(InputCopy.Stored.parse(s.text()).text()));
        ok("store: another version is stock", !InputCopy.Stored.parse("inputs 9\nsame\n").same);
        ok("store: broken text is stock", InputCopy.Stored.parse("inputs 1\nentry\tx").entries.isEmpty()
                && InputCopy.Stored.parse("inputs 1\nval\ta\t1\tb\n").entries.isEmpty());
        ok("store: empty when nothing", new InputCopy.Stored().text().isEmpty());

        // 11. the key: a mode and a format, else nothing
        ok("key", "movie|SDR".equals(InputCopy.key(MenuState.builder().put(FeatureId.PICTURE_MODE, "movie").format(HdrFormat.SDR).build()))
                && InputCopy.key(MenuState.builder().put(FeatureId.PICTURE_MODE, "movie").build()) == null
                && InputCopy.key(null) == null);
        ok("never copied: the light, Boost, the iris, Ultra 120, the mode", !allowed.contains(FeatureId.LAMP.id)
                && !allowed.contains(FeatureId.PICTURE_ULTRA120.id) && !allowed.contains(FeatureId.PICTURE_MODE.id)
                && !allowed.contains(FeatureId.BOOST.id) && !allowed.contains(FeatureId.PICTURE_AUTO_SWITCH.id));

        // 12. a vendor link moves a value already right: the second pass writes it once more
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_COLOR_TEMP.id, "user");
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_WB2_RED_GAIN.id, "47");
        d.of(2, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_WB2_RED_GAIN.id, "47");
        c.copy(x -> last = x);
        d.input = 2;
        c.check(x -> last = x);
        ok("link: the gain the colour temperature put back is written again",
                "47".equals(d.here().get(FeatureId.PICTURE_WB2_RED_GAIN.id)) && "user".equals(d.here().get(FeatureId.PICTURE_COLOR_TEMP.id)));

        // 13. one pass at a time: a press while a pass waits for the vendor runs after it
        Slow slow = new Slow();
        m = new Mem();
        c = new InputCopy(slow, p, m);
        List<InputCopy.Done> got = new ArrayList<>();
        c.copy(got::add);
        c.copy(got::add);
        ok("serial: the second waits (one input read)", slow.inputReads == 1 && got.isEmpty());
        slow.drain();
        ok("serial: both done in order", got.size() == 2 && got.get(0).outcome == InputCopy.Outcome.DONE
                && got.get(1).outcome == InputCopy.Outcome.DONE && slow.inputReads == 2);

        // 14. Undo turns the switch off; a row stock asks about first, a hidden row and the input a copy came from
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        c.setSame(true, x -> last = x);
        c.undo(x -> last = x);
        ok("undo: the switch goes off with it (it would share the copy again)", last.outcome == InputCopy.Outcome.DONE && !c.same());
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_NOISE.id, "low");
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PQ_CONTRAST.id, "30");
        c.copy(x -> last = x);
        d.writes.clear();
        c.check(x -> last = x);
        ok("the input a copy came from takes nothing (no level pass)", last.outcome == InputCopy.Outcome.NONE && d.writes.isEmpty());
        d.input = 2;
        d.askNoise = true;
        c.check(x -> last = x);
        ok("a row stock asks about first is left as it is", "off".equals(d.here().get(FeatureId.PICTURE_NOISE.id))
                && "30".equals(d.here().get(FeatureId.PQ_CONTRAST.id)) && d.writes.stream().noneMatch(w -> w.contains("picture.noise=")));
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.of(1, "movie", HdrFormat.SDR).put(FeatureId.PICTURE_NOISE.id, "low");
        d.hidden.add(FeatureId.PICTURE_NOISE);
        c.copy(x -> last = x);
        ok("a row the page hides now is not copied", last.outcome == InputCopy.Outcome.DONE && !m.text.contains("picture.noise"));

        // 15. Copy into Game: the values of a mode go into the game picture of every input for its signal
        //     type, the rows that add delay and the dynamic black left out; the picture mode itself is never written
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.format = HdrFormat.HDR10;
        Map<String, String> film = d.of(1, "movie", HdrFormat.HDR10);
        film.put(FeatureId.PQ_BRIGHTNESS.id, "44");
        film.put(FeatureId.PICTURE_COLOR_TEMP.id, "warm");
        film.put(FeatureId.PICTURE_MEMC.id, "high");
        film.put(FeatureId.PICTURE_NOISE.id, "low");
        film.put(FeatureId.PICTURE_DYNAMIC_BLACK.id, "on");
        film.put(FeatureId.PICTURE_WB11_RED.id + "@50", "41");
        Map<String, String> filmBefore = new LinkedHashMap<>(film);
        ok("game copy: offered outside the game picture", InputCopy.canGame(d.state()));
        ok("game copy: not offered before the signal type is read", !InputCopy.canGame(null));
        c.copyToGame(x -> last = x);
        ok("game copy: DONE (" + last + ")", last.outcome == InputCopy.Outcome.DONE && last.written > 0);
        ok("game copy: stored for the game picture of HDR10", m.text.contains("entry\tgame|HDR10\t")
                && !m.text.contains("entry\tmovie|"));
        ok("game copy: no row that adds delay, no dynamic black", !m.text.contains("picture.memc")
                && !m.text.contains("picture.noise") && !m.text.contains("picture.dynamic_black"));
        ok("game copy: the mode it came from unchanged, no picture mode written",
                filmBefore.equals(d.of(1, "movie", HdrFormat.HDR10)) && d.writes.stream().noneMatch(w -> w.contains("picture.mode=")));
        ok("game copy: no undo outside the game picture", !c.canUndo(d.state()));
        d.writes.clear();
        c.check(x -> last = x);
        ok("game copy: the mode it came from takes nothing", last.outcome == InputCopy.Outcome.NONE && d.writes.isEmpty());
        d.format = HdrFormat.SDR;
        d.mode = "game";                                     // the game mode runs on input 1 with an SDR signal
        c.check(x -> last = x);
        ok("game copy: the SDR game picture untouched", last.outcome == InputCopy.Outcome.NONE
                && "50".equals(d.of(1, "game", HdrFormat.SDR).get(FeatureId.PQ_BRIGHTNESS.id)));
        d.format = HdrFormat.HDR10;                          // and with HDR10
        ok("game copy: not offered in the game picture", !InputCopy.canGame(d.state()));
        c.check(x -> last = x);
        Map<String, String> g1 = d.of(1, "game", HdrFormat.HDR10);
        ok("game copy: input 1's game picture took it (" + last + ")", last.outcome == InputCopy.Outcome.DONE
                && "44".equals(g1.get(FeatureId.PQ_BRIGHTNESS.id)) && "warm".equals(g1.get(FeatureId.PICTURE_COLOR_TEMP.id))
                && "41".equals(g1.get(FeatureId.PICTURE_WB11_RED.id + "@50")));
        ok("game copy: the game picture keeps its delay rows and dynamic black", "low".equals(g1.get(FeatureId.PICTURE_MEMC.id))
                && "off".equals(g1.get(FeatureId.PICTURE_NOISE.id)) && !g1.containsKey(FeatureId.PICTURE_DYNAMIC_BLACK.id));
        ok("game copy: the picture mode never written", d.writes.stream().noneMatch(w -> w.contains("picture.mode=")));
        d.writes.clear();
        c.check(x -> last = x);
        ok("game copy: taken once", last.outcome == InputCopy.Outcome.NONE && d.writes.isEmpty());
        String kept = m.text;
        c.copyToGame(x -> last = x);
        ok("game copy: none from the game picture itself", last.outcome == InputCopy.Outcome.NONE && d.writes.isEmpty()
                && kept.equals(m.text));
        d.input = 2;
        c.check(x -> last = x);
        ok("game copy: input 2's game picture takes it", "44".equals(d.of(2, "game", HdrFormat.HDR10).get(FeatureId.PQ_BRIGHTNESS.id)));
        ok("game copy: undo offered in the game picture", c.canUndo(d.state()));
        c.undo(x -> last = x);
        ok("game copy: undo gives input 2's game picture back", last.outcome == InputCopy.Outcome.DONE
                && "50".equals(d.of(2, "game", HdrFormat.HDR10).get(FeatureId.PQ_BRIGHTNESS.id)));
        d.input = 1;
        c.check(x -> last = x);
        ok("game copy: and input 1's when it shows the game picture",
                "50".equals(d.of(1, "game", HdrFormat.HDR10).get(FeatureId.PQ_BRIGHTNESS.id)));
        d = new Fake();
        m = new Mem();
        c = new InputCopy(d, p, m);
        d.locked = true;
        c.copyToGame(x -> last = x);
        ok("game copy: a closed page gives the stock note", last.outcome == InputCopy.Outcome.LOCKED && m.text.isEmpty());

        System.out.println("InputCopyTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
