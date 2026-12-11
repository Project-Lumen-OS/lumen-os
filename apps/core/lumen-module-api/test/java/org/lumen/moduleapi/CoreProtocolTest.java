// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** CoreProtocol: the capability part of an operation name and a module's row provider authority. */
public final class CoreProtocolTest {
    @Test
    public void capabilityOfAnOperation() {
        assertThat(CoreProtocol.capabilityOf("light.set")).isEqualTo("light");
        assertThat(CoreProtocol.capabilityOf("frames.next")).isEqualTo("frames");
        assertThat(CoreProtocol.capabilityOf("info")).isNull();
        assertThat(CoreProtocol.capabilityOf(".set")).isNull();
        assertThat(CoreProtocol.capabilityOf("light.")).isNull();
        assertThat(CoreProtocol.capabilityOf(null)).isNull();
    }

    @Test
    public void authorityOfAModule() {
        assertThat(CoreProtocol.authority("org.lumen.module.dl")).isEqualTo("org.lumen.module.dl.lumen_module");
    }

    @Test
    public void wireConstantsStay() {
        // a change here breaks every installed module: the Core API level goes up instead
        assertThat(CoreProtocol.AUTHORITY).isEqualTo("org.lumen.core");
        assertThat(CoreProtocol.API).isEqualTo(3);                    // 3: hdmi_audio (multichannel PCM add-on)
        assertThat(CoreProtocol.API_MIN).isEqualTo(1);                // a level 1 module (ClipGuard 1.0) still works
        assertThat(CoreProtocol.OP_CAPS).isEqualTo("caps");
        assertThat(CoreProtocol.CAP_SESSION + "." + "open").isEqualTo("session.open");
        assertThat(CoreProtocol.KEY_TOKEN).isEqualTo("token");
        assertThat(CoreProtocol.ACTION_RUN).isEqualTo("org.lumen.module.action.RUN");
        assertThat(CoreProtocol.capabilityOf("light.dim")).isEqualTo(CoreProtocol.CAP_LIGHT);
        assertThat(CoreProtocol.PERMISSION).isEqualTo("org.lumen.permission.CORE");
        assertThat(CoreProtocol.ROWS_ASSET).isEqualTo("lumen_module/rows.tsv");
    }
}
