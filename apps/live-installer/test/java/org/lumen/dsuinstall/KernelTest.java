// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.install;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.z9xAt;
import static org.lumen.dsuinstall.StockSet.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Whether the kernel of the other slot takes the modules of the running vendor: release, compiler, config, symbols and their checksums. */
@ExtendWith(FreshFolder.class)
final class KernelTest {
    @BeforeEach
    void theBuildsOfTheMadeUpImages() { StockBuilds.builds = builds(); }

    @AfterEach
    void theShippedBuilds() { StockBuilds.builds = StockBuilds.TABLE; }

    private static final String STAMPED = BANNER.replace(" HKT 2025", " CST 2025");

    /** the reader gives release, compiler, stamp, config and the symbol table of a 5.15 Image */
    @Test
    void theFactsOfAKernel() throws Exception {
        Scenario s = beside("6.15.19");
        byte[] img = kernelImage(kern(), s);
        Kernel k = Kernel.parse(img);
        assertWithMessage("release").that(k.release).isEqualTo("5.15.167-android14-11-g6af14f615a75-dirty");
        assertWithMessage("compiler").that(k.compiler).isEqualTo("(build-user@build-host) (Android (10087095, +pgo, +bolt, +lto, -mlgo, based on r487747c) clang version 17.0.2, LLD 17.0.2)");
        assertWithMessage("stamp").that(k.stamp).isEqualTo("#1 SMP PREEMPT Wed Aug 20 13:52:29 HKT 2025");
        assertWithMessage("config sha256 of the text").that(k.config).isEqualTo(Bin.hex(Bin.sha256(CONFIG.getBytes(StandardCharsets.US_ASCII))));
        assertWithMessage("symbols").that(k.symbols).isEqualTo(SYMS);
        assertWithMessage("nothing missing").that(k.why).isEqualTo("");
        Kernel.Table t = Kernel.table(img);
        assertWithMessage("table start").that(t.start).isEqualTo(TABLE_AT);
        assertWithMessage("gpl symbols").that(t.gpl).isEqualTo(SYMS - STD_SYMS);
        java.security.MessageDigest md = Bin.sha256();
        for (int j = 0; j < SYMS; j++)
            md.update(String.format(Locale.ROOT, "%s %s  %08x\n", j < STD_SYMS ? "std" : "gpl",
                    j < STD_SYMS ? String.format(Locale.ROOT, "k_%04d", j) : String.format(Locale.ROOT, "a_%04d", j - STD_SYMS),
                    crcOf(j)).getBytes(StandardCharsets.US_ASCII));
        assertWithMessage("abi = sha256 of the lines 'std|gpl name namespace crc' (kabi.py prints the same)").that(k.abi).isEqualTo(Bin.hex(md.digest()));
        assertWithMessage("build number in the stamp").that(Kernel.parse(kernelImage(kern().banner(BANNER.replace(" #1 SMP", " #2 SMP")), s)).stamp).isEqualTo("#2 SMP PREEMPT Wed Aug 20 13:52:29 HKT 2025");
    }

    /** bytes that look like an entry right before or after the table are not part of it */
    @Test
    void bytesBesideTheTableAreNotPartOfIt() throws Exception {
        Scenario s = beside("6.15.19");
        byte[] good = kernelImage(kern(), s);
        String abi = Kernel.parse(good).abi;
        int names = TABLE_AT + 16 * SYMS, crcAt = TABLE_AT + 12 * SYMS;
        byte[] before = good.clone();
        Bin.put32le(before, TABLE_AT - 12 + 4, names - (TABLE_AT - 12 + 4));
        Bin.put32le(before, TABLE_AT - 12 + 8, names + 2 - (TABLE_AT - 12 + 8));
        Kernel.Table t = Kernel.table(before);
        assertWithMessage("start after the stray entry").that(t.start).isEqualTo(TABLE_AT);
        assertWithMessage("count").that(t.count).isEqualTo(SYMS);
        assertWithMessage("same table").that(t.digest).isEqualTo(abi);
        byte[] after = good.clone();
        Bin.put32le(after, crcAt + 4, names - (crcAt + 4));          // the second CRC reads as a name offset
        t = Kernel.table(after);
        assertWithMessage("count with a stray entry after the table").that(t.count).isEqualTo(SYMS);
        assertWithMessage("the changed CRC is in the table").that(t.digest != null && !t.digest.equals(abi)).isTrue();
    }

