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
 * key, plus the Lumen apps of the module namespace signed by this image's platform key (Dynamic laser that an MT9681
 * image carries, the network API app an older image carries or the Store installed on a bare image), never another
 * signer and never a platform-signed package outside the module namespace.
 */
class ModuleTrustTest {
    private static final String MODULE = "aa".repeat(32);
    private static final String IMAGE = "bb".repeat(32);
    private static final String OTHER = "cc".repeat(32);
    private static final Set<String> MODULES = Signers.set(Collections.singletonList(MODULE));
    private static final Set<String> IMAGES = Signers.set(Collections.singletonList(IMAGE));

    private static boolean trusted(String pkg, List<String> signers) {
        return ModuleTrust.module(pkg, signers, MODULES, IMAGES);
    }

    @Test
    void moduleKeyIsAModuleWhereverItCameFrom() {
        assertThat(trusted("org.lumen.module.corecheck", List.of(MODULE))).isTrue();
        assertThat(trusted("com.example.any", List.of(MODULE))).isTrue();
        assertThat(trusted("org.lumen.module.corecheck", List.of(OTHER, MODULE))).isTrue();
    }

    @Test
    void thePlatformSignedAppOfTheNamespaceIsAModuleInTheImageOrFromTheStore() {
        // the image's own copy and the Store's copy on a bare image are the same signed file: both are modules
        assertThat(trusted("org.lumen.module.dynamiclight", List.of(IMAGE))).isTrue();
        assertThat(trusted("org.lumen.module.netapi", List.of(IMAGE))).isTrue();
    }

    @Test
    void platformKeyCountsOnlyInTheModuleNamespace() {
        assertThat(trusted("org.lumen.files", List.of(IMAGE))).isFalse();
        assertThat(trusted("org.lumen.airplay", List.of(IMAGE))).isFalse();
        assertThat(trusted("org.lumen.modulex.dynamiclight", List.of(IMAGE))).isFalse();
    }

    @Test
    void anotherSignerIsNeverAModule() {
        assertThat(trusted("org.lumen.module.dynamiclight", List.of(OTHER))).isFalse();
        assertThat(trusted("org.lumen.module.dynamiclight", Collections.emptyList())).isFalse();
        assertThat(ModuleTrust.module("org.lumen.module.dynamiclight", List.of(IMAGE), MODULES,
                Collections.emptySet())).isFalse();
        assertThat(ModuleTrust.module("org.lumen.module.dynamiclight", List.of(MODULE), Collections.emptySet(),
                IMAGES)).isFalse();
        assertThat(trusted(null, Arrays.asList(IMAGE))).isFalse();
    }
}
