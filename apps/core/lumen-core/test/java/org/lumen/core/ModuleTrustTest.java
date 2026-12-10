// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.Signers;

/**
 * Which installed packages Lumen Core takes as Store modules (ModuleTrust): every package signed by the Lumen module
 * key, plus the modules the image itself carries (a preinstalled org.lumen.module.* package signed by this image's
 * platform key, e.g. Dynamic laser on the MT9681 models), never another signer and never a platform-signed package
 * outside the image or outside the module namespace.
 */
class ModuleTrustTest {
    private static final String MODULE = "aa".repeat(32);
    private static final String IMAGE = "bb".repeat(32);
    private static final String OTHER = "cc".repeat(32);
    private static final Set<String> MODULES = Signers.set(Collections.singletonList(MODULE));
    private static final Set<String> IMAGES = Signers.set(Collections.singletonList(IMAGE));

    private static boolean trusted(String pkg, List<String> signers, boolean preinstalled) {
        return ModuleTrust.module(pkg, signers, preinstalled, MODULES, IMAGES);
    }

    @Test
    void moduleKeyIsAModuleWhereverItCameFrom() {
        assertThat(trusted("org.lumen.module.corecheck", List.of(MODULE), false)).isTrue();
        assertThat(trusted("com.example.any", List.of(MODULE), false)).isTrue();
        assertThat(trusted("org.lumen.module.corecheck", List.of(OTHER, MODULE), true)).isTrue();
    }

    @Test
    void theImagesOwnModuleIsAModule() {
        assertThat(trusted("org.lumen.module.dynamiclight", List.of(IMAGE), true)).isTrue();
    }

    @Test
    void platformKeyAloneIsNotEnough() {
        assertThat(trusted("org.lumen.module.dynamiclight", List.of(IMAGE), false)).isFalse();
        assertThat(trusted("org.lumen.files", List.of(IMAGE), true)).isFalse();
        assertThat(trusted("org.lumen.modulex.dynamiclight", List.of(IMAGE), true)).isFalse();
    }

    @Test
    void anotherSignerIsNeverAModule() {
        assertThat(trusted("org.lumen.module.dynamiclight", List.of(OTHER), true)).isFalse();
        assertThat(trusted("org.lumen.module.dynamiclight", Collections.emptyList(), true)).isFalse();
        assertThat(ModuleTrust.module("org.lumen.module.dynamiclight", List.of(IMAGE), true, MODULES,
                Collections.emptySet())).isFalse();
        assertThat(ModuleTrust.module("org.lumen.module.dynamiclight", List.of(MODULE), true, Collections.emptySet(),
                IMAGES)).isFalse();
        assertThat(trusted(null, Arrays.asList(IMAGE), true)).isFalse();
    }
}
