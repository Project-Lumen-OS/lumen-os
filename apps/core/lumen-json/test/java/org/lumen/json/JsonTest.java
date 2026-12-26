// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.json;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** JSON as lenient as Gson reads it, and never nested deeper than the reader can go. */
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

    @Test void aListIsATextOfItsOwn() throws Json.BadJson {
        String text = Json.text(Arrays.asList(new Json.Obj().put("n", 1), "a & b"));
        assertWithMessage("a list").that(text).isEqualTo("[{\"n\":1},\"a \\u0026 b\"]");
        assertWithMessage("read back").that(String.valueOf(Json.parse(text))).isEqualTo("[{n=1}, a & b]");
    }

    @Test void aMapKeepsItsNullsAndAnObjectDoesNot() throws Json.BadJson {
        Map<String, Object> parts = new LinkedHashMap<>();
        parts.put("menu", null);
        parts.put("list", Arrays.asList("x", null, 2L, true));
        String text = new Json.Obj().put("parts", parts).toString();
        assertWithMessage("a map").that(text).isEqualTo("{\"parts\":{\"menu\":null,\"list\":[\"x\",null,2,true]}}");
        assertWithMessage("read back").that(String.valueOf(Json.parse(text))).isEqualTo("{parts={menu=null, list=[x, null, 2, true]}}");
    }

    @Test void aFieldThatIsNotWhatWasAskedForIsTheDefault() throws Json.BadJson {
        Map<?, ?> m = (Map<?, ?>) Json.parse("{\"s\": \"1\", \"n\": -7, \"f\": 1.5, \"big\": 99999999999999999999, \"b\": false, \"l\": [\"x\", 1, \"y\"], \"z\": null}");
        assertWithMessage("texts").that(Arrays.asList(Json.str(m, "s", "d"), Json.str(m, "n", "d"), Json.str(m, "z", "d"), Json.str(null, "s", "d"))).isEqualTo(Arrays.asList("1", "d", "d", "d"));
        assertWithMessage("whole numbers").that(Arrays.asList(Json.num(m, "n", 3), Json.num(m, "s", 3), Json.num(m, "f", 3), Json.num(m, "big", 3), Json.num(m, "none", 3)))
                .isEqualTo(Arrays.asList(-7L, 3L, 3L, 3L, 3L));
        assertWithMessage("yes or no").that(Arrays.asList(Json.bool(m, "b", true), Json.bool(m, "s", true))).isEqualTo(Arrays.asList(false, true));
        assertWithMessage("lists").that(Arrays.asList(Json.strings(m, "l"), Json.strings(m, "s"))).isEqualTo(Arrays.asList(List.of("x", "y"), List.of()));
    }
}
