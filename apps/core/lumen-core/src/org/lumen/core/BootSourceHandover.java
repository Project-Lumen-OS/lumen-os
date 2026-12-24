// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

/**
 * The source at power-on was a row of the projector settings until the HDMI app took it over. The HDMI app of a newer
 * image fetches the old choice itself. The one of an older image ({@code org.lumen.privacy.OlderImage}) cannot, so a
 * Lumen Core from the Store brings it there, once. Plain Java.
 */
public final class BootSourceHandover {
    /** The HDMI app's own setting: 0 the home screen, else the number of the port. Null when it does not answer. */
    public interface Hdmi {
        Integer get();

        boolean set(int port);
    }

    private BootSourceHandover() {}

    /**
     * Brings {@code old} to the HDMI app. True when the old value has done its duty and has to go: it was taken, or the
     * user has chosen a port there meanwhile. It must not stay, for the HDMI app of the next image would fetch it again
     * over a later choice of the home screen. False when there is nothing to bring or nobody answered: the next start tries again.
     */
    public static boolean move(int old, Hdmi hdmi) {
        if (old != 1 && old != 2) return false;
        Integer theirs = hdmi.get();
        if (theirs == null) return false;
        if (theirs != 0) return true;
        if (!hdmi.set(old)) return false;
        Integer now = hdmi.get();
        return now != null && now == old;
    }
}
