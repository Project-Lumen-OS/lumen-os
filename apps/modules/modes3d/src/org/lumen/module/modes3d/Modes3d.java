// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.modes3d;

import java.util.HashMap;
import java.util.Map;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * The 3D row's rule (plain Java over Lumen Core, host tested): the row's mode goes to Core's capability stereo when the
 * module starts and whenever the user picks another mode; a refusal shows its reason and puts the row back to off
 * (as the stock 3D row reads back off after a refusal); when 3D ends without the user (the video ended, the vendor), the
 * row goes back to off too, so the menu never shows a mode that is not on screen. Stopping gives the mode back.
 */
public final class Modes3d {
    /** The row this module declares (assets/lumen_module/rows.tsv). */
    public static final String ROW = "mode_3d";

    /** What the user sees: the reason of a refusal, as a string resource name of this module. */
    public interface Notice {
        void show(String stringName);
    }

    private final CorePort core;
    private final Notice notice;
    private final String rowKey;
    /** the mode this module asked for and Core took, null when none */
    private String shown;

    public Modes3d(CorePort core, Notice notice, String pkg) {
        this.core = core;
        this.notice = notice;
        this.rowKey = pkg + "/" + ROW;
    }

    /** The service started: the row's mode now. */
    public synchronized void begin() {
        Map<String, Object> r = core.call(CoreProtocol.CAP_ROWS + "." + CoreProtocol.ROWS_VALUE, args(CoreProtocol.KEY_ID, ROW));
        Object v = r.get(CoreProtocol.KEY_VALUE);
        if (v instanceof String) apply((String) v);
    }

    /** A Core event (the module service's watcher thread). */
    public synchronized void event(String name, String value) {
        if (CoreProtocol.EV_FEATURE.equals(name) && value != null && value.startsWith(rowKey + "=")) {
            apply(value.substring(rowKey.length() + 1));
        } else if (CoreProtocol.EV_STEREO.equals(name) && shown != null && !shown.equals(value)) {
            shown = null;                                       // 3D ended or changed without this row: the row follows
            rowOff();
        }
    }

    /** The service stops: the mode this module set goes off (Core does it too when the module dies). */
    public synchronized void end() {
        if (shown != null) core.call(CoreProtocol.CAP_STEREO + "." + CoreProtocol.STEREO_BACK, new HashMap<>());
        shown = null;
    }

    /**
     * Every {@link #POLL_MS} from the service: Core's mode now (Core reads the unit at most once per its own limit).
     * 3D that ended without this row puts the row back to off; the answer also carries Core's newest event number, so
     * the service's watcher sees the row's changes.
     */
    public synchronized void poll() {
        Map<String, Object> r = core.call(CoreProtocol.CAP_STEREO + "." + CoreProtocol.STEREO_INFO, new HashMap<>());
        Object v = r.get(CoreProtocol.KEY_VALUE);
        if (shown != null && CorePort.ok(r) && v instanceof String && !shown.equals(v)) {
            shown = null;
            rowOff();
        }
    }

    public static final long POLL_MS = 2_000;

    private void apply(String mode) {
        if (CoreProtocol.STEREO_OFF.equals(mode)) {
            end();
            return;
        }
        if (mode.equals(shown)) return;
        Map<String, Object> r = core.call(CoreProtocol.CAP_STEREO + "." + CoreProtocol.STEREO_SET, args(CoreProtocol.KEY_VALUE, mode));
        if (CorePort.ok(r) && !CorePort.b(r, CoreProtocol.KEY_REFUSED)) {
            shown = mode;
            return;
        }
        shown = null;
        Object why = r.get(CoreProtocol.KEY_REASON);
        notice.show(text(why instanceof String ? (String) why : CoreProtocol.STEREO_VENDOR));
        rowOff();
    }

    private void rowOff() {
        Map<String, Object> a = args(CoreProtocol.KEY_ID, ROW);
        a.put(CoreProtocol.KEY_VALUE, CoreProtocol.STEREO_OFF);
        core.call(CoreProtocol.CAP_ROWS + "." + CoreProtocol.ROWS_SET, a);
    }

    /** The menu's stock 3D texts (lumen_strings_3d.xml) for Core's reasons; a menu refusal names its own text. */
    static String text(String reason) {
        switch (reason) {
            case CoreProtocol.STEREO_HDR: return "lumen_m_3d_hdr";
            case CoreProtocol.STEREO_UHD: return "lumen_m_3d_4k";
            default: return reason.startsWith("lumen_m_3d_") ? reason : "lumen_m_3d_no_video";
        }
    }

    private static Map<String, Object> args(String k, Object v) {
        Map<String, Object> a = new HashMap<>();
        a.put(k, v);
        return a;
    }
}
