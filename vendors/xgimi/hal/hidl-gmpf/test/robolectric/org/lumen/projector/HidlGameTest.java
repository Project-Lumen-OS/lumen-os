// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.Before;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;

/** The speed of a game on the Z9X. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlGameTest extends GameDoorsTrace {
    /** The speed, the type and the state of the game mode, the style, VRR, the keystone reset. */
    private static final Pattern SETTERS = Pattern.compile("(648|207|g2 (56|57|299|301))\\(.*");

    @Before public void process() { ShadowProcess.setPid(4321); }

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        Vendor.second = true;
        startProcess();
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    @Override protected void game(int option) {
        Vendor.otherwise = 1;
        Vendor.keeps("648", "647");
        Vendor.ANSWERS.put("696", 1);
        Vendor.ANSWERS.put("620", 0);
        Vendor.ANSWERS.put("193", 0);
        Vendor.ANSWERS.put("647", option);
        Vendor.STRUCTS.put("g2 55", running(option));
        Vendor.STRUCTS.put("662", new int[] {1920, 1080, 1 << 8, 6_000});
        Vendor.STRUCTS.put("157", new int[10]);
    }

    @Override protected void prop(int[] prop) {
        Vendor.STRUCTS.put("g2 55", prop);
        Vendor.ANSWERS.put("592", 3);
        Vendor.ANSWERS.put("192", 1);
    }

    @Override protected String game(boolean on) { return on ? "g2 57(0)" : "g2 57(1)"; }

    @Override protected List<String> sent(List<String> all) {
        List<String> out = new ArrayList<>(all);
        out.removeIf(c -> !SETTERS.matcher(c).matches());
        return out;
    }

    @Override protected String[] toTopSpeed() { return new String[] {"648(2)", "g2 57(0)", "207(0)"}; }

    @Override protected String[] toBasic() { return new String[] {"648(1)", "g2 57(0)"}; }
}
