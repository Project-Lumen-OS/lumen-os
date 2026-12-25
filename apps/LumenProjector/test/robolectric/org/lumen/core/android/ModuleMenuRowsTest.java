// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.view.View;

import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.core.ModuleMenuPlan;
import org.lumen.moduleapi.ModuleRows;
import org.lumen.projector.R;
import org.lumen.projector.ui.Page;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The rows of a Store module: one set for each menu that is built, the set before it is let go. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class ModuleMenuRowsTest {
    private Application app;
    private ModuleMenu.Rows rows;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        ModuleRows all = ModuleRows.parse("row\tpicture\ta\ttoggle\tt\nrow\tpicture\tb\ttoggle\tt\n");
        rows = new ModuleMenu.Rows(new ModuleMenuPlan.Entry(app.getPackageName(), 1, all), all.rows());
    }

    private List<View> build() {
        Page p = new Page("");
        rows.addRows(app, p);
        for (View v : p.rows()) v.setVisibility(View.VISIBLE);
        return p.rows();
    }

    /** The module is not installed here, so its rows hide when their page shows: only those of the menu of now. */
    @Test
    public void anOldMenuIsNotTouchedAnyMore() {
        List<View> first = build(), second = build();
        assertThat(first).hasSize(2);
        assertThat(second).hasSize(2);
        rows.onPageShown();
        for (View v : second) assertThat(v.getVisibility()).isEqualTo(View.GONE);
        for (View v : first) assertThat(v.getVisibility()).isEqualTo(View.VISIBLE);
        for (View v : second) v.setVisibility(View.VISIBLE);
        rows.onMenuGone();
        rows.onPageShown();
        for (View v : second) assertThat(v.getVisibility()).isEqualTo(View.VISIBLE);
    }
}
