// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.theme

import com.google.gson.GsonBuilder
import com.google.gson.ToNumberPolicy
import java.math.BigDecimal
import org.lumen.generate.Refused

/** A value of tokens.json, [at] its place there. */
class Node(private val at: String, private val value: Any?) {
    operator fun get(name: String) = Node("$at.$name", (value as? Map<*, *>)?.get(name))
    val names: Set<String> get() = (value as? Map<*, *>).orEmpty().keys.map { it as String }.toSet()

    /** The values of a list, none if there is no list. */
    val list: List<Node> get() = if (value == null) emptyList() else (value as? List<*> ?: refuse("a list is needed")).mapIndexed { place, one -> Node("$at.$place", one) }
    val text: String get() = value as? String ?: refuse("a text is needed")
    val number: BigDecimal get() = numberOrNull ?: refuse("a number is needed")
    val numberOrNull: BigDecimal? get() = (value as? BigDecimal)?.stripTrailingZeros()

    /** The name of a constant. */
    val name: String get() = text.takeIf(UPPER::matches) ?: refuse("a constant is written in UPPER_CASE")

    /** An #AARRGGBB. */
    val colour: Int get() = COLOUR.matchEntire(text)?.let { it.groupValues[1].toLong(16).toInt() } ?: refuse("a colour is written #AARRGGBB")

    fun refuse(why: String): Nothing = throw Refused("tokens.json $at: $why, not $value")

    private companion object {
        val UPPER = Regex("[A-Z][A-Z0-9_]*")
        val COLOUR = Regex("#([0-9A-Fa-f]{8})")
    }
}

/**
 * The numbers of the look, each a class of Theme.java. Code sees only roles and variants of them, and where [stepsShown] the steps of their scale too. A variant that is not further than
 * [near] from its role is none: nobody would see it.
 */
enum class Kind(val annotation: String, val step: String, val near: BigDecimal = BigDecimal(2), val stepsShown: Boolean = false) {
    ALPHA("ThemeAlpha", "A", near = BigDecimal("0.03")), RADIUS("ThemeDimen", "R"), STROKE("ThemeDimen", "W", stepsShown = true), SPACE("ThemeDimen", "S"),
    ELEVATION("ThemeDimen", "E", stepsShown = true), SIZE("ThemeDimen", ""), MOTION("ThemeMs", "MS", stepsShown = true), FOCUS("ThemeScale", "");

    val key = name.lowercase()
    val type = key.replaceFirstChar(Char::uppercase)

    /** 1.5 is W1_5, an opacity of 0.08 is A08. */
    fun stepName(number: BigDecimal) = step + if (this == ALPHA) "%02d".format(number.movePointRight(2).toInt()) else number.toPlainString().replace('.', '_')
}

/** A number with a name: a role, or a variant of one. A role can stand for a constant of org.lumen.ui.Grid instead. [ladder]: white and black are wanted at this opacity as colours. */
class Place(val name: String, val number: BigDecimal?, val grid: String?, val doc: String, val role: String? = null, val ladder: List<String> = emptyList())
class Numbers(val kind: Kind, val doc: String, val steps: List<BigDecimal>, val places: List<Place>)

/** One text: [track] is the letter spacing in em, or in px of this size. */
data class Style(val size: Int, val weight: Int, val line: BigDecimal?, val track: BigDecimal?, val trackInPx: Boolean)
class TextPlace(val name: String, val style: Style, val doc: String, val role: String?)

class Colour(val name: String, val argb: Int, val doc: String)
class Face(val name: String, val family: String, val doc: String)
class Curve(val name: String, val points: List<BigDecimal>, val doc: String)

/** A value of the palette in one of the two themes: a colour, or the number of a shadow. */
class Shade(val value: Int, val isNumber: Boolean)
class Field(val name: String, val light: Shade, val dark: Shade)
class FieldGroup(val doc: String, val fields: List<Field>)

