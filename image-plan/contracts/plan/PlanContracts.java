// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan;

import java.nio.file.Path;
import org.junit.Test;

/** Each selector has its own test descriptor; missing bodies are failures. */
public final class PlanContracts {
    private void check(String id) {
        var cases = RegistryTestKt.registryCases(Path.of("registry.toml"));
        if (cases.size() != 23) throw new AssertionError("review the plan case manifest");
        cases.get(id).invoke();
    }

    @Test public void coverage() { check("coverage"); }
    @Test public void order() { check("order"); }
    @Test public void limits() { check("limits"); }
    @Test public void inheritance() { check("inheritance"); }
    @Test public void live() { check("live"); }
    @Test public void architectures() { check("architectures"); }
    @Test public void components() { check("components"); }
    @Test public void beta() { check("beta"); }
    @Test public void store() { check("store"); }
    @Test public void stock_ownership() { check("stock-ownership"); }
    @Test public void brand_component() { check("brand-component"); }
    @Test public void hold_app_order() { check("hold-app-order"); }
    @Test public void operations() { check("operations"); }
    @Test public void brand_boundary() { check("brand-boundary"); }
    @Test public void shared_layout() { check("shared-layout"); }
    @Test public void layout_abi() { check("layout-abi"); }
    @Test public void foreign_stock() { check("foreign-stock"); }
    @Test public void held_app_order() { check("held-app-order"); }
    @Test public void excluded_model_ingress() { check("excluded-model-ingress"); }
    @Test public void outside_wave_layout() { check("outside-wave-layout"); }
    @Test public void jmgo_layout() { check("jmgo-layout"); }
    @Test public void public_image() { check("public-image"); }
}
