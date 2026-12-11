// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

/**
 * A Store module that runs while the row it serves is on ("Modules that run"),
 * as the family that keeps the row and the user's choice drives it: Android's lumen-core ModuleRun binds the module
 * while it may run and its light goes through Core's LightGovernor. Plain Java, so the family adapters and their host
 * tests name only this.
 */
public interface ModuleSession {
    /** The row is on and Android awake: the module runs (nothing when it runs or no module serves the row). */
    void start();

    /**
     * The module stops. {@code relight}: what it holds comes back now on this thread (the option off, the module gone);
     * false at a sleep, where the standby owns the light and {@link #wake} gives it back.
     */
    void stop(boolean relight);

    /** A source change: the light of every module back now (modules hear it as an event). */
    void release(String why);

    /** The app start: what a module left in this boot comes back ({@code boot}: the first start of a boot, light on). */
    void restore(boolean boot);

    /** Android woke: a light a module left off or dimmed comes back. */
    void wake();

    boolean running();

    /** The row's value changed while the module runs (an event for it: "ID=VALUE"). */
    default void changed(String value) {}
}
