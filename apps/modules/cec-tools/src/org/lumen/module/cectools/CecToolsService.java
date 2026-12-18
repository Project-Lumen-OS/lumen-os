// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.cectools;

import org.lumen.hdmireport.ReportApi;
import org.lumen.hdmireport.android.HdmiReports;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.moduleweb.WebAccess;
import org.lumen.moduleweb.android.WebService;

/**
 * CEC tools' web page (HDMI-CEC Inspector by Avalones) on the LAN while its Web access row is on: port 8761,
 * the tool's own port; the bus through Lumen Core's capability cec, and the page's "Send EDID and CEC logs for
 * analysis" (lumen-hdmi-report) before it.
 */
public final class CecToolsService extends WebService {
    @Override protected String tag() { return "LumenCecTools"; }

    @Override protected int port() { return 8761; }

    @Override protected String row() { return "cec_tools_web"; }

    @Override protected WebAccess.Api api(ModuleLink link) { return ReportApi.chain(HdmiReports.api(this, link), new CecApi(link)); }

}
