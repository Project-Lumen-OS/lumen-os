// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.dvinput;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.lumen.core.CoreCalls;
import org.lumen.core.CoreEvents;
import org.lumen.core.DvBlackCap;
import org.lumen.core.DvTarget;
import org.lumen.core.ModuleRowValues;
import org.lumen.core.ModuleSettings;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.moduleapi.ModuleRows;

/**
 * The Dolby Vision black level row on Lumen Core: its real row and place (assets/lumen_module) through Core's rows,
 * settings, events and dv_black (lumen-core ModuleRowValues, CoreEvents, DvBlackCap) over a fake unit whose vendor
 * writes its DV user files and reads them back. Stock by default and asks nothing; the user's pick reaches Core; a
 * refusal (no user files, a Core without dv_black) shows a notice and puts the row back to what is in effect, and the
 * module's own write is no pick; a restart sends the kept pick; Core that lost it gets it again, not at every poll;
 * the module's death gives the stock floor back.
 */
public final class DvBlackRowTest {
    static int failed, passed;
    static final String PKG = "org.lumen.module.dvinput";

    static void ok(String what, boolean c) {
        if (c) passed++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    static byte[] user(String tmin) {
        StringBuilder s = new StringBuilder();
        for (String h : new String[] {"[Global]", "[PictureMode = 0]", "[PictureMode = 1]", "[PictureMode = 2]"}) {
            s.append(h).append("\nTmax = 307.5000\nTmin = ").append(tmin).append("\nTgamma = 2.200\n\n");
        }
        return s.toString().getBytes(StandardCharsets.US_ASCII);
    }

    /** The vendor writes its table into the user files on a rebuild, then its DM reads them; the bridge's layer. */
    static final class Unit implements DvBlackCap.Unit {
        final Map<String, byte[]> real = new TreeMap<>();
        Map<String, byte[]> layer;
        boolean ro;
        double dm = 0.1;
        int calls;

        Unit(boolean files) {
            if (files) real.put("dolby_user_01.txt", user("0.1000"));
        }

        @Override public Map<String, byte[]> stock() { calls++; return new TreeMap<>(real); }

        @Override public int open() {
            calls++;
            if (layer == null) layer = new TreeMap<>(real);
            ro = false;
            return layer.size();
        }

        @Override public boolean rebuild() {
            calls++;
            Map<String, byte[]> v = layer != null ? layer : real;
            if (layer == null || !ro) for (String n : v.keySet()) v.put(n, user("0.1000"));
            for (byte[] f : v.values()) dm = DvTarget.tmins(f)[0];
            return true;
        }

        @Override public Map<String, byte[]> top() { calls++; return layer == null ? new TreeMap<>() : new TreeMap<>(layer); }

        @Override public boolean seal(Map<String, byte[]> files) {
            calls++;
            layer.putAll(files);
            ro = true;
            return true;
        }

        @Override public int layered() { return layer == null ? 0 : layer.size(); }

        @Override public String floor(int code) { return null; }

        @Override public boolean stale() { return false; }

        @Override public void stale(boolean on) {}
    }

    static final class Core {
        final Map<String, String> store = new HashMap<>();
        final CoreEvents events = new CoreEvents();
        final ModuleRowValues values;
        final DvBlackCap cap;
        final ModuleLink link;
        final CoreCalls.Caller me = new CoreCalls.Caller(true, false, "dvinput", 10060, PKG);

        Core(ModuleRows rows, Unit unit, boolean withCap) {
            ModuleSettings.Store st = new ModuleSettings.Store() {
                @Override public Map<String, String> all(String pkg) { return new HashMap<>(store); }

                @Override public boolean put(String pkg, String k, String v) { store.put(k, v); return true; }

                @Override public boolean remove(String pkg, String k) { store.remove(k); return true; }
            };
            values = new ModuleRowValues(st, p -> PKG.equals(p) ? rows : null,
                    (k, v) -> events.post(CoreProtocol.EV_FEATURE, k + "=" + v));
            cap = new DvBlackCap(unit);
            Map<String, CoreCalls.Capability> caps = new HashMap<>();
            caps.put(CoreProtocol.CAP_ROWS, values);
            caps.put(CoreProtocol.CAP_SETTINGS, new ModuleSettings(st));
            caps.put(CoreProtocol.CAP_EVENTS, events);
            if (withCap) caps.put(CoreProtocol.CAP_DV_BLACK, cap);
            CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
            core.eventSeq(events::seq);
            link = new ModuleLink((op, x) -> core.call(me, op, x));
            link.call("info");
        }
    }

    public static void main(String[] a) throws Exception {
        ModuleRows rows = ModuleRows.parse(new String(Files.readAllBytes(Paths.get(a[0])), StandardCharsets.UTF_8),
                new String(Files.readAllBytes(Paths.get(a[1])), StandardCharsets.UTF_8));
        ModuleRows.Row row = rows.row(DvBlackRow.ROW);
        ok("row: a choice stock / corrected, stock by default (beta until the live test), on the Picture page",
                row != null && row.kind == ModuleRows.Kind.CHOICE && row.tokens().equals(Arrays.asList("stock", "corrected"))
                        && "stock".equals(row.value(null)) && "picture".equals(row.section) && "dvb_name".equals(row.title)
                        && "dvb_note".equals(row.summary()));
        ok("places: beside the stock DV screen page, else the HDMI EDID version", rows.placesError() == null
                && row.beside().equals(Arrays.asList("picture.dv_screen", "hdmi.edid", "hdmi.range")));
        ok("the dv_input row is still there", rows.row(DvInputs.ROW) != null);

        // installed, nothing kept: Core is asked nothing, the vendor's own files
        Unit unit = new Unit(true);
        Core c = new Core(rows, unit, true);
        List<String> notices = new ArrayList<>();
        DvBlackRow black = new DvBlackRow(c.link, notices::add, PKG);
        black.begin();
        drain(c, black);
        ok("start, stock: nothing asked", unit.calls == 0 && unit.layer == null && "stock".equals(c.values.get(PKG, row)));

        // the user picks Corrected
        c.values.set(PKG, row, "corrected");
        drain(c, black);
        ok("corrected: the DM aims at 0.005 nit from the sealed layer, the real file untouched", unit.dm == DvTarget.CORRECTED
                && unit.ro && Arrays.equals(unit.real.get("dolby_user_01.txt"), user("0.1000")) && notices.isEmpty()
                && "corrected".equals(black.want()) && "corrected".equals(c.store.get("row." + DvBlackRow.ROW) == null
                ? c.values.get(PKG, row) : c.values.get(PKG, row)));
        int n = unit.calls;
        for (int k = 0; k < 3 * DvBlackRow.RETRY_POLLS; k++) drain(c, black);
        ok("Core holds it: the polls ask nothing again", unit.calls == n);

        // back to Stock
        c.values.set(PKG, row, "stock");
        drain(c, black);
        ok("stock: the DM aims at 0.1 nit again, in the layer", unit.dm == 0.1 && unit.layer != null && notices.isEmpty());

        // Corrected again, then the module dies: Core's kill switch
        c.values.set(PKG, row, "corrected");
        drain(c, black);
        c.cap.clientGone(c.me);
        ok("the module's death: the stock floor back", unit.dm == 0.1 && c.cap.applied().equals(DvBlackCap.STOCK));

        // a restart with Corrected kept: sent at the start; Core's app restarts and loses it: sent again once
        Core c2 = new Core(rows, unit, true);
        c2.values.set(PKG, row, "corrected");
        c2.link.events();
        Core[] cur = {c2};
        DvBlackRow again = new DvBlackRow((op, x) -> cur[0].link.call(op, x), notices::add, PKG);
        again.begin();
        ok("restart: the kept Corrected reaches Core at the start", unit.dm == DvTarget.CORRECTED && "corrected".equals(again.want()));
        cur[0] = new Core(rows, unit, true);                          // Core's app restarted: no holder, the layer stays
        cur[0].values.set(PKG, row, "corrected");
        cur[0].link.events();
        unit.dm = 0.1;                                               // as if the vendor had read stock meanwhile
        int before = unit.calls;
        for (int k = 0; k < DvBlackRow.RETRY_POLLS - 1; k++) again.poll();
        ok("Core lost the pick: nothing before the retry polls", unit.calls == before && unit.dm == 0.1);
        again.poll();
        ok("Core lost the pick: it gets it again", unit.dm == DvTarget.CORRECTED);
        before = unit.calls;
        for (int k = 0; k < 3 * DvBlackRow.RETRY_POLLS; k++) again.poll();
        ok("Core holds it again: the polls ask nothing", unit.calls == before);

        // a unit without user files: a notice, the row back to Stock, the module's own write is no pick
        Unit none = new Unit(false);
        Core c4 = new Core(rows, none, true);
        notices.clear();
        DvBlackRow r4 = new DvBlackRow(c4.link, notices::add, PKG);
        r4.begin();
        c4.values.set(PKG, row, "corrected");
        drain(c4, r4);
        drain(c4, r4);
        ok("no user files: notice dvb_none, the row back to Stock, asked once", notices.equals(List.of(DvBlackRow.NOTICE_NONE))
                && "stock".equals(c4.values.get(PKG, row)) && "stock".equals(r4.want()) && none.calls == 1);

        // a Core without dv_black (API 10): a notice, the row back
        Core c5 = new Core(rows, new Unit(true), false);
        notices.clear();
        DvBlackRow r5 = new DvBlackRow(c5.link, notices::add, PKG);
        r5.begin();
        c5.values.set(PKG, row, "corrected");
        drain(c5, r5);
        drain(c5, r5);
        ok("a Core without dv_black: notice dvb_none, the row back to Stock", notices.equals(List.of(DvBlackRow.NOTICE_NONE))
                && "stock".equals(c5.values.get(PKG, row)));

        System.out.println("DvBlackRowTest: " + passed + " ok, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    /** As the service does: a poll every POLL_MS (DvInputs' poll asks Core each time, so new events are seen), then
     *  Core's events as they come. */
    static void drain(Core c, DvBlackRow rule) {
        c.link.call("info");
        rule.poll();
        for (String[] e : c.link.events()) rule.event(e[0], e[1]);
    }
}
