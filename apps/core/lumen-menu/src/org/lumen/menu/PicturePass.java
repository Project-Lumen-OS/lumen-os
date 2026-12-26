// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static org.lumen.menu.InputCopy.LEVELS;
import static org.lumen.menu.InputCopy.VALUES;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Reads and writes the picture values of the input on screen, one call after the other, with the setters of the adapter: the vendor
 * keeps a value only for what it shows. What is copied, and to whom, is decided by {@link InputCopy}. Main thread, as the adapter's answers.
 *
 * <p>That takes its time, and the user or the film goes on. Every answer names the picture mode and the signal type that it is from: with
 * another one on screen nothing more is read or written, or its values would become those of the first. Only the choice of a level goes
 * back: it is no value of a picture but the place where the page of the user stands. An input may show the same mode and signal type as the
 * one before it, so that it is still the input of the pass is asked before every value that is written.
 */
final class PicturePass {
    /** Stands before every answer of the device: a pass that has ended hears nothing more, and one that breaks ends. */
    interface Guard { <T> Consumer<T> of(Consumer<T> answer); }

    private final ProjectorFeatures dev;
    private final MenuProfile profile;
    private final Guard guard;
    private final Runnable gone;
    /** The choice of a level that this pass has turned, and where it was; null while every one is where it was. */
    private FeatureId turned;
    private String home;
    /** Goes on while the input that this pass writes for is on screen, else ends the pass. */
    private Consumer<Runnable> onInput;

    /** {@code gone} ends a pass whose picture is not on screen any more. */
    PicturePass(ProjectorFeatures dev, MenuProfile profile, Guard guard, Runnable gone) {
        this.dev = dev;
        this.profile = profile;
        this.guard = guard;
        this.gone = gone;
    }

    /** {@code now} is from another picture than {@code st}; what was not read says nothing. The pass has ended then. */
    private boolean left(MenuState st, MenuState now) {
        if (now == null || same(st.get(FeatureId.PICTURE_MODE), now.get(FeatureId.PICTURE_MODE)) && same(st.format(), now.format())) return false;
        homeAgain();
        gone.run();
        return true;
    }

    /** The pass ends in the middle of the levels: their choice goes back to where the user left it. */
    void homeAgain() {
        if (turned == null) return;
        FeatureId choice = turned;
        turned = null;
        dev.set(choice, home, r -> { });
    }

    private static boolean same(Object a, Object b) { return a == null || b == null || a.equals(b); }

    private boolean left(MenuState st, ProjectorFeatures.Result r) { return r != null && left(st, r.after); }

    /** The picture page as it is now: every copied value it shows, the levels read one by one. */
    void capture(MenuState st, Consumer<Map<String, String>> cb) {
        Map<String, String> out = singles(st);
        sweep(st, 0, out, cb);
    }

    Map<String, String> singles(MenuState st) {
        Map<String, String> out = new LinkedHashMap<>();
        for (FeatureId f : VALUES) if (inProfile(f) && shown(st, f)) out.put(f.id, st.get(f).trim());
        return out;
    }

    private void sweep(MenuState st, int group, Map<String, String> out, Consumer<Map<String, String>> cb) {
        if (group >= LEVELS.length) { cb.accept(out); return; }
        FeatureId[] g = LEVELS[group];
        FeatureId choice = g[0];
        List<String> levels = profile.options(choice);
        if (!inProfile(choice) || !shown(st, choice) || levels.isEmpty()) { sweep(st, group + 1, out, cb); return; }
        leaves(choice, st.get(choice));
        step(st, levels, 0, choice, (level, after) -> {
            for (int i = 1; i < g.length; i++) {
                if (inProfile(g[i]) && shown(after, g[i])) out.put(g[i].id + "@" + level, after.get(g[i]).trim());
            }
        }, () -> back(() -> sweep(st, group + 1, out, cb)));
    }

    private void leaves(FeatureId choice, String level) {
        turned = choice;
        home = level;
    }

    /** The choice of the level is where it was, then {@code then}. */
    private void back(Runnable then) {
        FeatureId choice = turned;
        turned = null;
        dev.set(choice, home, guard.of(r -> then.run()));
    }

    private interface AtLevel { void at(String level, MenuState after); }

    /** Each level of {@code levels} chosen in turn, {@code at} with its read-back, then {@code end}. */
    private void step(MenuState st, List<String> levels, int i, FeatureId choice, AtLevel at, Runnable end) {
        if (i >= levels.size()) { end.run(); return; }
        String level = levels.get(i);
        dev.set(choice, level, guard.of(r -> {
            if (left(st, r)) return;
            if (r != null && r.kind == ResultKind.DONE && r.after != null && level.equals(r.after.get(choice))) {
                at.at(level, r.after);
            }
            step(st, levels, i + 1, choice, at, end);
        }));
    }

