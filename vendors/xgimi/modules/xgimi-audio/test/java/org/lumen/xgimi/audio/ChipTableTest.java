// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.audio;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

/**
 * The stock volume split (ChipTable, ChipLevels), and every chip volume table of the tree against its stock AudioService: the
 * keys of setDspVolumesToHal, the paths of threadInit, the fixed volume devices.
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

    /** An app without the table leaves the volume to Android's mixer and the DSP at once: far too quiet, or silent. */
    @Test
    void everyProjectorAppOfTheVendorShipsATable() throws Exception {
        Map<String, List<String>> apps = new TreeMap<>();
        for (String line : Files.readAllLines(Path.of(System.getProperty("lumen.models"), "recipes.tsv"))) {
            String[] cells = line.split("\t");   // the model, the app, a line of its recipe
            if (cells[1].equals("LumenProjector")) apps.computeIfAbsent(cells[0], m -> new ArrayList<>()).add(cells[2]);
        }
        int n = 0;
        for (Map.Entry<String, List<String>> app : apps.entrySet()) {
            if (app.getValue().stream().noneMatch(l -> l.contains("vendors/xgimi/hal/"))) continue;
            n++;
            assertWithMessage(app.getKey()).that(app.getValue().stream().filter(l -> l.matches("file +\\S+/audio/chip_volume\\.tsv assets/lumen_audio/chip_volume\\.tsv")).count())
                    .isEqualTo(1);
        }
        assertWithMessage("projector apps found").that(n).isGreaterThan(0);
    }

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
                .that(ChipTable.parse("out 2 spk_volume - 0").pathOf(21)).isEqualTo(MediaPath.NONE);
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
