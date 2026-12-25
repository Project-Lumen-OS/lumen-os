// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.fwcopy;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The first boot stage of each model, by what was read of its stock: which program writes it, where to, and which bytes of it belong to the projector itself. */
final class PostWriteTest {
    private static String row(PostWrite w) {
        StringBuilder s = new StringBuilder(w.name + " " + w.file + " " + w.writer + " " + String.join(",", w.writerSha));
        for (long[] r : w.deviceWritten) s.append(' ').append(Long.toHexString(r[0])).append('-').append(Long.toHexString(r[1]));
        return s.toString();
    }

    @ParameterizedTest
    @CsvSource({"G0130, d57af229c8a351b9f1613a5de5d6fdf64e266e75f56564908c859a74d67ed8ea, 46000-46300 6cc00-6d000",
        "G0082, 303152c9c20eedfbe65a6b5f93c2cc48ac382c0fd0aa75632e4efec6cdc6181c, 66c00-67000 9a400-9a800",
        "G0111, 303152c9c20eedfbe65a6b5f93c2cc48ac382c0fd0aa75632e4efec6cdc6181c, 66c00-67000 9a400-9a800",
        "G0063, 303152c9c20eedfbe65a6b5f93c2cc48ac382c0fd0aa75632e4efec6cdc6181c, 66c00-67000 9a400-9a800",
        "G0155, 288c51e8c784520a41c14c9c650b8d67da8672535541c7c2f1a5cf05ff6a2ced, 66c00-67000 9a400-9a800"})
    void eachModelHasTheWriterThatWasRead(String code, String writer, String own) {
        assertThat(FwModel.of(code).postWrites).hasSize(1);
        PostWrite w = FwModel.of(code).postWrites.get(0);
        assertThat(row(w)).isEqualTo("rom_emmc_boot /vendor/bin/rom_emmc_boot.bin /vendor/bin/postinst_mtk " + writer + " " + own);
        assertThat(w.node("_a") + " " + w.node("_b") + " " + w.enable("_a") + " " + w.enable("_b") + " " + w.disk()).isEqualTo("mmcblk0boot0 mmcblk0boot1 1 2 mmcblk0");
    }

    @Test
    void anotherNameIsNoBootArea() {
        assertThat(new PostWrite("x", "/f", "/w", FwModel.list(""), "sda1", "mmcblk0boot1").enable("_a")).isEqualTo(-1);
    }

    @Test
    void whatTheProjectorHasWrittenItselfIsNoDifference() {
        PostWrite w = Projector.STAGE;
        byte[] file = new byte[0x3000], area = new byte[0x4000];
        for (int own : new int[] {0x1100, 0x11ff, 0x2400, 0x24ff}) area[own] = 1;
        area[0x3000] = 1;                                                          // behind the file
        assertThat(w.differs(file, area)).isNull();
        for (int at : new int[] {0, 0x10ff, 0x1200, 0x23ff, 0x2500, 0x2fff}) {
            byte[] other = area.clone();
            other[at] = 1;
            assertThat(w.differs(file, other)).isEqualTo(at);
        }
        assertThat(w.differs(file, Arrays.copyOf(area, 0x2fff))).isEqualTo(0x2fff);
        assertThat(w.differs(file, Arrays.copyOf(area, 0x3000))).isNull();
    }

    /** The register of the eMMC as the kernel prints it: 512 bytes in hex. */
    @Test
    void theRegisterSaysFromWhichAreaTheProjectorStarts() throws IOException {
        byte[] register = new byte[512];
        register[179] = 0x10;
        register[178] = register[180] = 0x7f;
        String text = FwPlan.hex(register);
        assertThat(BootAreas.parseExtCsd(" " + text.toUpperCase() + "\n")).isEqualTo(0x10);
        for (String bad : new String[] {"", "00", text.substring(2), text + "00", text.replace('1', 'x'), null}) assertThrows(IOException.class, () -> BootAreas.parseExtCsd(bad));
        int[] areas = {0x10, 2, 0x08, 1, 0x48, 1, 0x38, 7, 0, 0};
        for (int i = 0; i < areas.length; i += 2) assertThat(BootAreas.bootEnable(areas[i])).isEqualTo(areas[i + 1]);
    }

    @Test
    void aProjectorWithoutBootAreasAnswersNothing() {
        assertThrows(IOException.class, () -> BootAreas.NONE.node("rom_emmc_boot_a"));
        assertThrows(IOException.class, () -> BootAreas.NONE.partitionConfig("mmcblk0"));
        assertThrows(IOException.class, () -> BootAreas.NONE.readOnly("mmcblk0boot0"));
        assertThrows(IOException.class, () -> BootAreas.NONE.setReadOnly("mmcblk0boot0", false));
        assertThrows(IOException.class, () -> BootAreas.NONE.vendorFile("/vendor/bin/postinst_mtk"));
    }
}
