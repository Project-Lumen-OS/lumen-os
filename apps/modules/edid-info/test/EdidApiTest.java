// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.edidinfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.lumen.moduleapi.CorePort;
import org.lumen.netapi.Http;

/**
 * EdidApi over a recorded fake Core: the page's file list and files from Core's edid (read only), edid_guard (no
 * method but GET reaches Core, and Core is only ever asked edid.info / edid.read), a Core without edid.
 */
public final class EdidApiTest {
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
        CALLS.add(op);
        return next;
    };
    static final EdidApi API = new EdidApi(CORE);

    static Http.Response call(String method, String target, String body) {
        String path = target.indexOf('?') < 0 ? target : target.substring(0, target.indexOf('?'));
        return API.handle(new Http.Request(method, "/api/" + target, new HashMap<>(), body == null ? "" : body), path, "t");
    }

    static Map<String, Object> files(boolean data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        m.put("names", new String[] {"edid14_2.bin", "edid20_1.bin"});
        m.put("ports", new int[] {2, 1});
        m.put("sizes", new int[] {256, 256});
        if (data) m.put("data", new String[] {"00ffffffffffff00", "00ffffffffffff01"});
        return m;
    }

    public static void main(String[] args) {
        next = files(false);
        Http.Response list = call("GET", "files", null);
        check("files in the editor's shape", list.status == 200 && list.body.equals(
                "[{\"name\":\"edid14_2.bin\",\"size\":256,\"mtime\":0,\"port\":2},{\"name\":\"edid20_1.bin\",\"size\":256,\"mtime\":0,\"port\":1}]"));
        next = files(true);
        Http.Response one = call("GET", "file?name=edid20_1.bin", null);
        check("one file as hex", one.status == 200 && one.body.equals("{\"name\":\"edid20_1.bin\",\"port\":1,\"hex\":\"00ffffffffffff01\"}"));
        check("an unknown name -> 404", call("GET", "file?name=../../etc/passwd", null).status == 404
                && call("GET", "file?name=edid20_9.bin", null).status == 404);
        check("no name -> 400", call("GET", "file", null).status == 400);
        next = files(false);
        check("edid/info", call("GET", "edid/info", null).status == 200);

        // edid_guard: the editor's Save and Save report, and any other write, never reach Core
        int before = CALLS.size();
        for (String m : new String[] {"PUT", "POST", "DELETE", "PATCH"}) {
            for (String p : new String[] {"file?name=edid20_1.bin", "report?name=edid20_1.bin", "files", "edid/info", "edid/write"}) {
                Http.Response r = call(m, p, "00ff");
                check("read only: " + m + " " + p + " -> 405", r.status == 405 && r.body.contains("read_only"));
            }
        }
        check("no write reached Core", CALLS.size() == before);

        Map<String, Object> unknown = new LinkedHashMap<>();
        unknown.put("error", "unknown_op");
        next = unknown;
        check("a Core without edid: files -> 501", call("GET", "files", null).status == 501);
        check("a Core without edid: file -> 501", call("GET", "file?name=edid20_1.bin", null).status == 501);
        next = null;
        check("no Core -> 502", call("GET", "files", null).status == 502);
        Map<String, Object> half = new LinkedHashMap<>();
        half.put("ok", true);
        next = half;
        check("a Core answer without its arrays -> no crash", call("GET", "files", null).status == 200);
        check("another path is not the module's", call("GET", "cec/info", null) == null);
        for (String c : CALLS) check("only edid.info or edid.read: " + c, c.equals("edid.info") || c.equals("edid.read"));
        System.out.println("EdidApiTest: " + checks + " checks, " + failures + " failures");
        if (failures > 0) System.exit(1);
    }
}
