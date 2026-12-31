// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.View;

import org.lumen.menu.ChoiceStep;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.IrisRule;
import org.lumen.menu.LockedRow;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.RowForm;
import org.lumen.menu.RowLook;
import org.lumen.menu.SignalRule;
import org.lumen.menu.Trait;
import org.lumen.projector.R;
import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.HeaderRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;
import org.lumen.projector.ui.TextRow;
import org.lumen.projector.ui.ToggleRow;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Makes the rows of the menu from a feature, its {@link RowForm} and its options, and shows the values of the store on them. One
 * list says which view stands for which feature: a row, the same row on a second page, the radio rows of a popup, a slider of
 * the card, a header, a note. New values go through that list once ({@link #show}). Nobody asks a row what the value is: a
 * tile gets it from the store too ({@link #look}, {@link #words}).
 */
final class RowBinder {
    private static final long SLIDER_GUARD_MS = 800, ANSWER_MS = 300;

    /** One view that follows the values. */
    private static final class Binding {
        /** The page it stands on, null for a slider of the card. */
        final Page page;
        /** What it belongs to, null for a header or a note of a whole page. */
        final FeatureId feature;
        final View view;
        final Consumer<MenuState> show;
        /** The row of the feature itself, not a part beside it (a radio row, a note, an entry from another page). */
        boolean row;
        /** The steps of a choice, null for everything else. */
        Steps steps;

        Binding(Page page, FeatureId feature, View view, Consumer<MenuState> show) {
            this.page = page;
            this.feature = feature;
            this.view = view;
            this.show = show;
        }
    }

    /** A choice that is stepped in place: what it lists, and the step the user took that the device has not answered yet. */
    private static final class Steps {
        final ChoiceRow row;
        final long commitMs;
        List<String> tokens;
        private long at = -1;

        Steps(ChoiceRow row, long commitMs, List<String> tokens) {
            this.row = row;
            this.commitMs = commitMs;
            this.tokens = tokens;
        }

        boolean open() { return row.isCommitPending() || at >= 0 && SystemClock.uptimeMillis() - at < commitMs + ANSWER_MS; }
    }

    private final MenuController menu;
    private final Context app;
    private final MenuProfile profile;
    private final ValueText text;
    private final List<Binding> all = new ArrayList<>();

    RowBinder(MenuController menu) {
        this.menu = menu;
        this.app = menu.app;
        this.profile = menu.profile;
        this.text = menu.text;
    }

    // ================================================================== what a feature says

    RowForm form(FeatureId f) { return RowForm.of(f, profile); }

    RowLook look(FeatureId f, MenuState st) { return RowLook.of(f, form(f), st); }

    /** The value of {@code f} in words, as its row says it; null: nothing was read, or it has none. */
    CharSequence words(FeatureId f, MenuState st) {
        RowLook l = look(f, st);
        if (form(f) == RowForm.SWITCH) return l.on == null ? null : menu.s(l.on ? R.string.lumen_on : R.string.lumen_off);
        if (f == FeatureId.SOUND_OUTPUT) return text.output(st);
        if (profile.kind(f) != FeatureKind.CHOICE) return l.number != null ? signed(f, l.number) : l.value;
        Binding b = binding(f);                                  // the user's step first, as the row shows it
        int i = b == null || b.steps == null || !b.steps.open() ? -1 : b.steps.row.getSelected();
        return i >= 0 && i < b.steps.tokens.size() ? text.option(f, b.steps.tokens.get(i), st) : text.now(f, st);
    }

    /** {min, max} of a slider: the profile's, the steps of the music stream for the volume. */
    int[] range(FeatureId f) {
        if (f.is(Trait.EVERY_MODEL)) return new int[]{0, ModuleScreens.volumeSteps(app)};
        return new int[]{profile.number(f.row(), "min", 0), profile.max(f, 100)};
    }

    /** A slider to both sides has 0 in the middle and says which side it is on. */
    private String signed(FeatureId f, int v) { return v > 0 && range(f)[0] < 0 ? "+" + v : Integer.toString(v); }

    // ================================================================== rows

    /** The row of {@code f} at the end of {@code p}; {@code open} is what OK does on a row that opens something. */
    Row add(Page p, FeatureId f, Runnable open) {
        RowForm form = form(f);
        CharSequence title = menu.s(menu.profile.title(f));
        Row row;
        Steps steps = null;
        switch (form) {
            case SWITCH:
                row = new ToggleRow(app, title, (r, wanted) -> MenuController.safe("switch " + f, () -> menu.changes.change(f, wanted ? "on" : RowForm.OFF)));
                break;
            case MODES:                                          // as the tile's OK: the mode used last comes back
                row = new ToggleRow(app, title, (r, wanted) -> MenuController.safe("switch " + f, () -> {
                    r.setChecked(look(f, menu.now()).on);
                    menu.changes.toggleEye();
                }));
                break;
            case STEPS:
            case LIST: {
                List<String> tokens = profile.options(f);
                long commit = ChoiceStep.commitMs(f, MenuController.CHOICE_COMMIT_MS);              // the iris: one move per sweep
                ChoiceRow c = new ChoiceRow(app, title, text.options(f, tokens, menu.now()), null);
                Steps s = steps = new Steps(c, commit, tokens);
                c.setOnChoice((r, i) -> MenuController.safe("choice " + f, () -> {
                    if (i >= 0 && i < s.tokens.size()) menu.changes.change(f, s.tokens.get(i));
                    else menu.refresh();
                }));
                c.setCommitDelay(commit);
                c.setWraps(profile.wraps(f));                   // named modes go round, levels stop (menu.json "ordered")
                if (form == RowForm.LIST) c.setOnOpen(open);
                row = c;
                break;
            }
            case SLIDER: {
                int[] range = range(f);
                SliderRow r = new SliderRow(app, title, range[0], range[1], slide(f));
                if (range[0] < 0) r.setFormatter(v -> signed(f, v));
                row = r;
                break;
            }
            case OPENS:
                row = new NavRow(app, title, open);
                break;
            case RUNS:
                row = new NavRow(app, title, () -> MenuController.safe("action " + f, () -> menu.changes.action(f))).setChevron(false);
                break;
            default:
                row = new NavRow(app, title).setChevron(false);
                break;
        }
        row.setKey(f.id);                                        // its name outside the menu (a remote key, ProKeys)
        p.add(row);
        final Steps its = steps;
        Binding b = follow(p, f, row, st -> showRow(f, form, row, its, st));
        b.row = true;
        b.steps = steps;
        if (steps != null || f.is(Trait.NOTED)) note(p, f, f.id);
        return row;
    }

    private void showRow(FeatureId f, RowForm form, Row row, Steps steps, MenuState st) {
        RowLook l = RowLook.of(f, form, st);
        if (st != null) row.setVisibility(l.shown ? View.VISIBLE : View.GONE);
        row.setUnread(l.failed);
        if (row instanceof ToggleRow) ((ToggleRow) row).setChecked(l.on);
        else if (steps != null) showSteps(f, steps, l, st);
        else if (row instanceof SliderRow) {
            if (!busy((SliderRow) row)) ((SliderRow) row).setValue(l.number);
        } else ((NavRow) row).setValue(f == FeatureId.SOUND_OUTPUT ? text.output(st) : l.value);
        row.setRowEnabled(l.open);
        shade(f, row, st);
    }

    /** A step the user took stays on the row until the device answered it. */
    private void showSteps(FeatureId f, Steps s, RowLook l, MenuState st) {
        if (!s.open()) {
            List<String> want = new ArrayList<>(text.options(f, st));
            want.removeAll(SignalRule.greyed(profile, f, st));
            if (!want.equals(s.tokens) || named(f, want, st)) {
                s.tokens = want;
                s.row.setOptions(text.options(f, want, st));
            }
            s.row.setSelected(l.value == null ? -1 : s.tokens.indexOf(l.value));
        }
        s.row.setPlaceholder(text.now(f, st));                 // shown while the value is none of the options
    }

    /** The device has names of its own for some of them; they can change while the options stay the same. */
    private static boolean named(FeatureId f, List<String> tokens, MenuState st) {
        if (st != null) for (String o : tokens) if (st.label(f, o) != null) return true;
        return false;
    }

    /**
     * A row that stock keeps closed now (the picture settings page in AI) is dimmed like a stock disabled cell. It keeps its
     * value and its focus, so that a press says why. A disabled row has its own dimming.
     */
    private void shade(FeatureId f, Row row, MenuState st) {
        if (row.isRowEnabled()) row.setAlpha(LockedRow.alpha(LockedRow.locked(menu.dev, profile, f, st)));
    }

    /** An entry to another page or a list, with the state of {@code f}. */
    NavRow entry(Page p, FeatureId f, CharSequence title, Runnable open) {
        NavRow r = p.add(new NavRow(app, title, open));
        follow(p, f, r, st -> {
            r.setValue(text.now(f, st));
            if (st != null) r.setVisibility(st.hidden(f) ? View.GONE : View.VISIBLE);
        });
        return r;
    }

    /** The line under a row, or on top of a section or a page, that the device fills now and then (why a choice does not run yet). */
    TextRow note(Page p, FeatureId f, String key) {
        TextRow r = p.add(new TextRow(app, ""));
        r.setVisibility(View.GONE);
        follow(p, f, r, st -> {
            String t = st == null ? null : st.note(key);
            r.setText(t);
            r.setVisibility(t == null ? View.GONE : View.VISIBLE);
        });
        return r;
    }

    /** A line of text that belongs to the row of {@code f} and goes where it goes. */
    void line(Page p, FeatureId f, CharSequence t) { follow(p, f, p.add(new TextRow(app, t)), st -> { }); }

    /** Where a list of radio rows stands. */
    enum Where {
        /** on the page of the setting: closed until the value was read */
        PAGE,
        /** the modes of a switch, there while it is on */
        MODES,
        /** a popup of the card or the picture mode list: open from the start */
        POPUP
    }

    /** {@code tokens} of {@code f} as radio rows, the one that the device has marked; {@code pick} gets the one pressed. */
    List<CheckRow> options(Page p, FeatureId f, List<String> tokens, Where at, Consumer<String> pick) {
        List<CheckRow> out = new ArrayList<>();
        for (String o : tokens) {
            CheckRow r = p.add(new CheckRow(app, text.listed(f, o, menu.now()), false, () -> MenuController.safe("option " + f, () -> pick.accept(o))));
            Consumer<MenuState> show = st -> {
                String v = st == null ? null : st.get(f);
                if (st != null) {
                    CharSequence t = text.listed(f, o, st);      // "AI, <its mode of now>" changes with the app in front
                    if (!TextUtils.equals(t, r.getTitle())) r.setTitle(t);
                }
                r.setChecked(o.equals(v));
                r.setRowEnabled((v != null || at == Where.POPUP) && !SignalRule.greyed(profile, f, st).contains(o));
                boolean shown = st == null ? r.getVisibility() == View.VISIBLE : !st.hidden(f);
                if (at == Where.MODES) shown = shown && st != null && v != null && !RowForm.OFF.equals(v);
                r.setVisibility(shown ? View.VISIBLE : View.GONE);
            };
            if (at == Where.MODES) r.setVisibility(View.GONE);      // until a read says that the switch is on
            follow(p, f, r, show);
            out.add(r);
        }
        return out;
    }

    /** The user picked {@code token}: marked at once where the device takes its time before it can be read (3D blacks the picture). */
    void mark(Page p, FeatureId f, String token) {
        List<String> tokens = profile.options(f);
        int i = 0;
        for (Binding b : all) if (b.page == p && b.feature == f && b.view instanceof CheckRow) ((CheckRow) b.view).setChecked(token.equals(tokens.get(i++)));
    }

    // ================================================================== headers

    /** A group's header is there while a row of it is; a line needs a row above it too ({@code above}, null for a title). */
    void header(Page p, HeaderRow h, List<FeatureId> group, List<FeatureId> above) {
        follow(p, null, h, st -> {
            if (st == null) return;
            boolean shown = above == null ? menu.spec.headerShown(group, st) : menu.spec.lineShown(above, group, st);
            h.setVisibility(shown ? View.VISIBLE : View.GONE);
        });
    }

    /** The header names the format of the signal on its right, as the stock picture titles do. */
    void format(Page p, HeaderRow h) {
        h.setState(text.format(menu.now()));
        follow(p, null, h, st -> h.setState(text.format(st)));
    }

    // ================================================================== sliders

    private SliderRow.OnSlide slide(FeatureId f) {
        return commit(v -> menu.changes.change(f, Integer.toString(v)));
    }

    private static SliderRow.OnSlide commit(Consumer<Integer> send) {
        return new SliderRow.OnSlide() {
            @Override public void onChanging(SliderRow row, int value) { row.setTag(SystemClock.uptimeMillis()); }

            @Override public void onCommit(SliderRow row, int value) { MenuController.safe("slider", () -> send.accept(value)); }
        };
    }

    /** Do not move a slider under the user's finger (a read-back of an older commit), nor before its own commit went. */
    private static boolean busy(SliderRow r) {
        Object t = r.getTag();
        return r.isFocused() && t instanceof Long
                && SystemClock.uptimeMillis() - (Long) t < Math.max(SLIDER_GUARD_MS, r.commitDelay() + ANSWER_MS);
    }

    /** {@code f} as a slider tile of the card, made once: the light level, a choice with one step per option (the iris), a number. */
    CardSliderRow cardSlider(FeatureId f, CharSequence name, int icon) {
        for (Binding b : all) if (b.feature == f && b.view instanceof CardSliderRow) return (CardSliderRow) b.view;
        if (f == FeatureId.LAMP) {
            CardSliderRow r = new CardSliderRow(app, name, lampMin(), lampMax(), lampSlide(), icon);
            r.setBoostLevel(menu.spec.boostLevel());
            lamp(null, r);
            return r;
        }
        CardSliderRow r;
        if (profile.kind(f) == FeatureKind.CHOICE) {
            List<String> tokens = profile.options(f);
            int[] range = menu.spec.sliderRange(f);
            r = new CardSliderRow(app, name, range[0], range[1], commit(step -> {
                String token = MenuSpec.sliderToken(tokens, step);
                if (token != null) menu.changes.change(f, token);
            }), icon);
            r.setLabels(step -> {
                String token = MenuSpec.sliderToken(tokens, step);
                return token == null ? "" : text.option(f, token, menu.now());
            });
            r.setCommitDelay(ChoiceStep.commitMs(f, r.commitDelay()));    // the iris: one move per sweep, as the page row
        } else {
            int[] range = range(f);
            r = new CardSliderRow(app, name, range[0], range[1], slide(f), icon);
        }
        follow(null, f, r, st -> {
            Integer at = profile.kind(f) == FeatureKind.CHOICE ? MenuSpec.sliderStep(profile.options(f), st == null ? null : st.get(f))
                    : st == null ? null : st.number(f);
            if (!busy(r)) r.setValue(at);
            r.setRowEnabled(at != null && !st.disabled(f));
            shade(f, r, st);
            r.invalidate();
        });
        return r;
    }

    int lampMin() { return profile.number(FeatureId.LAMP, "min", 1); }

    int lampMax() { return profile.number(FeatureId.LAMP, "max", 10); }

    /** The light level on a section page: the steps, the Boost edge and the light-off edge of the card's slider. */
    void lampRow(Page p) {
        lamp(p, p.add(new SliderRow(app, menu.s(FeatureId.LAMP.title), lampMin(), lampMax(), lampSlide())));
    }

    /** True for the light slider of the card and its twins on section pages. */
    boolean isLamp(View v) { return v instanceof SliderRow && of(v) == FeatureId.LAMP; }

    boolean boostOn() { return "on".equals(menu.value(FeatureId.BOOST)) && menu.spec.boostLevel() > 0; }

    /** A light level slider sends 1..max, never under Boost (the Boost step is its own two-press step). */
    private SliderRow.OnSlide lampSlide() {
        return commit(v -> {
            if (boostOn() || v > IrisRule.lampTop(menu.now(), lampMin(), lampMax()) || v < lampMin()) return;
            menu.changes.change(FeatureId.LAMP, Integer.toString(v));
        });
    }

    private void lamp(Page p, SliderRow r) {
        final int boost = menu.spec.boostLevel();
        r.setFormatter(v -> boost > 0 && v >= boost ? menu.s(R.string.lumen_m_panel_boost) : Integer.toString(v));
        r.setEdgeListener((row, dir) -> {
            menu.window.lampEdge(row, dir);
            return true;
        });
        follow(p, FeatureId.LAMP, r, st -> showLamp(r, st));
    }

    /**
     * A light level row: the level read (1..max, greyed while unknown; 1..the device's top where it names one: f/5.5
     * and f/7 under the user's option Allow lowering brightness), Boost, or no level while the iris holds the light:
     * blank, as stock BrightFactory writes an empty value (not the dots of a level not read yet), drawn closed then
     * (LockedRow) and still focusable, so a press gives the stock note.
     */
    private void showLamp(SliderRow r, MenuState st) {
        boolean held = IrisRule.holdsLight(profile, st), boost = boostOn() && !held;
        int step = menu.spec.boostLevel();
        if (!busy(r)) {
            if (boost) r.setRange(lampMin(), step).setValue(step);
            else if (held) r.setRange(lampMin(), lampMax()).setBlank();
            else r.setRange(lampMin(), IrisRule.lampTop(st, lampMin(), lampMax())).setValue(IrisRule.shownLevel(profile, st));
        }
        r.setRowEnabled(st != null && (st.number(FeatureId.LAMP) != null || boostOn()));
        shade(FeatureId.LAMP, r, st);
        r.invalidate();
    }

    // ================================================================== the list

    /** {@code show} gets the values of now and every new state, null when the device does not answer, until {@link #drop}. */
    Binding follow(Page p, FeatureId f, View v, Consumer<MenuState> show) {
        Binding b = new Binding(p, f, v, show);
        all.add(b);
        if (menu.now() != null) show.accept(menu.now());
        return b;
    }

    /** Readouts that change while their page is open: only those that {@code part} names, nothing is painted anew. */
    void live(MenuState part) {
        for (Binding b : all) {
            if (b.row && b.feature.kind == FeatureKind.INFO && part.has(b.feature)) ((NavRow) b.view).setValue(part.get(b.feature));
        }
    }

    /** The rows of {@code p} are made again: those of before follow nothing any more. */
    void drop(Page p) { all.removeIf(b -> b.page == p); }

    /** Shows the values of {@code st} on everything. */
    void show(MenuState st) { for (Binding b : new ArrayList<>(all)) b.show.accept(st); }

    private Binding binding(FeatureId f) {
        for (Binding b : all) if (b.row && b.feature == f) return b;
        return null;
    }

    /** The row of {@code f}, null when this menu made none. */
    Row row(FeatureId f) {
        Binding b = binding(f);
        return b == null ? null : (Row) b.view;
    }

    /** The page its row was made on first. */
    Page pageOf(FeatureId f) {
        Binding b = binding(f);
        return b == null ? null : b.page;
    }

    /** What {@code v} belongs to, null for a header, a note of a page and a view of others. */
    FeatureId of(View v) {
        for (Binding b : all) if (b.view == v && b.feature != null) return b.feature;
        return null;
    }

    /** The row that has the focus now, on whatever page of a window. A row in no window can have it too, and would take the keys of the one on screen. */
    View focused() {
        for (Binding b : all) if (b.row && b.view.isFocused() && b.view.isAttachedToWindow()) return b.view;
        return null;
    }

    /** The user pressed LEFT or RIGHT on the choice {@code v}: its list stays as it is until the step is sent and answered. */
    void stepped(View v) { for (Binding b : all) if (b.view == v && b.steps != null) b.steps.at = SystemClock.uptimeMillis(); }

    /**
     * A step the device did not take (refused, failed, not ready): the rows of {@code f} show the device's value with the
     * read-back at once, never the value the user stepped to (a refused sharpness stayed at 13 under the finger and fell
     * back to 50 only when another row was changed).
     */
    void forget(FeatureId f) {
        for (Binding b : all) {
            if (b.feature != f) continue;
            if (b.view instanceof SliderRow) b.view.setTag(null);
            if (b.steps != null) b.steps.at = -1;
        }
    }
}