    /** no table, CRCs apart from the names, three sorted lists, too few symbols: no module interface */
    @Test
    void aTableThatCannotBeTrusted() throws Exception {
        Scenario s = beside("6.15.19");
        Kernel k = Kernel.parse(kernelImage(kern().noTable(), s));
        assertWithMessage("no table: " + k.why).that(k.abi == null && k.why.startsWith("no table of exported symbols")).isTrue();
        k = Kernel.parse(kernelImage(kern().gap(8), s));
        assertWithMessage("gap: " + k.why).that(k.abi == null && k.why.contains("do not sit between the table and the names")).isTrue();
        byte[] three = kernelImage(kern(), s);
        int at = TABLE_AT + 16 * SYMS + 7 * 900;                        // the name of entry 900: a_0400 -> A_0400
        assertWithMessage("fixture name").that((char) three[at]).isEqualTo('a');
        three[at] = 'A';
        k = Kernel.parse(three);
        assertWithMessage("three lists: " + k.why).that(k.abi == null && k.why.contains("not two sorted lists")).isTrue();
        k = Kernel.parse(kernelImage(kern().syms(Kernel.MIN_SYMBOLS - 1).std(400), s));
        assertWithMessage("too few: " + k.why).that(k.abi == null && k.why.startsWith("no table of exported symbols")).isTrue();
        k = Kernel.parse(kernelImage(kern().config(null), s));
        assertWithMessage("no config: " + k.why).that(k.config == null && k.abi != null && k.why.equals("no embedded config")).isTrue();
    }

    /** the projector of a user: the kernel of the factory says CST where the update says HKT, and all else is the same */
    @Test
    void onlyTheNameOfTheTimeZoneMayDiffer() throws Exception {
        Scenario s = beside("6.15.19", null, USER_BANNER_A);
        set(s, "_a", "6.15.58", null, USER_BANNER_B);
        Engine.Plan p = install(s);
        assertThat(p.otherStock).isEqualTo("6.15.19");
        assertThat(slotsetLine(p)).contains("kernel 5.15.167-android14-11-g6af14f615a75-dirty #1 SMP PREEMPT Wed Aug 20 13:52:29 HKT 2025");
        assertThat(slotsetLine(p)).contains("(slot b: " + FACTORY_STAMP + ")");
        assertThat(slotsetLine(p)).contains("the same config, the same " + SYMS + " exported symbols and CRCs");
        assertThat(p.kernels.get("boot_b").banner).isEqualTo(USER_BANNER_A);
        assertThat(p.kernels.get("boot_a").banner).isEqualTo(USER_BANNER_B);
    }

    /** only the zone name may differ: another second, day, year or build number refuses */
    @Test
    void anotherBuildStampIsAnotherKernel() throws Exception {
        assertWithMessage("zone").that(Kernel.zoneless("#1 SMP PREEMPT Wed Aug 20 13:52:29 CST 2025")).isEqualTo(Kernel.zoneless("#1 SMP PREEMPT Wed Aug 20 13:52:29 HKT 2025"));
        refusedSet(kernelBeside(kern().banner(BANNER.replace("13:52:29 HKT", "13:52:30 HKT"))), "it was built as #1 SMP PREEMPT Wed Aug 20 13:52:30 HKT 2025");
        refusedSet(kernelBeside(kern().banner(BANNER.replace("Wed Aug 20 13:52:29 HKT", "Tue Oct 21 06:40:12 CST"))), "it was built as #1 SMP PREEMPT Tue Oct 21");
        refusedSet(kernelBeside(kern().banner(BANNER.replace("HKT 2025", "CST 2026"))), "it was built as");
        refusedSet(kernelBeside(kern().banner(BANNER.replace("#1 SMP", "#2 SMP"))), "it was built as #2 SMP");
        refusedSet(kernelBeside(kern().banner(BANNER.replace("SMP PREEMPT Wed", "SMP Wed"))), "it was built as");
        refusedSet(kernelBeside(kern().banner(BANNER.replace(" HKT 2025", " 2025"))), "it was built as");
    }

    /** the zone name differs and one CRC differs (another module interface): refused, nothing written */
    @Test
    void oneOtherChecksumIsAnotherKernel() throws Exception {
        refusedSet(kernelBeside(kern().banner(STAMPED).bump(777)), "its exported symbols and their CRCs differ");
        refusedSet(kernelBeside(kern().bump(0)), "the vendor's modules would not load");
    }

    /** a symbol less, a symbol moved between the GPL and the plain list: refused */
    @Test
    void anotherSetOfSymbolsIsAnotherKernel() throws Exception {
        refusedSet(kernelBeside(kern().syms(SYMS - 1)), "its exported symbols and their CRCs differ (" + (SYMS - 1) + " symbols");
        refusedSet(kernelBeside(kern().std(STD_SYMS - 1)), "its exported symbols and their CRCs differ");
    }

