// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.failing;
import static org.lumen.dsuinstall.Installs.hb;
import static org.lumen.dsuinstall.Installs.knowTheStep;
import static org.lumen.dsuinstall.Installs.plan;
import static org.lumen.dsuinstall.Installs.run;
import static org.lumen.dsuinstall.Installs.untouched;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * The first boot stage in the boot areas of the eMMC. It is copied as the stock does it, and only where every rule holds. The step of the
 * stock that writes it is a file of XGIMI, so the tests say of a stand-in that its code was read ({@link Installs#knowTheStep}).
 */
@ExtendWith(FreshFolder.class)
final class FirstStageTest {
    /**
     * slot b's area holds another first stage (as after XGIMI's update) and the post-install step is not one whose code was read: refused at the
     * check with that reason, nothing written, no force_ro touched
     */
    @Test
    void anUnknownPostInstallStepIsRefused() throws Exception {
        Scenario s = hb();
        byte[] older = s.random(s.firstStage.length);
        older[0] = 2;
        s.put(s.d.byName("rom_emmc_boot_b"), Scenario.area(older));
        Plan p = plan(s);
        assertWithMessage(failing(p)).that(!p.ok() && failing(p).contains("post-install step /vendor/bin/postinst_mtk") && failing(p).contains("not one whose code was read")).isTrue();
        assertWithMessage("written: " + s.d.events).that(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("sys "))).isTrue();
    }

    /** the check refuses, with nothing written, whatever is not as the stock leaves it */
    @Test
    void aBootAreaThatIsNotAsExpectedIsRefused() throws Exception {
        for (String[] c : new String[][] {
                {"ext_csd 0x10", "EXT_CSD[179] of mmcblk0 is 0x10 (boot area 2)"},
                {"ext_csd 0x38", "EXT_CSD[179] of mmcblk0 is 0x38 (boot area 7)"},
                {"no ext_csd", "the eMMC boot areas cannot be read"},
                {"link", "rom_emmc_boot_b points at mmcblk0boot0, not mmcblk0boot1"},
                {"running area", "rom_emmc_boot_a differs from /vendor/bin/rom_emmc_boot.bin at 0x10"},
                {"package", "is a multi-chip package"},
                {"short file", "the projector's own ranges of the model do not fit"}}) {
            Scenario s = hb();
            byte[] older = s.random(s.firstStage.length);
            older[0] = 2;
            s.put(s.d.byName("rom_emmc_boot_b"), Scenario.area(older));
            if (c[0].equals("ext_csd 0x10")) s.extCsd(0x10);
            if (c[0].equals("ext_csd 0x38")) s.extCsd(0x38);
            if (c[0].equals("no ext_csd")) Files.delete(s.d.f("/sys/kernel/debug/mmc0/mmc0:0001/ext_csd").toPath());
            if (c[0].equals("link")) s.d.links.put("/dev/block/by-name/rom_emmc_boot_b", "/dev/block/mmcblk0boot0");
            if (c[0].equals("running area")) {
                byte[] a = Scenario.area(s.firstStage);
                a[0x10] ^= 1;
                s.put(s.d.byName("rom_emmc_boot_a"), a);
            }
            if (c[0].equals("package") || c[0].equals("short file")) {
                byte[] f = c[0].equals("package") ? s.firstStage.clone() : Arrays.copyOf(s.firstStage, 0x40000);
                if (c[0].equals("package")) System.arraycopy("MOPF".getBytes(StandardCharsets.US_ASCII), 0, f, 0, 4);
                s.sys(Scenario.FIRST_STAGE_FILE, f);
                byte[] a = Scenario.area(s.firstStage);   // the running area holds the new file, the same size as area b
                Arrays.fill(a, 0, s.firstStage.length, (byte) 0);
                System.arraycopy(f, 0, a, 0, f.length);
                s.put(s.d.byName("rom_emmc_boot_a"), a);
            }
            Plan p = plan(s);
            assertWithMessage(failing(p)).that(!p.ok() && failing(p).contains(c[1])).isTrue();
            assertWithMessage("written: " + s.d.events).that(s.d.events.stream().noneMatch(e -> e.startsWith("write-open") || e.startsWith("sys "))).isTrue();
        }
    }

    /**
     * slot b's older first stage replaced by the running vendor's file after mboot and the rest, before the
     * switch, force_ro 0 only around it, read back, area a untouched
     */
    @Test
    void theFirstStageIsWrittenLastAndOnlyIntoTheOtherArea() throws Exception {
        Scenario s = hb();
        knowTheStep();
        String[] set = {"armfw", "boot", "bootdata", "dtbo", "mboot", "optee", "tvconfig", "tvservice", "vbmeta_system", "xgimiconfig"};
        for (String n : set) {
            byte[] b = s.read(n + "_b");
            b[100] ^= 1;
            s.put(s.d.byName(n + "_b"), b);
        }
        byte[] older = s.random(s.firstStage.length);
        older[0] = 2;
        byte[] areaB = Scenario.area(older);
        areaB[areaB.length - 1] = 9;   // past the file: stock never writes there, neither does the copy
        s.put(s.d.byName("rom_emmc_boot_b"), areaB);
        String id = checkOk(s);
        Plan p = plan(s);
        assertWithMessage("the first stage is the last copy: " + p.copy).that(p.copy.get(p.copy.size() - 1)).isEqualTo("rom_emmc_boot");
        Map<String, String> before = s.snapshot();
        assertWithMessage("" + s.d.log).that(run(s, "install", id)).isEqualTo(0);
        Map<String, String> after = s.snapshot();
        byte[] b = s.read("rom_emmc_boot_b");
        assertWithMessage("area b holds the running vendor's file at 0").that(Arrays.equals(Arrays.copyOf(b, s.firstStage.length), s.firstStage)).isTrue();
        assertWithMessage("nothing past the file written").that(b[b.length - 1]).isEqualTo((byte) 9);
        assertWithMessage("area a (the running one) untouched").that(after.get("rom_emmc_boot_a")).isEqualTo(before.get("rom_emmc_boot_a"));
        for (String n : set) assertWithMessage(n + "_b = " + n + "_a").that(after.get(n + "_b")).isEqualTo(before.get(n + "_a"));
        List<String> ev = s.d.events;
        int off = ev.indexOf("sys /sys/block/mmcblk0boot1/force_ro 0"), on = ev.lastIndexOf("sys /sys/block/mmcblk0boot1/force_ro 1");
        int w = ev.indexOf("write-open /dev/block/by-name/rom_emmc_boot_b"), act = ev.indexOf("hal setActive 1");
        int lastSet = -1;
        for (int i = 0; i < ev.size(); i++)
            for (String n : set) if (ev.get(i).equals("write-open /dev/block/by-name/" + n + "_b")) lastSet = i;
        assertWithMessage("order: last set write " + lastSet + ", force_ro 0 " + off
                + ", first stage " + w + ", force_ro 1 " + on + ", switch " + act + ": " + ev).that(lastSet >= 0 && lastSet < off && off < w && w < on && on < act).isTrue();
        assertWithMessage("area a never opened or unlocked").that(ev.stream().filter(e -> e.contains("mmcblk0boot0") || e.contains("rom_emmc_boot_a")).count()).isEqualTo(0L);
        assertWithMessage("force_ro 1 again").that(new String(Files.readAllBytes(s.d.f("/sys/block/mmcblk0boot1/force_ro").toPath()), StandardCharsets.US_ASCII).trim()).isEqualTo("1");
        assertWithMessage("the boot area after the switch in the report").that(String.join("\n", s.d.log).contains("EXT_CSD[179] of mmcblk0 now")).isTrue();
    }

    /** a boot area opens only for the planned copy of the first stage, never the one that starts the projector, never after the switch */
    @Test
    void onlyThePlannedBootAreaOpens() throws Exception {
        Scenario s = hb();
        knowTheStep();
        s.put(s.d.byName("rom_emmc_boot_b"), Scenario.area(s.random(s.firstStage.length)));
        Engine e = new Engine(s.d, null);
        Plan p = e.check();
        assertThat(p.copy).contains("rom_emmc_boot");
        WriteGuard g = new WriteGuard(e.d, p);
        g.allowWritable("mmcblk0boot1");
        assertThat(g.why(s.d.byName("rom_emmc_boot_b"), 0, s.firstStage.length)).isNull();
        for (String node : new String[] {"mmcblk0boot0", "mmcblk0", "mmcblk1boot1", ""}) closed(g, node, "is not the first-stage area of slot b in this plan");
        // the list of what is copied and the plan of the copy have to agree
        p.copy.remove("rom_emmc_boot");
        closed(g, "mmcblk0boot1", "is not the first-stage area of slot b in this plan");
        p.copy.add("rom_emmc_boot");
        g.switched = true;
        closed(g, "mmcblk0boot1", "the switch is done");
        g.switched = false;
        p.fw = null;
        closed(g, "mmcblk0boot1", "no confirmed plan");
    }

    private static void closed(WriteGuard g, String node, String why) {
        try {
            g.allowWritable(node);
        } catch (Engine.Failure f) {
            assertThat(f.step + ": " + f.getMessage()).isEqualTo("guard: refused to make " + node + " writable: " + (why.startsWith("is ") ? node + " " : "") + why);
            return;
        }
        throw new AssertionError(node + " was opened");
    }

    /** the dry run and the check never open a boot area, and nobody opens a file outside of the vendor */
    @Test
    void readingOpensNoBootArea() throws Exception {
        Scenario s = hb();
        Engine e = new Engine(s.d, null);
        WriteGuard g = new WriteGuard(e.d, e.check());
        for (Writer w : new Writer[] {null, new Writer(e.d, e.l, false, g)})
            for (boolean ro : new boolean[] {false, true})
                assertThat(assertThrows(IOException.class, () -> new XgimiCopy(e.d, e.l).bootAreas(w).setReadOnly("mmcblk0boot1", ro))).hasMessageThat().contains("read only");
        assertThat(assertThrows(IOException.class, () -> new XgimiCopy(e.d, e.l).bootAreas(new Writer(e.d, e.l, true, g)).setReadOnly("mmcblk0boot0", false))).hasMessageThat().contains("refused to make mmcblk0boot0 writable");
        assertThat(assertThrows(IOException.class, () -> new XgimiCopy(e.d, e.l).bootAreas(null).vendorFile("/system/bin/sh"))).hasMessageThat().contains("is no file of the vendor");
        untouched(s);
    }
}
