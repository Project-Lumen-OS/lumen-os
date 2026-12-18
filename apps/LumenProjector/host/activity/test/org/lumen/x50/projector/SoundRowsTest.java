// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Host checks of the X50 family's stock sound page rows beyond the sound mode: the strong effect (SoundSequences over
 * SoundHal: stock getSoundProcessTypeFusion / setDtsModeV5 for Harman Kardon 2 and DTS Virtual:X 5), the volume balance
 * (GmAudioManager 24 / 25) and the key sound switch (Android side), on every X50 family profile that lists them.
 *   java org.lumen.x50.projector.SoundRowsTest GSI_DIR
 */
public final class SoundRowsTest {
    private static final Check CHECK = new Check("SoundRowsTest");

    static void ok(String what, boolean v) {
        CHECK.ok(what, v);
    }

    /** A vendor with the stock sound page calls, every argument held to its allow list value. */
    static final class FakeSound implements SoundHal {
        final List<String> log = HalTrace.list();
        boolean dts = false, balance = false;
        int type = PROCESS_HARMAN;
        /** false: the vendor keeps the old value on a set (a refused write) */
        boolean takes = true;
        int outOfRange;

        @Override public boolean dtsEffects() { log.add("getDtsEffectsEnable()"); return dts; }
        @Override public boolean dtsEffectsOff() { log.add("setDtsEffectsEnable(false)"); if (takes) dts = false; return true; }
        @Override public int soundProcess() { log.add("getSoundProcessType()"); return type; }
        @Override public boolean soundProcessSet(int t) {
            if (t != PROCESS_HARMAN && t != PROCESS_DTS_VX) { outOfRange++; throw new IllegalArgumentException("setSoundProcessType " + t); }
            log.add("setSoundProcessType(" + t + ")");
            if (takes) type = t;
            return true;
        }
        @Override public boolean volumeBalance() { log.add("getVolumeBalanceEnable()"); return balance; }
        @Override public boolean volumeBalanceSet(boolean on) {
            log.add("setVolumeBalanceEnable(" + on + ")");
            if (takes) balance = on;
            return true;
        }
    }

    static final String[] MODELS = FamilyModels.MODELS;
    static final String[] DEVICES = FamilyModels.DEVICES;

    public static void main(String[] a) throws Exception {
        sequences();
        tokens();
        for (String m : MODELS) adapter(m);
        noClient();
        profiles(new File(a[0]));
        statics(new File(a[0]));
        CHECK.done();
    }

    static void sequences() throws Exception {
        FakeSound s = new FakeSound();
        ok("fusion read: type while DTS is off", SoundSequences.process(s) == SoundHal.PROCESS_HARMAN
                && s.log.equals(Arrays.asList("getDtsEffectsEnable()", "getSoundProcessType()")));
        s.dts = true;
        s.log.clear();
        ok("fusion read: 100 while DTS is on, the type not read", SoundSequences.process(s) == SoundHal.PROCESS_DTS
                && s.log.equals(Arrays.asList("getDtsEffectsEnable()")));
        s.dts = false;
        s.log.clear();
        int[] waits = {0};
        ok("Harman -> DTS Virtual:X: DTS off, type 5, read back after the wait",
                SoundSequences.processSet(s, SoundHal.PROCESS_DTS_VX, () -> waits[0]++)
                        && s.log.equals(Arrays.asList("getDtsEffectsEnable()", "getSoundProcessType()", "setDtsEffectsEnable(false)",
                        "setSoundProcessType(5)", "getDtsEffectsEnable()", "getSoundProcessType()")) && waits[0] == 1);
        s.log.clear();
        ok("same choice: nothing sent (stock setDtsModeV5 returns)", SoundSequences.processSet(s, SoundHal.PROCESS_DTS_VX, () -> waits[0]++)
                && !s.log.contains("setSoundProcessType(5)") && !s.log.contains("setDtsEffectsEnable(false)") && waits[0] == 1);
        s.takes = false;
        s.log.clear();
        ok("a refused write reads back false", !SoundSequences.processSet(s, SoundHal.PROCESS_HARMAN, () -> { }));
        s.takes = true;
        for (int bad : new int[]{0, 3, 7, 100, -1}) {
            boolean thrown = false;
            try {
                SoundSequences.processSet(s, bad, () -> { });
            } catch (IllegalArgumentException e) {
                thrown = true;
            }
            ok("process " + bad + " is never sent", thrown && s.outOfRange == 0 && !SoundSequences.isChoice(bad));
        }
    }

