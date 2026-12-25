// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.os.SystemProperties;
import android.provider.Settings;

import org.lumen.projector.Family;

/**
 * Host test of the one stock sleep or power off rule (power/SleepRule; stock PowerManagerService.getShutdownMode, the
 * evidence per family in each adapter's Family.sleepRule): the rule itself over a simulated boot, the unit's reads
 * through stubs and the stock limit over a whole boot. Run by test/power/run.sh.
 */
public final class SleepRuleTest {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL: " + what); }
    }

    /** A unit: the family's facts, Live, the property table and the setup flag; counts the property reads. */
    static final class Unit implements SleepRule.Inputs {
        SleepRule.Stock stock;
        boolean live, setup = true;
        Integer prop;
        int propReads;

        Unit(SleepRule.Stock s) { stock = s; }

        @Override public SleepRule.Stock stock() { return stock; }
        @Override public boolean live() { return live; }
        @Override public int prop(String name, int def) { propReads++; return prop == null ? def : prop; }
        @Override public boolean setupComplete() { return setup; }
    }

    /** One sleep and its wake: the answer of the sleep (asked {@code asks} times, as the hosts do). */
    static String sleep(SleepRule.Boot b, Unit u, int asks) {
        String first = b.decide(u);
        for (int i = 1; i < asks; i++) {
            String again = b.decide(u);
            if (first == null ? again != null : !first.equals(again)) return "CHANGED";
        }
        b.woke();
        return first;
    }

    /** The stock sequence of a boot with the family's facts: the 1st..14th sleep STR, the 15th and later power off. */
    static void stockBoot(String fam, SleepRule.Stock s) {
        SleepRule.Boot b = new SleepRule.Boot();
        Unit u = new Unit(s);
        boolean str = true;
        for (int n = 1; n < s.maxDefault; n++) str &= sleep(b, u, 3) == null;
        check(str, fam + ": the 1st to the " + (s.maxDefault - 1) + "th sleep of a boot stay STR (asked three times each)");
        String off = sleep(b, u, 3);
        check(off != null && off.contains("STR count " + s.maxDefault) && off.contains(s.maxProp),
                fam + ": the " + s.maxDefault + "th sleep powers off (" + off + ")");
        check(sleep(b, u, 1) != null && b.strCount() == s.maxDefault,
                fam + ": every later sleep of that boot too, the count no longer grows (" + b.strCount() + ")");
        check(u.propReads == 1, fam + ": the property is read once per boot, as stock (" + u.propReads + ")");
        SleepRule.Boot b2 = new SleepRule.Boot();
        Unit v = new Unit(s);
        v.setup = false;
        check(sleep(b2, v, 1) != null && b2.strCount() == 1, fam + ": setup not complete: the first sleep powers off, not counted");
        v.setup = true;
        check(sleep(b2, v, 1) == null && b2.strCount() == 2, fam + ": setup done: the next sleep is STR");
        SleepRule.Boot b3 = new SleepRule.Boot();
        Unit w = new Unit(s);
        w.live = true;
        w.setup = false;
        boolean never = true;
        for (int n = 0; n < 40; n++) never &= sleep(b3, w, 2) == null;
        check(never, fam + ": Lumen OS Live: never a power off (setup not complete, 40 sleeps)");
    }

    public static void main(String[] a) throws Exception {
        // ---- the rule (getShutdownMode's portable part)
        check(SleepRule.verdict(1, 15, true, "p") == null, "STR count 1 of 15: STR");
        check(SleepRule.verdict(14, 15, true, "p") == null, "STR count 14 of 15: STR");
        check(SleepRule.verdict(15, 15, true, "p") != null, "STR count 15 of 15: power off (strSuspendCnt >= strMaxCount)");
        check(SleepRule.verdict(1, 15, false, "p") != null, "setup not complete: power off");
        check(SleepRule.verdict(1, 0, true, "p") != null, "a limit of 0 (factory boards AA222 / AA233): every sleep powers off, as stock");
        check(SleepRule.verdict(1, -1, true, "p") != null, "a negative limit: every sleep powers off, as stock");
        check(SleepRule.verdict(2, 3, true, "p") == null && SleepRule.verdict(3, 3, true, "p") != null, "a limit of 3: the 3rd sleep");

        SleepRule.Stock xs = new SleepRule.Stock("persist.test.max", 15);
        SleepRule.Boot b = new SleepRule.Boot();
        Unit u = new Unit(xs);
        u.prop = 3;
        check(sleep(b, u, 1) == null && sleep(b, u, 1) == null && sleep(b, u, 1) != null, "property 3: the 3rd sleep of the boot powers off");
        b = new SleepRule.Boot();
        u = new Unit(xs);
        check(sleep(b, u, 1) == null, "property unset: the default (first sleep STR)");
        u.prop = 1;
        check(sleep(b, u, 1) == null && u.propReads == 1, "the property changed during the boot: stock reads it once at boot, nothing changes");
        b = new SleepRule.Boot();
        u = new Unit(null);
        u.setup = false;
        boolean none = true;
        for (int n = 0; n < 30; n++) none &= sleep(b, u, 1) == null;
        check(none && u.propReads == 0, "a family whose stock has no such rule: every sleep stays a sleep, nothing read");
        b = new SleepRule.Boot();
        u = new Unit(xs);
        String first = b.decide(u);
        b.decide(u);
        b.decide(u);
        check(first == null && b.strCount() == 2, "one sleep asked three times (STR request, vendor prepare, STR gate) counts once");
        b.woke();
        b.decide(u);
        check(b.strCount() == 3, "after the wake the next sleep counts again");

        // ---- the unit's reads (stubs: Family.sleepRule, SystemProperties, Settings.Secure)
        Context ctx = new Context();
        Family.STOCK = new SleepRule.Stock("persist.stub.max_str_cnt", 15);
        SystemProperties.P.clear();
        SystemProperties.P.put("persist.stub.max_str_cnt", "2");
        Settings.Secure.VALUES.put("user_setup_complete", 1);
        SleepRule.Inputs in = SleepRule.inputs(ctx);
        check(in.stock() == Family.STOCK && in.setupComplete() && !in.live() && in.prop("persist.stub.max_str_cnt", 15) == 2,
                "inputs: the family's facts, the setup flag, Live off, the property");
        SystemProperties.P.put("ro.gsid.image_running", "1");
        check(in.live(), "inputs: ro.gsid.image_running=1 is Lumen OS Live");
        SystemProperties.P.remove("ro.gsid.image_running");
        Settings.Secure.VALUES.put("user_setup_complete", 0);
        check(!in.setupComplete(), "inputs: user_setup_complete 0 = setup not complete");
        Settings.Secure.VALUES.remove("user_setup_complete");
        check(!in.setupComplete(), "inputs: user_setup_complete unset = not complete (stock default 0)");
        check(SleepRule.inputs(null).setupComplete(), "inputs: no context reads as complete (never a power off from a missing read)");
        Settings.Secure.VALUES.put("user_setup_complete", 1);
        check(SleepRule.decide(ctx) == null, "decide: the first sleep of the unit is STR");
        check(SleepRule.decide(ctx) == null, "decide: the same sleep asked again, the same answer");
        SleepRule.woke();
        check(SleepRule.decide(ctx) != null, "decide: the 2nd sleep with the unit's property 2 powers off");
        SleepRule.woke();

        // ---- the limit of the stock over a whole boot
        stockBoot("a limit of 15", new SleepRule.Stock("persist.test.max", 15));

        System.out.println("SleepRuleTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
