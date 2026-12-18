// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.cectools;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.lumen.control.vcontrol.Json;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.CorePort;
import org.lumen.moduleweb.WebAccess;
import org.lumen.netapi.Http;

/**
 * The CEC tools page's /api/ (paired clients only, WebAccess): the projector's HDMI-CEC bus through Lumen Core's
 * capability cec (Core API 8), never the CEC HAL. {@code GET cec/info}, {@code cec/devices}, {@code cec/history} read;
 * {@code POST cec/send} with HDMI-CEC Inspector's own body ({"frame":[0x04,0x36],...}) sends what the projector's
 * framework can send, Core refusing the rest (409 with Core's reason). 501 when this unit's Core has no capability cec.
 */
public final class CecApi implements WebAccess.Api {
    static final String CEC = CoreProtocol.CAP_CEC + CoreProtocol.CAPABILITY_SEPARATOR;
    private final CorePort core;

    public CecApi(CorePort core) { this.core = core; }

    @Override public Http.Response handle(Http.Request r, String path, String client) {
        switch (path) {
            case "cec/info":
            case "cec/devices":
            case "cec/history":
                if (!"GET".equals(r.method)) return WebAccess.error(405, "method_not_allowed", "GET");
                return WebAccess.core(core.call(CEC + path.substring(4), null));
            case "cec/send": {
                if (!"POST".equals(r.method)) return WebAccess.error(405, "method_not_allowed", "POST {\"frame\":[...]}");
                int[] frame = frame(WebAccess.object(r.body));
                if (frame == null) return WebAccess.error(400, "bad_frame", "{\"frame\":[1 to 16 bytes, 0..255]}");
                Map<String, Object> a = new LinkedHashMap<>();
                a.put(CoreProtocol.KEY_FRAME, frame);
                return WebAccess.core(core.call(CEC + CoreProtocol.CEC_SEND, a));
            }
            default:
                return null;
        }
    }

    /** The frame of HDMI-CEC Inspector's send body: 1 to 16 whole numbers 0..255, else null. */
    static int[] frame(Map<String, Object> body) {
        Object f = body == null ? null : body.get("frame");
        if (!(f instanceof List)) return null;
        List<?> l = (List<?>) f;
        if (l.isEmpty() || l.size() > 16) return null;
        int[] out = new int[l.size()];
        for (int k = 0; k < out.length; k++) {
            Object v = l.get(k);
            if (!(v instanceof Json.Num)) return null;                       // a number, not "5" or null
            String s = v.toString();
            if (!s.matches("[0-9]{1,3}")) return null;
            int b = Integer.parseInt(s);
            if (b > 255) return null;
            out[k] = b;
        }
        return out;
    }
}