    static void tokens() {
        ok("enhancement tokens = stock sound_strong_effect order", Arrays.asList(X50MenuTokens.ENHANCEMENT_TOKENS).equals(List.of("harman", "dts_vx")));
        ok("token -> type", X50MenuTokens.enhancementType("harman") == 2 && X50MenuTokens.enhancementType("dts_vx") == 5
                && X50MenuTokens.enhancementType("dts") == -1);
        ok("type -> token as stock getDtsModeV5", "dts_vx".equals(X50MenuTokens.enhancementToken(5))
                && "harman".equals(X50MenuTokens.enhancementToken(2)) && "harman".equals(X50MenuTokens.enhancementToken(0))
                && "".equals(X50MenuTokens.enhancementToken(100)) && "".equals(X50MenuTokens.enhancementToken(3))
                && "".equals(X50MenuTokens.enhancementToken(7)));
    }

    static void adapter(String model) {
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(model);
        for (FeatureId f : new FeatureId[]{FeatureId.SOUND_ENHANCEMENT, FeatureId.SOUND_LEVELING}) {
            ok(model + ": implements " + f, r.f.implemented().contains(f));
        }
        ok(model + ": key sounds are the shared menu's own row, not the adapter's",
                !r.f.implemented().contains(FeatureId.SOUND_KEY_TONE) && org.lumen.menu.MenuSpec.module(FeatureId.SOUND_KEY_TONE));
        r.sound.type = SoundHal.PROCESS_DTS_VX;
        r.sound.balance = true;
        MenuState s = r.read();
        ok(model + ": read strong effect, volume balance", "dts_vx".equals(s.get(FeatureId.SOUND_ENHANCEMENT))
                && "on".equals(s.get(FeatureId.SOUND_LEVELING)) && s.get(FeatureId.SOUND_KEY_TONE) == null);
        r.clear();
        Result x = r.set(FeatureId.SOUND_ENHANCEMENT, "harman");
        ok(model + ": Harman Kardon = DTS off then type 2, read back", x.kind == ResultKind.DONE
                && r.sound.log.contains("setDtsEffectsEnable(false)") && r.sound.log.contains("setSoundProcessType(2)")
                && "harman".equals(x.after.get(FeatureId.SOUND_ENHANCEMENT)));
        r.clear();
        ok(model + ": unknown strong effect fails, nothing sent", r.set(FeatureId.SOUND_ENHANCEMENT, "dolby").kind == ResultKind.FAILED
                && !Mt9681FeaturesTest.any(r.sound.log, "set"));
        r.clear();
        x = r.set(FeatureId.SOUND_LEVELING, "off");
        ok(model + ": volume balance off = 24(false), read back", x.kind == ResultKind.DONE
                && r.sound.log.contains("setVolumeBalanceEnable(false)") && "off".equals(x.after.get(FeatureId.SOUND_LEVELING)));
        r.clear();
        r.sound.takes = false;
        ok(model + ": a refused volume balance fails", r.set(FeatureId.SOUND_LEVELING, "on").kind == ResultKind.FAILED);
        r.sound.takes = true;
        r.clear();
        ok(model + ": HDMI settings = the shared menu's module page (HdmiPage), not the adapter's",
                !Arrays.asList(Mt9681Features.BASE).contains(FeatureId.SETTINGS_HDMI)
                        && !Arrays.asList(Mt9681Features.OPENED).contains(FeatureId.SETTINGS_HDMI)
                        && org.lumen.menu.MenuSpec.module(FeatureId.SETTINGS_HDMI));
    }

