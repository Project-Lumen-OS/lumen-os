// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.ModuleRows;

/** ModuleMenuPlan: each module build registered once, rows of a removed build hide, one module per served feature. */
public final class ModuleMenuPlanTest {
    private static ModuleMenuPlan.Entry e(String pkg, long vc, String rows) throws Exception {
        return new ModuleMenuPlan.Entry(pkg, vc, ModuleRows.parse(rows));
    }

    @Test
    public void registersEachBuildOnce() throws Exception {
        ModuleMenuPlan p = new ModuleMenuPlan();
        ModuleMenuPlan.Entry a = e("org.lumen.module.a", 1, "row picture x toggle lumen_x\n");
        ModuleMenuPlan.Result r1 = p.update(Collections.singletonList(a));
        assertThat(r1.added).containsExactly(a);
        assertThat(p.live("org.lumen.module.a@1")).isTrue();
        ModuleMenuPlan.Result r2 = p.update(Collections.singletonList(e("org.lumen.module.a", 1, "row picture x toggle lumen_x\n")));
        assertThat(r2.added).isEmpty();                        // the same build again: nothing new
        ModuleMenuPlan.Entry a2 = e("org.lumen.module.a", 2, "row picture x toggle lumen_x\n");
        ModuleMenuPlan.Result r3 = p.update(Collections.singletonList(a2));
        assertThat(r3.added).containsExactly(a2);              // an update: its rows come in, the old build hides
        assertThat(p.live("org.lumen.module.a@1")).isFalse();
        assertThat(p.live("org.lumen.module.a@2")).isTrue();
        p.update(Collections.emptyList());                    // removed
        assertThat(p.live("org.lumen.module.a@2")).isFalse();
        assertThat(p.update(Collections.singletonList(a2)).added).isEmpty();   // back again: its rows are still there
        assertThat(p.live("org.lumen.module.a@2")).isTrue();
    }

    @Test
    public void aModuleWithoutRowsRegistersNothing() throws Exception {
        ModuleMenuPlan p = new ModuleMenuPlan();
        ModuleMenuPlan.Result r = p.update(Collections.singletonList(e("org.lumen.module.s", 3, "serves picture.dynamic_light\n")));
        assertThat(r.added).isEmpty();
        assertThat(r.served).containsExactly("picture.dynamic_light", "org.lumen.module.s");
        assertThat(p.live("org.lumen.module.s@3")).isTrue();
    }

    @Test
    public void firstPackageServesAFeature() throws Exception {
        ModuleMenuPlan p = new ModuleMenuPlan();
        List<ModuleMenuPlan.Entry> l = Arrays.asList(e("org.lumen.module.z", 1, "serves picture.x\n"),
                e("org.lumen.module.b", 1, "serves picture.x\nserves picture.y\n"));
        ModuleMenuPlan.Result r = p.update(l);
        assertThat(r.served).containsExactly("picture.x", "org.lumen.module.b", "picture.y", "org.lumen.module.b").inOrder();
        assertThat(r.conflicts).containsExactly("picture.x: org.lumen.module.z ignored, served by org.lumen.module.b");
    }

    @Test
    public void rowsBySectionInFirstRowOrder() throws Exception {
        ModuleMenuPlan.Entry x = e("org.lumen.module.a", 1,
                "row sound a toggle lumen_a\nrow picture b toggle lumen_b\nrow sound c toggle lumen_c\n");
        Map<String, List<ModuleRows.Row>> m = ModuleMenuPlan.bySection(x);
        assertThat(m.keySet()).containsExactly("sound", "picture").inOrder();
        assertThat(m.get("sound")).hasSize(2);
        assertThat(m.get("sound").get(1).id).isEqualTo("c");
        assertThat(x.build).isEqualTo("org.lumen.module.a@1");
    }
}
