// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The picture values of every input: the calibration of one goes to all of them, for the same picture mode.
 * An option, off = stock.
 *
 * <p>Stock keeps every picture value the user sets per input, picture mode and signal type: the vendor's user store
 * (table disp_settings, owner key window-input-mode-video_type) on every line
 * (settings_field_info of its picture database). Only the light
 * level, the lens mode, the iris, the HDR screen size and gain and, on some models, Ultra 120 Hz are one value for
 * every input; stock has no menu to copy between inputs. The vendor stores a value for the input, picture mode and
 * signal type on screen only, so a copy is written with the vendor's own setters (this adapter's
 * {@link ProjectorFeatures#set}, the same path as a press in the menu) the next time another input shows that
 * picture mode and signal type ({@link #check}). SDR, HDR10, HLG, Dolby Vision and the others stay apart, as in
 * stock.
 *
 * <p>Copied: the rows of {@link #VALUES} and the levels of {@link #LEVELS} the model's profile has and the picture page
 * shows now. Never copied: the light level and Boost, the iris, the HDR and Dolby Vision screen size and gain, the
 * style filter, rainbow reduction (one value for every input in stock), the picture mode itself, the automatic mode
 * switch (it changes the mode while the values are written), Ultra 120 Hz (output timing), 3D, aspect ratio and the
 * HDMI rows, and nothing of the factory calibration: the adapters have no such call.
 *
 * <p>What is stored is {@link CopiedPictures}, the reads and writes of the page are {@link PicturePass}; here is what is copied when. A pass
 * of many calls belongs to one picture on one input. When another one is on screen before its end it stops, nothing of it is stored as done
 * ({@link #still}), and the news of that other one begins the next look. What the input had is on the disk before the first write
 * ({@link #keep}), so a pass may be cut anywhere, by the power too. A disk that does not take it lets nothing begin.
 *
 * <p>Three user actions: {@link #copy} (this input's values of the mode and signal type on screen go to every other
 * input, with a question in the menu), {@link #undo} (every input that took the copy gets back the values it had
 * before) and {@link #setSame} (Same settings on all inputs: a copy now, then every change of a copied value is
 * shared the same way). The yes to the switch is for the rows that the menu has then: one that a later release adds is shared
 * once the user changes it, never because of another one ({@link #goesAlong}). Plain Java on the main thread, the adapter
 * answers there too. With no copy stored and the switch off nothing reads or writes anything: stock.
 *
 * <p>A fourth, Copy into Game ({@link #copyToGame}: the look of a film mode in game mode): the
 * vendor runs its low latency game processing only in its own game picture (PQCfg game=1 of picture 4 only,
 * libporting PlatformPicture::setPqMode m_bGameModeEnable), so another picture mode in game mode leaves it. The values
 * of the mode on screen go into the game picture instead, for this signal type on every input, with the same setters
 * as a press while that game picture is on screen (game mode on: {@link PictureNow#GAME}). The rows that
 * add frames of delay and the dynamic black (it dims the light source) are left out, the picture mode is never
 * written, Undo copy gives every game picture back what it had.
 */
public final class InputCopy {

    /** The vendor's input of the picture on screen ({@link ProjectorFeatures#readInput}); null: not read. */
    public interface Source {
        void read(Consumer<Integer> onMain);
    }

    /** Where the copies live (the app's own preferences): one text, empty when nothing is stored. */
    public interface Store {
        /** Null: it cannot be read now, and nothing may be written over it. */
        String load();

        /** Off the main thread, in the order of the calls. {@code kept} hears on the main thread whether the disk has it. */
        void save(String text, Consumer<Boolean> kept);
    }

    /** What an action did. */
    public enum Outcome { DONE, LOCKED, FAILED, NONE }

    /** The outcome of an action, the picture mode and signal type it was for, and how many values were written. */
    public static final class Done {
        public final Outcome outcome;
        /** The stock note of a locked picture page (LOCKED), else null. */
        public final ProjectorFeatures.Note note;
        public final String mode;
        public final HdrFormat format;
        public final int written;

        Done(Outcome outcome, ProjectorFeatures.Note note, String mode, HdrFormat format, int written) {
            this.outcome = outcome;
            this.note = note;
            this.mode = mode;
            this.format = format;
            this.written = written;
        }

        @Override public String toString() { return outcome + " " + mode + "|" + format + " written " + written; }
    }

    /**
     * The single value rows, in the order they are written: the vendor links some of them (its picture database,
     * settings_t_chain: the HDR tone mapping sets the AI contrast, the dynamic black switch its level), so the one a
     * link moves comes after the one that moves it, the colour temperature before its white balance, the gamma curve
     * before its value.
     */
    public static final FeatureId[] VALUES = {
            FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST, FeatureId.PQ_SATURATION, FeatureId.PQ_SHARPNESS,
            FeatureId.PICTURE_MEMC, FeatureId.PICTURE_COLOR_TEMP,
            FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN, FeatureId.PICTURE_WB2_BLUE_GAIN,
            FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET, FeatureId.PICTURE_WB2_BLUE_OFFSET,
            FeatureId.PICTURE_GAMUT, FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_GAMMA, FeatureId.PICTURE_GAMMA_INDEX,
            FeatureId.PICTURE_HDR_MAPPING, FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_DYNAMIC_CONTRAST,
            FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_DB_SWITCH, FeatureId.PICTURE_DB_LEVEL,
            FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL, FeatureId.PICTURE_BLACK_TUNING, FeatureId.PICTURE_NOISE,
            FeatureId.PICTURE_SUPER_RES};

    /**
     * Rows with one value per level: {the level choice, its sliders}. The 11 point white balance per grey level and
     * the colour correction per colour; the choice is the page's own state (it picks what the sliders show), never a
     * value of its own, and it is back on its level after every pass.
     */
    public static final FeatureId[][] LEVELS = {
            {FeatureId.PICTURE_WB11_LEVEL, FeatureId.PICTURE_WB11_RED, FeatureId.PICTURE_WB11_GREEN,
                    FeatureId.PICTURE_WB11_BLUE},
            {FeatureId.PICTURE_CC_COLOR, FeatureId.PICTURE_CC_HUE, FeatureId.PICTURE_CC_SATURATION,
                    FeatureId.PICTURE_CC_LIGHTNESS}};

    /** The stock resets of this mode's values: with the switch on, every value is shared again after one. */
    public static final Set<FeatureId> RESETS = Collections.unmodifiableSet(EnumSet.of(FeatureId.PICTURE_RESET, FeatureId.PICTURE_PRO_RESET,
            FeatureId.PICTURE_WB2_RESET, FeatureId.PICTURE_WB11_RESET, FeatureId.PICTURE_CC_RESET,
            FeatureId.PICTURE_DB_RESET));

    /**
     * The rows Copy into Game leaves out: the ones that add frames of delay (closed while the game mode runs,
     * {@link PictureSettingsRule#GAME_LATENCY}) and the dynamic black, which dims the light source itself.
     */
    public static final Set<FeatureId> NOT_INTO_GAME;

    static {
        EnumSet<FeatureId> s = EnumSet.copyOf(PictureSettingsRule.GAME_LATENCY);
        s.addAll(EnumSet.of(FeatureId.PICTURE_DB_SWITCH,
                FeatureId.PICTURE_DB_LEVEL, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL, FeatureId.PICTURE_BLACK_TUNING));
        NOT_INTO_GAME = Collections.unmodifiableSet(s);
    }

    private final ProjectorFeatures dev;
    private final MenuProfile profile;
    private final Source source;
    private final Store store;
    private final PicturePass page;
    private CopiedPictures stored;
    /** The pass that runs, null: none; the others wait. */
    private Pass pass;
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
    /** Who asked for a {@link #check} that has not begun: one look at the input answers them all. */
    private List<Consumer<Done>> asking;

    /** The adapter's own input read ({@link ProjectorFeatures#readInput}). */
    public InputCopy(ProjectorFeatures dev, MenuProfile profile, Store store) { this(dev, profile, dev::readInput, store); }

    public InputCopy(ProjectorFeatures dev, MenuProfile profile, Source source, Store store) {
        this.dev = dev;
        this.profile = profile;
        this.source = source;
        this.store = store;
        this.page = new PicturePass(dev, profile, this::guarded, () -> end(Outcome.FAILED, null, null, 0));
    }

    // ================================================================== what the menu shows

    /** Same settings on all inputs is on (any thread). */
    public boolean same() { return shown().same; }

    /** A copy or the switch is stored: only then does anything read the device ({@link #check}). */
    public boolean active() {
        CopiedPictures s = stored();
        return s.same || !s.entries.isEmpty();
    }

    /** A copy of the picture mode and signal type of {@code now} can be undone (any thread). */
    public boolean canUndo(MenuState now) {
        String k = key(now);
        return k != null && shown().undo.contains(k);
    }

    /** Copy into Game is offered: the mode and signal type on screen were read and the mode is not the game picture. */
    public boolean canGame(MenuState now) {
        return key(now) != null && !PictureNow.GAME.equals(now.get(FeatureId.PICTURE_MODE));
    }

    /**
     * The key of a state: the picture mode token and the signal format. Null when either was not read, for a mode that no
     * list names (two of them would share one key), and for the game picture where the vendor keeps no values of the user
     * for it (a profile without Copy into Game).
     */
    public String key(MenuState st) {
        if (st == null) return null;
        String mode = st.get(FeatureId.PICTURE_MODE);
        HdrFormat f = st.format();
        if (mode == null || f == null || PictureNow.OTHER.equals(mode)) return null;
        if (PictureNow.GAME.equals(mode) && !profile.has(FeatureId.PICTURE_INPUTS_GAME)) return null;
        return mode + "|" + f.name();
    }

    // ================================================================== the user's actions

    /** Copy to all inputs: this input's values of the mode and signal type on screen go to every other input. */
    public void copy(Consumer<Done> done) { serial(done, () -> doCopy(false)); }

    /**
     * Copy into Game: the values of the mode and signal type on screen, without {@link #NOT_INTO_GAME}, become the game
     * picture's for this signal type on every input; each game picture takes them the next time it is on screen
     * ({@link #check}), Undo copy there gives it back what it had. Nothing is written now.
     */
    public void copyToGame(Consumer<Done> done) { serial(done, this::doGame); }

    /** A write of {@code f} changes a value that the inputs share. */
    public static boolean shares(FeatureId f) { return f != null && (indexOf(VALUES, f) >= 0 || RESETS.contains(f) || levelGroup(f) >= 0); }

    /** Undo the last copy of the mode and signal type on screen; Same settings on all inputs goes off with it. */
    public void undo(Consumer<Done> done) { serial(done, this::doUndo); }

    /** Same settings on all inputs: on = a copy now ({@link #copy}), then every change is shared; off = stock again. */
    public void setSame(boolean on, Consumer<Done> done) {
        if (!on) {
            boolean was = stored().same;
            if (stored == null) { done.accept(new Done(Outcome.FAILED, null, null, null, 0)); return; }
            stored().same = false;
            shown = new Shown(stored());
            store.save(stored().text(), kept -> {
                if (!kept && was) {                            // it would be on again after the next start
                    stored().same = true;
                    save();
                }
                done.accept(new Done(kept ? Outcome.DONE : Outcome.FAILED, null, null, null, 0));
            });
            return;
        }
        serial(done, () -> doCopy(true));
    }

    /**
     * A write the user made in the menu, with its read-back ({@code f} a copied row or a reset): with the switch on,
     * every value of the row's mode and signal type that changed is shared with the other inputs, as far as it {@link #goesAlong}.
     */
    public void afterWrite(FeatureId f, MenuState after) {
        if (!stored().same || after == null || !shares(f)) return;
        boolean reset = RESETS.contains(f);
        int group = levelGroup(f);
        serial(d -> { }, () -> source.read(guarded(input -> {
            Here h = here(input, after);
            if (h == null || page.lockOf(after) != null) { finish(); return; }
            CopiedPictures.Entry e = stored().entries.get(h.key);
            String level = group < 0 ? null : after.get(LEVELS[group][0]), own = group < 0 ? f.id : f.id + "@" + level;
            Consumer<Map<String, String>> go = vals -> {
                vals.keySet().removeIf(k -> !k.equals(own) && !goesAlong(f, k, e));
                share(h, vals);
                finish();
            };
            if (e == null || reset) {                       // a new mode or a reset: the whole set of values once
                page.capture(h.st, vals -> still(h, () -> go.accept(vals)));
                return;
            }
            Map<String, String> vals = page.singles(after);      // a write can move other values (the stock links)
            if (level != null && PicturePass.shown(after, f)) vals.put(own, after.get(f));
            go.accept(vals);
        })));
    }

    /**
     * The value {@code k} is shared because of a write of {@code f}: the yes to the switch was for its row, the inputs share it already,
     * or {@code f} is the reset of its page. The reset of the whole picture mode is not: it says nothing about rows that were not asked for.
     */
    private boolean goesAlong(FeatureId f, String k, CopiedPictures.Entry e) {
        String row = k.split("@", 2)[0];
        if (stored().asked.contains(row) || e != null && e.vals.containsKey(k)) return true;
        if (f == FeatureId.PICTURE_PRO_RESET) return !CopiedPictures.FROM_THE_START.contains(FeatureId.of(row));
        return RESETS.contains(f) && f != FeatureId.PICTURE_RESET && row.startsWith(f.id.substring(0, f.id.lastIndexOf('.') + 1));
    }

    /**
     * The input on screen takes what it still has to take for its mode and signal type (a copy, a shared change, the
     * values an undo puts back). Called when the menu opens, after a picture mode change and on the vendor's input,
     * signal and picture mode events. Nothing stored: nothing read.
     */
    public void check(Consumer<Done> done) {
        if (!active()) { done.accept(new Done(Outcome.NONE, null, null, null, 0)); return; }
        if (asking != null) { asking.add(done); return; }
        asking = new ArrayList<>(Collections.singletonList(done));
        final List<Consumer<Done>> asked = asking;
        serial(d -> { for (Consumer<Done> a : asked) a.accept(d); }, this::doCheck);
    }

    private void doCheck() {
        asking = null;
        readHere(h -> {
            if (h == null) { end(Outcome.FAILED, null, null, 0); return; }
            CopiedPictures.Entry e = stored().entries.get(h.key);
            Map<String, String> back = e == null ? null : e.back.get(h.input);
            Map<String, String> need = e == null ? Collections.emptyMap() : e.need(h.input);
            if (back == null && need.isEmpty()) { end(Outcome.NONE, h, null, 0); return; }
            ProjectorFeatures.Note lock = page.lockOf(h.st);
            if (lock != null) { end(Outcome.LOCKED, h, lock, 0); return; }   // later, when the page is open
            page.capture(h.st, cur -> still(h, () -> {
                Map<String, String> want = new LinkedHashMap<>();
                if (back != null) want.putAll(back);
                want.putAll(need);
                Runnable write = () -> page.write(h.st, cur, want, go -> still(h, go), n -> still(h, () -> {
                    e.back.remove(h.input);
                    if (!e.vals.isEmpty()) e.taken.put(h.input, e.ver);
                    if (e.empty()) stored().entries.remove(h.key);
                    save();                                                // not kept: the input takes the same values once more after a start
                    end(Outcome.DONE, h, null, n);
                }));
                if (back != null || e.undo == 0) { write.run(); return; }
                // what Undo gives back: each value as it was before it was taken first. After a power cut in the middle of the writes nobody else knows them
                keep(h, () -> {
                    Map<String, String> before = e.before.computeIfAbsent(h.input, i -> new LinkedHashMap<>());
                    for (String k : need.keySet()) if (cur.containsKey(k)) before.putIfAbsent(k, cur.get(k));
                }, () -> sameAgain(h, write));
            }));
        });
    }

    private void doCopy(boolean turnOn) {
        readHere(h -> {
            if (h == null) { end(Outcome.FAILED, null, null, 0); return; }
            ProjectorFeatures.Note lock = page.lockOf(h.st);
            if (lock != null) { end(Outcome.LOCKED, h, lock, 0); return; }
            page.capture(h.st, vals -> still(h, () -> {
                if (vals.isEmpty()) { end(Outcome.FAILED, h, null, 0); return; }
                keep(h, () -> {
                    CopiedPictures.Entry old = stored().entries.get(h.key);
                    CopiedPictures.Entry e = new CopiedPictures.Entry();
                    e.ver = (old == null ? 0 : old.ver) + 1;
                    for (Map.Entry<String, String> v : vals.entrySet()) e.put(v.getKey(), v.getValue());
                    e.taken.put(h.input, e.ver);
                    e.undo = e.ver;
                    stored().entries.put(h.key, e);
                    if (turnOn) {
                        stored().same = true;
                        stored().asked = rows(EnumSet.allOf(FeatureId.class));
                    }
                }, () -> end(Outcome.DONE, h, null, vals.size()));
            }));
        });
    }

    private void doGame() {
        readHere(h -> {
            if (h == null) { end(Outcome.FAILED, null, null, 0); return; }
            if (!canGame(h.st)) { end(Outcome.NONE, h, null, 0); return; }   // the game picture itself
            ProjectorFeatures.Note lock = page.lockOf(h.st);
            if (lock != null) { end(Outcome.LOCKED, h, lock, 0); return; }   // AI, Performance: the stock note
            page.capture(h.st, vals -> still(h, () -> {
                vals.keySet().removeIf(k -> NOT_INTO_GAME.contains(FeatureId.of(k.split("@", 2)[0])));
                if (vals.isEmpty()) { end(Outcome.FAILED, h, null, 0); return; }
                keep(h, () -> {
                    String key = PictureNow.GAME + "|" + h.st.format().name();
                    CopiedPictures.Entry old = stored().entries.get(key);
                    CopiedPictures.Entry e = new CopiedPictures.Entry();
                    e.ver = (old == null ? 0 : old.ver) + 1;
                    for (Map.Entry<String, String> v : vals.entrySet()) e.put(v.getKey(), v.getValue());
                    e.undo = e.ver;                          // no game picture has it yet, this input's neither
                    stored().entries.put(key, e);
                }, () -> end(Outcome.DONE, h, null, vals.size()));
            }));
        });
    }

    private void doUndo() {
        readHere(h -> {
            if (h == null) { end(Outcome.FAILED, null, null, 0); return; }
            CopiedPictures.Entry e = stored().entries.get(h.key);
            if (e == null || e.undo == 0) { end(Outcome.NONE, h, null, 0); return; }
            CopiedPictures.Entry back = new CopiedPictures.Entry();                       // only the values to put back remain
            back.ver = e.ver;
            back.back.putAll(e.before);
            for (Map.Entry<Integer, Map<String, String>> b : e.back.entrySet()) back.back.putIfAbsent(b.getKey(), b.getValue());
            Map<String, String> mine = back.back.get(h.input);
            keep(h, () -> {
                if (back.empty()) stored().entries.remove(h.key);
                else stored().entries.put(h.key, back);
                stored().same = false;                       // the switch would share the copy again
            }, () -> {
                if (mine == null) { end(Outcome.DONE, h, null, 0); return; }
                page.capture(h.st, cur -> still(h, () -> page.write(h.st, cur, mine, go -> still(h, go), n -> still(h, () -> {     // the input on screen gets its values back now
                    back.back.remove(h.input);
                    if (back.empty()) stored().entries.remove(h.key);
                    save();
                    end(Outcome.DONE, h, null, n);
                }))));
            });
        });
    }

    /** {@code vals} of the input on screen become the shared values; the other inputs take what changed. */
    private void share(Here h, Map<String, String> vals) {
        CopiedPictures.Entry e = stored().entries.get(h.key);
        if (e == null) e = new CopiedPictures.Entry();
        boolean changed = false;
        for (Map.Entry<String, String> v : vals.entrySet()) {
            if (v.getValue().equals(e.vals.get(v.getKey()))) continue;
            if (!changed) { e.ver++; changed = true; }
            e.put(v.getKey(), v.getValue());
        }
        if (!changed) return;
        e.taken.put(h.input, e.ver);
        stored().entries.put(h.key, e);
        save();
    }

    // ================================================================== helpers

    private void readHere(Consumer<Here> cb) {
        source.read(guarded(input -> {
            if (input == null || input < 0 || !dev.ready()) { cb.accept(null); return; }
            dev.read(guarded(st -> cb.accept(here(input, st))));
        }));
    }

    /** {@code go} while the input of {@code h} is on screen, else the pass is over: what it read, or wrote, was perhaps the next one's. */
    private void still(Here h, Runnable go) {
        source.read(guarded(input -> {
            if (input != null && input == h.input) {
                go.run();
                return;
            }
            page.homeAgain();
            end(Outcome.FAILED, null, null, 0);
        }));
    }

    /** {@code go} while the picture of {@code h} is still the one on screen: the disk took its time, and the film may have changed meanwhile. */
    private void sameAgain(Here h, Runnable go) {
        readHere(now -> {
            if (now != null && now.input == h.input && now.key.equals(h.key)) go.run();
            else end(Outcome.FAILED, null, null, 0);
        });
    }

    private Here here(Integer input, MenuState st) {
        String k = key(st);
        return input == null || input < 0 || k == null ? null : new Here(input, st, k);
    }

    private static int indexOf(FeatureId[] a, FeatureId f) {
        for (int i = 0; i < a.length; i++) if (a[i] == f) return i;
        return -1;
    }

    /** The level group whose slider {@code f} is, else -1 (the level choice itself is no value). */
    static int levelGroup(FeatureId f) {
        for (int g = 0; g < LEVELS.length; g++) for (int i = 1; i < LEVELS[g].length; i++) if (LEVELS[g][i] == f) return g;
        return -1;
    }

    /** One action from its first question to the device to its last answer. */
    private static final class Pass {
        final Consumer<Done> done;

        Pass(Consumer<Done> done) { this.done = done; }
    }

    /** One pass at a time: a press while another pass runs waits for it. */
    private void serial(Consumer<Done> done, Runnable body) {
        Runnable begin = () -> {
            Pass p = pass = new Pass(done);
            guarded(x -> body.run(), p).accept(null);
        };
        if (pass == null) begin.run();
        else queue.add(begin);
    }

    private <T> Consumer<T> guarded(Consumer<T> answer) { return guarded(answer, pass); }

    /**
     * {@code answer} as a step of {@code p}. An error in it ends the pass, or every later one would wait for its end for good, and goes on to
     * whoever called; what comes after the end is not heard.
     */
    private <T> Consumer<T> guarded(Consumer<T> answer, Pass p) {
        return v -> {
            if (p != pass) return;
            try {
                answer.accept(v);
            } catch (RuntimeException e) {
                if (p == pass) end(Outcome.FAILED, null, null, 0);
                throw e;
            }
        };
    }

    private void end(Outcome o, Here h, ProjectorFeatures.Note note, int n) {
        String mode = h == null ? null : h.st.get(FeatureId.PICTURE_MODE);
        HdrFormat f = h == null ? null : h.st.format();
        try {
            pass.done.accept(new Done(o, note, mode, f, n));
        } finally {
            finish();
        }
    }

    /** The pass is over, the next one begins. */
    private void finish() {
        pass = null;
        Runnable next = queue.poll();
        if (next != null) next.run();
    }

    /** What is stored. While it cannot be read this is nothing, and {@link #stored} stays null. */
    private CopiedPictures stored() {
        if (stored != null) return stored;
        String text = store.load();
        if (text != null) stored = read(text);
        return text != null ? stored : read("");
    }

    private CopiedPictures read(String text) {
        CopiedPictures s = CopiedPictures.parse(text);
        if (s.asked == null) s.asked = rows(s.knowsProfessional() ? EnumSet.allOf(FeatureId.class) : CopiedPictures.FROM_THE_START);
        return s;
    }

    /** The rows of the menu that a copy takes, those of {@code of}. */
    private Set<String> rows(Set<FeatureId> of) {
        Set<String> out = new LinkedHashSet<>();
        for (FeatureId f : VALUES) if (of.contains(f) && page.inProfile(f)) out.add(f.id);
        for (FeatureId[] g : LEVELS) for (int i = 1; i < g.length; i++) if (of.contains(g[i]) && page.inProfile(g[i])) out.add(g[i].id);
        return out;
    }

    /**
     * {@code change} of what is stored, and {@code then} once the disk has it: nothing goes to the device, and nothing is said to be done, on the
     * strength of values that a power cut would take. A disk that refuses leaves everything as it was, and the action has failed.
     */
    private void keep(Here h, Runnable change, Runnable then) {
        String was = stored().text();
        if (stored == null) { end(Outcome.FAILED, h, null, 0); return; }     // unread: it may be the user's copies
        change.run();
        boolean same = stored().same;
        store.save(stored().text(), guarded(kept -> {
            if (kept) {
                shown = new Shown(stored());
                then.run();
                return;
            }
            boolean off = same && !stored().same;                            // the user has switched it off meanwhile
            stored = read(was);
            if (off) stored.same = false;
            save();                                                          // whoever keeps the text in memory forgets the refused one too
            end(Outcome.FAILED, h, null, 0);
        }));
    }

    /** What the device has done already, or what costs nothing when it is lost: nobody waits for the disk. */
    private void save() {
        shown = new Shown(stored());
        store.save(stored().text(), kept -> { });
    }

    /** What the menu shows of the stored copies. It is read on another thread than the one that changes them. */
    private static final class Shown {
        final boolean same;
        final Set<String> undo = new HashSet<>();

        Shown(CopiedPictures s) {
            same = s.same;
            for (Map.Entry<String, CopiedPictures.Entry> e : s.entries.entrySet()) if (e.getValue().undo > 0) undo.add(e.getKey());
        }
    }

    private volatile Shown shown;

    private Shown shown() {
        Shown s = shown;
        if (s != null) return s;
        String text = store.load();
        s = new Shown(CopiedPictures.parse(text));
        if (text != null) shown = s;
        return s;
    }

    /** The input, its state and key. */
    private static final class Here {
        final int input;
        final MenuState st;
        final String key;

        Here(int input, MenuState st, String key) {
            this.input = input;
            this.st = st;
            this.key = key;
        }
    }
}
