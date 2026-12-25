// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.Test;
import org.lumen.home.Props;
import org.lumen.home.ui.Gfx;

/**
 * The weak-GPU switches (ui/Gfx) read their properties as documented there, and with none set (the Z9X)
 * every switch is off: sky_fps -1 (as the scene needs) and lite false, the 1.0.2 drawing.
 */
public final class GfxTest {
    @Test
    public void whatAModelCanDraw() {
        // on the JVM SystemProperties is a stub: the switches take their defaults, as on a device without them
        assertWithMessage("sky_fps unset: -1 (no cap)").that(Gfx.SKY_FPS).isEqualTo(-1);
        assertWithMessage("lite unset: off").that(Gfx.LITE).isFalse();
        assertWithMessage("sky_scale unset: one draw").that(Gfx.SKY_SCALE).isEqualTo(0f);
        assertWithMessage("sky_yield unset: off").that(Gfx.SKY_YIELD).isFalse();
        assertWithMessage("0.5").that(Props.parseFloat("0.5", 0f)).isEqualTo(0.5f);
        assertWithMessage("trimmed float").that(Props.parseFloat(" 1 ", 0f)).isEqualTo(1f);
        assertWithMessage("empty float: default").that(Props.parseFloat("", 0f)).isEqualTo(0f);
        assertWithMessage("NaN: default").that(Props.parseFloat("NaN", 0f)).isEqualTo(0f);
        assertWithMessage("not a number: default").that(Props.parseFloat("half", 0f)).isEqualTo(0f);
        assertWithMessage("scale 0.5 kept").that(Gfx.scale(0.5f)).isEqualTo(0.5f);
        assertWithMessage("scale 1 kept (parts at full size)").that(Gfx.scale(1f)).isEqualTo(1f);
        assertWithMessage("scale 0: off").that(Gfx.scale(0f)).isEqualTo(0f);
        assertWithMessage("scale above 1: off").that(Gfx.scale(2f)).isEqualTo(0f);
        assertWithMessage("negative scale: off").that(Gfx.scale(-0.5f)).isEqualTo(0f);
        assertWithMessage("empty: default").that(Props.parse("", -1)).isEqualTo(-1);
        assertWithMessage("null: default").that(Props.parse(null, 0)).isEqualTo(0);
        assertWithMessage("0: still sky").that(Props.parse("0", -1)).isEqualTo(0);
        assertWithMessage("trimmed number").that(Props.parse(" 4 ", -1)).isEqualTo(4);
        assertWithMessage("negative kept").that(Props.parse("-1", 0)).isEqualTo(-1);
        assertWithMessage("true: 1").that(Props.parse("true", 0)).isEqualTo(1);
        assertWithMessage("false: 0").that(Props.parse("false", 1)).isEqualTo(0);
        assertWithMessage("not a number: default").that(Props.parse("fast", 7)).isEqualTo(7);
    }
}
