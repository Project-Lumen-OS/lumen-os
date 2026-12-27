// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.projector.R;

/** Why the game menu takes no change (xhplayer MutexManager), each with what the user reads. */
enum GmRefusal {
    /** This projector does not have the value. */
    NOT_OFFERED(R.string.lumen_gm_failed_soft),
    /** VRR and FreeSync not with 21:9 or 32:9 (vrr_mutex). */
    VRR_WIDE(R.string.lumen_gm_rule_vrr_wide), FS_WIDE(R.string.lumen_gm_rule_vrr_wide),
    /** VRR and FreeSync only at top speed, where the stock says so (vrr_requires_top_speed, freesync_requires_top_speed). */
    VRR_SPEED(R.string.lumen_gm_rule_vrr_speed), FS_SPEED(R.string.lumen_gm_rule_vrr_speed),
    /** The aspect ratio not while VRR is on (toast_close_vrr_retry). */
    AR_VRR(R.string.lumen_gm_rule_ar_vrr),
    /** High frame rate cannot go off while VRR or FreeSync is on (close_high_frame_rate_under_freeSync). */
    HFR_VRR(R.string.lumen_gm_rule_hfr_vrr), HFR_FS(R.string.lumen_gm_rule_hfr_fs),
    /** The HDR item only while the signal is HDR10 (hdr_settings_mutex). */
    HDR_SIGNAL(R.string.lumen_gm_rule_hdr_signal),
    /** The screen shift only with 21:9 or 32:9 (toast_not_support_screen_offset). */
    SO_RATIO(R.string.lumen_gm_rule_so_ratio);

    final int text;

    GmRefusal(int text) { this.text = text; }
}
