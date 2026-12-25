// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.google.common.truth.Truth.assertWithMessage;

/**
 * SleepCec against two traces of the same room going to sleep with HDMI 2 on screen: the stock X50 on a tester's bus
 * sniffer and Lumen beta14 live. The framework part of the sleep (HdmiCecLocalDeviceTv.disableDevice: ARC
 * termination while ARC is up, then onStandby: {@code <Standby>} with tv_send_standby_on_sleep) is AOSP, the same in
 * the stock services.jar; this test models it and checks the model on the Lumen trace first.
 */
public final class SleepCecTest {

    private static void eq(String what, Object want, Object got) {
        assertWithMessage(what).that(String.valueOf(got)).isEqualTo(String.valueOf(want));
    }

    static final String AS_TV = "0F:82:00:00", ARC_END = "05:C4", ARC_ENDED = "05:C2", STANDBY = "0F:36";

    /** The framework's own frames when the screen goes off (AOSP, stock and Lumen alike). */
    static List<String> framework(boolean arcUp, boolean sendStandby) {
        List<String> out = new ArrayList<>();
        if (arcUp) {
            out.add(ARC_END);
            out.add(ARC_ENDED);                                 // the soundbar does not answer: 2 s timeout
        }
        if (sendStandby) out.add(STANDBY);
        return out;
    }

    /** What Lumen puts on the bus from the sleep request to the framework's standby. */
    static List<String> lumen(boolean cecOn, boolean hdmiShown, boolean arcUp, boolean sendStandby) {
        List<String> out = new ArrayList<>();
        if (!cecOn) return out;
        if (SleepCec.tvTakesSource(cecOn, hdmiShown)) out.add(AS_TV);
        out.addAll(framework(arcUp, sendStandby));
        return out;
    }

    /** The TV's (logical 0) own frames in a sniffer log after the power press. */
    static List<String> sniffer(Path f) throws Exception {
        List<String> out = new ArrayList<>();
        Pattern p = Pattern.compile("\\[received\\] ([0-9A-F:]+) ");
        for (String l : Files.readAllLines(f, StandardCharsets.UTF_8)) {
            Matcher m = p.matcher(l);
            if (!m.find()) continue;
            String hex = m.group(1);
            if (hex.startsWith("0") && !hex.equals("05:83") && !hex.startsWith("04:8F") && !hex.startsWith("05:8F")) {
                out.add(hex);                                   // without the TV's polls and address requests
            }
        }
        return out;
    }

    /** The frames Lumen sent in a dumpsys history ([S] lines), without its answers to the soundbar. */
    static List<String> history(Path f) throws Exception {
        List<String> out = new ArrayList<>();
        for (String l : Files.readAllLines(f, StandardCharsets.UTF_8)) {
            CecLog.Entry e = CecLog.parse(l);
            if (e == null || e.dir != 'S' || e.opcode == 0x00) continue;   // Feature Abort: an answer, not the sleep
            int m = l.indexOf("> ", l.indexOf("message=<"));
            out.add(l.substring(m + 2).split(" ")[0]);
        }
        return out;
    }

    @Test
    void traces() throws Exception {
        Path dir = Paths.get(System.getProperty("fixtures"));
        List<String> stock = sniffer(dir.resolve("cec_stock_x50_sleep.txt"));
        List<String> live = history(dir.resolve("cec_x50_live_sleep.txt"));
        eq("stock trace: Active Source 0.0.0.0, ARC termination, Standby", List.of(AS_TV, ARC_END, ARC_ENDED, STANDBY),
                stock);
        eq("Lumen beta14 trace: no Active Source", List.of(ARC_END, ARC_ENDED, STANDBY), live);
        eq("the framework model gives the Lumen beta14 trace", live, framework(true, true));
    }

    @Test
    void historyTime() throws Exception {
        // each history line's time (capability cec gives it to modules: the HDMI report's last 10 minutes)
        CecLog.Entry r = CecLog.parse("    [R] time=2026-11-26 10:24:07 message=<Report Power Status> 80:90:01");
        java.util.TimeZone utc = java.util.TimeZone.getTimeZone("UTC"), msk = java.util.TimeZone.getTimeZone("GMT+03:00");
        eq("a message line's time", "2026-11-26 10:24:07", r.time);
        eq("its epoch time in UTC", 1795688647000L, r.millis(utc));
        eq("its epoch time in the projector's zone", 1795688647000L - 3 * 3600_000L, r.millis(msk));
        CecLog.Entry h = CecLog.parse("[H] time=2026-11-26 11:49:54 hotplug port=2 connected=false");
        eq("a 5 V line's time", "2026-11-26 11:49:54", h.time);
        eq("a line without a whole time has none", -1L, CecLog.parse("[S] time=2026-11-26 10:2 message=<x> 08:8F").millis(utc));
    }

    @Test
    void lumenSleepsInTheStockOrder() throws Exception {
        List<String> stock = sniffer(Paths.get(System.getProperty("fixtures"), "cec_stock_x50_sleep.txt"));
        // the fix
        eq("HDMI on screen: the stock order", stock, lumen(true, true, true, true));
        eq("HDMI on screen, standby switch off: Active Source still first (stock goes Home on every sleep)",
                List.of(AS_TV, ARC_END, ARC_ENDED), lumen(true, true, true, false));
        eq("HDMI on screen, no soundbar", List.of(AS_TV, STANDBY), lumen(true, true, false, true));
        eq("Home on screen: nothing more", List.of(ARC_END, ARC_ENDED, STANDBY), lumen(true, false, true, true));
        eq("CEC off: nothing", List.of(), lumen(false, true, true, true));
        eq("rule: shown", true, SleepCec.tvTakesSource(true, true));
        eq("rule: not shown", false, SleepCec.tvTakesSource(true, false));
        eq("rule: CEC off", false, SleepCec.tvTakesSource(false, true));
    }
}
