// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.edidinfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.moduleweb.android.WebScreen;

/**
 * EDID info's screen for the remote (its General row): the EDID files the HDMI inputs offer (read only), the web
 * page's address, code and QR code, and the credits. A projector whose Lumen Core has no capability edid (an older Core,
 * a family without the EDID bridge) says so: the page then decodes files the user opens.
 */
public final class EdidScreen extends WebScreen {
    @Override protected String title() { return getString(R.string.edid_info_name); }

    @Override protected List<String> status(ModuleLink core) {
        List<String> out = new ArrayList<>();
        Map<String, Object> info = core.call(EdidApi.EDID + CoreProtocol.EDID_INFO);
        Object names = info.get(CoreProtocol.KEY_NAMES), ports = info.get(CoreProtocol.KEY_PORTS), sizes = info.get(CoreProtocol.KEY_SIZES);
        if (!Boolean.TRUE.equals(info.get(CoreProtocol.KEY_OK)) || !(names instanceof String[]) || !(ports instanceof int[])
                || !(sizes instanceof int[])) {
            out.add(getString(R.string.edid_info_no_core));
            return out;
        }
        String[] n = (String[]) names;
        out.add(getString(R.string.edid_info_files, n.length));
        for (int k = 0; k < n.length; k++) {
            out.add(getString(R.string.edid_info_file, ((int[]) ports)[k], n[k], ((int[]) sizes)[k]));
        }
        return out;
    }

    @Override protected String credits() { return getString(R.string.edid_info_credits); }
}