    static void noClient() {
        ProjectorTest.Fake hal = new ProjectorTest.Fake();
        hal.menu = ModelMenu.of("G0155");
        Mt9681FeaturesTest.Host host = new Mt9681FeaturesTest.Host();
        Mt9681Features f = new Mt9681Features(hal, new HdmiAudioTest.Fake(), (k, v) -> { }, "G0155", Mt9681FeaturesTest.DIRECT,
                Mt9681FeaturesTest.DIRECT, host);
        Result[] r = new Result[1];
        f.set(FeatureId.SOUND_ENHANCEMENT, "dts_vx", x -> r[0] = x);
        ok("no sound client: strong effect refused", r[0].kind == ResultKind.REFUSED);
        f.set(FeatureId.SOUND_LEVELING, "on", x -> r[0] = x);
        ok("no sound client: volume balance refused", r[0].kind == ResultKind.REFUSED);
    }

    /** The transport side: each call with its one stock value, the strong effect guard before the transact. */
    static void statics(File gsi) throws Exception {
        File src = new File(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/x50/projector");
        String gmpf = new String(Files.readAllBytes(new File(src, "Gmpf.java").toPath()), StandardCharsets.UTF_8);
        String calls = new String(Files.readAllBytes(new File(src, "GmpfCall.java").toPath()), StandardCharsets.UTF_8);
        ok("setDtsEffectsEnable only with false", gmpf.contains("call(GmpfCall.SET_DTS_EFFECTS_ENABLE, p -> p.writeBoolean(false), Parcel::readBoolean)")
                && Check.count(gmpf, "GmpfCall.SET_DTS_EFFECTS_ENABLE") == 1
                && calls.contains("\"setDtsEffectsEnable\", \"0\")"));
        ok("setSoundProcessType refused before the transact unless a strong effect choice",
                gmpf.contains("if (!SoundSequences.isChoice(type)) throw new IllegalArgumentException(")
                        && gmpf.indexOf("SoundSequences.isChoice(type)") < gmpf.indexOf("call(GmpfCall.SET_SOUND_PROCESS_TYPE")
                        && calls.contains("\"setSoundProcessType\", \"2;5\")"));
        ok("volume balance carries 0..1", calls.contains("\"setVolumeBalanceEnable\", \"0..1\")"));
        String menu = new String(Files.readAllBytes(new File(gsi, "apps/LumenProjector/host/activity/src/org/lumen/x50/projector/X50Menu.java").toPath()), StandardCharsets.UTF_8);
        int hdmi = menu.indexOf("                case SETTINGS_HDMI:");
        ok("HDMI settings open the menu's HDMI page (HdmiPage, no X50 case)", !menu.contains("org.lumen.tvinput.SettingsActivity")
                && !menu.contains("case SETTINGS_HDMI:"));
        ok("key sounds: no copy in the X50 app (lumen-menu ModuleScreens reads and writes lumen-system KeyTone)",
                !menu.contains("KeyTone"));
    }

    static void profiles(File gsi) throws Exception {
        for (String c : DEVICES) {
            MenuProfile p = Mt9681FeaturesTest.profile(gsi, c);
            ok(c + ": sound.enhancement = the stock strong effect choices",
                    p.options(FeatureId.SOUND_ENHANCEMENT).equals(Arrays.asList(X50MenuTokens.ENHANCEMENT_TOKENS)));
            ok(c + ": volume balance and key sounds listed", p.has(FeatureId.SOUND_LEVELING) && p.has(FeatureId.SOUND_KEY_TONE));
            ok(c + ": the HDMI app's settings page listed", p.has(FeatureId.SETTINGS_HDMI));
        }
    }
}
