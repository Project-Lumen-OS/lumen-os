// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.fwcopy;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Which partitions of each model the install copies, which an update of Lumen OS copies, and which nobody ever does. */
final class FwSetTest {
    private static final String MT5877 = "boot,bootdata,dtbo,mboot,optee,owl,satf,tvconfig,tvservice,vbmeta_system";

    /** The whole set that XGIMI's own update writes, MBoot too, and the first stage after everything else. */
    @ParameterizedTest
    @CsvSource(delimiter = ' ', value = {"z9x " + MT5877 + ",xgimiconfig,rom_emmc_boot", "x50 " + MT5877 + ",xgimiconfig,rom_emmc_boot", "rs30 " + MT5877 + ",xgimiconfig,rom_emmc_boot",
        "rs20 " + MT5877 + ",xgimiconfig,rom_emmc_boot", "hb armfw,boot,bootdata,dtbo,mboot,optee,tvconfig,tvservice,vbmeta_system,xgimiconfig,rom_emmc_boot"})
    void theInstallCopiesWhatTheStockUpdateWrites(String family, String copied) {
        FwSet set = FwSet.of(row(family), null);
        assertThat(String.join(",", set.copy())).isEqualTo(copied);
        assertThat(set.compared()).isEqualTo(set.copy());
        assertThat(set.names(Verdict.LEFT_OUT)).containsExactly("product", "system", "system_ext", "vbmeta", "vendor").inOrder();
        assertThat(set.names(Verdict.MISSING)).isEmpty();
        assertThat(set.entries.toString()).contains("system LEFT_OUT (inside super: written by the install table or the update)");
        assertThat(set.entries.toString()).contains("vbmeta LEFT_OUT (the AVB root: the install writes its own copy, an update never)");
    }

    /**
     * update_engine never writes the MBoot of the HB. And the vendor writes into xgimiconfig with every change of the input, which once ended an update with
     * an error: there the updater copies it itself, last.
     */
    @ParameterizedTest
    @CsvSource(delimiter = ' ', value = {"z9x " + MT5877 + ",xgimiconfig ''", "x50 " + MT5877 + " xgimiconfig", "rs30 " + MT5877 + " xgimiconfig", "rs20 " + MT5877 + " xgimiconfig",
        "hb armfw,boot,bootdata,dtbo,optee,tvconfig,tvservice,vbmeta_system xgimiconfig"})
    void anUpdateCopiesLess(String family, String byTheEngine, String last) {
        FwModel m = row(family);
        assertThat(FwSet.updateList(m)).isEqualTo(byTheEngine);
        assertThat(FwSet.lastList(m)).isEqualTo(last);
        for (String name : (byTheEngine + (last.isEmpty() ? "" : "," + last)).split(",")) assertThat(FwSet.of(m, null).copy()).contains(name);
    }

    private static FwModel row(String family) {
        for (FwModel m : FwModel.ALL) if (m.family.equals(family)) return m;
        throw new AssertionError(family);
    }

    /** Word for word as the stock of these models says them (ro.product.ab_ota_partitions and by-name). */
    @Test
    void theRowsAreThoseOfTheStock() {
        for (FwModel m : FwModel.ALL) {
            boolean hb = m == FwModel.HB;
            assertThat(String.join(",", m.stockList)).isEqualTo(hb ? "armfw,boot,bootdata,dtbo,mboot,optee,product,system,system_ext,tvconfig,tvservice,vbmeta,vbmeta_system,vendor,xgimiconfig"
                    : "boot,bootdata,dtbo,mboot,optee,owl,product,satf,system,system_ext,tvconfig,tvservice,vbmeta,vbmeta_system,vendor,xgimiconfig");
            assertThat(String.join(",", m.pairs)).isEqualTo(hb ? "armfw,boot,bootdata,dtbo,mboot,optee,rom_emmc_boot,tvconfig,tvservice,vbmeta,vbmeta_system,xgimiconfig"
                    : "boot,bootdata,dtbo,mboot,optee,owl,rom_emmc_boot,satf,tvconfig,tvservice,vbmeta,vbmeta_system,xgimiconfig");
            assertThat(m.keepEqual).isEmpty();
        }
    }

    @Test
    void eachModelHasTheRowOfItsFamily() {
        String[][] families = {{"z9x", "G0082"}, {"hb", "G0118", "G0130", "G0148"}, {"x50", "G0100", "G0111", "H0061", "H0062", "H0063"},
            {"rs30", "G0114", "G0115", "G0124", "G0125", "G0155", "G0168", "G0169", "G0170", "G0171"},
            {"rs20", "G0063", "G0067", "G0070", "G0077", "G0078", "G0079", "G0086", "G0087", "G0088", "G0089"}};
        for (String[] f : families) for (String code : Arrays.copyOfRange(f, 1, f.length)) assertWithMessage(code).that(FwModel.of(code)).isSameInstanceAs(row(f[0]));
        // Lumen OS Live alone, no install; the Play 6 has one half
        for (String code : new String[] {"G0104", "G0109", "G0110", "G0147", "G0153", "G0058", "G9999", "g0111", "", null}) assertWithMessage(code).that(FwModel.of(code)).isNull();
    }