/** tools/theme/tokens.json, asked for every rule of tools/theme/DESIGN.md that a reader cannot see in it. */
class Tokens(text: String) {
    private val json = Node("", GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.BIG_DECIMAL).create().fromJson(text, Any::class.java))
    fun doc(part: String) = json[part]["doc"].text

    val colours = json["color"]["values"].list.map { row -> row.list.let { (name, colour, doc) -> Colour(name.name, colour.colour, doc.text) } }
    val palette = palette()

    val family = json["type"]["family"].text
    val faces = json["type"]["faces"].list.map { row -> row.list.let { (name, family, doc) -> Face(name.name, family.text, doc.text) } }
    val weights = json["type"]["weights"].list.associate { row -> row.list.let { (name, weight) -> weight.number.toInt() to name.name } }
    val sizes = rising(json["type"]["scale"])
    val lines = rising(json["type"]["lines"])
    val trackings = rising(json["type"]["tracking"])
    val texts = texts()

    val numbers = Kind.entries.associateWith(::numbers)
    val curves = json["curves"].list.map { row ->
        val (name, points, doc) = row.list
        Curve(name.name, points.list.map(Node::number).also { if (it.size != 4) points.refuse("a curve has four numbers") }, doc.text)
    }

    /** The resource files of xml.outputs. */
    val sheets = json["xml"]["outputs"].list

    private fun rising(scale: Node) = scale.list.map(Node::number).also { if (it.zipWithNext().any { (one, next) -> one >= next }) scale.refuse("a scale rises") }

    /** A variant is named after its role. */
    private fun <T> List<T>.roleOf(name: Node, role: Node, called: (T) -> String): T {
        if (!name.name.startsWith("${role.text}_")) name.refuse("a variant of ${role.text} begins with its name")
        return find { called(it) == role.text } ?: role.refuse("a role is needed")
    }

    private fun numbers(kind: Kind): Numbers {
        val from = json[kind.key]
        fun Node.checked() = number.also { if (kind == Kind.ALPHA && it.scale() > 2) refuse("an opacity has two decimals") }
        val steps = rising(from["scale"]).onEach { if (kind == Kind.ALPHA && it.scale() > 2) from["scale"].refuse("an opacity has two decimals") }
        fun ladder(options: Node?) = options?.get("ladder")?.list.orEmpty().map { it.text.also { base -> if (base !in LADDERS) it.refuse("WHITE or BLACK is needed") } }
        val roles = from["roles"].list.map { row ->
            val (name, value, doc) = row.list
            val number = if (value.numberOrNull == null) null else value.checked()
            if (kind == Kind.MOTION && number !in steps) value.refuse("a duration is a step of the scale")
            val grid = if (number != null) null else value["expr"].text.also { if (!GRID.matches(it)) value.refuse("a number or a constant of Grid is needed") }
            Place(name.name, number, grid, doc.text, ladder = ladder(row.list.getOrNull(3)))
        }
        // a copy of the stock keeps its value, even where that is the one of its role today
        val exact = from["exact"].list.map(Node::text)
        val variants = from["variants"].list.map { row ->
            val (name, role, value, where) = row.list
            val of = roles.roleOf(name, role, Place::name).number ?: role.refuse("a role with a number of its own is needed")
            if (exact.none { "_${it}_" in "_${name.text}_" } && (value.checked() - of).abs() <= kind.near) value.refuse("nobody sees the difference to the $of of ${role.text}: take the role")
            Place(name.name, value.number, null, where.text, role.text, ladder(row.list.getOrNull(4)))
        }
        return Numbers(kind, from["doc"].text, steps, roles + variants)
    }

    private fun style(size: Node, weight: Node, options: Node?): Style {
        if (size.number !in sizes) size.refuse("a size of type.scale is needed")
        if (weight.number.toInt() !in weights) weight.refuse("a weight of type.weights is needed")
        if (options != null && (options.names - setOf("line", "track")).isNotEmpty()) options.refuse("only line and track are known")
        val line = options?.get("line")?.numberOrNull?.also { if (it !in lines) options["line"].refuse("a height of type.lines is needed") }
        val track = options?.get("track")
        return Style(size.number.toInt(), weight.number.toInt(), line, track?.numberOrNull ?: track?.get("px")?.numberOrNull, track != null && track.numberOrNull == null)
    }

    private fun texts(): List<TextPlace> {
        val roles = json["text"]["roles"].list.map { row -> row.list.let { (name, size, weight, doc) -> TextPlace(name.name, style(size, weight, row.list.getOrNull(4)), doc.text, null) } }
        return roles + json["text"]["variants"].list.map { row ->
            val (name, role, size, weight, where) = row.list
            val style = style(size, weight, row.list.getOrNull(5))
            if (roles.roleOf(name, role, TextPlace::name).style == style) name.refuse("it looks as ${role.text}: take the role")
            TextPlace(name.name, style, where.text, role.text)
        }
    }

    /** A field can take the colour of one before it, as it is or at another opacity. */
    private fun palette(): List<FieldGroup> {
        val light = HashMap<String, Shade>()
        val dark = HashMap<String, Shade>()
        fun shade(value: Node, before: Map<String, Shade>): Shade {
            value.numberOrNull?.let { return Shade(it.toInt(), true) }
            if (value.names.isEmpty()) return Shade(value.colour, false)
            val base = before[value["ref"].text] ?: value.refuse("a field before this one is needed")
            return value["alpha"].numberOrNull?.let { Shade(atOpacity(it, base.value), false) } ?: base
        }
        return json["palette"]["groups"].list.map { group ->
            FieldGroup(group["doc"].text, group["fields"].list.map { row ->
                val (name, inLight, inDark) = row.list
                Field(name.text, shade(inLight, light).also { light[name.text] = it }, shade(inDark, dark).also { dark[name.text] = it })
            })
        }
    }

    companion object {
        val LADDERS = mapOf("WHITE" to 0xFFFFFF, "BLACK" to 0)
        private val GRID = Regex("Grid\\.[A-Z_]+")

        /** The colour at an opacity, rounded as Palette.alpha of the apps does it. */
        fun atOpacity(alpha: BigDecimal, colour: Int) = (Math.round(alpha.toFloat() * 255f) shl 24) or (colour and 0xFFFFFF)
    }
}