    /**
     * Writes {@code want} where it differs from {@code cur} (the values of the input now) with the adapter's own setter, in
     * the order of {@link #VALUES}, then the levels; a row stock refuses or asks about now is left as it is.
     * {@code still} stands before every value, {@code done} gets the number of values the device took.
     */
    void write(MenuState st, Map<String, String> cur, Map<String, String> want, Consumer<Runnable> still, Consumer<Integer> done) {
        onInput = still;
        List<String[]> singles = new ArrayList<>();
        for (FeatureId f : VALUES) {
            String v = want.get(f.id);
            if (v != null && !v.equals(cur.get(f.id))) singles.add(new String[]{f.id, v});
        }
        int[] n = {0};
        writeSingles(st, singles, 0, n, () -> writeLevels(st, cur, want, 0, n, () -> again(st, want, n, done)));
    }

    /**
     * One more pass over the single values a vendor link moved after they were written (the colour temperature puts
     * its white balance back, the tone mapping its AI contrast): each is written once more, then left as stock has it.
     */
    private void again(MenuState before, Map<String, String> want, int[] n, Consumer<Integer> done) {
        dev.read(guard.of(st -> {
            if (left(before, st)) return;
            List<String[]> todo = new ArrayList<>();
            for (FeatureId f : VALUES) {
                String v = want.get(f.id);
                if (v != null && st != null && shown(st, f) && !v.equals(st.get(f).trim())) todo.add(new String[]{f.id, v});
            }
            if (todo.isEmpty() || st == null) { done.accept(n[0]); return; }
            writeSingles(st, todo, 0, new int[1], () -> done.accept(n[0]));
        }));
    }

    private void writeSingles(MenuState st, List<String[]> todo, int i, int[] n, Runnable end) {
        if (i >= todo.size()) { end.run(); return; }
        FeatureId f = FeatureId.of(todo.get(i)[0]);
        String v = todo.get(i)[1];
        if (!allowed(f, v, st)) { writeSingles(st, todo, i + 1, n, end); return; }
        onInput.accept(() -> dev.set(f, v, guard.of(r -> {
            if (left(st, r)) return;
            if (r != null && r.kind == ResultKind.DONE) n[0]++;
            writeSingles(st, todo, i + 1, n, end);
        })));
    }

    private void writeLevels(MenuState st, Map<String, String> cur, Map<String, String> want, int group, int[] n,
                             Runnable end) {
        if (group >= LEVELS.length) { end.run(); return; }
        FeatureId[] g = LEVELS[group];
        FeatureId choice = g[0];
        List<String> levels = new ArrayList<>();
        for (String level : profile.options(choice)) {
            for (int i = 1; i < g.length; i++) {
                String k = g[i].id + "@" + level, v = want.get(k);
                if (v != null && !v.equals(cur.get(k))) { levels.add(level); break; }
            }
        }
        String level = st.get(choice);
        if (levels.isEmpty() || level == null || !inProfile(choice)) { writeLevels(st, cur, want, group + 1, n, end); return; }
        leaves(choice, level);
        writeLevel(st, g, levels, 0, cur, want, n, () -> back(() -> writeLevels(st, cur, want, group + 1, n, end)));
    }

    private void writeLevel(MenuState st, FeatureId[] g, List<String> levels, int i, Map<String, String> cur, Map<String, String> want,
                            int[] n, Runnable end) {
        if (i >= levels.size()) { end.run(); return; }
        String level = levels.get(i);
        dev.set(g[0], level, guard.of(r -> {
            if (left(st, r)) return;
            if (r == null || r.kind != ResultKind.DONE || r.after == null || !level.equals(r.after.get(g[0]))) {
                writeLevel(st, g, levels, i + 1, cur, want, n, end);    // the level did not come up: left as it is
                return;
            }
            List<String[]> todo = new ArrayList<>();
            for (int s = 1; s < g.length; s++) {
                String k = g[s].id + "@" + level, v = want.get(k);
                if (v != null && !v.equals(cur.get(k))) todo.add(new String[]{g[s].id, v});
            }
            writeSingles(r.after, todo, 0, n, () -> writeLevel(st, g, levels, i + 1, cur, want, n, end));
        }));
    }

    /** Stock allows this write now without a question (the adapter's own rules, as for a press). */
    private boolean allowed(FeatureId f, String v, MenuState st) {
        try {
            return dev.blocked(f, v, st) == null && dev.confirm(f, v, st) == null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The stock note while the picture page is closed (AI and Performance modes, a running game), else null. */
    ProjectorFeatures.Note lockOf(MenuState st) {
        FeatureId probe = null;
        for (FeatureId f : VALUES) if (inProfile(f) && st.get(f) != null) { probe = f; break; }
        if (probe == null) return null;
        ProjectorFeatures.Note n = dev.locked(probe, st);
        return n != null ? n : dev.blocked(probe, null, st);
    }

    boolean inProfile(FeatureId f) {
        if (f.parent == FeatureId.PICTURE_PQ) return profile.has(FeatureId.PICTURE_PQ) && profile.items(FeatureId.PICTURE_PQ).contains(f.item);
        return profile.has(f);
    }

    /** It has a value that can be written: "" is one that none of the options names. */
    static boolean shown(MenuState st, FeatureId f) {
        String v = st == null ? null : st.get(f);
        return v != null && !v.isEmpty() && !st.hidden(f) && !st.disabled(f);
    }
}
