// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.menu.quick.ItemKind;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickItem;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** What one source of tiles may do to the others: nothing. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class QuickSourcesTest {
    private static class Source implements QuickSource {
        private final List<String> ids;

        Source(String... ids) { this.ids = List.of(ids); }

        @Override public List<QuickItem> items() { return ids.stream().map(id -> QuickItem.of(id, ItemKind.SHORTCUT, "no such group", id)).toList(); }
        @Override public CharSequence title(String id) { return id; }
        @Override public Face now(String id, MenuState st) { return Face.PLAIN; }
        @Override public void press(String id) { }
    }

    @Test
    public void aSourceThatFailsCostsItsOwnTiles() {
        int[] asked = new int[1];
        Source broken = new Source() {
            @Override public List<QuickItem> items() { throw new IllegalStateException("no answer"); }
            @Override public void look(Set<String> ids, boolean every) { throw new IllegalStateException("no answer"); }
        };
        Source good = new Source("a", "b") {
            @Override public void look(Set<String> ids, boolean every) { asked[0]++; }
        };
        QuickSources all = new QuickSources(Model.of("g0082").spec, List.of(broken, good));
        QuickCatalog c = all.catalog();
        assertThat(c.ids()).containsExactly("a", "b").inOrder();
        assertThat(c.get("a").group).isEqualTo(MenuSpec.GENERAL);
        all.look(Set.of(), true);
        assertThat(asked[0]).isEqualTo(1);
    }

    /** The card asks for all of this while it is built: one exception there, and there would be no menu. */
    @Test
    public void whatASourceCannotSayIsEmpty() {
        Source broken = new Source("a") {
            @Override public CharSequence title(String id) { throw new IllegalStateException("no answer"); }
            @Override public TileIcon icon(String id) { throw new IllegalStateException("no answer"); }
            @Override public Face now(String id, MenuState st) { throw new IllegalStateException("no answer"); }
            @Override public void press(String id) { throw new IllegalStateException("no answer"); }
            @Override public Runnable held(String id) { throw new IllegalStateException("no answer"); }
            @Override public Runnable panel(String id) { throw new IllegalStateException("no answer"); }
            @Override public CardSliderRow slider(String id) { throw new IllegalStateException("no answer"); }
            @Override public void watch(boolean on) { throw new IllegalStateException("no answer"); }
        };
        QuickSources all = new QuickSources(Model.of("g0082").spec, List.of(broken));
        all.catalog();
        all.watch(true);
        QuickSource s = all.of("a");
        s.press("a");
        assertThat(s.title("a").toString()).isEmpty();
        assertThat(s.now("a", null).usable()).isFalse();
        assertThat(s.leads("a")).isFalse();
        for (Object none : new Object[] {s.icon("a"), s.held("a"), s.panel("a"), s.slider("a")}) assertThat(none).isNull();
    }

    @Test
    public void whoWaitsForTheAnswersHearsOnce() {
        List<Runnable> open = new ArrayList<>();
        Source slow = new Source("a") {
            @Override public void settled(Runnable then) { open.add(then); }
        };
        int[] told = new int[1];
        new QuickSources(Model.of("g0082").spec, List.of(new Source("b"), slow, new Source("c"))).settled(() -> told[0]++);
        assertThat(told[0]).isEqualTo(0);
        open.get(0).run();
        assertThat(told[0]).isEqualTo(1);
    }

    @Test
    public void ofTwoWithOneIdTheFirstHasIt() {
        Source first = new Source("a") {
            @Override public CharSequence title(String id) { return "first"; }
        };
        Source second = new Source("a", "b");
        QuickSources all = new QuickSources(Model.of("g0082").spec, List.of(first, second));
        assertThat(all.of("a")).isNull();
        assertThat(all.catalog().ids()).containsExactly("a", "b").inOrder();
        assertThat(all.of("a").title("a").toString()).isEqualTo("first");
        assertThat(all.of("b").title("b").toString()).isEqualTo("b");
    }
}
