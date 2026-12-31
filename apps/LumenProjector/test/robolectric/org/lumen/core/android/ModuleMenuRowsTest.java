// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.view.View;

import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.core.ModuleMenuPlan;
import org.lumen.moduleapi.ModuleRows;
import org.lumen.projector.R;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.ScreenReturnActivity;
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

    /** Its screen opens above the place that BACK leads to. One that the module does not have opens nothing. */
    @Test
    public void aScreenOpensWithTheWayBackUnderIt() throws Exception {
        ModuleRows all = ModuleRows.parse("row\tpicture\ts\tscreen\tt\t.Main\n");
        rows = new ModuleMenu.Rows(new ModuleMenuPlan.Entry(app.getPackageName(), 1, all), all.rows());
        NavRow row = (NavRow) build().get(0);
        row.activate();
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(new ComponentName(app.getPackageName(), app.getPackageName() + ".Main"));
        row.activate();
        assertThat(shadowOf(app).getNextStartedActivity().getComponent().getClassName()).isEqualTo(ScreenReturnActivity.class.getName());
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
