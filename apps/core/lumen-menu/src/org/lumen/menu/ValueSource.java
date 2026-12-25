// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.Set;
import java.util.function.Consumer;

import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Result;

/**
 * Features the app keeps itself (Android settings, the menu's look, the voice, the copies between inputs), beside the
 * device's {@link ProjectorFeatures}. The {@link FeatureStore} asks them for their values with every read of the device
 * and sends them their writes. Everything runs on the main thread but {@link #read}.
 */
public interface ValueSource {
    /** The features it keeps. It alone writes them. */
    Set<FeatureId> features();

    /** Whether {@code f} is there on this unit. */
    default boolean available(FeatureId f) { return true; }

    /**
     * Puts its values into {@code b}. {@code now} holds what the device and the sources before this one read, and is never
     * null. Runs on the store's worker thread.
     */
    void read(MenuState now, MenuState.Builder b);

    /** Why {@code f} cannot be changed now, or null. */
    default ProjectorFeatures.Note blocked(FeatureId f, String value, MenuState now) { return null; }

    /** The question before {@code value} is written or the action runs ({@code value} null), or null. */
    default Confirm confirm(FeatureId f, String value, MenuState now) { return null; }

    /** Writes {@code f} and says what became of it. The store reads the values again. */
    void set(FeatureId f, String value, Consumer<Result> cb);

    default void run(FeatureId action, Consumer<Result> cb) { cb.accept(Result.failed(null)); }

    /** Opens a screen; {@code back} brings the menu back on BACK. False when it cannot open now. */
    default boolean open(FeatureId screen, Runnable back) { return false; }

    /** Any feature was written, by anybody: {@code after} is the device's state after it, null when it was not read. */
    default void wrote(FeatureId f, String value, MenuState after) {}

    /** The input, the signal or the picture mode on screen may be another one now. */
    default void moved() {}
}
