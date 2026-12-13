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
    public void wireConstantsStay() {
        // a change here breaks every installed module: the Core API level goes up instead
        assertThat(CoreProtocol.AUTHORITY).isEqualTo("org.lumen.core");
        assertThat(CoreProtocol.API).isEqualTo(7);                    // 3: hdmi_audio, 4: module rows, 5: control, 6: stereo, 7: kmod
        assertThat(CoreProtocol.API_MIN).isEqualTo(1);                // a level 1 module (ClipGuard 1.0) still works
        assertThat(CoreProtocol.OP_CAPS).isEqualTo("caps");
        assertThat(CoreProtocol.CAP_SESSION + "." + "open").isEqualTo("session.open");
        assertThat(CoreProtocol.KEY_TOKEN).isEqualTo("token");
        assertThat(CoreProtocol.ACTION_RUN).isEqualTo("org.lumen.module.action.RUN");
        assertThat(CoreProtocol.capabilityOf("light.dim")).isEqualTo(CoreProtocol.CAP_LIGHT);
        assertThat(CoreProtocol.PERMISSION).isEqualTo("org.lumen.permission.CORE");
        assertThat(CoreProtocol.ROWS_ASSET).isEqualTo("lumen_module/rows.tsv");
        // level 6: the 3D modules name these
        assertThat(CoreProtocol.CAP_STEREO + "." + CoreProtocol.STEREO_SET).isEqualTo("stereo.set");
        assertThat(CoreProtocol.STEREO_RECEIVER).isEqualTo("receiver");
        assertThat(CoreProtocol.STEREO_OFF).isEqualTo("off");
        assertThat(CoreProtocol.EV_STEREO).isEqualTo("stereo");
        assertThat(CoreProtocol.KEY_STRUCTURE).isEqualTo("structure");
        assertThat(CoreProtocol.CAP_ROWS + "." + CoreProtocol.ROWS_SET).isEqualTo("rows.set");
        // level 7: a module's kernel modules (the root loader's request names these too)
        assertThat(CoreProtocol.CAP_KMOD + "." + CoreProtocol.KMOD_LOAD).isEqualTo("kmod.load");
        assertThat(CoreProtocol.KMOD_ASSET).isEqualTo("lumen_kmod/kmod.rows");
        assertThat(CoreProtocol.KMOD_NO_PROFILE).isEqualTo("no_profile");
        assertThat(CoreProtocol.KEY_PROFILE).isEqualTo("profile");
    }
}
