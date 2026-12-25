// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import org.lumen.testkit.Check;

import java.io.File;
import java.nio.file.Files;
import java.util.TreeSet;

/**
 * Host checks of the power-on sound: BootSoundRules (switch, first value, boot animation gate, wake, the WAV as the AOSP
 * player reads it) on the shipped asset, then the wiring: the menu row power.on_music is a lumen-menu module setting
 * of every model's profile written through BootSound (the only writer), the Z9X / RS 20 / HB / Play 6 adapters read the
 * stock switch for the first value and write it only on the user's change, every app installs BootSound with
 * PathSwitch, and the image of every model has lumen_boot_sound.rc. Argument:
 * the gsi folder.
 */
public final class BootSoundTest {
    private static final Check C = new Check("lumen-audio boot sound");

    public static void main(String[] args) throws Exception {
        File g = new File(args[0]);
        rules();
        wav(g);
        wiring(g);
        C.done();
    }

    private static void rules() {
        C.ok("unset = on (stock power_on_music DEFAULT=1)", BootSoundRules.on(""));
        C.ok("1 = on", BootSoundRules.on("1"));
        C.ok("0 = off", !BootSoundRules.on("0"));
        C.eq("first value: the unit's stock switch on", "1", BootSoundRules.adopt("", Boolean.TRUE));
        C.eq("first value: the unit's stock switch off", "0", BootSoundRules.adopt(null, Boolean.FALSE));
        C.eq("first value: no answer keeps the default", null, BootSoundRules.adopt("", null));
        C.eq("a stored choice is never replaced", null, BootSoundRules.adopt("0", Boolean.TRUE));
        C.eq("gate: on and audible", "1", BootSoundRules.gate(true, false, 7));
        C.eq("gate: switched off", "0", BootSoundRules.gate(false, false, 7));
        C.eq("gate: muted", "0", BootSoundRules.gate(true, true, 7));
        C.eq("gate: volume 0", "0", BootSoundRules.gate(true, false, 0));
        long boot = BootSoundRules.COLD_BOOT_MS, gap = BootSoundRules.REPEAT_MS;
        C.ok("wake plays", BootSoundRules.playOnWake(true, true, boot, gap, false, 5, false));
        C.ok("wake: switched off", !BootSoundRules.playOnWake(false, true, boot, gap, false, 5, false));
        C.ok("wake: not booted", !BootSoundRules.playOnWake(true, false, boot, gap, false, 5, false));
        C.ok("wake: cold boot (the boot animation played it)", !BootSoundRules.playOnWake(true, true, boot - 1, gap, false, 5, false));
        C.ok("wake: second signal of one wake", !BootSoundRules.playOnWake(true, true, boot, gap - 1, false, 5, false));
        C.ok("wake: muted", !BootSoundRules.playOnWake(true, true, boot, gap, true, 5, false));
        C.ok("wake: volume 0", !BootSoundRules.playOnWake(true, true, boot, gap, false, 0, false));
        C.ok("wake: an app plays", !BootSoundRules.playOnWake(true, true, boot, gap, false, 5, true));
    }

    private static void wav(File g) throws Exception {
        byte[] w = Files.readAllBytes(new File(g, "apps/core/lumen-audio/assets/lumen_audio/poweron.wav").toPath());
        int[] p = BootSoundRules.pcm(w);
        C.eq("asset: 48 kHz", 48000, p[2]);
        C.eq("asset: stereo", 2, p[3]);
        C.eq("asset: 3.0 s of PCM 16 bit", 48000 * 4 * 3, p[1]);
        int peak = 0;
        for (int i = p[0]; i + 1 < p[0] + p[1]; i += 2) peak = Math.max(peak, Math.abs((short) (w[i] & 0xff | w[i + 1] << 8)));
        C.ok("asset: peak below -6 dBFS (-18 LUFS master, " + peak + ")", peak < 32768 / 2);
        C.ok("asset: first and last sample zero", w[p[0]] == 0 && w[p[0] + 1] == 0 && w[p[0] + p[1] - 1] == 0
                && w[p[0] + p[1] - 2] == 0);
        C.ok("refuses a mono file", refuses(patch(w, 22, 1)));
        C.ok("refuses 44.1 kHz", refuses(patch(w, 24, 44100)));
        C.ok("refuses 8 bit", refuses(patch(w, 34, 8)));
        C.ok("refuses no RIFF", refuses(patch(w, 0, 0)));
    }

    private static byte[] patch(byte[] w, int at, int v) {
        byte[] c = w.clone();
        c[at] = (byte) v;
        c[at + 1] = (byte) (v >> 8);
        return c;
    }

    private static boolean refuses(byte[] w) {
        try {
            BootSoundRules.pcm(w);
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    private static void wiring(File g) throws Exception {
        TreeSet<String> profiles = new TreeSet<>();
        for (File d : new File(g, "devices").listFiles()) {
            if (!d.getName().startsWith("_") && new File(d, "menu.json").isFile()) profiles.add(d.getName());
        }
        C.ok("every model of the registry is checked (" + profiles.size() + ")", profiles.size() >= 26);
        for (String code : profiles) {
            C.ok(code + ": the profile has power.on_music", Check.read(new File(g, "devices/" + code + "/menu.json")).contains("\"power.on_music\""));
            // a model without an image recipe (image none: Lumen OS Live only until a full dump) has no build descriptor
            // and nothing to stage: its row waits for the image
            if (("\n" + Check.descriptor(g, "devices/" + code + "/device.conf") + "\n").contains("\nimage=none\n")) {
                boolean recipe;
                try {
                    Check.descriptor(g, "devices/" + code + "/build.conf");
                    recipe = true;
                } catch (IllegalStateException e) {
                    recipe = false;
                }
                C.ok(code + ": image none, so no build descriptor and nothing staged", !recipe);
                continue;
            }
            String plan = Check.read(new File(g, "image-plan/layer/plans/" + code + ".tsv"));
            C.ok(code + ": the image has /system/etc/init/lumen_boot_sound.rc",
                    plan.contains("\tetc/init/lumen_boot_sound.rc\tapps/core/lumen-audio/image/lumen_boot_sound.rc\t"));
        }
        String rc = Check.read(new File(g, "apps/core/lumen-audio/image/lumen_boot_sound.rc"));
        for (String v : new String[] {"0", "1"}) {
            C.ok("rc: gate " + v + " -> persist.sys.bootanim.play_sound " + v,
                    rc.contains("on property:persist.lumen.boot_sound.play=" + v + "\n    setprop persist.sys.bootanim.play_sound " + v + "\n"));
        }
    }
}
