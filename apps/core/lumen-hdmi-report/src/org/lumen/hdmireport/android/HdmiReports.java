// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmireport.android;

import android.content.Context;
import android.os.SystemClock;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TimeZone;

import org.lumen.hdmireport.HdmiReport;
import org.lumen.hdmireport.ReportApi;
import org.lumen.hdmireport.Texts;
import org.lumen.hdmireport.Upload;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.CorePort;
import org.lumen.moduleweb.WebAccess;
import org.lumen.privacy.NoContact;

/**
 * The HDMI report's Android half, shared by the CEC tools and EDID info modules: what Core answers now
 * ({@link #take}), the texts of the module it is built into ({@link #texts}), the send behind "No contact with Lumen
 * servers" ({@link #send}) and the page's Api ({@link #api}). Worker threads only: Core's calls may block.
 */
public final class HdmiReports {
    private HdmiReports() {}

    /** The report of this moment: OP_INFO, edid.read, cec.devices and cec.history (a part Core lacks stays empty). */
    public static HdmiReport take(CorePort core) {
        return HdmiReport.of(core.call(CoreProtocol.OP_INFO, null),
                core.call(CoreProtocol.CAP_EDID + CoreProtocol.CAPABILITY_SEPARATOR + CoreProtocol.EDID_READ, null),
                core.call(CoreProtocol.CAP_CEC + CoreProtocol.CAPABILITY_SEPARATOR + CoreProtocol.CEC_DEVICES, null),
                core.call(CoreProtocol.CAP_CEC + CoreProtocol.CAPABILITY_SEPARATOR + CoreProtocol.CEC_HISTORY, null),
                System.currentTimeMillis());
    }

    /** Sends a body to Lumen's report server, refused while "No contact with Lumen servers" is on. */
    public static Upload.Result send(Context c, String json) throws Upload.Failure {
        return Upload.send(Upload.URL, json, NoContact.on(c));
    }

    /** The texts of the module (res/values* lumen_hdmi_report_strings.xml), by name, in the projector's language. */
    public static Texts texts(Context c) {
        Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        Map<String, Integer> ids = new LinkedHashMap<>();
        return (key, args) -> {
            Integer id;
            synchronized (ids) {
                id = ids.get(key);
                if (id == null) ids.put(key, id = app.getResources().getIdentifier(key, "string", app.getPackageName()));
            }
            return id == 0 ? key : args == null || args.length == 0 ? app.getString(id) : app.getString(id, args);
        };
    }

    /** The page's /api/hdmi-report/ paths for a module's web page (chain it before the module's own Api). */
    public static WebAccess.Api api(Context c, CorePort core) {
        Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        return new ReportApi(() -> take(core), json -> send(app, json), () -> NoContact.on(app), texts(app),
                TimeZone.getDefault(), SystemClock::elapsedRealtime, new SecureRandom());
    }
}
