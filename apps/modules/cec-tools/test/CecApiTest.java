// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.cectools;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.lumen.moduleapi.CorePort;
import org.lumen.netapi.Http;

/**
 * CecApi over a recorded fake Core: each page path asks Core's capability cec and nothing else, the inspector's send
 * body becomes Core's frame, Core's refusals and a Core without cec reach the page with their reason.
 */
public final class CecApiTest {
    static int checks, failures;

    static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL " + what);
        }
    }

    static final List<String> CALLS = new ArrayList<>();
    static Map<String, Object> next;

    static final CorePort CORE = (op, args) -> {
        StringBuilder b = new StringBuilder(op);
        if (args != null && args.get("frame") instanceof int[]) for (int v : (int[]) args.get("frame")) b.append(' ').append(v);
        CALLS.add(b.toString());
        return next;
    };
    static final CecApi API = new CecApi(CORE);

    static Http.Response call(String method, String path, String body) {
        return API.handle(new Http.Request(method, "/api/" + path, new HashMap<>(), body == null ? "" : body), path, "t");
    }

    static Map<String, Object> ok(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        for (int k = 0; k + 1 < kv.length; k += 2) m.put((String) kv[k], kv[k + 1]);
        return m;
    }

    public static void main(String[] args) {
        next = ok("on", true, "physical", 0, "options", new String[] {"36", "89"});
        Http.Response info = call("GET", "cec/info", null);
        check("info", info.status == 200 && info.body.equals("{\"on\":true,\"options\":[\"36\",\"89\"],\"physical\":0}"));
        check("info asks cec.info", CALLS.get(CALLS.size() - 1).equals("cec.info"));
        next = ok("logical", new int[] {4}, "names", new String[] {"Player"});
        check("devices", call("GET", "cec/devices", null).body.contains("\"logical\":[4]"));
        next = ok("dirs", new String[] {"R"}, "frames", new String[] {"4F:82:10:00"});
        check("history", call("GET", "cec/history", null).body.contains("4F:82:10:00"));
        check("reads only by GET", call("POST", "cec/info", "{}").status == 405 && call("PUT", "cec/history", "").status == 405);

        next = ok("value", "standby");
        Http.Response sent = call("POST", "cec/send", "{\"frame\":[5,54],\"from\":0,\"to\":5}");
        check("send", sent.status == 200 && sent.body.equals("{\"value\":\"standby\"}"));
        check("send asks cec.send with the frame", CALLS.get(CALLS.size() - 1).equals("cec.send 5 54"));
        int before = CALLS.size();
        String[] bad = {"", "{}", "{\"frame\":[]}", "{\"frame\":\"05 36\"}", "{\"frame\":[256]}", "{\"frame\":[-1]}",
            "{\"frame\":[1.5]}", "{\"frame\":[1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17]}", "{\"frame\":[null]}",
            "{\"frame\":[\"5\"]}", "[5,54]", "{\"frame\":[1e2]}", "{\"frame\":[0x05]}"};
        for (String b : bad) check("bad frame " + b, call("POST", "cec/send", b).status == 400);
        check("a bad frame never reaches Core", CALLS.size() == before);
        check("send only by POST", call("GET", "cec/send", null).status == 405);

        Map<String, Object> refused = new LinkedHashMap<>();
        refused.put("ok", true);
        refused.put("refused", true);
        refused.put("reason", "unsupported");
        next = refused;
        Http.Response no = call("POST", "cec/send", "{\"frame\":[4,143]}");
        check("Core's refusal -> 409 with the reason", no.status == 409 && no.body.contains("unsupported"));
        Map<String, Object> unknown = new LinkedHashMap<>();
        unknown.put("error", "unknown_op");
        next = unknown;
        check("a Core without cec -> 501", call("GET", "cec/info", null).status == 501);
        next = null;
        check("no Core -> 502", call("GET", "cec/info", null).status == 502);
        check("another path is not the module's", call("GET", "cec/raw", null) == null && call("GET", "edid/read", null) == null);
        for (String c : CALLS) check("only capability cec: " + c, c.startsWith("cec."));
        System.out.println("CecApiTest: " + checks + " checks, " + failures + " failures");
        if (failures > 0) System.exit(1);
    }
}
