// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan;

import java.nio.file.Path;
import java.util.Arrays;
import org.junit.Test;

/** Each selector has its own test descriptor; missing bodies are failures. */
public final class PlanContracts {
    private void check(String id) {
        var cases = RegistryTestKt.registryCases(Path.of("registry.toml"));
        // A case without a method here would never run.
        long methods = Arrays.stream(getClass().getMethods()).filter(one -> one.isAnnotationPresent(Test.class)).count();
        if (cases.size() != methods) throw new AssertionError(methods + " methods for " + cases.keySet());
        cases.get(id).invoke();
    }

    @Test public void coverage() { check("coverage"); }
    @Test public void order() { check("order"); }
    @Test public void limits() { check("limits"); }
    @Test public void registry_form() { check("registry-form"); }
    @Test public void live() { check("live"); }
    @Test public void architectures() { check("architectures"); }
    @Test public void components() { check("components"); }
    @Test public void beta() { check("beta"); }
    @Test public void store() { check("store"); }
    @Test public void stock_ownership() { check("stock-ownership"); }
    @Test public void brand_component() { check("brand-component"); }
    @Test public void held_model() { check("held-model"); }
    @Test public void operations() { check("operations"); }
    @Test public void brand_boundary() { check("brand-boundary"); }
    @Test public void shared_layout() { check("shared-layout"); }
    @Test public void layout_abi() { check("layout-abi"); }
    @Test public void foreign_stock() { check("foreign-stock"); }
    @Test public void excluded_model_ingress() { check("excluded-model-ingress"); }
    @Test public void outside_wave_layout() { check("outside-wave-layout"); }
    @Test public void jmgo_layout() { check("jmgo-layout"); }
    @Test public void public_image() { check("public-image"); }
}
