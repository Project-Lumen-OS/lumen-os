// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.cectools;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.moduleweb.android.WebScreen;

/**
 * CEC tools' screen for the remote (its General row): HDMI-CEC on or off, the devices the projector sees on the bus,
 * the web page's address, code and QR code, and the credits. A projector whose Lumen Core has no capability cec says
 * so (the page then decodes logs only).
 */
public final class CecScreen extends WebScreen {
    @Override protected String title() { return getString(R.string.cec_tools_name); }

    @Override protected List<String> status(ModuleLink core) {
        List<String> out = new ArrayList<>();
        Map<String, Object> info = core.call(CecApi.CEC + CoreProtocol.CEC_INFO);
        if (!Boolean.TRUE.equals(info.get(CoreProtocol.KEY_OK))) {
            out.add(getString(R.string.cec_tools_no_core));
            return out;
        }
        out.add(getString(Boolean.TRUE.equals(info.get(CoreProtocol.KEY_ON)) ? R.string.cec_tools_on : R.string.cec_tools_off));
        Map<String, Object> d = core.call(CecApi.CEC + CoreProtocol.CEC_DEVICES);
        Object names = d.get(CoreProtocol.KEY_NAMES);
        Object logical = d.get(CoreProtocol.KEY_LOGICAL);
        if (names instanceof String[] && logical instanceof int[] && ((String[]) names).length == ((int[]) logical).length) {
            String[] n = (String[]) names;
            out.add(getString(R.string.cec_tools_devices, n.length));
            for (int k = 0; k < n.length; k++) {
                out.add("  " + ((int[]) logical)[k] + "  " + (n[k].isEmpty() ? "-" : n[k]));
            }
        }
        return out;
    }

    @Override protected String credits() { return getString(R.string.cec_tools_credits); }
}
