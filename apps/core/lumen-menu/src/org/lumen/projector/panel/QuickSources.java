// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickItem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Everything that can be a tile of the quick menu. A new source is a class and its line in the list here. */
final class QuickSources {
    private final MenuSpec spec;
    private final List<QuickSource> all;
    private Map<String, QuickSource> byId = Map.of();

    QuickSources(MenuController menu, QuickSource.Card card) {
        this(menu.spec, List.of(
                new SectionTiles(menu),
                new SettingTiles(menu),
                new InputTiles(menu, card),
                new AppTiles(menu, card),
                new AddOnTiles(menu)));
    }

    QuickSources(MenuSpec spec, List<QuickSource> all) {
        this.spec = spec;
        this.all = all.stream().<QuickSource>map(Guarded::new).toList();
    }

    /** What there is now. */
    QuickCatalog catalog() {
        Map<String, QuickSource> found = new HashMap<>();
        List<QuickItem> items = new ArrayList<>();
        for (QuickSource s : all) for (QuickItem i : s.items()) if (found.putIfAbsent(i.id, s) == null) items.add(i);
        byId = found;
        return QuickCatalog.of(spec, items);
    }

    /** Whose item {@code id} is, null while nobody has it. */
    QuickSource of(String id) { return byId.get(id); }

    void look(Set<String> ids, boolean every) { for (QuickSource s : all) s.look(ids, every); }

    /** Runs {@code then} once no source waits for an answer. */
    void settled(Runnable then) { settled(all.iterator(), then); }

    private static void settled(Iterator<QuickSource> left, Runnable then) {
        if (left.hasNext()) left.next().settled(() -> settled(left, then));
        else then.run();
    }

    void watch(boolean on) { for (QuickSource s : all) s.watch(on); }

    /** A source whose failures cost its own tiles and no others: what it cannot say is empty, and the log has the reason. */
    private record Guarded(QuickSource of) implements QuickSource {
        private <T> T ask(String what, T otherwise, Supplier<T> answer) {
            try {
                return answer.get();
            } catch (Throwable e) {
                Log.e(MenuController.TAG, of.getClass().getSimpleName() + " " + what + " failed", e);
                return otherwise;
            }
        }

        private void run(String what, Runnable r) {
            ask(what, null, () -> {
                r.run();
                return null;
            });
        }

        @Override public List<QuickItem> items() { return ask("items", List.of(), of::items); }

        @Override public CharSequence title(String id) { return ask("title " + id, "", () -> of.title(id)); }

        @Override public TileIcon icon(String id) { return ask("icon " + id, null, () -> of.icon(id)); }

        @Override public Face now(String id, MenuState st) { return ask("now " + id, Face.UNKNOWN, () -> of.now(id, st)); }

        @Override public void press(String id) { run("press " + id, () -> of.press(id)); }

        @Override public Runnable held(String id) { return ask("held " + id, null, () -> of.held(id)); }

        @Override public Runnable panel(String id) { return ask("panel " + id, null, () -> of.panel(id)); }

        @Override public boolean leads(String id) { return ask("leads " + id, false, () -> of.leads(id)); }

        @Override public CardSliderRow slider(String id) { return ask("slider " + id, null, () -> of.slider(id)); }

        @Override public void look(Set<String> ids, boolean every) { run("look", () -> of.look(ids, every)); }

        @Override public void settled(Runnable then) { of.settled(then); }

        @Override public void watch(boolean on) { run("watch", () -> of.watch(on)); }
    }
}
