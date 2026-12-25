// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control.vcontrol;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** The JSON of the phone, as lenient as that of the stock app, and never nested deeper than the reader can go. */
final class JsonTest {
    @Test void readsWhatGsonReads() throws Json.BadJson {
        assertWithMessage("lenient json").that(String.valueOf(Json.parse("{'a': [1, -2.5e3, true, null], b: \"q\\\"\\u0041\\n\"}"))).isEqualTo("{a=[1, -2.5e3, true, null], b=q\"A\n}");
    }

    @Test void refusesWhatIsNotOneValue() {
        for (String bad : new String[] {"", "{", "{\"a\"}", "{\"a\":1,}", "\"open", "[1 2]", "{\"a\":\"\\u12\"}"}) {
            assertThrows(Json.BadJson.class, () -> Json.parse(bad), bad);
        }
    }

    @Test void refusesATextThatIsNestedTooDeep() throws Json.BadJson {
        String deepest = "[".repeat(Json.MAX_DEPTH) + "]".repeat(Json.MAX_DEPTH);
        assertWithMessage("nested twice").that(String.valueOf(Json.parse("[[]]"))).isEqualTo("[[]]");
        assertWithMessage("nested as deep as the limit").that(Json.parse(deepest) != null).isTrue();
        for (String deep : new String[] {"[" + deepest + "]", "{\"a\":" + deepest.replace("[]", "{}") + "}", "[".repeat(200000)}) {
            Json.BadJson e = assertThrows(Json.BadJson.class, () -> Json.parse(deep));
            assertWithMessage("too deep " + deep.length() + " refused by the limit").that(e.getMessage().startsWith("nested deeper")).isTrue();
        }
        assertWithMessage("many siblings are not depth").that(Json.parse("[" + "{\"a\":[1]},".repeat(3 * Json.MAX_DEPTH) + "{}]") != null).isTrue();
    }

    @Test void writesAsGson() {
        assertWithMessage("Gson order and nulls").that(new Json.Obj().put("b", 1).put("n", null).put("a", "x\\y\t\u0001").toString()).isEqualTo("{\"b\":1,\"a\":\"x\\\\y\\t\\u0001\"}");
    }
}