    /** another config, a config in one kernel only: refused */
    @Test
    void anotherConfigIsAnotherKernel() throws Exception {
        refusedSet(kernelBeside(kern().banner(STAMPED).config(CONFIG + "CONFIG_MODULE_SIG_FORCE=y\n")), "it was built with another config");
        refusedSet(kernelBeside(kern().config(null)), "it has no readable config, the running kernel has one (no embedded config)");
        Scenario s = kernelBeside(kern());
        s.put(s.d.byName("boot_a"), boot(fp("6.15.58"), kern().config(null), s));
        refusedSet(s, "it has a config, the running kernel has none");
    }

    /** another compiler, another release: refused */
    @Test
    void anotherCompilerIsAnotherKernel() throws Exception {
        refusedSet(kernelBeside(kern().banner(BANNER.replace("clang version 17.0.2", "clang version 17.0.3"))), "it was built with (build-user@build-host)");
        refusedSet(kernelBeside(kern().banner(BANNER.replace("build-user@build-host", "user@factory"))), "it was built with (user@factory)");
        refusedSet(kernelBeside(kern().banner(BANNER.replace("-dirty ", " "))), "it is release 5.15.167-android14-11-g6af14f615a75, the running kernel is 5.15.167-android14-11-g6af14f615a75-dirty");
        refusedSet(kernelBeside(kern().banner(USER_BANNER_A)), "it was built with");   // the full compiler line vs the fixture's short one
    }

    /** a module table in one kernel only: refused; in neither: the banner decides, the line says so */
    @Test
    void aTableInOneKernelOnly() throws Exception {
        refusedSet(kernelBeside(kern().noTable()), "its module table cannot be read, the running kernel's can (no table of exported symbols");
        Scenario s = kernelBeside(kern());
        s.put(s.d.byName("boot_a"), boot(fp("6.15.58"), kern().noTable(), s));
        refusedSet(s, "the running kernel's module table cannot be read, its own can");
        Scenario n = kernelBeside(kern().noTable().banner(STAMPED));
        n.put(n.d.byName("boot_a"), boot(fp("6.15.58"), kern().noTable(), n));
        Engine.Plan p = plan(n);
        assertWithMessage("check " + p.checks).that(p.ok()).isTrue();
        assertThat(slotsetLine(p)).contains("the same config, no module table in either kernel (no table of exported symbols");
    }

    /** the report has a KERNEL line per compared boot (release, stamp, config, table, banner) */
    @Test
    void theReportNamesTheKernels() throws Exception {
        Scenario s = kernelBeside(kern().banner(STAMPED).bump(5));
        assertWithMessage("check rc (the set is copied)").that(run(s, "check", null)).isEqualTo(0);
        String rep = new String(Files.readAllBytes(new File(s.d.workDir(), "report.txt").toPath()), StandardCharsets.UTF_8);
        Kernel run = Kernel.parse(kernelImage(kern(), s)), other = Kernel.parse(kernelImage(kern().banner(STAMPED).bump(5), s));
        assertWithMessage("boot_a line " + rep).that(rep.contains(run.reportLine("boot_a") + "\n")).isTrue();
        assertWithMessage("boot_b line").that(rep.contains(other.reportLine("boot_b") + "\n")).isTrue();
        assertThat(other.reportLine("boot_b")).startsWith("KERNEL\tboot_b\trelease=5.15.167-android14-11-g6af14f615a75-dirty stamp=" + FACTORY_STAMP
                + " config=" + run.config + " abi=" + other.abi + " symbols=" + SYMS + "\tbanner=" + STAMPED);
        assertWithMessage("the screen message is no KERNEL line").that(s.d.prop("sys.lumen.dsu.msg").startsWith("KERNEL")).isFalse();
    }

    /** after an official update from a stick (6.15.62 runs in a, slot b keeps the 6.15.58 OTA set): accepted */
    @Test
    void anUpdateFromAStick() throws Exception {
        Scenario s = z9xAt("6.15.62");
        set(s, "_a", "6.15.62", null, BANNER);
        set(s, "_b", "6.15.58", null, BANNER);
        Engine.Plan p = plan(s);
        assertWithMessage("check " + p.checks).that(p.ok()).isTrue();
        assertWithMessage("target").that(p.t).isEqualTo("_b");
        assertWithMessage("slot b's build").that(p.otherStock).isEqualTo("6.15.58");
        assertThat(slotsetLine(p)).contains("holds stock 6.15.58, the running stock is 6.15.62");
    }
}
