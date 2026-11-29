// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal.gmpf;

/**
 * Receives the vendor's audio events (IAudioCallback.audioEvent: type, value) on a binder thread, the events the stock
 * GmAudioManager listener of XgimiServices gets. Must only post: the vendor waits for the reply of the HIDL callback.
 */
public interface AudioEventSink {
    void onAudioEvent(int type, String msg);
}
