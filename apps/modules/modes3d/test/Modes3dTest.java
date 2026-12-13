// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.modes3d;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.lumen.core.CoreCalls;
import org.lumen.core.CoreEvents;
import org.lumen.core.ModuleRowValues;
import org.lumen.core.ModuleSettings;
import org.lumen.core.StereoCap;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.moduleapi.ModuleRows;

/**
 * The 3D module on Lumen Core: its real row (assets/lumen_module/rows.tsv) through Core's rows and stereo capabilities
 * (lumen-core ModuleRowValues, StereoCap) over a fake unit that takes 3D only while a video plays, as the vendor does.
 * The row's mode reaches the unit, a new pick switches, a refusal shows the menu's stock text and puts the row back to
 * off, the end of 3D without the user puts the row back to off, stopping gives the mode back, and Core's kill switch
 * turns 3D off when the module dies.
 */
public final class Modes3dTest {
    static int failed, passed;
    static final String PKG = "org.lumen.module.modes3d";

    static void ok(String what, boolean c) {
        if (c) passed++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    static final class Unit implements StereoCap.Unit {
        String mode = "off";
        boolean video = true;
        final List<String> sent = new ArrayList<>();

        @Override public List<String> modes() { return Arrays.asList("sbs", "tb"); }

        @Override public String read() { return mode; }

        @Override public String write(String m) {
            if (!"off".equals(m) && !video) return CoreProtocol.STEREO_NO_VIDEO;
            sent.add(m);
            mode = m;
            return null;
        }

        @Override public long readMs() { return 5_000; }
    }

    public static void main(String[] a) throws Exception {
        ModuleRows rows = ModuleRows.parse(new String(Files.readAllBytes(Paths.get(a[0])), StandardCharsets.UTF_8));
        ModuleRows.Row row = rows.row(Modes3d.ROW);
        ok("row: a choice off / sbs / tb, off by default, it runs, quick menu and keys",
                row != null && row.kind == ModuleRows.Kind.CHOICE && row.tokens().equals(Arrays.asList("off", "sbs", "tb"))
                        && "off".equals(row.value(null)) && row.runs());

        Map<String, String> store = new HashMap<>();
        ModuleSettings.Store st = new ModuleSettings.Store() {
            @Override public Map<String, String> all(String pkg) { return new HashMap<>(store); }

            @Override public boolean put(String pkg, String k, String v) { store.put(k, v); return true; }

            @Override public boolean remove(String pkg, String k) { store.remove(k); return true; }
        };
        CoreEvents events = new CoreEvents();
        ModuleRowValues values = new ModuleRowValues(st, p -> PKG.equals(p) ? rows : null,
                (k, v) -> events.post(CoreProtocol.EV_FEATURE, k + "=" + v));
        List<String> menuReads = new ArrayList<>();
        values.onModuleWrite(menuReads::add);
        Unit unit = new Unit();
        long[] now = {0};
        StereoCap stereo = new StereoCap(unit, null, events, () -> now[0]);
        Map<String, CoreCalls.Capability> caps = new HashMap<>();
        caps.put(CoreProtocol.CAP_ROWS, values);
        caps.put(CoreProtocol.CAP_STEREO, stereo);
        caps.put(CoreProtocol.CAP_EVENTS, events);
        CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
        core.eventSeq(events::seq);
        CoreCalls.Caller me = new CoreCalls.Caller(true, false, "modes3d", 10050, PKG);
        ModuleLink link = new ModuleLink((op, x) -> core.call(me, op, x));
        List<String> notices = new ArrayList<>();
        Modes3d rule = new Modes3d(link, notices::add, PKG);

        // the user picks side by side: Core binds the service, which asks for it
        values.set(PKG, row, "sbs");
        link.call("info");
        rule.begin();
        ok("sbs on screen", "sbs".equals(unit.mode));
        drain(link, rule);
        ok("own event: nothing more sent", unit.sent.equals(List.of("sbs")));

        values.set(PKG, row, "tb");                                    // the user picks top and bottom
        drain(link, rule);
        ok("tb on screen", "tb".equals(unit.mode) && unit.sent.equals(List.of("sbs", "tb")));

        // the video ends: the family turns 3D off and tells Core; the row follows
        unit.mode = "off";
        stereo.changed("off");
        drain(link, rule);
        ok("3D ended: the row back to off", "off".equals(values.get(PKG, row)) && menuReads.equals(List.of(PKG + "/mode_3d")));
        rule.end();
        ok("3D ended: nothing given back twice", unit.sent.equals(List.of("sbs", "tb")));

        // a refusal: the menu's stock text, the row back to off
        unit.video = false;
        values.set(PKG, row, "sbs");
        Modes3d again = new Modes3d(link, notices::add, PKG);
        again.begin();
        ok("no video: the stock text", notices.equals(List.of("lumen_m_3d_no_video")));
        ok("no video: the row back to off, nothing sent", "off".equals(values.get(PKG, row)) && "off".equals(unit.mode));
        ok("reason texts", "lumen_m_3d_hdr".equals(Modes3d.text("hdr")) && "lumen_m_3d_4k".equals(Modes3d.text("uhd"))
                && "lumen_m_3d_game".equals(Modes3d.text("lumen_m_3d_game")) && "lumen_m_3d_no_video".equals(Modes3d.text("vendor")));
        unit.video = true;

        // stopping gives the mode back; a dead module's mode goes off by Core's kill switch
        values.set(PKG, row, "tb");
        Modes3d third = new Modes3d(link, notices::add, PKG);
        third.begin();
        third.end();
        ok("stop: 2D", "off".equals(unit.mode));
        Modes3d fourth = new Modes3d(link, notices::add, PKG);
        fourth.begin();
        ok("tb again", "tb".equals(unit.mode));
        core.clientGone(me);
        ok("module died: 2D", "off".equals(unit.mode));

        System.out.println("Modes3dTest: " + passed + " ok, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    static void drain(ModuleLink link, Modes3d rule) {
        rule.poll();                                                    // as the service does every POLL_MS
        for (String[] e : link.events()) rule.event(e[0], e[1]);
    }
}
