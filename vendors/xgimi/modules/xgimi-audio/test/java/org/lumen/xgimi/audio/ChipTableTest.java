// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.audio;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.chipvolume.ChipKey;
import org.lumen.chipvolume.ChipTable;

/**
 * Every chip volume table of XGIMI's models (ChipTable of lumen-chip-volume) against its stock AudioService: the keys of setDspVolumesToHal, the paths of threadInit, the fixed volume
 * devices.
 */
final class ChipTableTest {
    /** The Android 14 stock rows (Z9X G0082, HB G0130, X50 G0111 family): type key device path, one per row. */
    private static final List<String> A14 = Arrays.asList("2 spk_volume -1 0", "3 headphone_volume -1 4",
            "4 headphone_volume -1 4", "8 bluetooth_volume 128 3", "8 bluetooth_volume 256 3", "8 bluetooth_volume 512 3",
            "11 usb_volume -1 6", "22 usb_volume -1 6", "6 xgimi_pcm_volume -1 -1", "10 null -1 2", "29 null -1 2");
    /** The Play 6 Android 11 stock rows: bluetooth_volume without a device id. */
    private static final List<String> A11 = Arrays.asList("2 spk_volume -1 0", "3 headphone_volume -1 4",
            "4 headphone_volume -1 4", "8 bluetooth_volume -1 3", "11 usb_volume -1 6", "22 usb_volume -1 6",
            "6 xgimi_pcm_volume -1 -1", "10 null -1 2", "29 null -1 2");
    /** The same rows on a model with the optical jack (stock audio.ini spdif_jack_type 1): SPDIF is the threadInit path 1. */
    private static final List<String> A14_OPTICAL = optical(A14);
    private static final List<String> OPTICAL_TABLES = Arrays.asList("devices/g0100", "devices/g0111", "devices/h0061", "devices/h0062", "devices/h0063");
    private static final File TREE = new File(System.getProperty("lumen.root"));

    @Test
    void everyTableIsTheStockOne() throws Exception {
        int n = 0;
        for (String top : new String[] {"devices", "vendors/xgimi/lines"}) {
            for (File d : new File(TREE, top).listFiles()) {
                File f = new File(d, "audio/chip_volume.tsv");
                if (!f.isFile()) continue;
                String place = top + "/" + d.getName();
                n++;
                if (place.equals("devices/g0058")) model(place, f, A11, "[13, 31, 19]", true);
                else model(place, f, OPTICAL_TABLES.contains(place) ? A14_OPTICAL : A14, "[31, 19]", false);
            }
        }
        assertWithMessage("tables found").that(n).isGreaterThan(0);
    }

    private static List<String> optical(List<String> rows) {
        List<String> out = new ArrayList<>();
        for (String r : rows) out.add("6 xgimi_pcm_volume -1 -1".equals(r) ? "6 xgimi_pcm_volume -1 1" : r);
        return out;
    }

    private static void model(String code, File table, List<String> want, String fixed, boolean after) throws Exception {
        int spdif = want.contains("6 xgimi_pcm_volume -1 1") ? MediaPath.OPTICAL : MediaPath.NONE;
        ChipTable t = ChipTable.parse(new String(Files.readAllBytes(table.toPath()), StandardCharsets.UTF_8));
        List<String> rows = new ArrayList<>();
        for (ChipKey r : t.rows()) rows.add(r.type + " " + r.key + " " + r.device + " " + r.path);
        assertWithMessage(code + ": the stock setDspVolumesToHal rows").that(rows).isEqualTo(want);
        assertWithMessage(code + ": owned, AVRCP absolute volume off (stock)")
                .that(Arrays.toString(t.owned(false))).isEqualTo("[2, 3, 4, 8, 11, 22, 6]");
        assertWithMessage(code + ": owned, AVRCP absolute volume on: A2DP stays Android's")
                .that(Arrays.toString(t.owned(true))).isEqualTo("[2, 3, 4, 11, 22, 6]");
        assertWithMessage(code + ": fixed volume devices").that(Arrays.toString(t.fixed())).isEqualTo(fixed);
        assertWithMessage(code + ": levels again after switch_end").that(t.levelsAfterEnd()).isEqualTo(after);
        List<String> slots = new ArrayList<>();
        for (List<ChipKey> slot : t.slots()) slots.add(slot.get(0).slot());
        assertWithMessage(code + ": one HAL slot per key and device id")
                .that(slots.toString())
                .isEqualTo(after ? "[spk_volume, headphone_volume, bluetooth_volume, usb_volume, xgimi_pcm_volume]"
                : "[spk_volume, headphone_volume, bluetooth_volume;device=128, bluetooth_volume;device=256, bluetooth_volume;device=512, usb_volume, xgimi_pcm_volume]");
        assertWithMessage(code + ": speaker path stores spk_volume only")
                .that(slotsOf(t.slots(MediaPath.SPEAKER))).isEqualTo("[spk_volume]");
        assertWithMessage(code + ": jack path stores headphone_volume")
                .that(slotsOf(t.slots(MediaPath.WIRED))).isEqualTo("[headphone_volume]");
        assertWithMessage(code + ": USB path stores usb_volume")
                .that(slotsOf(t.slots(MediaPath.USB))).isEqualTo("[usb_volume]");
        assertWithMessage(code + ": ARC stores nothing").that(slotsOf(t.slots(MediaPath.ARC))).isEqualTo("[]");
        assertWithMessage(code + ": SPDIF is the optical path only with the jack").that(t.pathOf(6)).isEqualTo(spdif);
        assertWithMessage(code + ": the optical path stores xgimi_pcm_volume (stock setDspVolumesToHal)")
                .that(slotsOf(t.slots(MediaPath.OPTICAL)))
                .isEqualTo(spdif == MediaPath.OPTICAL ? "[xgimi_pcm_volume]" : "[]");
        assertWithMessage(code + ": unlisted (XGIMI wireless speaker bus) is the speaker path")
                .that(t.pathOf(21)).isEqualTo(MediaPath.SPEAKER);
        assertWithMessage(code + ": {hdmi_arc, spdif} plays on ARC").that(heard(t, 10, 6)).isEqualTo(MediaPath.ARC);
        assertWithMessage(code + ": {speaker, spdif} plays on the speaker")
                .that(heard(t, 2, 6)).isEqualTo(MediaPath.SPEAKER);
        assertWithMessage(code + ": {spdif} alone is the optical path only with the jack")
                .that(heard(t, 6)).isEqualTo(spdif);
        assertWithMessage(code + ": {hdmi_arc, bt} plays on Bluetooth (not heap order)")
                .that(heard(t, 10, 8)).isEqualTo(MediaPath.BT);
        assertWithMessage(code + ": {earc, usb headset} plays on USB").that(heard(t, 29, 22)).isEqualTo(MediaPath.USB);
    }

    private static int heard(ChipTable t, int... types) {
        List<Integer> paths = new ArrayList<>();
        for (int type : types) paths.add(t.pathOf(type));
        return MediaPath.heard(paths);
    }

    private static String slotsOf(List<List<ChipKey>> slots) {
        List<String> out = new ArrayList<>();
        for (List<ChipKey> slot : slots) if (!out.contains(slot.get(0).key)) out.add(slot.get(0).key);
        return out.toString();
    }
}
