// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Before;
import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.GmpfFamily.Get;
import org.lumen.projector.panel.MenuOnScreen;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Power saving, which only the two Z6X have of their line. Tried here on the Z6X Pro Flagship. */
@Config(shadows = FakeServices.class)
public final class AidlEcoTest extends MenuSession {
    private ProjectorFeatures menu;

    public AidlEcoTest() { super(new AidlFamily()); }

    @Before public void z6x() throws Exception {
        MenuOnScreen.install(app, Model.of("g0147").json);
        start("g0147");
        fresh(() -> answer(Get.PICTURE_MODE, 1));
        Vendor.ANSWERS.put("System 100", 0);
        menu = Family.menu().features(app);
    }

    private <T> T answered(Consumer<Consumer<T>> ask) {
        List<T> got = new ArrayList<>();
        ask.accept(got::add);
        settled();
        assertThat(got).hasSize(1);
        return got.get(0);
    }

    private MenuState read() { return this.<MenuState>answered(menu::read); }

    private static List<String> eco() {
        List<String> out = order();
        out.removeIf(c -> !c.startsWith("System 99"));
        return out;
    }

    /** As the stock: each way asks once, and never again. */
    @Test public void powerSavingAsksTheFirstTimeEachWay() {
        assertThat(read().on(FeatureId.LAMP_ECO)).isFalse();
        for (String v : new String[] {"on", "off"}) {
            Result ask = answered(cb -> menu.set(FeatureId.LAMP_ECO, v, cb));
            assertThat(ask.kind).isEqualTo(ResultKind.ASK);
            assertThat(ask.confirm.title).isEqualTo("eco_" + v + "_title");
            assertThat(eco()).isEmpty();
            Result r = answered(cb -> menu.setConfirmed(FeatureId.LAMP_ECO, v, cb));
            assertThat(r.kind).isEqualTo(ResultKind.DONE);
            assertThat(r.after.get(FeatureId.LAMP_ECO)).isEqualTo(v);
            assertThat(eco()).containsExactly("System 99(" + (v.equals("on") ? 1 : 0) + ")");
        }
        assertThat(this.<Result>answered(cb -> menu.set(FeatureId.LAMP_ECO, "on", cb)).kind).isEqualTo(ResultKind.DONE);
        assertThat(this.<Result>answered(cb -> menu.set(FeatureId.LAMP_ECO, "off", cb)).kind).isEqualTo(ResultKind.DONE);
    }

    /** The setter answers nothing, so only what the vendor says afterwards counts. */
    @Test public void aVendorThatKeepsItsOldStateHasNotTakenIt() {
        Vendor.keepsNothing();
        assertThat(this.<Result>answered(cb -> menu.setConfirmed(FeatureId.LAMP_ECO, "on", cb)).kind).isEqualTo(ResultKind.FAILED);
    }

    @Test public void thePerformanceModeIsNotToBeHadWithIt() {
        assertThat(menu.blocked(FeatureId.PICTURE_MODE, "performance", read())).isNull();
        Vendor.ANSWERS.put("System 100", 1);
        assertThat(menu.blocked(FeatureId.PICTURE_MODE, "performance", read()).res).isEqualTo("eco_blocks_performance");
        assertThat(menu.blocked(FeatureId.PICTURE_MODE, "sport", read())).isNull();
    }

    /** The other models of the line have no such row, so theirs is not asked. */
    @Test public void aStockWithoutPowerSavingIsNotAskedForIt() throws Exception {
        MenuOnScreen.install(app, Model.of("g0130").json);
        menu = Family.menu().features(app);
        order();
        assertThat(read().hidden(FeatureId.LAMP_ECO)).isTrue();
        assertThat(order()).doesNotContain("System 100()");
    }
}
