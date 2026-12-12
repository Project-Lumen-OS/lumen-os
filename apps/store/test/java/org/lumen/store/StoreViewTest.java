// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** StoreView: the list (installed, then available, hidden ones left out), the line of each and a module's actions. */
public final class StoreViewTest {
    static final String KEY = CatalogTest.KEY;

    static Catalog.Module mod(String id, String level) throws Exception {
        String json = CatalogTest.catalog(CatalogTest.module("", CatalogTest.build(""))
                .replace("\"dynamic-light\"", "\"" + id + "\"").replace("org.lumen.module.dynamiclight", "org.lumen.module." + id)
                .replace("\"optional\"", "\"" + level + "\""));
        return Catalog.parse(json, KEY).modules.get(0);
    }

    static Access.Offer offer(String id, Access.State st, boolean removable) throws Exception {
        Catalog.Module m = mod(id, "optional");
        Catalog.Build b = st == Access.State.INSTALL || st == Access.State.UPDATE ? m.builds.get(0) : null;
        return new Access.Offer(m, st, b, removable, false);
    }

    static final Map<String, StoreView.Op> NONE = Collections.emptyMap();

    @Test
    public void listsInstalledThenAvailable() throws Exception {
        List<Access.Offer> offers = Arrays.asList(offer("aa", Access.State.INSTALL, false), offer("bb", Access.State.INSTALLED, true),
                offer("cc", Access.State.HIDDEN, false), offer("dd", Access.State.UPDATE, true), offer("ee", Access.State.REFUSED, false));
        Map<String, String> names = new HashMap<>();
        names.put("org.lumen.module.bb", "2.0");
        StoreView v = StoreView.of(offers, names, NONE);
        assertThat(v.empty()).isFalse();
        assertThat(v.installed).hasSize(3);
        assertThat(v.available).hasSize(1);
        assertThat(v.installed.get(0).offer.module.id).isEqualTo("bb");
        assertThat(v.installed.get(0).line).isEqualTo(StoreView.Line.INSTALLED);
        assertThat(v.installed.get(0).version).isEqualTo("2.0");
        assertThat(v.installed.get(1).line).isEqualTo(StoreView.Line.UPDATE);
        assertThat(v.installed.get(1).version).isEqualTo("1.0.2");
        assertThat(v.installed.get(2).line).isEqualTo(StoreView.Line.REFUSED);
        assertThat(v.installed.get(2).version).isEqualTo("");
        assertThat(v.available.get(0).line).isEqualTo(StoreView.Line.AVAILABLE);
        assertThat(v.available.get(0).version).isEqualTo("1.0.2");
        assertThat(StoreView.of(Collections.singletonList(offer("cc", Access.State.HIDDEN, false)), names, NONE).empty()).isTrue();
        assertThat(StoreView.of(Collections.singletonList(offer("aa", Access.State.INSTALL, false)), names, NONE).empty()).isFalse();
        assertThat(StoreView.of(Collections.singletonList(offer("bb", Access.State.INSTALLED, true)), names, NONE).empty()).isFalse();
    }

    @Test
    public void runningOperationsReplaceTheLine() throws Exception {
        Map<String, StoreView.Op> ops = new HashMap<>();
        ops.put("org.lumen.module.aa", new StoreView.Op(StoreView.Op.Kind.DOWNLOADING, 140));
        ops.put("org.lumen.module.bb", new StoreView.Op(StoreView.Op.Kind.INSTALLING, 0));
        ops.put("org.lumen.module.dd", new StoreView.Op(StoreView.Op.Kind.REMOVING, 0));
        ops.put("org.lumen.module.ee", new StoreView.Op(StoreView.Op.Kind.FAILED, 0));
        Map<String, String> names = new HashMap<>();
        names.put("org.lumen.module.dd", "0.9");
        StoreView v = StoreView.of(Arrays.asList(offer("aa", Access.State.INSTALL, false), offer("bb", Access.State.UPDATE, true),
                offer("dd", Access.State.INSTALLED, true), offer("ee", Access.State.INSTALL, false)), names, ops);
        StoreView.Item aa = v.available.get(0), ee = v.available.get(1), bb = v.installed.get(0), dd = v.installed.get(1);
        assertThat(aa.line).isEqualTo(StoreView.Line.DOWNLOADING);
        assertThat(aa.percent).isEqualTo(100);
        assertThat(aa.version).isEqualTo("1.0.2");
        assertThat(bb.line).isEqualTo(StoreView.Line.INSTALLING);
        assertThat(dd.line).isEqualTo(StoreView.Line.REMOVING);
        assertThat(dd.version).isEqualTo("0.9");
        assertThat(ee.line).isEqualTo(StoreView.Line.FAILED);
        assertThat(StoreView.actions(aa)).containsExactly(StoreView.Action.BACK);
        assertThat(StoreView.actions(bb)).containsExactly(StoreView.Action.BACK);
        assertThat(StoreView.actions(dd)).containsExactly(StoreView.Action.BACK);
        assertThat(StoreView.actions(ee)).containsExactly(StoreView.Action.INSTALL, StoreView.Action.BACK).inOrder();
        assertThat(new StoreView.Op(StoreView.Op.Kind.DOWNLOADING, -3).percent).isEqualTo(0);
        assertThat(new StoreView.Op(StoreView.Op.Kind.DOWNLOADING, 50).running()).isTrue();
        assertThat(new StoreView.Op(StoreView.Op.Kind.FAILED, 0).running()).isFalse();
    }

