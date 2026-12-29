// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.chipvolume;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The levels that the audio HAL of the chip gets (ChipLevels), and the file with the table of a model (ChipTable). */
final class ChipLevelsTest {
    @Test
    void levels() {
        assertWithMessage("index 17 of 100 is level 17 (stock: the index itself)")
                .that(ChipLevels.level(17, 100, false)).isEqualTo(17);
        assertWithMessage("index 0").that(ChipLevels.level(0, 100, false)).isEqualTo(0);
        assertWithMessage("index 100").that(ChipLevels.level(100, 100, false)).isEqualTo(100);
        assertWithMessage("muted is 0").that(ChipLevels.level(60, 100, true)).isEqualTo(0);
        assertWithMessage("15 steps: 7 rounds to 47").that(ChipLevels.level(7, 15, false)).isEqualTo(47);
        assertWithMessage("above the range is clamped").that(ChipLevels.level(130, 100, false)).isEqualTo(100);
        assertWithMessage("below the range is clamped").that(ChipLevels.level(-3, 100, false)).isEqualTo(0);
        assertWithMessage("max 0 never divides by zero").that(ChipLevels.level(5, 0, false)).isEqualTo(100);
        ChipTable t = ChipTable.parse("out 8 bluetooth_volume 128 3\nout 2 spk_volume - 0\nout 11 usb_volume - 6\nout 22 usb_volume - 6");
        ChipKey a2dp = t.rows().get(0), spk = t.rows().get(1);
        assertWithMessage("A2DP without absolute volume follows the index")
                .that(ChipLevels.levelOf(a2dp, 40, 100, false, false)).isEqualTo(40);
        assertWithMessage("A2DP with absolute volume: the chip at full scale")
                .that(ChipLevels.levelOf(a2dp, 40, 100, false, true)).isEqualTo(100);
        assertWithMessage("A2DP with absolute volume at 0: silent")
                .that(ChipLevels.levelOf(a2dp, 0, 100, false, true)).isEqualTo(0);
        assertWithMessage("A2DP muted with absolute volume: silent")
                .that(ChipLevels.levelOf(a2dp, 40, 100, true, true)).isEqualTo(0);
        assertWithMessage("the speaker ignores absolute volume")
                .that(ChipLevels.levelOf(spk, 40, 100, false, true)).isEqualTo(40);
        assertWithMessage("param with a device id").that(a2dp.param(15)).isEqualTo("bluetooth_volume=15;device=128");
        assertWithMessage("param without").that(spk.param(15)).isEqualTo("spk_volume=15");
        ChipLevels l = new ChipLevels();
        assertWithMessage("first level goes").that(l.due(spk, 15, false)).isEqualTo("spk_volume=15");
        l.sent(spk, 15);
        assertWithMessage("unchanged level skipped").that(l.due(spk, 15, false)).isEqualTo(null);
        assertWithMessage("unchanged level forced").that(l.due(spk, 15, true)).isEqualTo("spk_volume=15");
        assertWithMessage("changed level goes").that(l.due(spk, 14, false)).isEqualTo("spk_volume=14");
        assertWithMessage("out of range never").that(l.due(spk, 101, true)).isEqualTo(null);
        assertWithMessage("unknown never").that(l.due(spk, -1, true)).isEqualTo(null);
        assertWithMessage("last level").that(l.last(spk)).isEqualTo(15);
        l.forget();
        assertWithMessage("audio server down: every level again")
                .that(l.due(spk, 15, false)).isEqualTo("spk_volume=15");
        List<ChipKey> usb = t.slots().get(2);
        assertWithMessage("two USB types share one slot").that(usb.size()).isEqualTo(2);
        assertWithMessage("slot level from the connected type")
                .that(ChipLevels.pick(usb, Arrays.asList(2, 22)).type).isEqualTo(22);
        assertWithMessage("slot level from the first type when none is connected")
                .that(ChipLevels.pick(usb, Arrays.asList(2)).type).isEqualTo(11);
        assertWithMessage("slot level with no outputs known").that(ChipLevels.pick(usb, null).type).isEqualTo(11);
    }

    @Test
    void theTableFile() {
        ChipTable t = ChipTable.parse("# c\nout 2 spk_volume - 0   # speaker\npath 0\nfixed 31\nlevels after-end\n\n");
        assertWithMessage("one row").that(t.rows().size()).isEqualTo(1);
        assertWithMessage("after-end").that(t.levelsAfterEnd()).isTrue();
        assertWithMessage("fixed").that(Arrays.toString(t.fixed())).isEqualTo("[31]");
        assertWithMessage("unlisted type takes the table path").that(t.pathOf(21)).isEqualTo(0);
        assertWithMessage("no path directive: unlisted is no path")
                .that(ChipTable.parse("out 2 spk_volume - 0").pathOf(21)).isEqualTo(ChipKey.NO_PATH);
        assertWithMessage("empty table owns nothing")
                .that(ChipTable.empty().owned(false).length == 0 && ChipTable.empty().rows().isEmpty()).isTrue();
        for (String bad : new String[] {"out 2 spk_volume 0", "out 2 spk_volume - 0 1", "outs 2", "fixed", "fixed 31 19", "path 0 2",
                "levels before-end", "levels after-end now", "out x spk - 0", "path"}) {
            boolean threw = false;
            try {
                ChipTable.parse(bad);
            } catch (IllegalArgumentException e) {
                threw = e.getMessage().startsWith("chip table line 1");
            }
            assertWithMessage("bad line refused: " + bad).that(threw).isTrue();
        }
    }
}
