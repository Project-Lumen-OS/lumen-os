// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package com.k2fsa.sherpa.onnx;

/** The sound of one turn on its way into an {@link OnlineRecognizer} (sherpa-onnx/jni/online-stream.cc). */
public final class OnlineStream {
    long ptr;

    OnlineStream(long ptr) {
        if (ptr == 0) throw new IllegalStateException("the recogniser takes no more turns");
        this.ptr = ptr;
    }

    /** Sound between -1 and 1. */
    public void sound(float[] samples, int rate) { acceptWaveform(ptr, samples, rate); }

    /** Nothing more comes. */
    public void end() { inputFinished(ptr); }

    public void close() {
        long p = ptr;
        ptr = 0;
        if (p != 0) delete(p);
    }

    private native void acceptWaveform(long ptr, float[] samples, int sampleRate);
    private native void inputFinished(long ptr);
    private native void delete(long ptr);
}
