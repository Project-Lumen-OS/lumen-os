// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.ModuleRows;

/**
 * ModuleMenuPlan and ModuleRowValues (2026-12-12: a module adds its own rows, installed = on, uninstall removes
 * rows, places and settings): each build registered once, an update registers the new build's rows, a removed module
 * is reported once (also one removed while the app was not running), the values with their defaults, the run binding
 * (a run row on and Android awake), and a removed module's values dropped.
 */
public final class ModuleMenuPlanTest {
    static ModuleMenuPlan.Entry e(String pkg, long vc, String rows) throws Exception {
        return new ModuleMenuPlan.Entry(pkg, vc, ModuleRows.parse(rows));
    }

    static final String FFTB = "row picture black_frame toggle t\ndefault black_frame on\npin black_frame quick keys\nrun black_frame\n";
    static final String DL = "row picture dynamic_light choice t off=a subtle=b balanced=c\ndefault dynamic_light balanced\nrun dynamic_light\n";
    static final String SCREEN = "row picture clipguard screen t .SettingsActivity\npin clipguard quick\n";

    /** Core's module settings store in memory. */
    static final class Store implements ModuleSettings.Store {
        final Map<String, Map<String, String>> m = new HashMap<>();

        @Override public Map<String, String> all(String pkg) { return new HashMap<>(m.getOrDefault(pkg, Collections.emptyMap())); }

        @Override public boolean put(String pkg, String key, String value) {
            m.computeIfAbsent(pkg, k -> new HashMap<>()).put(key, value);
            return true;
        }

        @Override public boolean remove(String pkg, String key) {
            Map<String, String> s = m.get(pkg);
            return s != null && s.remove(key) != null;
        }
    }

    /** Switched off (Lumen Store, or Android): as if it were not there, and nothing of what the user has set is lost. */
    @Test
    public void aModuleThatIsSwitchedOffHasNoRowAndNoRunAndIsNotRemoved() throws Exception {
        ModuleMenuPlan p = new ModuleMenuPlan(null);
        ModuleMenuPlan.Entry on = e("org.lumen.module.b", 1, FFTB), off = new ModuleMenuPlan.Entry(on.pkg, 1, on.rows, false);
        String key = ModuleRows.Row.key(on.pkg, "black_frame");
        assertThat(p.update(List.of(on)).changed).isTrue();
        assertThat(p.row(key)).isNotNull();
        assertThat(p.update(List.of(on)).changed).isFalse();
        ModuleMenuPlan.Result went = p.update(List.of(off));
        assertThat(went.removed).isEmpty();
        assertThat(went.changed).isTrue();                              // nothing to register, and the menu has to be told all the same
        assertThat(p.live(on.build)).isFalse();
        assertThat(p.row(key)).isNull();
        assertThat(p.entries()).isEmpty();
        assertThat(ModuleMenuPlan.runs(p.entries(), (pkg, row) -> ModuleRows.ON, true)).isEmpty();
        assertThat(p.known()).containsExactly(on.pkg);
        ModuleMenuPlan.Result again = p.update(List.of(on));
        assertThat(again.added).isEmpty();                              // its rows stand in the menu already
        assertThat(again.changed).isTrue();
        assertThat(p.live(on.build)).isTrue();
        p.update(List.of(off));
        assertThat(p.update(List.of()).removed).containsExactly(on.pkg);
    }

    /** One that is off from the start of Core is registered when it is switched on. */
    @Test
    public void aModuleThatWasOffAtTheStartGetsItsRowsWhenItIsOn() throws Exception {
        ModuleMenuPlan p = new ModuleMenuPlan(null);
        ModuleMenuPlan.Entry on = e("org.lumen.module.b", 1, FFTB), off = new ModuleMenuPlan.Entry(on.pkg, 1, on.rows, false);
        assertThat(p.update(List.of(off)).added).isEmpty();
        assertThat(p.update(List.of(on)).added).hasSize(1);
    }