    // ------------------------------------------------------------------ whatever a row says
    /** Calibration, factory data, the boot record, the data of the user, the root of the signatures, and the eMMC itself. */
    @ParameterizedTest
    @ValueSource(strings = {"vbmeta", "mmcblk0", "mmcblk0boot0", "mmcblk0boot1", "uenv", "recovery", "init_boot", "vendor_boot", "xgimicri", "xgimisps", "xgimidatabase", "persist", "project_id",
        "tvcertificate", "tvcustomer", "factory", "calibration", "frp", "misc", "metadata", "userdata", "cache", "super", "system", "system_ext", "product", "vendor", "odm", "vendor_dlkm",
        "odm_dlkm", "system_dlkm"})
    void someAreNeverCopied(String name) {
        PostWrite post = new PostWrite(name, "/f", "/w", FwModel.list(""), "mmcblk0boot0", "mmcblk0boot1");
        for (String stock : new String[] {name, ""}) {
            FwSet set = FwSet.of(new FwModel("wrong", FwModel.list(stock), FwModel.list(name), FwModel.list(""), "", FwModel.list(""), FwModel.list(""), post), null);
            assertThat(set.compared()).isEmpty();
            for (FwSet.Entry e : set.entries) assertThat(e.verdict).isEqualTo(Verdict.LEFT_OUT);
        }
    }

    /** A raw copy of a boot area would take the memory training of the other half with it. */
    @Test
    void theFirstStageIsNoPartitionOfTheList() {
        FwModel m = new FwModel("wrong", FwModel.list("rom_emmc_boot"), FwModel.list("rom_emmc_boot"), FwModel.list(""), "", FwModel.list(""), FwModel.list(""));
        assertThat(FwSet.of(m, null).compared()).isEmpty();
        m = new FwModel("wrong", FwModel.list("rom_emmc_boot"), FwModel.list("rom_emmc_boot"), FwModel.list(""), "", FwModel.list(""), FwModel.list(""), Projector.STAGE);
        assertThat(FwSet.of(m, null).compared()).isEmpty();                        // in both lists it is a mistake
        assertThat(FwSet.of(Projector.MODEL, null).post("rom_emmc_boot")).isSameInstanceAs(Projector.STAGE);
        assertThat(FwSet.of(Projector.MODEL, null).post("boot")).isNull();
        assertThat(FwSet.postNames(Projector.MODEL)).containsExactly("rom_emmc_boot");
    }

    @Test
    void aPartitionWithOneCopyIsLeftAlone() {
        FwModel m = new FwModel("one", FwModel.list("boot,tvconfig"), FwModel.list("boot"), FwModel.list(""), "", FwModel.list(""), FwModel.list(""), Projector.STAGE);
        assertThat(FwSet.of(m, null).entries.toString()).isEqualTo("[boot COPY (XGIMI's own update copies it), tvconfig LEFT_OUT (one copy for both halves on this model), "
                + "rom_emmc_boot LEFT_OUT (never written)]");
    }

    /** The names of this unit are asked, and not only those of its model. */
    @Test
    void aHalfThatIsNotThereIsSaid() {
        for (String missing : new String[] {"dtbo_a", "dtbo_b", "rom_emmc_boot_a", "rom_emmc_boot_b"}) {
            List<String> names = new ArrayList<>(new Projector(Projector.MODEL, "_a").parts.keySet());
            names.remove(missing);
            FwSet set = FwSet.of(Projector.MODEL, names);
            String name = missing.substring(0, missing.length() - 2);
            assertThat(set.names(Verdict.MISSING)).containsExactly(name);
            assertThat(set.compared()).doesNotContain(name);
        }
    }

    // ------------------------------------------------------------------ the updater
    /** An image that lists too much would write a bootloader, one that lists too little would leave an old one beside a new system. */
    @Test
    void theUpdaterTakesOnlyTheListOfItsModel() {
        assertThat(FwSet.checkUpdateList("G0082", MT5877 + ",xgimiconfig")).isNull();
        assertThat(FwSet.checkUpdateList("G0100", " " + MT5877 + "\n")).isNull();
        assertThat(FwSet.checkUpdateList("G0111", MT5877 + ",xgimiconfig")).isEqualTo("the image lists " + MT5877 + ",xgimiconfig, the XGIMI set of x50 is " + MT5877);
        String hb = FwSet.updateList(FwModel.HB);
        for (String wrong : new String[] {hb + ",xgimiconfig", hb.replace("dtbo,", "dtbo,mboot,"), hb + ",vbmeta", hb.replace("boot,", ""), ""}) assertThat(FwSet.checkUpdateList("G0130", wrong)).isNotNull();
        for (String code : new String[] {"G9999", "G0109", "G0058"}) assertThat(FwSet.checkUpdateList(code, "")).isEqualTo("unknown model " + code);
    }

    @Test
    void theUpdaterKnowsWhatItCopiesLast() {
        for (String code : new String[] {"G0111", "G0130", "G0155", "G0063"}) assertThat(FwSet.checkLastList(code, " xgimiconfig\n")).isNull();
        assertThat(FwSet.checkLastList("G0082", "")).isNull();
        assertThat(FwSet.checkLastList("G0082", null)).isNull();
        assertThat(FwSet.checkLastList("G0111", "")).isEqualTo("the image copies last nothing, the last copy of x50 is xgimiconfig");
        assertThat(FwSet.checkLastList("G0082", "xgimiconfig")).isEqualTo("the image copies last xgimiconfig, the last copy of z9x is nothing");
        assertThat(FwSet.checkLastList("G0111", "xgimiconfig,boot")).isNotNull();
        for (String code : new String[] {"G9999", "G0109"}) assertThat(FwSet.checkLastList(code, "")).isEqualTo("unknown model " + code);
    }
}
