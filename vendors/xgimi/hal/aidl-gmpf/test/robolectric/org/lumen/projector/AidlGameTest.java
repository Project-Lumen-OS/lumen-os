// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.Before;
import org.lumen.hal.AidlTransport;
import org.lumen.projector.hal.AidlFeatures;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** The speed of a game on the Z9X HB, whose vendor here goes on answering that VRR is on. */
@Config(shadows = FakeServices.class)
public final class AidlGameTest extends GameDoorsTrace {
    /** The speed, VRR, the style, the state and the type of the game mode, the keystone reset. */
    private static final Pattern SETTERS = Pattern.compile("(Display (76|146|147|38)|GmTv (145|147))\\(.*");

    @Before public void process() throws Exception {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        for (AidlFeatures.F f : AidlFeatures.F.values()) ReflectionHelpers.setField(f, "offByModel", false);
        String models = Files.readString(Path.of(System.getProperty("lumen.root"), "devices/g0130/hal/model_features.tsv"));
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "rows", ClassParameter.from(String.class, models));
        ReflectionHelpers.callStaticMethod(AidlFeatures.class, "init", ClassParameter.from(String.class, "G0130"), ClassParameter.from(String.class, "<features/>"));
    }

    @Override protected void boot() {
        startProcess();
        prop("init.svc.bootanim", "stopped");
        run(1_000);
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeServices.event(type, value); }

    @Override protected void game(int option) {
        Vendor.otherwise = 1;
        Vendor.keeps("Display 76", "Display 77");
        Vendor.ANSWERS.put("GmTv 4", 1);
        Vendor.ANSWERS.put("GmTv 78", 0);
        Vendor.ANSWERS.put("Display 77", option);
        Vendor.ANSWERS.put("GmTv 146", 1);
        Vendor.ANSWERS.put("GmTv 148", 3);
        Vendor.STRUCTS.put("Display 148", running(option));
        Vendor.STRUCTS.put("GmTv 38", new int[] {1920, 1080, 0, 1, 6_000});
    }

    @Override protected void prop(int[] prop) {
        Vendor.STRUCTS.put("Display 148", prop);
        Vendor.ANSWERS.put("GmTv 106", 3);
    }

    @Override protected String game(boolean on) { return on ? "Display 146(0)" : "Display 146(1)"; }

    @Override protected List<String> sent(List<String> all) {
        List<String> out = new ArrayList<>(all);
        out.removeIf(c -> !SETTERS.matcher(c).matches());
        return out;
    }

    @Override protected String[] toTopSpeed() { return new String[] {"Display 76(2)", "GmTv 145(1, 1)", "GmTv 147(3, 1)", "Display 38(0)"}; }

    @Override protected String[] toBasic() { return new String[] {"GmTv 145(0, 1)", "Display 76(1)", "GmTv 145(1, 1)", "GmTv 147(3, 1)"}; }
}
