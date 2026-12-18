// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

import org.lumen.core.CecCap;
import org.lumen.core.EdidCap;
import org.lumen.core.android.CecCaps;
import org.lumen.hdmi.CecDump;
import org.lumen.hdmi.CecLog;
import org.lumen.hdmi.EdidBridge;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Lumen Core's HDMI reads over lumen-hdmi, on the families whose projector app has it (feature hdmi-core-caps: the
 * MT9681 families, the Z9X, the Z9X HB, the RS 20; installed next to HdmiRelink by the family's start):
 * <ul>
 *   <li>the CEC history of capability cec (Core API 8, lumen-core CecCaps): the framework's dump (CecDump, DUMP) parsed
 *       by CecLog, read only when a module asks;</li>
 *   <li>capability edid (lumen-core EdidCap), READ ONLY, where the image ships the EDID bridge: the inputs' stock files
 *       through the bridge's one read verb ({@code EdidBridge.stock}). This class never asks the bridge to bind or
 *       unbind: Lumen's only EDID write stays hdmi_audio's (EarcPcm), and edid_guard (lumen-core EdidCapTest) holds this
 *       file to the read alone.</li>
 * </ul>
 */
public final class HdmiCoreCaps {
    static final String TAG = "LumenHdmiCore";
    private static boolean sInstalled;

    private HdmiCoreCaps() {}

    /** The family's start, after HdmiRelink.install. */
    public static synchronized void install() {
        if (sInstalled) return;
        sInstalled = true;
        CecCaps.history(HdmiCoreCaps::history);
        if (EdidBridge.present()) {
            org.lumen.core.android.LumenCore.capability(CoreProtocol.CAP_EDID,
                    new EdidCap(EdidBridge::stock, SystemClock::uptimeMillis));
            Log.i(TAG, "edid ready (read only)");
        }
    }

    /** The framework's CEC history as capability cec gives it: {R | S, "4F:82:10:00", when} or {H, "port=1
     *  connected=true", when}; when = epoch milliseconds of the line's time in this projector's time zone, "" none. */
    static List<String[]> history() {
        String dump = CecDump.read();
        if (dump == null) return null;
        java.util.TimeZone zone = java.util.TimeZone.getDefault();
        List<String[]> out = new ArrayList<>();
        for (CecLog.Entry e : CecLog.entries(dump)) {
            if (e == null) continue;
            long at = e.millis(zone);
            String when = at < 0 ? "" : Long.toString(at);
            if (e.dir == 'H') {
                out.add(new String[] {"H", "port=" + e.port + " connected=" + e.connected, when});
                continue;
            }
            int head = e.opcode < 0 ? 1 : 2;
            int[] bytes = new int[head + e.params.length];
            bytes[0] = (e.initiator << 4) | e.destination;
            if (e.opcode >= 0) bytes[1] = e.opcode;
            System.arraycopy(e.params, 0, bytes, head, e.params.length);
            out.add(new String[] {String.valueOf(e.dir), CecCap.hex(bytes), when});
        }
        return out;
    }
}
