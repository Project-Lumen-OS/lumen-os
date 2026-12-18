// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.dvinput;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.lumen.core.CoreCalls;
import org.lumen.core.CoreEvents;
import org.lumen.core.EdidDolby;
import org.lumen.core.HdmiAudioCap;
import org.lumen.core.ModuleRowValues;
import org.lumen.core.ModuleSettings;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.moduleapi.ModuleRows;

/**
 * Dolby Vision on this input on Lumen Core: its real rows and places (assets/lumen_module) through Core's rows,
 * settings, events and hdmi_dv (lumen-core ModuleRowValues, ModuleSettings, CoreEvents, HdmiAudioCap) over a fake unit
 * with three HDMI inputs whose files carry the Dolby block and a fourth without it. The user's pick reaches Core for the
 * input on screen and is kept per input, the row follows the input on screen, the module's own row writes are no
 * picks, a pick without an HDMI input with Dolby Vision on screen or a refusal shows a notice and puts the row back,
 * a restart sends the kept list in one bind, Core that lost the list gets it again (not at every poll), and Core's kill
 * switch gives the stock EDID back when the module dies.
 */
public final class DvInputsTest {
    static int failed, passed;
    static final String PKG = "org.lumen.module.dvinput";

    static void ok(String what, boolean c) {
        if (c) passed++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    /** An input EDID like the stock ones: LPCM 2ch, FL/FR, and (dv) the Dolby VSVDB. */
    static byte[] edid(boolean dv) {
        byte[] e = new byte[256];
        int[] head = {0x00, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x00};
        for (int k = 0; k < head.length; k++) e[k] = (byte) head[k];
        e[126] = 1;
        sum(e, 0);
        int[] cta = {0x02, 0x03, 0x00, 0x00, 0x23, 0x09, 0x7F, 0x07, 0x83, 0x01, 0x00, 0x00};
        int[] vsvdb = {0xEB, 0x01, 0x46, 0xD0, 0x00, 0x48, 0x03, 0x76, 0x82, 0x5E, 0x6D, 0x95};
        int n = 0;
        for (int b : cta) e[128 + n++] = (byte) b;
        if (dv) for (int b : vsvdb) e[128 + n++] = (byte) b;
        e[130] = (byte) n;
        sum(e, 128);
        return e;
    }

    static void sum(byte[] e, int block) {
        int s = 0;
        for (int k = 0; k < 127; k++) s += e[block + k] & 0xFF;
        e[block + 127] = (byte) ((256 - (s & 0xFF)) & 0xFF);
    }

    static final class Unit implements HdmiAudioCap.Unit {
        final Map<String, byte[]> stock = new LinkedHashMap<>();
        final List<String> trace = new ArrayList<>();
        Map<String, byte[]> bound;
        int shown;
        boolean bindOk = true;

        Unit() {
            for (int p = 1; p <= 3; p++) {
                stock.put("edid14_" + p + ".bin", edid(true));
                stock.put("edid20_non_hrr_" + p + ".bin", edid(true));
            }
            stock.put("edid21_4.bin", edid(false));
        }

        @Override public boolean earcLinked() { return true; }

        @Override public Map<String, byte[]> stock() { return stock; }

        @Override public boolean bind(Map<String, byte[]> files) {
            trace.add("bind " + new TreeSet<>(files.keySet()));
            if (bindOk) bound = files;
            return bindOk;
        }

        @Override public boolean unbind() {
            trace.add("unbind");
            bound = null;
            return true;
        }

        @Override public int shownPort() { return shown; }

        @Override public boolean reload(int port, String why) {
            trace.add("reload " + port);
            return true;
        }

        @Override public String route() { return "dsp"; }

        /** The inputs whose bound files lack the Dolby block. */
        Set<Integer> dvOff() {
            Set<Integer> s = new TreeSet<>();
            if (bound != null) for (Map.Entry<String, byte[]> f : bound.entrySet()) {
                if (!EdidDolby.hasDv(f.getValue())) s.add(HdmiAudioCap.port(f.getKey()));
            }
            return s;
        }
    }

    public static void main(String[] a) throws Exception {
        ModuleRows rows = ModuleRows.parse(new String(Files.readAllBytes(Paths.get(a[0])), StandardCharsets.UTF_8),
                new String(Files.readAllBytes(Paths.get(a[1])), StandardCharsets.UTF_8));
        ModuleRows.Row row = rows.row(DvInputs.ROW);
        ok("row: a choice dv / hdr10 (never off: the module runs while installed), dv by default, quick menu and keys",
                row != null && row.kind == ModuleRows.Kind.CHOICE && row.tokens().equals(Arrays.asList("dv", "hdr10"))
                        && "dv".equals(row.value(null)) && row.runs() && row.on("dv") && row.on("hdr10")
                        && row.pinnable(ModuleRows.Pin.QUICK) && row.pinnable(ModuleRows.Pin.KEYS)
                        && "picture".equals(row.section) && "dvin_name".equals(row.title) && "dvin_note".equals(row.summary()));
        ok("places: beside the HDMI EDID version row, else the HDMI range", rows.placesError() == null
                && row.beside().equals(Arrays.asList("hdmi.edid", "hdmi.range")));

        Map<String, String> store = new HashMap<>();
        ModuleSettings.Store st = new ModuleSettings.Store() {
            @Override public Map<String, String> all(String pkg) { return new HashMap<>(store); }

            @Override public boolean put(String pkg, String k, String v) { store.put(k, v); return true; }

            @Override public boolean remove(String pkg, String k) { store.remove(k); return true; }
        };
        CoreEvents events = new CoreEvents();
        ModuleRowValues values = new ModuleRowValues(st, p -> PKG.equals(p) ? rows : null,
                (k, v) -> events.post(CoreProtocol.EV_FEATURE, k + "=" + v));
        Unit unit = new Unit();
        HdmiAudioCap cap = new HdmiAudioCap(unit);
        Map<String, CoreCalls.Capability> caps = new HashMap<>();
        caps.put(CoreProtocol.CAP_ROWS, values);
        caps.put(CoreProtocol.CAP_SETTINGS, new ModuleSettings(st));
        caps.put(CoreProtocol.CAP_EVENTS, events);
        caps.put(CoreProtocol.CAP_HDMI_AUDIO, cap);
        caps.put(CoreProtocol.CAP_HDMI_DV, cap.dolby());
        CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
        core.eventSeq(events::seq);
        CoreCalls.Caller me = new CoreCalls.Caller(true, false, "dvinput", 10060, PKG);
        ModuleLink link = new ModuleLink((op, x) -> core.call(me, op, x));
        List<String> notices = new ArrayList<>();
        cap.learn();                                                    // Core's read at its start
        unit.trace.clear();

        // installed, nothing kept: nothing bound, the row stays On
        unit.shown = 2;
        DvInputs rule = new DvInputs(link, notices::add, PKG);
        link.call("info");
        rule.begin();
        drain(link, rule);
        ok("start without a kept choice: nothing bound, the row On", unit.trace.isEmpty() && "dv".equals(values.get(PKG, row)));

        // the user turns Dolby Vision off on input 2 (on screen)
        values.set(PKG, row, "hdr10");
        drain(link, rule);
        ok("off on input 2: its Dolby files bound without the block, input 2 reloaded", unit.dvOff().equals(Set.of(2))
                && unit.trace.equals(List.of("bind [edid14_2.bin, edid20_non_hrr_2.bin]", "reload 2")));
        ok("off on input 2: kept", "2".equals(store.get(DvInputs.KEY)) && rule.off().equals(Set.of(2)));

        // input 1 comes on screen: the row shows its choice (On), the module's own write is no pick
        unit.trace.clear();
        unit.shown = 1;
        drain(link, rule);
        drain(link, rule);
        ok("input 1 on screen: the row On, input 2 still off, nothing bound again", "dv".equals(values.get(PKG, row))
                && unit.dvOff().equals(Set.of(2)) && unit.trace.isEmpty() && rule.off().equals(Set.of(2)));
        values.set(PKG, row, "hdr10");                                  // and off on input 1 too
        drain(link, rule);
        ok("off on input 1 too: one bind of both", unit.dvOff().equals(Set.of(1, 2)) && "1,2".equals(store.get(DvInputs.KEY)));
        unit.shown = 2;
        drain(link, rule);
        ok("back on input 2: the row Off", "hdr10".equals(values.get(PKG, row)));

        // On again on input 2: its stock block back
        unit.trace.clear();
        values.set(PKG, row, "dv");
        drain(link, rule);
        ok("on again on input 2: only input 1 stays off, input 2 reloaded", unit.dvOff().equals(Set.of(1))
                && unit.trace.equals(List.of("bind [edid14_1.bin, edid20_non_hrr_1.bin]", "reload 2"))
                && "1".equals(store.get(DvInputs.KEY)));

        // no HDMI input on screen, or one without Dolby Vision: a notice, the row back, nothing changes
        unit.trace.clear();
        unit.shown = 0;
        drain(link, rule);
        values.set(PKG, row, "hdr10");
        drain(link, rule);
        ok("no input on screen: notice, the row back to On, nothing bound", notices.equals(List.of(DvInputs.NOTICE_NONE))
                && "dv".equals(values.get(PKG, row)) && unit.trace.isEmpty() && rule.off().equals(Set.of(1)));
        unit.shown = 4;
        drain(link, rule);
        values.set(PKG, row, "hdr10");
        drain(link, rule);
        ok("input 4 without Dolby Vision: notice, the row back", notices.size() == 2 && "dv".equals(values.get(PKG, row))
                && unit.trace.isEmpty());

        // Core refuses (the bridge fails): a notice, the kept choice and the row as they were
        unit.shown = 3;
        drain(link, rule);
        unit.bindOk = false;
        values.set(PKG, row, "hdr10");
        drain(link, rule);
        ok("bridge failed: notice, the row back to On, input 3 not kept", notices.get(notices.size() - 1).equals(DvInputs.NOTICE_FAILED)
                && "dv".equals(values.get(PKG, row)) && "1".equals(store.get(DvInputs.KEY)) && rule.off().equals(Set.of(1)));
        unit.bindOk = true;

        // Core lost the list (the bridge failure dropped it): sent again, not at every poll
        unit.trace.clear();
        for (int k = 0; k < DvInputs.RETRY_POLLS - 1; k++) rule.poll();
        int before = unit.trace.size();
        rule.poll();
        ok("lost list sent again once after the pause", before == 0 && unit.dvOff().equals(Set.of(1)));

        // the module dies: Core's kill switch gives the stock EDID back; a new start sends the kept list in one bind
        unit.trace.clear();
        rule.end();
        ok("stop: no call of the module's own", unit.trace.isEmpty());
        core.clientGone(me);
        ok("module died: every input stock again", unit.bound == null && unit.trace.equals(List.of("unbind")));
        store.put(DvInputs.KEY, "3,2,9,x,4");                           // 9 and x are no inputs, 4 has no Dolby block
        unit.trace.clear();
        unit.shown = 3;
        ModuleLink link2 = new ModuleLink((op, x) -> core.call(me, op, x));    // the new process: its own line to Core
        link2.call("info");
        DvInputs again = new DvInputs(link2, notices::add, PKG);
        again.begin();
        drain(link2, again);
        ok("restart: the kept list in one bind, the row of input 3 Off, the list cleaned", unit.dvOff().equals(Set.of(2, 3))
                && unit.trace.get(0).equals("bind [edid14_2.bin, edid14_3.bin, edid20_non_hrr_2.bin, edid20_non_hrr_3.bin]")
                && "hdr10".equals(values.get(PKG, row)) && "2,3".equals(store.get(DvInputs.KEY)));

        // the kept text: only inputs 1..4
        ok("parse", DvInputs.parse("1, 3,5,0,a,,2").equals(Set.of(1, 2, 3)) && DvInputs.parse("").isEmpty());

        System.out.println("DvInputsTest: " + passed + " ok, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    /** As the service does: a poll every POLL_MS, Core's events as they come. */
    static void drain(ModuleLink link, DvInputs rule) {
        rule.poll();
        for (String[] e : link.events()) rule.event(e[0], e[1]);
    }
}
