// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.lumen.core.CoreEvents;
import org.lumen.core.StereoCap;
import org.lumen.moduleapi.CoreProtocol;

/**
 * RuntimeStereo host test: the family's runtime 3D for Lumen Core over a fake vendor that behaves as the live G0130 did
 * (2026-11-19): enable3D(2|3) only with a playing video, the light level raised to 3 by every 3D start (also a refused
 * one) and kept. Checks the vendor calls of each path: the conditions read BEFORE any 3D call, the light level kept and
 * given back, the read-back, the end-of-video watch, and Core's kill switch through StereoCap.
 */
public final class RuntimeStereoTest {
    static int failed, passed;

    static void ok(String what, boolean c) {
        if (c) passed++;
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    /** The vendor as seen live; every call is logged. */
    static final class Fake implements RuntimeStereo.Vendor {
        int format = 1, hdr = 0, height = 1080, level = 6;
        /** the composer's graphics plane layout (vendor/build.prop default 0 = flat) */
        int osd = 0;
        boolean video = true, refuse;
        final List<String> calls = new ArrayList<>();

        @Override public void osdLayout(int layout) { calls.add("osd(" + layout + ")"); osd = layout; }

        long osdWrites() { return calls.stream().filter(c -> c.startsWith("osd(")).count(); }

        @Override public boolean enable3D(int f) {
            calls.add("22(" + f + ")");
            if (f != 1) level = 3;                         // the vendor raises the light for 3D, also when it refuses
            if (f != 1 && (refuse || !video)) return false;
            format = f;
            return true;
        }

        @Override public int format() { calls.add("24"); return format; }

        @Override public boolean videoPlaying() { calls.add("10"); return video; }

        @Override public int hdrType() { calls.add("hdr"); return hdr; }

        @Override public int hdmiHeight() { calls.add("38"); return height; }

        @Override public int lightLevel() { calls.add("7"); return level; }

        @Override public void lightLevel(int l) { calls.add("6(" + l + ")"); level = l; }

        @Override public void sleep(long ms) { }

        boolean called(String c) { return calls.contains(c); }
    }

    public static void main(String[] a) throws Exception {
        Fake f = new Fake();
        RuntimeStereo s = new RuntimeStereo(f);
        ok("modes: side by side and top and bottom only", s.modes().equals(List.of("sbs", "tb")));
        ok("read: 2D", "off".equals(s.read()));

        f.calls.clear();
        ok("sbs taken", s.write("sbs") == null);
        ok("sbs: conditions before the 3D call", f.calls.indexOf("10") < f.calls.indexOf("22(2)")
                && f.calls.indexOf("hdr") < f.calls.indexOf("22(2)") && f.calls.indexOf("38") < f.calls.indexOf("22(2)"));
        ok("sbs: light level kept before the 3D call", f.calls.indexOf("7") < f.calls.indexOf("22(2)"));
        ok("sbs: read back", f.calls.lastIndexOf("24") > f.calls.indexOf("22(2)"));
        ok("sbs: graphics plane laid out side by side once the read-back says 3D",
                f.osd == 1 && f.calls.indexOf("osd(1)") > f.calls.lastIndexOf("24"));
        ok("sbs: reads as sbs", "sbs".equals(s.read()) && s.on());
        ok("vendor raised the light", f.level == 3);
        ok("sbs: the layout is written once, not on every read", f.osdWrites() == 1);

        f.calls.clear();
        ok("tb over sbs taken", s.write("tb") == null && f.format == 3);
        ok("tb over sbs: the light level from before 3D is still the kept one", !f.called("7"));
        ok("tb: graphics plane laid out top and bottom", f.osd == 2 && f.called("osd(2)"));

        f.calls.clear();
        ok("off taken", s.write("off") == null);
        ok("off: 22(1) then the light back", f.called("22(1)") && f.called("6(6)") && f.level == 6 && f.format == 1);
        ok("off: nothing kept", !s.on());
        ok("off: graphics plane flat after the vendor's 2D read-back",
                f.osd == 0 && f.calls.indexOf("osd(0)") > f.calls.indexOf("22(1)"));

        f.calls.clear();
        f.video = false;
        ok("no video: refused", CoreProtocol.STEREO_NO_VIDEO.equals(s.write("sbs")));
        ok("no video: no 3D call, no light read", !f.called("22(2)") && !f.called("7") && f.level == 6);
        f.video = true;

        f.hdr = 1;
        f.calls.clear();
        ok("HDR: refused, no 3D call", CoreProtocol.STEREO_HDR.equals(s.write("tb")) && !f.called("22(3)"));
        f.hdr = 0;
        f.height = 2160;
        f.calls.clear();
        ok("4K input: refused, no 3D call", CoreProtocol.STEREO_UHD.equals(s.write("tb")) && !f.called("22(3)"));
        f.height = 1080;

        ok("frame packing is not a mode here", CoreProtocol.STEREO_NOT_A_MODE.equals(s.write("frame_packing")));

        ok("refusals: the graphics plane never left flat", f.osd == 0 && !f.called("osd(1)") && !f.called("osd(2)"));

        f.refuse = true;
        f.calls.clear();
        ok("vendor refusal: refused", CoreProtocol.STEREO_VENDOR.equals(s.write("sbs")));
        ok("vendor refusal: the raised light back", f.level == 6 && f.called("6(6)") && !s.on());
        ok("vendor refusal: graphics plane stays flat", f.osd == 0 && !f.called("osd(1)"));
        f.refuse = false;

        // the end of the video: the vendor keeps 3D, the watch ends it and tells Core
        List<String> told = new ArrayList<>();
        s.listen(told::add);
        s.write("sbs");
        f.calls.clear();
        s.watch();
        ok("watch while the video plays: nothing sent", !f.called("22(1)") && told.isEmpty());
        f.video = false;
        s.watch();
        ok("watch after the video: 3D off, light back, Core told", f.format == 1 && f.level == 6 && told.equals(List.of("off")));
        ok("watch after the video: graphics plane flat", f.osd == 0);
        f.video = true;

        // the vendor ends 3D by itself (input change, signal): the watch gives the light and the flat plane back
        told.clear();
        s.write("tb");
        ok("tb again: plane top and bottom", f.osd == 2 && s.on());
        f.format = 1;                                     // the vendor went 2D without a call of ours
        f.calls.clear();
        s.watch();
        ok("vendor ended 3D: no 3D call, plane flat, light back, Core told",
                !f.called("22(1)") && f.osd == 0 && f.level == 6 && !s.on() && told.equals(List.of("off")));

        // a fresh projector app (the old one died while the layout was set): the first read puts the plane right
        f.osd = 2;
        RuntimeStereo fresh = new RuntimeStereo(f);
        fresh.sync();
        ok("app start with a stale layout over 2D: plane flat", f.osd == 0);
        f.format = 3;
        f.osd = 0;
        RuntimeStereo fresh3d = new RuntimeStereo(f);
        ok("app start while the vendor shows tb: read says tb and lays the plane out", "tb".equals(fresh3d.read()) && f.osd == 2);
        f.format = 1;
        f.osd = 0;

        // through Lumen Core: a module's mode goes off with the module, the user's own change is never touched
        long[] now = {0};
        CoreEvents ev = new CoreEvents();
        StereoCap cap = new StereoCap(s, null, ev, () -> now[0]);
        Object module = "module";
        Map<String, Object> set = new HashMap<>();
        set.put(CoreProtocol.KEY_VALUE, "tb");
        Map<String, Object> r = cap.call(CoreProtocol.STEREO_SET, set, module);
        ok("Core set tb: held", Boolean.TRUE.equals(r.get(CoreProtocol.KEY_HELD)) && f.format == 3);
        ok("Core set tb: plane top and bottom", f.osd == 2);
        ok("Core: no receiver verb without a bridge", !List.of(cap.verbs()).contains(CoreProtocol.STEREO_RECEIVER));
        cap.clientGone(module);
        ok("kill switch: 2D and the light back", f.format == 1 && f.level == 6);
        ok("kill switch: plane flat", f.osd == 0);
        ok("kill switch: event off", ev.seq() >= 2);

        System.out.println("RuntimeStereoTest: " + passed + " ok, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
