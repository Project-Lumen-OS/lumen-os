// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

/**
 * The vendor's list of stored lens positions, as the stock's settings and its app AgileWall call it (NimbleOpt_Process of the vendor's library).
 * The vendor keeps the positions in a store of its own and moves the lens with its own motor control; no calibration and no partition is written.
 * An adapter sends each call only to a firmware that has it. Plain Java, on the vendor's thread.
 */
public interface LensMemoryHal {
    /** The id range Lumen sends (stock ids are the largest id + 1, starting at 1). */
    int ID_MIN = 1;
    int ID_MAX = 999;
    /** The longest name the page takes, and the longest JSON text Lumen sends. */
    int NAME_MAX = 32;
    int JSON_MAX = 512;
    /** The vendor keeps six positions (NimbleOpt_Process: a save answers false at "max count 6 reached"). */
    int SLOTS = 6;

    /**
     * getNimbleOpticalPosList: {"count": n, "memories": [{"id", "name"}]}, count and ids numbers on some firmwares and
     * strings on others ({"count":"0","memories":[]}).
     */
    String lensList() throws Exception;

    /** getCurNimbleOpticalStatus: {"curID": id, "isAtPosition": ...}, the flag a JSON word or one raw byte 0 or 1. */
    String lensStatus() throws Exception;

    /** createNimbleOpticalPos(id, {"id", "name"}): the vendor stores the lens where it is now under this id. */
    boolean lensCreate(int id, String json) throws Exception;

    /** updateNimbleOpticalPos(id, {"id", "name", "option": rename_only | update_all}). */
    boolean lensUpdate(int id, String json) throws Exception;

    /** deleteNimbleOpticalPos(id). */
    boolean lensDelete(int id) throws Exception;

    /** Right before {@link #lensApply}: a motor that we run stops. It throws when it does not. */
    default void stopOurs() throws Exception {}

    /**
     * executeNimbleOpticalPos(id): the vendor moves zoom and lens shift back to the stored position, puts back the
     * keystone, iris and light level stored with it, then always runs one auto focus pass before it answers (libxgimi
     * Request_Xlab_Trigger_AF: no focus position is stored, no setting skips it).
     */
    boolean lensApply(int id) throws Exception;
}
