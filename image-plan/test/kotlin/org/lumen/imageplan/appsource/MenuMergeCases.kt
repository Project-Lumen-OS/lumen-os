// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

import org.lumen.imageplan.ProjectorMenu
import org.lumen.imageplan.rejects

// The layers of a menu are neutral. What is made of them stands below, written by hand.

private const val BASE = "devices/_menu/base.menu.json"
private const val LINE = "vendors/neutral/line.menu.json"
private const val OWN = "devices/neutral/menu.json"

private val layers = mapOf(
    BASE to """{"schema": 2, "note": "wide", "model_rows": ["x"], "features": {"a": {"n": 1}, "b": {}, "c": {"list": [1, -20, true, null]}}, "hints": {"b": "pic", "a": "pic"}, "keys": {"eye_gear_short": "e", "gear_long": "l"}, "pending": []}""",
    LINE to """{"include": "$BASE", "features": {"b": {"n": 2}, "d": {"note": "found in a tree"}, "e": {"t": "\u00e4\u0001 \"q\" \\ \/"}}, "after": {"d": "a"}, "off": {"c": "not here"}, "hints": {"a": null}, "keys": {"gear_short": "s"},
        "sections": {"picture": {"groups": [["b", "d"], ["a"]], "stock": "tree"}}, "note": "line"}""",
    OWN to """{"include": "$LINE", "model": "N", "off": {"b": "no such panel"}, "sections": {"picture": {"stock": "own tree"}}, "game_menu": {"note": "n", "enabled": true}}""")

/** Written by hand. */
private val merged = """
    {
      "schema": 2,
      "device": "neutral",
      "model": "N",
      "features": {
        "a": {"n": 1},
        "d": {},
        "e": {"t": "ä\u0001 \"q\" \\ /"}
      },
      "hints": {},
      "keys": {"gear_short": "s", "gear_long": "l", "eye_gear_short": "e"},
      "game_menu": {"enabled": true},
      "sections": {
        "picture": {
          "stock": "own tree",
          "groups": [
            ["b", "d"],
            ["a"]
          ]
        }
      },
      "pending": []
    }
""".trimIndent() + "\n"

private fun menu(change: Map<String, String> = emptyMap()) = ProjectorMenu.text(OWN) { name -> (layers + change)[name]?.encodeToByteArray() ?: throw IllegalArgumentException("no $name") }

internal fun mergedMenu() = check(menu() == merged) { menu() }

internal fun menuRows() {
    fun rows(vararg off: Pair<String, String>) = ProjectorMenu.rows(OWN) { name -> off.fold(layers.getValue(name)) { text, (old, new) -> text.replace(old, new) }.encodeToByteArray() }
    for ((off, state) in listOf("\"no such panel\"" to ProjectorMenu.Off.ABSENT, """{"state": "unread", "why": "no such panel"}""" to ProjectorMenu.Off.UNREAD)) rows("\"no such panel\"" to off).run {
        check(on == setOf("a", "d", "e") && this.off == mapOf("b" to ProjectorMenu.Reason(state, "no such panel"), "c" to ProjectorMenu.Reason(ProjectorMenu.Off.ABSENT, "not here")))
    }
    // A reason in a wide layer is about every model whose layers neither give the row nor say another one, and rows can share it. It takes nothing out of the menu.
    val wide = "\"features\": {\"a\"" to "\"off\": {\"d g h\": \"nobody has it\"}, \"features\": {\"a\""
    rows(wide, "{\"b\": \"no such panel\"}" to "{\"b\": \"no such panel\", \"g\": \"it is under b\"}").run {
        check(on == setOf("a", "d", "e") && off.mapValues { it.value.why } == mapOf("b" to "no such panel", "c" to "not here", "g" to "it is under b", "h" to "nobody has it"))
    }
    check(menu(mapOf(BASE to layers.getValue(BASE).replace(wide.first, wide.second))) == merged)
}

internal fun refusedMenus() {
    fun line(vararg changes: Pair<String, String>) = mapOf(LINE to changes.fold(layers.getValue(LINE)) { text, (old, new) -> check(old in text); text.replace(old, new) })
    fun own(old: String, new: String) = mapOf(OWN to layers.getValue(OWN).replace(old, new).also { check(it != layers[OWN]) })
    for ((change, reason) in listOf(
        line("""{"n": 2}""" to "{}") to "$LINE: features.b repeats the inherited value",
        line("""{"gear_short": "s"}""" to """{"gear_long": "l"}""") to "$LINE: keys.gear_long repeats the inherited value",
        line(""""note": "line"""" to """"note": "wide"""") to "$LINE: note repeats the inherited value",
        own("own tree", "tree") to "$OWN: sections.picture.stock repeats the inherited one",
        own("no such panel", " ") to "$OWN: off b needs its reason",
        own(""""no such panel"""", "true") to "$OWN: off b needs its reason",
        own(""""no such panel"""", """{"state": "adapter"}""") to "$OWN: off b needs its reason",
        own(""""no such panel"""", """{"state": "absent", "why": "x"}""") to "$OWN: off b: a table has the state adapter or unread and its reason, and nothing else",
        own(""""no such panel"""", """{"state": "adapter", "why": "x", "note": "y"}""") to "$OWN: off b: a table has the state adapter or unread and its reason, and nothing else",
        own("{\"b\": \"no such panel\"}", "{\"c\": \"not here\"}") to "$OWN: off c repeats the inherited reason",
        own("{\"b\": ", "{\"b c b\": ") to "$OWN: off b twice",
        line(""""off": {"c": """ to """"off": {"d": """) to "$LINE: off d, a row that this layer gives",
        mapOf(BASE to """{"include": "$OWN"}""") to "$OWN: include cycle",
        own(""""include": "$LINE", "model": "N"""", """"model": "N", "include": "$LINE"""") to "$OWN: include must be the first key",
        own("line.menu", "none.menu") to "no vendors/neutral/none.menu.json",
        line("""{"d": "a"}""" to """{"b": "a"}""") to "$LINE: after.b: only a row that this layer adds gets a place",
        line("""{"d": "a"}""" to """{"d": "z"}""") to "$LINE: after.d: z is no row here",
        own(""""off": {"b": "no such panel"}""", """"after": {"x": "a"}""") to "$OWN: after without features",
        line("""{"a": null}""" to """{"z": null}""") to "$LINE: hints.z: null takes an inherited key away, and there is none",
        line(""""note": "line"""" to """"device": "x"""") to "$LINE: device belongs into the layer of the model",
        line(""""note": "line"""" to """"model_rows": []""") to "$LINE: model_rows is a list of the widest layer",
        line(""""note": "line"""" to """"notes": "line"""") to "$LINE: unknown key notes",
        line(""""picture"""" to """"network"""") to "$LINE: sections.network: only the stock order of keystone and picture is data of a model",
        own(""""stock": "own tree"""", """"rows": []""") to "$OWN: sections.picture.rows: unknown",
        own(""""model": "N"""", """"model": "N", "model": "N"""") to "$OWN: the key model twice in line 1",
        own(""""model": "N"""", """"model": "NEUTRAL"""") to "$OWN: model repeats the inherited value",
        own("true", "1.50") to "$OWN: 1.50 is no whole number in line 1",
    )) rejects(reason) { menu(change) }
}