    @Test
    public void fillListsEveryModule() throws Exception {
        // Lumen 1.0.10-beta32 put only the first installed row on the page: the X50 Store showed AirPlay alone
        StoreView v = StoreView.of(Arrays.asList(offer("aa", Access.State.INSTALLED, false), offer("bb", Access.State.INSTALLED, false),
                offer("cc", Access.State.UPDATE, true), offer("dd", Access.State.INSTALL, false),
                offer("ee", Access.State.INSTALL, false)), Collections.emptyMap(), NONE);
        java.util.List<String> page = new java.util.ArrayList<>();
        String first = StoreView.fill(v, new StoreView.Page<String>() {
            @Override public void section(boolean installed) { page.add(installed ? "[installed]" : "[available]"); }

            @Override public String item(StoreView.Item i) {
                page.add(i.offer.module.id);
                return i.offer.module.id;
            }
        });
        assertThat(page).containsExactly("[installed]", "aa", "bb", "cc", "[available]", "dd", "ee").inOrder();
        assertThat(first).isEqualTo("aa");
        java.util.List<String> only = new java.util.ArrayList<>();
        StoreView avail = StoreView.of(Arrays.asList(offer("dd", Access.State.INSTALL, false)), Collections.emptyMap(), NONE);
        String f2 = StoreView.fill(avail, new StoreView.Page<String>() {
            @Override public void section(boolean installed) { only.add(installed ? "[installed]" : "[available]"); }

            @Override public String item(StoreView.Item i) {
                only.add(i.offer.module.id);
                return i.offer.module.id;
            }
        });
        assertThat(only).containsExactly("[available]", "dd").inOrder();
        assertThat(f2).isEqualTo("dd");
        StoreView none = StoreView.of(Collections.emptyList(), Collections.emptyMap(), NONE);
        assertThat(StoreView.fill(none, new StoreView.Page<String>() {
            @Override public void section(boolean installed) { throw new AssertionError("no section"); }

            @Override public String item(StoreView.Item i) { throw new AssertionError("no row"); }
        })).isNull();
    }

    @Test
    public void keptLineInsteadOfRemove() throws Exception {
        Catalog.Module app = Catalog.parse(CatalogTest.catalog(CatalogTest.AIRPLAY), CatalogTest.KEY).modules.get(0);
        Access.Offer airplay = Access.decide(app, new Access.Unit("aa1", 150, 1, ""),
                new Access.Installed(true, 19, AccessTest.set(CatalogTest.KEY), true), CatalogTest.KEY);
        StoreView v = StoreView.of(Arrays.asList(airplay), Collections.emptyMap(), NONE);
        assertThat(StoreView.actions(v.installed.get(0))).containsExactly(StoreView.Action.KEPT, StoreView.Action.BACK).inOrder();
        Catalog.Module carried = Catalog.parse(CatalogTest.catalog(AccessTest.CARRIED), CatalogTest.KEY).modules.get(0);
        Access.Offer addOn = Access.decide(carried, new Access.Unit("aa1", 150, 1, ""),
                new Access.Installed(true, 1, AccessTest.set(CatalogTest.KEY), true), CatalogTest.KEY);
        StoreView w = StoreView.of(Arrays.asList(addOn), Collections.emptyMap(), NONE);
        assertThat(StoreView.actions(w.installed.get(0))).containsExactly(StoreView.Action.BACK);
    }

    @Test
    public void actionsOfAModule() throws Exception {
        StoreView v = StoreView.of(Arrays.asList(offer("aa", Access.State.INSTALL, false), offer("bb", Access.State.UPDATE, true),
                offer("cc", Access.State.INSTALLED, true), offer("dd", Access.State.INSTALLED, false),
                offer("ee", Access.State.REFUSED, true), offer("ff", Access.State.UPDATE, false)), Collections.emptyMap(), NONE);
        assertThat(StoreView.actions(v.available.get(0))).containsExactly(StoreView.Action.INSTALL, StoreView.Action.BACK).inOrder();
        assertThat(StoreView.actions(v.installed.get(0)))
                .containsExactly(StoreView.Action.UPDATE, StoreView.Action.REMOVE, StoreView.Action.BACK).inOrder();
        assertThat(StoreView.actions(v.installed.get(1))).containsExactly(StoreView.Action.REMOVE, StoreView.Action.BACK).inOrder();
        assertThat(StoreView.actions(v.installed.get(2))).containsExactly(StoreView.Action.BACK);
        assertThat(StoreView.actions(v.installed.get(3))).containsExactly(StoreView.Action.BACK);    // refused: never removed
        assertThat(StoreView.actions(v.installed.get(4))).containsExactly(StoreView.Action.UPDATE, StoreView.Action.BACK).inOrder();
    }
}
