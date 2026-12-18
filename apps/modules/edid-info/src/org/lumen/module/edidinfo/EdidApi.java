// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.edidinfo;

import java.util.Map;

import org.lumen.control.vcontrol.Json;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.CorePort;
import org.lumen.moduleweb.WebAccess;
import org.lumen.netapi.Http;

/**
 * The EDID info page's /api/ (paired clients only, WebAccess): the EDID the projector's HDMI inputs offer, through
 * Lumen Core's capability edid (Core API 8, READ ONLY), in HDMI Edid Center's own server shape: {@code GET files}
 * ([{name, size, mtime, port}]), {@code GET file?name=} ({name, port, hex}: the page's lumen-edid.js turns it into the
 * bytes the editor loads), {@code GET edid/info}. edid_guard: every other method is refused (405) before Core is asked,
 * so the editor's Save and Save report never write anything on the projector: a change is downloaded as a file.
 */
public final class EdidApi implements WebAccess.Api {
    static final String EDID = CoreProtocol.CAP_EDID + CoreProtocol.CAPABILITY_SEPARATOR;
    private final CorePort core;

    public EdidApi(CorePort core) { this.core = core; }

    @Override public Http.Response handle(Http.Request r, String path, String client) {
        if (!"GET".equals(r.method)) {
            return WebAccess.error(405, "read_only", "the projector's EDID is read only here: use Download to keep a copy");
        }
        switch (path) {
            case "edid/info":
                return WebAccess.core(core.call(EDID + CoreProtocol.EDID_INFO, null));
            case "files": {
                Map<String, Object> a = core.call(EDID + CoreProtocol.EDID_INFO, null);
                if (!ok(a)) return WebAccess.core(a);
                String[] names = (String[]) a.get(CoreProtocol.KEY_NAMES);
                int[] sizes = (int[]) a.get(CoreProtocol.KEY_SIZES), ports = (int[]) a.get(CoreProtocol.KEY_PORTS);
                StringBuilder b = new StringBuilder("[");
                for (int k = 0; k < names.length; k++) {
                    if (k > 0) b.append(',');
                    b.append(new Json.Obj().put("name", names[k]).put("size", sizes[k]).put("mtime", 0).put("port", ports[k]));
                }
                return new Http.Response(200, b.append(']').toString());
            }
            case "file": {
                String name = r.param("name");
                if (name == null) return WebAccess.error(400, "bad_request", "file?name=<one of files>");
                Map<String, Object> a = core.call(EDID + CoreProtocol.EDID_READ, null);
                if (!ok(a)) return WebAccess.core(a);
                String[] names = (String[]) a.get(CoreProtocol.KEY_NAMES);
                Object hex = a.get(CoreProtocol.KEY_DATA);
                if (!(hex instanceof String[])) return WebAccess.error(502, "core_error", "Lumen Core gave no EDID bytes");
                String[] data = (String[]) hex;
                int[] ports = (int[]) a.get(CoreProtocol.KEY_PORTS);
                for (int k = 0; k < names.length; k++) {
                    if (names[k].equals(name)) {
                        return new Http.Response(200, new Json.Obj().put("name", name).put("port", ports[k]).put("hex", data[k])
                                .toString());
                    }
                }
                return WebAccess.error(404, "not_found", "no such EDID on this projector");
            }
            default:
                return null;
        }
    }

    /** A whole answer of Core's edid: ok and its parallel arrays. */
    private static boolean ok(Map<String, Object> a) {
        return a != null && Boolean.TRUE.equals(a.get(CoreProtocol.KEY_OK)) && !Boolean.TRUE.equals(a.get(CoreProtocol.KEY_REFUSED))
                && a.get(CoreProtocol.KEY_NAMES) instanceof String[] && a.get(CoreProtocol.KEY_PORTS) instanceof int[]
                && a.get(CoreProtocol.KEY_SIZES) instanceof int[];
    }
}
