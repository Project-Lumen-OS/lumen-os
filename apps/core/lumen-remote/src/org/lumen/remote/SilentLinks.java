// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

/**
 * Has a bonded remote the keys of another system (plain Java)? A remote has room for one bond with this projector. After it was paired again with
 * the system of the maker, Lumen OS Live still has its own old keys. The background connection of Android then takes each advertisement of the
 * remote, also while its keys are held, so no scan sees it. The remote does not answer the old keys, and the link breaks after five seconds
 * (Dangbei S9, report of 29 December 2026: twenty links in eight minutes, none encrypted). In a link of a remote in use the encryption is
 * there in a moment. So two links in a row that are up for {@link #LOOK_MS} without it say that this bond is worth nothing.
 */
final class SilentLinks {
    /** The controller gives a silent remote five seconds. A link that is gone before this look was only weak and does not count. */
    static final long LOOK_MS = 3_000;
    private static final int TIMES = 2;

    private String addr;
    private int times;

    /** The link of {@code remote} is up for {@link #LOOK_MS}. True: its bond is worth nothing. */
    boolean dead(String remote, boolean encrypted) {
        times = encrypted ? 0 : remote.equals(addr) ? times + 1 : 1;
        addr = remote;
        return times >= TIMES;
    }

    /** Another bond, another start. */
    void forget() { times = 0; }
}
