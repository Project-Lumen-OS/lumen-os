// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * The vendor calls of the stock lens memory of the X50 Ultra and Ultra Max (newsettings data/DataRepository: the
 * lens_memory list of settings_tree_product_dianapro; 2026-12-04: the RS30 Flagships too, whose AgileWall app sends
 * the same calls), each one ProjectorFocusManager call that Gmpf sends only on a gmpf hash whose firmware has it
 * (GmpfFirmware.LENS_MEMORY). 107-110 are BANNED rows of devices/goat_elegant/research/banned.tsv
 * (R-nimble), unbanned for this app only with their argument ranges (devices/g0111/research/unbanned_lumenprojector.tsv,
 * gsi-stock analysis: the vendor keeps the positions in two keys of its own Env store and moves the
 * lens with its own motor control, no calibration and no partition is written). Plain Java so LensMemory is host-tested.
 */
interface LensMemoryHal {
    /** The id range Lumen sends (stock ids are the largest id + 1, starting at 1). */
    int ID_MIN = 1;
    int ID_MAX = 999;
    /** The longest name the page takes, and the longest JSON text Lumen sends (GmpfCall args s:512). */
    int NAME_MAX = 32;
    int JSON_MAX = 512;
    /** The vendor keeps six positions (NimbleOpt_Process: 109 answers false at "max count 6 reached"). */
    int SLOTS = 6;

    /**
     * 111 getNimbleOpticalPosList: {"count": n, "memories": [{"id", "name"}]}, count and ids numbers on v1.2.64 and
     * strings on v1.3.38 ({"count":"0","memories":[]} read live from an X50 on v1.3.38).
     */
    String lensList() throws Exception;

    /** 121 getCurNimbleOpticalStatus: {"curID": id, "isAtPosition": ...}, v1.3.38 writes the flag as one raw byte 0 or 1. */
    String lensStatus() throws Exception;

    /** 109 createNimbleOpticalPos(id, {"id", "name"}): the vendor stores the lens where it is now under this id. */
    boolean lensCreate(int id, String json) throws Exception;

    /** 108 updateNimbleOpticalPos(id, {"id", "name", "option": rename_only | update_all}). */
    boolean lensUpdate(int id, String json) throws Exception;

    /** 110 deleteNimbleOpticalPos(id). */
    boolean lensDelete(int id) throws Exception;

    /**
     * 107 executeNimbleOpticalPos(id): the vendor moves zoom and lens shift back to the stored position, puts back the
     * keystone, iris and light level stored with it, then always runs one auto focus pass before it answers (libxgimi
     * Request_Xlab_Trigger_AF: no focus position is stored, no setting skips it).
     */
    boolean lensApply(int id) throws Exception;
}
