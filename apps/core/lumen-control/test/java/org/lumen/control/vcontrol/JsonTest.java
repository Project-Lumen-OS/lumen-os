// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control.vcontrol;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.lumen.control.vcontrol.Say.eq;
import static org.lumen.control.vcontrol.Say.yes;

import org.junit.jupiter.api.Test;

/** The JSON of the phone, as lenient as that of the stock app, and never nested deeper than the reader can go. */
final class JsonTest {
    @Test void readsWhatGsonReads() throws Json.BadJson {
        eq("lenient json", "{a=[1, -2.5e3, true, null], b=q\"A\n}",
                String.valueOf(Json.parse("{'a': [1, -2.5e3, true, null], b: \"q\\\"\\u0041\\n\"}")));
    }

    @Test void refusesWhatIsNotOneValue() {
        for (String bad : new String[] {"", "{", "{\"a\"}", "{\"a\":1,}", "\"open", "[1 2]", "{\"a\":\"\\u12\"}"}) {
            assertThrows(Json.BadJson.class, () -> Json.parse(bad), bad);
        }
    }

    @Test void refusesATextThatIsNestedTooDeep() throws Json.BadJson {
        String deepest = "[".repeat(Json.MAX_DEPTH) + "]".repeat(Json.MAX_DEPTH);
        eq("nested twice", "[[]]", String.valueOf(Json.parse("[[]]")));
        yes("nested as deep as the limit", Json.parse(deepest) != null);
        for (String deep : new String[] {"[" + deepest + "]", "{\"a\":" + deepest.replace("[]", "{}") + "}", "[".repeat(200000)}) {
            Json.BadJson e = assertThrows(Json.BadJson.class, () -> Json.parse(deep));
            yes("too deep " + deep.length() + " refused by the limit", e.getMessage().startsWith("nested deeper"));
        }
        yes("many siblings are not depth", Json.parse("[" + "{\"a\":[1]},".repeat(3 * Json.MAX_DEPTH) + "{}]") != null);
        eq("a deep message is dropped", null, Request.parse("{\"action\":9998,\"x\":" + "[".repeat(5000) + "}"));
    }

    @Test void writesAsGson() {
        eq("Gson order and nulls", "{\"b\":1,\"a\":\"x\\\\y\\t\\u0001\"}",
                new Json.Obj().put("b", 1).put("n", null).put("a", "x\\y\t\u0001").toString());
    }
}
