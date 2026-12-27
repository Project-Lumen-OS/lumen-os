// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonNull
import com.google.gson.JsonPrimitive
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** What Gson would do in another way: the bytes of the signed files, and a text that two readers can understand in two ways. */
class JsonTextTest {
    private fun read(text: String) = readJson(text.encodeToByteArray())
    private fun refusal(action: () -> Unit) = assertThrows<IllegalArgumentException>(action).message.orEmpty()

    @Test fun `the bytes of a file that is signed`() {
        val said = jsonObject("b" to "<a> & 'c' \"d\" \\ / \n\r\t\b\u000c\u0001\u001f\u007f \u0416 \u2014", "a" to listOf(1, 2L, true, null), "e" to emptyMap<String, Any>(), "f" to emptyList<Any>(), "g" to mapOf("h" to listOf(mapOf("i" to -7))))
        assertThat(said.line()).isEqualTo("""{"b": "<a> & 'c' \"d\" \\ / \n\r\t\b\f\u0001\u001f""" + "\u007f \u0416 \u2014" + """", "a": [1, 2, true, null], "e": {}, "f": [], "g": {"h": [{"i": -7}]}}""")
        val short = jsonObject("a" to listOf(1, null), "e" to emptyMap<String, Any>(), "f" to emptyList<Any>(), "g" to mapOf("h" to "x"))
        assertThat(short.pretty(2)).isEqualTo("{\n  \"a\": [\n    1,\n    null\n  ],\n  \"e\": {},\n  \"f\": [],\n  \"g\": {\n    \"h\": \"x\"\n  }\n}")
        assertThat(short.pretty(1)).isEqualTo(short.pretty(2).lines().joinToString("\n") { line -> line.trimStart().let { " ".repeat((line.length - it.length) / 2) + it } })
        for (text in listOf(said.line(), said.pretty(1))) assertThat(read(text)).isEqualTo(said)
    }

    @Test fun `what can be understood in two ways is refused with its line`() {
        assertThat(refusal { read("{\"a\": {\"b\": 1,\n \"\\u0062\": 2}}") }).isEqualTo("the key b twice in line 2")
        for (number in listOf("1.0", "1e3", "-0", "9223372036854775808")) assertThat(refusal { read("[$number]") }).isEqualTo("$number is no whole number in line 1")
        for (text in listOf("", "{", "{\"a\": 1,}", "{'a': 1}", "{a: 1}", "[1 2]", "[01]", "[NaN]", "[TRUE]", "{} {}", "{}x", "// a\n{}", "[\"a\nb\"]", "[\"\\x\"]", "\"a")) refusal { read(text) }
        assertThat(refusal { read("{\n  \"a\": [1,\n  2\n}") }).contains(" at line 4 ")
        assertThrows<IllegalArgumentException> { readJson(byteArrayOf(0x22, 0xc3.toByte(), 0x22)) }
    }

    @Test fun `a value is of the kind that its reader wants`() {
        val said = readJsonObject("""{"text": "7", "number": 7, "flag": true, "none": null, "list": [{}], "table": {}, "texts": ["a"]}""".encodeToByteArray())
        assertThat(listOf(said.text("text"), said.number("number"), said.flag("flag"), said.table("table").size(), said.tables("list").size, said.texts("texts"))).containsExactly("7", 7L, true, 0, 1, listOf("a")).inOrder()
        assertThat(listOf(said["text"], said["number"], said["none"], said["other"]).map { it.textOrNull() }).containsExactly("7", null, null, null).inOrder()
        assertThat(refusal { said.number("text") }).isEqualTo("text is no number but \"7\"")
        assertThat(refusal { said.text("number") }).isEqualTo("number is no text but 7")
        assertThat(refusal { said.flag("other") }).isEqualTo("other is no true or false but missing")
        assertThat(refusal { said.tables("texts") }).isEqualTo("texts is no list of tables but [\"a\"]")
        for (wrong in listOf({ said.table("none") }, { said.texts("list") }, { said.tables("table") }, { said.text("none") })) refusal { wrong() }
        assertThat(refusal { readJsonObject("[]".encodeToByteArray()) }).isEqualTo("no table")
        assertThat(said["none"] to said["number"]).isEqualTo(JsonNull.INSTANCE to JsonPrimitive(7))
    }
}