    @Test
    public void addedOnceReplacedByItsNewBuildRemovedOnce() throws Exception {
        ModuleMenuPlan p = new ModuleMenuPlan(null);
        ModuleMenuPlan.Result r = p.update(Arrays.asList(e("org.lumen.module.b", 1, FFTB), e("org.lumen.module.c", 1, SCREEN)));
        assertThat(r.added).hasSize(2);
        assertThat(r.removed).isEmpty();
        assertThat(p.live("org.lumen.module.b@1")).isTrue();
        assertThat(p.update(Arrays.asList(e("org.lumen.module.b", 1, FFTB), e("org.lumen.module.c", 1, SCREEN))).added).isEmpty();
        r = p.update(Arrays.asList(e("org.lumen.module.b", 2, FFTB), e("org.lumen.module.c", 1, SCREEN)));   // replaced
        assertThat(r.added).hasSize(1);
        assertThat(r.added.get(0).build).isEqualTo("org.lumen.module.b@2");
        assertThat(r.removed).isEmpty();                                 // an update keeps values, places and keys
        assertThat(p.live("org.lumen.module.b@1")).isFalse();            // the old build's rows hide
        assertThat(p.live("org.lumen.module.b@2")).isTrue();
        r = p.update(Collections.singletonList(e("org.lumen.module.c", 1, SCREEN)));     // removed
        assertThat(r.removed).containsExactly("org.lumen.module.b");
        assertThat(p.live("org.lumen.module.b@2")).isFalse();
        assertThat(p.row("org.lumen.module.b/black_frame")).isNull();
        assertThat(p.update(Collections.singletonList(e("org.lumen.module.c", 1, SCREEN))).removed).isEmpty();   // once
        assertThat(p.known()).containsExactly("org.lumen.module.c");
    }

    @Test
    public void aModuleRemovedWhileTheAppDidNotRunIsSeenAtTheNextStart() throws Exception {
        ModuleMenuPlan p = new ModuleMenuPlan(Arrays.asList("org.lumen.module.b", "org.lumen.module.c"));
        ModuleMenuPlan.Result r = p.update(Collections.singletonList(e("org.lumen.module.c", 1, SCREEN)));
        assertThat(r.removed).containsExactly("org.lumen.module.b");
    }

    @Test
    public void aModuleWithABadFileIsStillInstalled() throws Exception {
        ModuleMenuPlan p = new ModuleMenuPlan(Collections.singletonList("org.lumen.module.b"));
        ModuleMenuPlan.Result r = p.update(Collections.singletonList(
                new ModuleMenuPlan.Entry("org.lumen.module.b", 3, ModuleRows.none())));
        assertThat(r.removed).isEmpty();                                 // its settings stay
        assertThat(r.added).isEmpty();                                   // no rows to show
    }

    @Test
    public void runBindingFollowsTheRunRowAndTheSleep() throws Exception {
        Store store = new Store();
        ModuleMenuPlan p = new ModuleMenuPlan(null);
        p.update(Arrays.asList(e("org.lumen.module.b", 1, FFTB), e("org.lumen.module.d", 1, DL), e("org.lumen.module.c", 1, SCREEN)));
        ModuleRowValues v = new ModuleRowValues(store, pkg -> p.entry(pkg) == null ? null : p.entry(pkg).rows, (k, x) -> {});
        // installed = on: both run from their defaults; a screen module never runs
        assertThat(ModuleMenuPlan.runs(p.entries(), v::get, true)).containsExactly("org.lumen.module.b", "org.lumen.module.d");
        assertThat(ModuleMenuPlan.runs(p.entries(), v::get, false)).isEmpty();               // asleep: nothing runs
        assertThat(v.set("org.lumen.module.b", p.row("org.lumen.module.b/black_frame"), "off")).isTrue();
        assertThat(v.set("org.lumen.module.d", p.row("org.lumen.module.d/dynamic_light"), "off")).isTrue();
        assertThat(ModuleMenuPlan.runs(p.entries(), v::get, true)).isEmpty();                // the user's off
        assertThat(v.step("org.lumen.module.d", p.row("org.lumen.module.d/dynamic_light"))).isEqualTo("subtle");
        assertThat(ModuleMenuPlan.runs(p.entries(), v::get, true)).containsExactly("org.lumen.module.d");
        p.update(Collections.singletonList(e("org.lumen.module.b", 1, FFTB)));                // d removed
        assertThat(ModuleMenuPlan.runs(p.entries(), v::get, true)).isEmpty();                // b still off
    }

