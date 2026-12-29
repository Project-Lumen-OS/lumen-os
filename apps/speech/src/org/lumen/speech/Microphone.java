// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.io.IOException;

/**
 * The microphone of one turn, the remote's or whichever Android has for a voice: open from the constructor to {@link #close}. {@code asked}: the
 * context of the app that listens, so that Android asks both for the right to do it and shows both as listening.
 */
final class Microphone implements AutoCloseable {
    /** A tenth of a second. */
    static final int CHUNK = Turn.RATE / 10;

    private final AudioRecord record;
    private final short[] buffer = new short[CHUNK];

    @SuppressLint("MissingPermission")
    Microphone(Context asked) throws IOException {
        int least = AudioRecord.getMinBufferSize(Turn.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        try {
            record = new AudioRecord.Builder().setContext(asked).setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(Turn.RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(Math.max(least, 8 * CHUNK)).build();
        } catch (UnsupportedOperationException e) {
            throw new IOException("no microphone", e);
        }
        record.startRecording();
        if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            record.release();
            throw new IOException("the microphone does not start");
        }
    }

    /** The next tenth of a second; null: the microphone is gone. */
    float[] read() {
        int n = 0;
        while (n < CHUNK) {
            int got = record.read(buffer, n, CHUNK - n);
            if (got <= 0) return null;
            n += got;
        }
        float[] out = new float[CHUNK];
        for (int i = 0; i < CHUNK; i++) out[i] = buffer[i] / 32768f;
        return out;
    }

    @Override public void close() { record.release(); }
}
