// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** One short sound at a time, whole in memory. Its track goes back to Android at its end, for the next sound, at {@link #drop} and when it does not play. Any thread. */
public final class OneTrack {
    private final String tag;
    private final AudioAttributes attributes;
    private final int rate;
    private AudioTrack track;

    /** {@code usage}, {@code content}: of AudioAttributes. 16 bits, one channel. */
    public OneTrack(String tag, int usage, int content, int rate) {
        this.tag = tag;
        this.attributes = new AudioAttributes.Builder().setUsage(usage).setContentType(content).build();
        this.rate = rate;
    }

    /** {@code pcm}: samples of 16 bits. */
    public void play(short[] pcm) {
        ByteBuffer b = ByteBuffer.allocate(pcm.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.asShortBuffer().put(pcm);
        play(b.array());
    }

    /** {@code pcm}: 16 bits, little endian. */
    public synchronized void play(byte[] pcm) {
        drop();
        try {
            track = new AudioTrack.Builder().setAudioAttributes(attributes)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.length).build();
            track.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
                @Override public void onMarkerReached(AudioTrack t) { over(t); }

                @Override public void onPeriodicNotification(AudioTrack t) { }
            }, new Handler(Looper.getMainLooper()));
            track.write(pcm, 0, pcm.length);
            track.setNotificationMarkerPosition(pcm.length / 2);                          // in frames
            track.play();
        } catch (RuntimeException e) {
            Log.w(tag, "play: " + e);
            drop();
        }
    }

    private synchronized void over(AudioTrack t) { if (t == track) drop(); }

    /** Silent at once: release stops a track that plays, whatever state it is in. */
    public synchronized void drop() {
        AudioTrack t = track;
        track = null;
        if (t != null) t.release();
    }
}
