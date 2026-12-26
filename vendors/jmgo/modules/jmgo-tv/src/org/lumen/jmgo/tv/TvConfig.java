// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.tv;

/**
 * The settings that the TV service of the chip keeps, one number for each {@link TvKey}. The service holds the settings of a picture for its picture
 * mode and its input, and a key means the ones on screen now. The Android transport is {@code TvBinder}; tests play the service.
 */
public interface TvConfig {
    /** The value now. TvException when the service does not say it. */
    int get(TvKey key) throws TvException;

    /** Sets and stores a value. TvException when the service does not take it. */
    void set(TvKey key, int value) throws TvException;

    /** The check that every transport makes before it sends. */
    static void require(TvKey key, int value) {
        if (!key.values.contains(value)) throw new IllegalArgumentException(key + " " + value + " is none of " + key.text);
    }
}
