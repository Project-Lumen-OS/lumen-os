// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.lumen.menu.Answer;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.FeatureStore.Origin;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.ResultKind;

/**
 * The menu of a model against the real adapter of its family: a row that its projector does not answer, an option that it does not take and a
 * step that nobody confirms are dead for the user, whatever the profile says. The test plays the vendor and names the situations.
 */
public final class MenuCheck {
    /** The app on its projector, as the test drives it. */
    public interface Projector {
        /** Everything that is due on any thread of the app happens, also what follows from it. */
        void settle();

        /** A second goes by. */
        void second();
    }

    /** A vendor that has not answered by then never will. */
    private static final int SECONDS = 8;

    private final MenuProfile menu;
    private final FeatureStore store;
    private final Projector projector;
    /** What no situation has shown yet: a row without a value, and a change that was not taken with what became of it last. */
    private final Set<String> unread = new LinkedHashSet<>();
    private final Map<String, String> untaken = new LinkedHashMap<>();
    private final List<Change> changes = new ArrayList<>();

    private static final class Change {
        final FeatureId f;
        final String value;

        Change(FeatureId f, String value) {
            this.f = f;
            this.value = value;
        }

        @Override public String toString() { return value == null ? f.id : f.id + "=" + value; }
    }

    public MenuCheck(MenuProfile menu, FeatureStore store, Projector projector) {
        this.menu = menu;
        this.store = store;
        this.projector = projector;
        for (FeatureId row : menu.features()) {
            if (row.own()) continue;                           // the app keeps it itself: ModuleRowsTest, HomeRowsTest
            if (row != FeatureId.PICTURE_PQ) row(row);
            else for (String item : menu.items(row)) row(FeatureId.pq(item));
        }
    }

    private void row(FeatureId f) {
        switch (f.kind) {
            case TOGGLE:
                change(f, "on", "off");
                break;
            case CHOICE:
                change(f, menu.options(f).toArray(new String[0]));
                break;
            case SLIDER:
                change(f, "" + menu.number(f.row(), "min", 0), "" + menu.number(f.row(), "max", 100));
                break;
            case ACTION:
                change(f, f == FeatureId.PICTURE_CUSTOM_NEW ? "Evening" : null);      // the name of the new mode
                return;
            case INFO:
                break;
            default:
                return;                                        // a screen or a page: opened by the tests of the family
        }
        unread.add(f.id);
    }

    private void change(FeatureId f, String... values) {
        for (String v : values) {
            Change c = new Change(f, v);
            changes.add(c);
            untaken.put(c.toString(), "never offered");
        }
    }

    /** One more situation of the projector. {@code fresh} plays it, and again before every change: a change is made from there. */
    public void in(Runnable fresh) {
        look(fresh);
        for (Change c : changes) {
            if (!untaken.containsKey(c.toString())) continue;
            look(fresh);
            String no = make(c);
            if (no == null) untaken.remove(c.toString());
            else untaken.put(c.toString(), no);
        }
    }

    private void look(Runnable fresh) {
        fresh.run();
        store.refresh();
        projector.settle();
        seen();
    }

    private void seen() {
        MenuState now = store.now();
        if (now != null) unread.removeIf(id -> now.get(FeatureId.of(id)) != null);
    }

    /** Null when the projector took it and says so, else what the user got. */
    private String make(Change c) {
        if (!store.offers(c.f, Origin.MENU)) return "not offered";
        if (c.value != null && store.now() != null && c.value.equals(store.now().get(c.f))) return null;      // it is so already
        Answer a = send(c, null);
        if (a != null && a.kind == ResultKind.ASK) a = send(c, a);
        seen();
        if (a == null) return "no answer";
        if (!a.done()) return a.kind + (a.reason == null ? "" : " " + a.reason);
        if (c.f.kind == FeatureKind.ACTION) return null;
        String now = store.now() == null ? null : store.now().get(c.f);
        return c.value.equals(now) ? null : "taken, and shown as " + now;
    }

    private Answer send(Change c, Answer question) {
        Answer[] got = new Answer[1];
        if (question != null) store.yes(question, a -> got[0] = a);
        else if (c.value == null) store.run(c.f, Origin.MENU, a -> got[0] = a);
        else store.set(c.f, c.value, Origin.MENU, a -> got[0] = a);
        projector.settle();
        for (int i = 0; got[0] == null && i < SECONDS; i++) projector.second();
        return got[0];
    }

    /**
     * Every option and both ends of every slider once more, from {@code fresh}. While the user chooses, or while the question about it is open, {@code meanwhile}
     * comes over the projector. Nobody is told that it is done when it is not, and after a write the row shows what the projector has.
     *
     * @return how many of the changes failed
     */
    public int onlyWhatIsDoneIsSaidToBe(Runnable fresh, Runnable meanwhile) {
        List<String> wrong = new ArrayList<>();
        int failed = 0;
        for (Change c : changes) {
            look(fresh);
            if (c.f.kind == FeatureKind.ACTION || !store.offers(c.f, Origin.MENU)) continue;
            Answer question = store.check(c.f, c.value, Origin.MENU);
            if (question != null && question.kind != ResultKind.ASK) continue;
            meanwhile.run();
            Answer a = send(c, question);
            if (a != null && a.kind == ResultKind.ASK) a = send(c, a);
            if (a != null && a.kind == ResultKind.FAILED) failed++;
            String shown = value(c.f);
            store.refresh();
            projector.settle();
            String has = value(c.f);
            if (a == null) wrong.add(c + ": no answer");
            else if (a.done() && !c.value.equals(has)) wrong.add(c + ": said to be done, and the projector has " + has);
            else if (a.kind != ResultKind.REFUSED && !Objects.equals(shown, has)) wrong.add(c + ": shown as " + shown + ", and the projector has " + has);
        }
        assertWithMessage(menu.model() + ": rows that say more than the projector does").that(wrong).isEmpty();
        return failed;
    }

    private String value(FeatureId f) { return store.now() == null ? null : store.now().get(f); }

    /** Rows that this unit does not have, only a sister in the same image: they are not in its menu at all. */
    public MenuCheck hides(FeatureId... rows) {
        for (FeatureId f : rows) {
            assertWithMessage("%s: %s is in its menu", menu.model(), f).that(store.offers(f, Origin.MENU)).isFalse();
            forget(f);
        }
        return this;
    }

    /** Rows that somebody else than the vendor answers, with a test of their own: they are in the menu, and nothing is asked here. */
    public MenuCheck leaves(FeatureId... rows) {
        for (FeatureId f : rows) {
            if (!menu.has(f)) continue;
            assertWithMessage("%s: %s is in its menu", menu.model(), f).that(store.offers(f, Origin.MENU)).isTrue();
            forget(f);
        }
        return this;
    }

    /** An option that the row shows when it is so, and that nobody can choose. */
    public MenuCheck shows(FeatureId f, String option) {
        untaken.remove(new Change(f, option).toString());
        return this;
    }

    private void forget(FeatureId f) {
        unread.remove(f.id);
        for (Change c : changes) if (c.f == f) untaken.remove(c.toString());
    }

    /** Whatever no situation answered is dead for the user. */
    public void everythingIsAnswered() {
        List<String> dead = new ArrayList<>();
        for (String id : unread) dead.add(id + " has no value");
        untaken.forEach((what, why) -> dead.add(what + ": " + why));
        assertWithMessage(menu.model() + ": dead rows and options").that(dead).isEmpty();
    }
}
