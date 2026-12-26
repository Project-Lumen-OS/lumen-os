// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.checkOk;
import static org.lumen.dsuinstall.Installs.hb;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** What the root side tells the screen and its wrapper while it works and when it ends. */
@ExtendWith(FreshFolder.class)
final class RootMainTest {
    private static int main(Scenario s, String... args) { return RootMain.alive(s.d, args, Installs.QUIET); }

    private static boolean beating() { return Thread.getAllStackTraces().keySet().stream().anyMatch(t -> t.isAlive() && t.getName().equals("lumen-dsu-beat")); }

    /** the screen gives the keys back after 30 seconds without a beat, so an install and a dry run beat from their start to their end */
    @Test
    void anInstallBeats() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        for (String cmd : new String[] {"check", "dry", "install"}) {
            s.d.props.remove(InstallLock.BEAT_PROP);
            assertWithMessage(cmd).that(main(s, cmd, id, id)).isEqualTo(0);
            for (int i = 0; i < 3000 && (beating() || !cmd.equals("check") && s.d.prop(InstallLock.BEAT_PROP).isEmpty()); i++) Thread.sleep(10);
            assertWithMessage(cmd).that(s.d.prop(InstallLock.BEAT_PROP).isEmpty()).isEqualTo(cmd.equals("check"));
            assertWithMessage("a beat after the end of " + cmd).that(beating()).isFalse();
        }
    }

    /** the bar only grows, step by step, and is full at the end */
    @Test
    void theProgress() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        List<String> steps = new ArrayList<>(), states = new ArrayList<>();
        List<Integer> pct = new ArrayList<>();
        s.d.onProp = (k, v) -> {
            if (k.equals("sys.lumen.dsu.step")) steps.add(v);
            if (k.equals("sys.lumen.dsu.state")) states.add(v);
            if (k.equals("sys.lumen.dsu.pct")) pct.add(Integer.parseInt(v));
            if (k.equals("sys.lumen.dsu.msg")) assertThat(v.length()).isAtMost(90);
        };
        assertThat(main(s, "install", id, id)).isEqualTo(0);
        assertThat(steps).containsExactlyElementsIn(Engine.STEPS).inOrder();
        assertThat(states).containsExactly("installing", "done").inOrder();
        assertThat(pct).isInStrictOrder();
        assertThat(pct.get(0)).isEqualTo(0);
        assertThat(pct.get(pct.size() - 1)).isEqualTo(100);
        // each step begins where it stands in the list, and the long ones move inside of it
        for (int i = 0; i < Engine.STEPS.length; i++) assertThat(pct).contains(i * 100 / Engine.STEPS.length);
        int at = Arrays.asList(Engine.STEPS).indexOf("system");
        // half of a copy in two pieces
        assertThat(pct).containsAnyOf((at * 100 + 49) / Engine.STEPS.length, (at * 100 + 50) / Engine.STEPS.length);
    }

    /** the last line of a run is on the screen until the next one, cut to what fits */
    @Test
    void theLineOnTheScreen() throws Exception {
        Scenario s = hb();
        assertThat(main(s, "check")).isEqualTo(0);
        assertThat(s.d.prop("sys.lumen.dsu.msg")).isEqualTo("PLAN\t" + s.d.prop("sys.lumen.dsu.plan"));
        List<String> seen = new ArrayList<>();
        s.d.onProp = (k, v) -> { if (k.equals("sys.lumen.dsu.msg")) seen.add(v); };
        assertThat(main(s, "probe")).isEqualTo(0);
        boolean cut = false;
        for (String l : Installs.report(s).split("\n")) {
            if (l.startsWith("PART") || l.startsWith("KERNEL")) continue;
            assertThat(seen).contains(l.substring(0, Math.min(90, l.length())));
            cut |= l.length() > 90;
        }
        assertThat(cut).isTrue();
    }

    /** a new check forgets the old plan at once, and says how it ended */
    @Test
    void aCheckForgetsTheOldPlan() throws Exception {
        Scenario s = hb();
        checkOk(s);
        s.d.props.put("ro.boot.xgimi.modelname", "G0999");
        s.d.props.put(Engine.FW_PLAN, "4");
        List<String> states = new ArrayList<>();
        s.d.onProp = (k, v) -> { if (k.equals("sys.lumen.dsu.state")) states.add(v); };
        assertThat(main(s)).isEqualTo(1);
        assertThat(states).containsExactly("checking", "blocked").inOrder();
        for (String p : new String[] {"sys.lumen.dsu.plan", Engine.FW_PLAN}) assertWithMessage(p).that(s.d.prop(p)).isEmpty();
        assertThat(s.d.prop("sys.lumen.dsu.live")).isEqualTo("0");
        assertThat(main(s, "probe")).isEqualTo(1);
    }

    /** a failure names its step for the help number, and the next run starts without it */
    @Test
    void aFailureIsNamed() throws Exception {
        Scenario s = hb();
        String id = checkOk(s);
        assertThat(main(s, "install", id)).isEqualTo(1);   // without the answer about the copy
        assertThat(s.d.prop("sys.lumen.dsu.fail") + " " + s.d.prop("sys.lumen.dsu.state")).isEqualTo("check failed_stock_safe");
        assertThat(s.d.prop("sys.lumen.dsu.msg")).isEqualTo("The stock system is unchanged and starts as before.");
        assertThat(main(s, "install", id, id)).isEqualTo(0);
        assertThat(s.d.prop("sys.lumen.dsu.fail")).isEmpty();
        s.d.events.clear();
        assertThat(main(s, "reboot")).isEqualTo(0);
        assertThat(s.d.events).contains("reboot reboot,recovery");
    }

    @Test
    void whatItDoesNotKnow() throws Exception {
        Scenario s = hb();
        assertThat(main(s, "flash")).isEqualTo(2);
        assertThat(s.d.prop("sys.lumen.dsu.msg")).startsWith("usage: RootMain probe | check");
        assertThat(main(s, "reboot")).isEqualTo(1);
        assertThat(s.d.prop("sys.lumen.dsu.msg")).isEqualTo("no finished install: not restarting");
        assertThat(main(s, "fwcopy")).isEqualTo(0);
        s.d.unreadable.add("/dev/block/by-name");
        assertThat(main(s, "fwcopy")).isEqualTo(1);
        assertThat(s.d.prop("sys.lumen.dsu.msg")).isEqualTo("the XGIMI set cannot be read: /dev/block/by-name/ cannot be read");
        s.d.props.put("ro.boot.xgimi.modelname", "G0999");
        assertThat(main(s, "fwcopy")).isEqualTo(1);
    }
}
