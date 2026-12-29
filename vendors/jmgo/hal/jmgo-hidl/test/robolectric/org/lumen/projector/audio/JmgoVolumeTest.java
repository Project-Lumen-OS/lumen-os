// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.chipvolume.ChipKey;
import org.lumen.chipvolume.ChipLevels;
import org.lumen.chipvolume.ChipTable;
import org.lumen.projector.Family;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The volume of a JMGO projector: the table of its line against MAudioPolicyManager::checkAndSetMasterVolume of both stocks, and that the app sends it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class JmgoVolumeTest {
    private static List<String> sent(ChipTable t, int index, boolean muted, boolean avrcp) {
        List<String> out = new ArrayList<>();
        for (List<ChipKey> slot : t.slots()) out.add(slot.get(0).param(ChipLevels.levelOf(slot.get(0), index, 100, muted, avrcp)));
        return out;
    }

    @Test public void theChipGetsWhatTheStockSends() throws Exception {
        ChipTable t = ChipTable.parse(new String(Files.readAllBytes(Path.of(System.getProperty("lumen.root"), "vendors/jmgo/lines/n5s/audio/chip_volume.tsv")), StandardCharsets.UTF_8));
        assertThat(sent(t, 16, false, false)).containsExactly("spk_volume=16", "headphone_volume=16", "bluetooth_volume=16;device=128", "bluetooth_volume=16;device=256",
                "bluetooth_volume=16;device=512", "usb_volume=16");
        assertWithMessage("headphones that set their own volume get all of it").that(sent(t, 16, false, true)).containsAtLeast("spk_volume=16", "bluetooth_volume=100;device=128");
        assertThat(sent(t, 16, true, false)).contains("spk_volume=0");
        assertWithMessage("Android stays at full scale on every output that has a key").that(t.owned(false)).asList().containsExactly(2, 3, 4, 8, 11, 22);
    }

    /** Before the first sound that the app itself may play. */
    @Test public void theAppSendsItFromItsStartOn() {
        List<String> names = new ArrayList<>();
        Family.modules().steps(null).forEach(s -> names.add(s.name));
        assertThat(names).containsAtLeast("StockVolume", "BootSound").inOrder();
    }
}
