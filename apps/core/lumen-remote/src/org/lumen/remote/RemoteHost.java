// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.content.Context;

/**
 * The few things lumen-remote asks of the projector app that hosts it (ProjectorRemoteHost). Everything else (scan,
 * bond, HID connect, prompt, cards, state) is the same code on every model.
 */
public interface RemoteHost {
    /** prompt gate answers */
    int FREE = 0, LATER = 1, SKIP = 2;

    /** A remote's bond or connection changed: tell the first-run setup (lossy, the setup also polls remote_state). */
    void remoteChanged(Context app);

    /**
     * May the reminder of the remote be on screen now, as far as this app knows (standby, a wake by an HDMI device, the cover
     * of the eye protection, an auto keystone, its own full-screen overlays)? FREE, LATER (something is on the screen that
     * nothing may cover) or SKIP (not this wake). Asked before it shows, and again each second while it shows. The module
     * itself checks the screen, the setup flags, a dream and the overlay host.
     */
    int promptGate(Context app);

    /** The projector is going to standby or shutting down (a prompt closed now was closed by that, not the user). */
    boolean inStandby();

    /** What the maker of this projector calls its remotes, where the table (RemoteCatalog) does not have them. One that advertises exactly this name is to be paired. */
    default String[] remoteNames() { return new String[0]; }
}
