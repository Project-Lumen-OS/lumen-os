// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import android.media.AudioAttributes;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The assistant's two short sounds: a soft rising pair of bell-like notes
 * when it starts listening and a falling pair when it understood. Synthesised once (sine partials, a quick attack,
 * an exponential tail, quiet), no files, no network.
 */
final class Chime {
    static final int START = 0, DONE = 1;
    private static final int RATE = 44_100;
    private static final byte[][] SOUNDS = new byte[2][];
    private static final OneTrack TRACK = new OneTrack("LumenChime", AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, AudioAttributes.CONTENT_TYPE_SONIFICATION, RATE);

    private Chime() {}

    private static byte[] make(float f1, float f2) {
        int noteLen = (int) (RATE * 0.16f), gap = (int) (RATE * 0.075f);
        short[] out = new short[gap + noteLen * 2];
        add(out, 0, f1, noteLen);
        add(out, gap, f2, noteLen + noteLen / 2 > out.length - gap ? out.length - gap : noteLen + noteLen / 2);
        ByteBuffer pcm = ByteBuffer.allocate(out.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        pcm.asShortBuffer().put(out);
        return pcm.array();
    }

    private static void add(short[] out, int at, float f, int len) {
        for (int i = 0; i < len && at + i < out.length; i++) {
            float t = i / (float) RATE;
            float env = Math.min(1f, t / 0.006f) * (float) Math.exp(-t * 9f);
            float v = (float) (Math.sin(2 * Math.PI * f * t) + 0.32 * Math.sin(2 * Math.PI * f * 2 * t)
                    + 0.12 * Math.sin(2 * Math.PI * f * 3 * t));
            int s = out[at + i] + (int) (v * env * 0.16f * Short.MAX_VALUE);
            out[at + i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, s));
        }
    }

    static void play(int which) {
        new Thread(() -> {
            synchronized (SOUNDS) {
                if (SOUNDS[which] == null) SOUNDS[which] = which == START ? make(784f, 1175f) : make(1047f, 784f);
                TRACK.play(SOUNDS[which]);
            }
        }, "lumen-chime").start();
    }
}