    @Test
    public void valuesWithDefaultsEventsAndForget() throws Exception {
        Store store = new Store();
        ModuleMenuPlan p = new ModuleMenuPlan(null);
        p.update(Collections.singletonList(e("org.lumen.module.d", 1, DL)));
        List<String> events = new java.util.ArrayList<>();
        ModuleRowValues v = new ModuleRowValues(store, pkg -> p.entry(pkg) == null ? null : p.entry(pkg).rows,
                (k, x) -> events.add(k + "=" + x));
        ModuleRows.Row dl = p.row("org.lumen.module.d/dynamic_light");
        assertThat(v.get("org.lumen.module.d", dl)).isEqualTo("balanced");
        assertThat(v.set("org.lumen.module.d", dl, "nope")).isFalse();             // not an option: refused, nothing stored
        assertThat(store.all("org.lumen.module.d")).isEmpty();
        assertThat(v.set("org.lumen.module.d", dl, "subtle")).isTrue();
        assertThat(store.all("org.lumen.module.d")).containsExactly("row.dynamic_light", "subtle");
        assertThat(events).containsExactly("org.lumen.module.d/dynamic_light=subtle");
        store.put("org.lumen.module.d", "own", "x");                                 // the module's own settings
        v.forget("org.lumen.module.d");                                              // uninstalled: everything goes
        assertThat(store.all("org.lumen.module.d")).isEmpty();
        assertThat(v.get("org.lumen.module.d", dl)).isEqualTo("balanced");           // a new install starts on again
    }

    /**
     * Rows go to the menu in groups by place (section and the stock rows they stand beside, ModuleRows places): rows
     * that share a place stay together in the module's order, a row beside other stock rows is a group of its own,
     * rows without places stay grouped by section as before.
     */
    @Test
    public void rowsGroupedByPlace() throws Exception {
        String rows = "row picture a toggle t\nrow picture b toggle t\nrow picture c toggle t\nrow sound d toggle t\nrow picture e toggle t\n";
        String places = "beside a picture.dynamic_black\nbeside b picture.hdr\nbeside c picture.dynamic_black\n";
        ModuleMenuPlan.Entry m = new ModuleMenuPlan.Entry("org.lumen.module.x", 1, ModuleRows.parse(rows, places));
        Map<ModuleMenuPlan.Place, List<ModuleRows.Row>> g = ModuleMenuPlan.byPlace(m);
        assertThat(g.keySet().stream().map(p -> p.section() + " " + p.beside()).toList()).containsExactly(
                "picture [picture.dynamic_black]", "picture [picture.hdr]", "sound []", "picture []").inOrder();
        List<String> ids = new java.util.ArrayList<>();
        for (ModuleRows.Row r : g.values().iterator().next()) ids.add(r.id);
        assertThat(ids).containsExactly("a", "c").inOrder();
        ModuleMenuPlan.Place picture = null;
        for (ModuleMenuPlan.Place p : g.keySet()) if (p.beside().isEmpty() && p.section().equals("picture")) picture = p;
        assertThat(g.get(picture)).hasSize(1);
        assertThat(g.get(picture).get(0).id).isEqualTo("e");
        Map<ModuleMenuPlan.Place, List<ModuleRows.Row>> plain = ModuleMenuPlan.byPlace(e("org.lumen.module.y", 1, rows));
        assertThat(plain).hasSize(2);                                    // no places: one group per section
        assertThat(plain.values().iterator().next()).hasSize(4);
    }

    /** Android lists the packages in any order; the menu, and what the app keeps, have one of their own. */
    @Test
    public void modulesStandInTheOrderOfTheirPackages() throws Exception {
        ModuleMenuPlan p = new ModuleMenuPlan(null);
        ModuleMenuPlan.Result r = p.update(Arrays.asList(e("org.lumen.module.c", 1, SCREEN), e("org.lumen.module.a", 1, DL), e("org.lumen.module.b", 1, FFTB)));
        List<String> added = new java.util.ArrayList<>(), all = new java.util.ArrayList<>();
        for (ModuleMenuPlan.Entry m : r.added) added.add(m.pkg);
        for (ModuleMenuPlan.Entry m : p.entries()) all.add(m.pkg);
        assertThat(added).containsExactly("org.lumen.module.a", "org.lumen.module.b", "org.lumen.module.c").inOrder();
        assertThat(all).containsExactly("org.lumen.module.a", "org.lumen.module.b", "org.lumen.module.c").inOrder();
    }
}
