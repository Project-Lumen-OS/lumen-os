// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;

/** The power-on sound: its switch, its first value, the gate of the boot animation, the wake, and the shipped WAV as the AOSP player reads it. */
final class BootSoundTest {
    @Test
    void whenItPlays() {
        assertWithMessage("unset = on (stock power_on_music DEFAULT=1)").that(BootSoundRules.on("")).isTrue();
        assertWithMessage("1 = on").that(BootSoundRules.on("1")).isTrue();
        assertWithMessage("0 = off").that(!BootSoundRules.on("0")).isTrue();
        assertWithMessage("first value: the unit's stock switch on")
                .that(BootSoundRules.adopt("", Boolean.TRUE)).isEqualTo("1");
        assertWithMessage("first value: the unit's stock switch off")
                .that(BootSoundRules.adopt(null, Boolean.FALSE)).isEqualTo("0");
        assertWithMessage("first value: no answer keeps the default")
                .that(BootSoundRules.adopt("", null)).isEqualTo(null);
        assertWithMessage("a stored choice is never replaced")
                .that(BootSoundRules.adopt("0", Boolean.TRUE)).isEqualTo(null);
        assertWithMessage("gate: on and audible").that(BootSoundRules.gate(true, false, 7)).isEqualTo("1");
        assertWithMessage("gate: switched off").that(BootSoundRules.gate(false, false, 7)).isEqualTo("0");
        assertWithMessage("gate: muted").that(BootSoundRules.gate(true, true, 7)).isEqualTo("0");
        assertWithMessage("gate: volume 0").that(BootSoundRules.gate(true, false, 0)).isEqualTo("0");
        long boot = BootSoundRules.COLD_BOOT_MS, gap = BootSoundRules.REPEAT_MS;
        assertWithMessage("wake plays")
                .that(BootSoundRules.playOnWake(true, true, boot, gap, false, 5, false)).isTrue();
        assertWithMessage("wake: switched off")
                .that(!BootSoundRules.playOnWake(false, true, boot, gap, false, 5, false)).isTrue();
        assertWithMessage("wake: not booted")
                .that(!BootSoundRules.playOnWake(true, false, boot, gap, false, 5, false)).isTrue();
        assertWithMessage("wake: cold boot (the boot animation played it)")
                .that(!BootSoundRules.playOnWake(true, true, boot - 1, gap, false, 5, false)).isTrue();
        assertWithMessage("wake: second signal of one wake")
                .that(!BootSoundRules.playOnWake(true, true, boot, gap - 1, false, 5, false)).isTrue();
        assertWithMessage("wake: muted")
                .that(!BootSoundRules.playOnWake(true, true, boot, gap, true, 5, false)).isTrue();
        assertWithMessage("wake: volume 0")
                .that(!BootSoundRules.playOnWake(true, true, boot, gap, false, 0, false)).isTrue();
        assertWithMessage("wake: an app plays")
                .that(!BootSoundRules.playOnWake(true, true, boot, gap, false, 5, true)).isTrue();
    }

    @Test
    void theShippedSound() throws Exception {
        byte[] w = Files.readAllBytes(new File(System.getProperty("lumen.root"), "apps/core/lumen-audio/assets/lumen_audio/poweron.wav").toPath());
        int[] p = BootSoundRules.pcm(w);
        assertWithMessage("asset: 48 kHz").that(p[2]).isEqualTo(48000);
        assertWithMessage("asset: stereo").that(p[3]).isEqualTo(2);
        assertWithMessage("asset: 3.0 s of PCM 16 bit").that(p[1]).isEqualTo(48000 * 4 * 3);
        int peak = peak(w, p);
        assertWithMessage("asset: peak below -6 dBFS (-18 LUFS master, " + peak + ")").that(peak < 32768 / 2).isTrue();
        assertWithMessage("asset: first and last sample zero")
                .that(w[p[0]] == 0 && w[p[0] + 1] == 0 && w[p[0] + p[1] - 1] == 0
                && w[p[0] + p[1] - 2] == 0).isTrue();
        assertWithMessage("refuses a mono file").that(refuses(patch(w, 22, 1))).isTrue();
        assertWithMessage("refuses 44.1 kHz").that(refuses(patch(w, 24, 44100))).isTrue();
        assertWithMessage("refuses 8 bit").that(refuses(patch(w, 34, 8))).isTrue();
        assertWithMessage("refuses no RIFF").that(refuses(patch(w, 0, 0))).isTrue();
    }

    /** The loudest sample of the sound that {@link BootSoundRules#pcm} found. */
    static int peak(byte[] w, int[] pcm) {
        int peak = 0;
        for (int i = pcm[0]; i + 1 < pcm[0] + pcm[1]; i += 2) peak = Math.max(peak, Math.abs((short) (w[i] & 0xff | w[i + 1] << 8)));
        return peak;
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
}
