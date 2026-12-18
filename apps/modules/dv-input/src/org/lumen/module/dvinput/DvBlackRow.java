// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.dvinput;

import java.util.HashMap;
import java.util.Map;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * The rule of the Dolby Vision black level row (plain Java over Lumen Core, host tested): Corrected (Lumen) or Stock,
 * kept as the row's own value in Core. Core does the work (capability dv_black, Core API 11: a RAM layer over the
 * vendor's Dolby Vision target files with the corrected black floor, nothing written to the projector's partitions,
 * gone at the next restart):
 * <ul>
 *   <li>the module starts: a kept Corrected goes to Core ({@code dv_black.set value=corrected}); Stock asks nothing
 *       (the vendor's own files are stock);</li>
 *   <li>the user picks on the row: the pick goes to Core; a refusal shows a notice and puts the row back to what Core
 *       has in effect;</li>
 *   <li>Core lost the pick (its app restarted while this module ran): it gets it again, at most once per {@link
 *       #RETRY_POLLS} polls.</li>
 * </ul>
 * The module stopping, dying or going is Core's kill switch: the stock floor comes back. A unit without dv_black (an
 * image whose bridge has no dv verbs, a model without the DV screen page) shows a notice on a pick.
 */
public final class DvBlackRow {
    /** The row this module declares (assets/lumen_module/rows.tsv) and its two tokens. */
    public static final String ROW = "dv_black", CORRECTED = CoreProtocol.DV_BLACK_CORRECTED, STOCK = CoreProtocol.DV_BLACK_STOCK;
    /** Notices: no Dolby Vision target on this unit (yet); Core refused or failed. */
    public static final String NOTICE_NONE = "dvb_none", NOTICE_FAILED = "dvb_failed";
    /** Polls between two tries to give Core the pick again. */
    static final int RETRY_POLLS = 30;

    private final CorePort core;
    private final DvInputs.Notice notice;
    private final String rowKey;
    /** the user's pick, or what Core has in effect after a refusal (the row shows it) */
    private String want = STOCK;
    private int retry;

    public DvBlackRow(CorePort core, DvInputs.Notice notice, String pkg) {
        this.core = core;
        this.notice = notice;
        this.rowKey = pkg + "/" + ROW;
    }

    /** The module started: the kept pick goes to Core. Off the main thread (Core's apply takes seconds). */
    public synchronized void begin() {
        Map<String, Object> v = core.call(CoreProtocol.CAP_ROWS + "." + CoreProtocol.ROWS_VALUE, args(CoreProtocol.KEY_ID, ROW));
        want = CORRECTED.equals(v.get(CoreProtocol.KEY_VALUE)) ? CORRECTED : STOCK;
        if (CORRECTED.equals(want)) {
            send(CORRECTED);
            retry = RETRY_POLLS;                                // a refusal is not asked again at the next poll
        }
    }

    /** A Core event: the user's pick on this row (the module's own row write comes back equal to {@link #want}). */
    public synchronized void event(String name, String value) {
        if (!CoreProtocol.EV_FEATURE.equals(name) || value == null || !value.startsWith(rowKey + "=")) return;
        String v = value.substring(rowKey.length() + 1);
        if (!CORRECTED.equals(v) && !STOCK.equals(v)) return;
        if (v.equals(want)) return;
        Map<String, Object> r = send(v);
        if (r == null) {
            want = v;
            return;
        }
        retry = RETRY_POLLS;
        notice.show(CoreProtocol.DV_BLACK_NO_FILES.equals(r.get(CoreProtocol.KEY_REASON)) || !CorePort.ok(r)
                ? NOTICE_NONE : NOTICE_FAILED);
        Map<String, Object> now = info();
        row(CorePort.ok(now) && CORRECTED.equals(now.get(CoreProtocol.KEY_VALUE)) ? CORRECTED : STOCK);
    }

    /** Every DvInputs.POLL_MS: a Core that lost the corrected pick (its app restarted) gets it again. */
    public synchronized void poll() {
        if (retry > 0) retry--;
        if (!CORRECTED.equals(want) || retry > 0) return;
        Map<String, Object> r = info();
        if (!CorePort.ok(r) || CorePort.b(r, CoreProtocol.KEY_HELD)) return;
        retry = RETRY_POLLS;
        send(CORRECTED);
    }

    /** The user's pick (the tests and the log). */
    public synchronized String want() {
        return want;
    }

    /** The pick to Core; null when Core took it, else Core's answer (a refusal, or not ok). */
    private Map<String, Object> send(String v) {
        Map<String, Object> r = core.call(CoreProtocol.CAP_DV_BLACK + "." + CoreProtocol.DV_BLACK_SET, args(CoreProtocol.KEY_VALUE, v));
        return CorePort.ok(r) && !CorePort.b(r, CoreProtocol.KEY_REFUSED) ? null : r;
    }

    private Map<String, Object> info() {
        return core.call(CoreProtocol.CAP_DV_BLACK + "." + CoreProtocol.DV_BLACK_INFO, new HashMap<>());
    }

    /** The row shows {@code value}; its event comes back equal to {@link #want}, so it is no pick. */
    private void row(String value) {
        want = value;
        Map<String, Object> a = args(CoreProtocol.KEY_ID, ROW);
        a.put(CoreProtocol.KEY_VALUE, value);
        core.call(CoreProtocol.CAP_ROWS + "." + CoreProtocol.ROWS_SET, a);
    }

    private static Map<String, Object> args(String k, Object v) {
        Map<String, Object> a = new HashMap<>();
        a.put(k, v);
        return a;
    }
}
