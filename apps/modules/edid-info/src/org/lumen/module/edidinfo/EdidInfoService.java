// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.edidinfo;

import org.lumen.hdmireport.ReportApi;
import org.lumen.hdmireport.android.HdmiReports;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.moduleweb.WebAccess;
import org.lumen.moduleweb.android.WebService;

/**
 * EDID info's web page (HDMI Edid Center by Avalones) on the LAN while its Web access row is on: port 8765,
 * the tool's own port; the inputs' EDID through Lumen Core's capability edid, read only, and the page's "Send EDID and
 * CEC logs for analysis" (lumen-hdmi-report) before it (EdidApi keeps its GET-only rule for every other path).
 */
public final class EdidInfoService extends WebService {
    @Override protected String tag() { return "LumenEdidInfo"; }

    @Override protected int port() { return 8765; }

    @Override protected String row() { return "edid_info_web"; }

    @Override protected WebAccess.Api api(ModuleLink link) { return ReportApi.chain(HdmiReports.api(this, link), new EdidApi(link)); }

}
