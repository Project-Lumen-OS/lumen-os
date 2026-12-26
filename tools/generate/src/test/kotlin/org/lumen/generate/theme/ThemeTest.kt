// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.theme

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.generate.Refused
import org.lumen.generate.Tree

/** What becomes of tokens.json, and what it must not say, with a small look of its own. */
class ThemeTest {
    @TempDir lateinit var root: File

    private val look = """{
        "palette": {"doc": "Two sets.", "groups": [
            {"doc": "Text.", "fields": [["text1", "#FF211C13", "#FFF2F4F7"], ["shadowY", 18, 26]]},
            {"doc": "The menu.", "fields": [["menuMute", {"ref": "text1", "alpha": 0.68}, "#8FF4F4F6"], ["menuInk", {"ref": "text1"}, {"ref": "text1"}]]}]},
        "color": {"doc": "Fixed colours.", "values": [["INK", "#FF0E1116", "Text on white."]]},
        "alpha": {"doc": "Opacity.", "scale": [0, 0.08, 0.7, 1], "exact": ["STOCK"],
            "roles": [["MUTED", 0.7, "Quiet text.", {"ladder": ["WHITE", "BLACK"]}], ["LINE", 0.1, "A line."]], "variants": [["LINE_CLOCK", "LINE", 0.2, "ClockView", {"ladder": ["WHITE"]}]]},
        "type": {"doc": "Text: Inter.", "family": "fonts/Inter.ttf", "faces": [["MONO", "monospace", "Logs."]], "scale": [20, 24, 36], "lines": [1.18, 1.5], "tracking": [0.42],
            "weights": [["THIN", 200], ["BOLD", 700]]},
        "text": {"doc": "The text roles.", "roles": [["BODY", 24, 200, "Body text."], ["TITLE", 36, 700, "A title.", {"line": 1.5, "track": {"px": -0.5}}]], "variants": [["BODY_LOG", "BODY", 20, 200, "LogView"]]},
        "radius": {"doc": "Corners.", "scale": [20], "roles": [["CARD", 20, "A card."]]},
        "stroke": {"doc": "Lines.", "scale": [1.5, 3], "roles": [["RING", 3, "The focus ring."]]},
        "space": {"doc": "Gaps.", "scale": [2, 24], "exact": ["STOCK"], "roles": [["GAP", 24, "Between two rows."], ["SAFE", {"expr": "Grid.SAFE_Y"}, "The safe height."]],
            "variants": [["GAP_STOCK", "GAP", 24, "a copy of the stock"], ["GAP_KEYS", "GAP", 17.34, "KeyView"]]},
        "elevation": {"doc": "Shadows.", "scale": [4], "roles": []},
        "size": {"doc": "Sizes.", "roles": [["ROW", 84, "A row."]]},
        "motion": {"doc": "Durations.", "scale": [160, 320], "roles": [["FOCUS", 160, "A focus arriving."]]},
        "curves": [["SPRING", [0.3, 1.45, 0.55, 1], "A small overshoot."]],
        "focus": {"doc": "Focus scales.", "roles": [["CARD", 1.06, "A card."]]},
        "xml": {"outputs": [
            {"path": "res/interpolator/spring.xml", "curve": "SPRING"},
            {"path": "res/values/look.xml", "about": "What the layouts read.", "values": [["dimen", "gap", "Space.S24", "a gap"]]}]}
    }"""

    private fun make(look: String): Map<String, String?> { File(root, Theme.TOKENS).apply { parentFile.mkdirs() }.writeText(look); return Theme.make(Tree(root)) }
    private fun Map<String, String?>.of(name: String) = entries.single { it.key.endsWith("/$name") }.value!!
    private fun changed(old: String, new: String) = look.also { assertThat(it).contains(old) }.replace(old, new)
    private fun refuse(why: String, old: String, new: String) { val wrong = assertThrows<Refused>("$old to $new") { make(changed(old, new)) }; assertThat(wrong).hasMessageThat().contains(why) }
    private fun xml(kind: String, constant: String) = make(changed("""["dimen", "gap", "Space.S24", "a gap"]""", """["$kind", "it", "$constant", "for this"]""")).of("look.xml").lines().first { "name=\"it\"" in it }.trim()

    @Test fun `a role, a variant and a step become constants`() {
        val java = make(look).of("Theme.java")
        for (line in listOf(
            "@ThemeColor public static final int INK = 0xFF0E1116;", "@ThemeColor public static final int WHITE_MUTED = 0xB3FFFFFF;", "@ThemeColor public static final int BLACK_MUTED = 0xB3000000;",
            "@ThemeColor public static final int WHITE_LINE_CLOCK = 0x33FFFFFF;", "@ThemeAlpha public static final float MUTED = 0.7f;", "public static final String MONO = \"monospace\";",
            "/** Body text. (24 px, thin 200) */", "public static final TextStyle BODY = new TextStyle(24, Weight.THIN);", "/** Variant of BODY: LogView (20 px, thin 200) */",
            "/** A title. (36 px, bold 700, line 1.5, tracking -0.5 px) */", "public static final TextStyle TITLE = new TextStyle(36, Weight.BOLD, 1.5f, -0.5f / 36f);",
            "@ThemeDimen public static final int CARD = 20;", "@ThemeDimen public static final float W1_5 = 1.5f;", "/** The focus ring. (= W3) */", "/** Variant of GAP: KeyView. */",
            "@ThemeDimen public static final float GAP_KEYS = 17.34f;", "@ThemeDimen public static final int SAFE = org.lumen.ui.Grid.SAFE_Y;", "/** A focus arriving. (= MS160) */",
            "@ThemeScale public static final float CARD = 1.06f;")) assertThat(java).contains("        $line\n")
        // with a second name for a number a screen could write 24 as S24
        assertThat(java).doesNotContainMatch(" (?:S|R|T|A)\\d+ = ")
        assertThat(make(look).of("Curves.java")).contains("Interpolator SPRING = new PathInterpolator(0.3f, 1.45f, 0.55f, 1f);")
    }

    @Test fun `a field of the palette takes the colour of another one at its opacity`() {
        val java = make(look).of("Palette.java")
        assertThat(java).contains("        return new Palette(false, new int[] {\n                0xFF211C13, 18, 0xAD211C13, 0xFF211C13,\n")
        assertThat(java).contains("        return new Palette(true, new int[] {\n                0xFFF2F4F7, 26, 0x8FF4F4F6, 0xFFF2F4F7,\n")
        assertThat(java).contains("    /** Text. */\n    public final int text1, shadowY;\n")
    }

    @Test fun `an opacity is rounded as the apps do it`() {
        for ((alpha, byte) in listOf("0.1" to 26, "0.5" to 128, "0.95" to 242, "1" to 255, "0" to 0)) assertWithMessage(alpha).that(Tokens.atOpacity(alpha.toBigDecimal(), 0) ushr 24).isEqualTo(byte)
    }

    @Test fun `a resource has the unit of its kind`() {
        assertThat(make(look).of("spring.xml")).contains("android:controlX1=\"0.3\" android:controlY1=\"1.45\" android:controlX2=\"0.55\" android:controlY2=\"1\"")
        for ((kind, constant, line) in listOf(
            Triple("dimen", "Space.S24", "<dimen name=\"it\">12dp</dimen>"), Triple("dimen", "Space.GAP_KEYS", "<dimen name=\"it\">8.67dp</dimen>"), Triple("dimen", "Type.T36", "<dimen name=\"it\">18sp</dimen>"),
            Triple("dimen", "Text.TITLE", "<dimen name=\"it\">18sp</dimen>"), Triple("px", "Type.T36", "<dimen name=\"it\">36px</dimen>"),
            Triple("color", "Color.WHITE_A70", "<color name=\"it\">#B3FFFFFF</color>"), Triple("color", "dark.text1", "<color name=\"it\">#FFF2F4F7</color>"),
            Triple("color", "light.text1@Alpha.A08", "<color name=\"it\">#14211C13</color>"), Triple("integer", "Weight.THIN", "<integer name=\"it\">200</integer>"),
            Triple("float", "Alpha.A70", "<item name=\"it\" format=\"float\" type=\"dimen\">0.7</item>"), Triple("float", "Type.TRACK0_42", "<item name=\"it\" format=\"float\" type=\"dimen\">0.42</item>"),
            Triple("float", "Type.L1_18", "<item name=\"it\" format=\"float\" type=\"dimen\">1.18</item>"), Triple("string", "Type.MONO", "<string name=\"it\" translatable=\"false\">monospace</string>")))
            assertThat(xml(kind, constant)).isEqualTo(line)
    }

    @Test fun `a resource that takes no value of its kind is refused`() {
        for ((kind, constant) in listOf("dimen" to "Space.S25", "color" to "Space.S24", "dimen" to "Color.INK", "dimen" to "Type.MONO", "dimen" to "Type.L1_18", "px" to "Color.INK", "integer" to "Space.S24", "float" to "Weight.BOLD",
            "string" to "Space.S24", "color" to "light.shadowY", "color" to "light.text1@Space.S2", "color" to "light.text1@Alpha.A33", "color" to "light.text1@Type.L1_18", "dimen" to "Space.S24@Alpha.A70", "bool" to "Weight.BOLD"))
            assertThrows<Refused>("$kind $constant") { xml(kind, constant) }
        refuse("a curve is needed", "\"curve\": \"SPRING\"", "\"curve\": \"BOUNCE\"")
    }

    @Test fun `a role that is not of its scale is refused`() {
        refuse("a size of type.scale", "[\"BODY\", 24, 200", "[\"BODY\", 25, 200")
        refuse("a weight of type.weights", "[\"BODY\", 24, 200", "[\"BODY\", 24, 455")
        refuse("a height of type.lines", "\"line\": 1.5", "\"line\": 1.77")
        refuse("only line and track", "\"line\": 1.5", "\"height\": 1.5")
        refuse("a step of the scale", "[\"FOCUS\", 160", "[\"FOCUS\", 161")
        refuse("a scale rises", "\"scale\": [2, 24]", "\"scale\": [24, 2]")
        refuse("a scale rises", "\"scale\": [2, 24]", "\"scale\": [2, 2]")
        refuse("two decimals", "\"scale\": [0, 0.08", "\"scale\": [0, 0.085")
        refuse("two decimals", "0.2, \"ClockView\"", "0.205, \"ClockView\"")
        refuse("four numbers", "[0.3, 1.45, 0.55, 1]", "[0.3, 1.45, 1]")
    }

    @Test fun `a role names a number or a constant of the grid, and never code`() = refuse("constant of Grid", "Grid.SAFE_Y", "System.exit(1)")

    @Test fun `a variant is a place that differs from its role, and has its name`() {
        refuse("take the role", "[\"GAP_KEYS\", \"GAP\", 17.34", "[\"GAP_KEYS\", \"GAP\", 24")
        refuse("take the role", "[\"GAP_KEYS\", \"GAP\", 17.34", "[\"GAP_KEYS\", \"GAP\", 26")
        refuse("take the role", "0.2, \"ClockView\"", "0.13, \"ClockView\"")
        refuse("take the role", "[\"BODY_LOG\", \"BODY\", 20", "[\"BODY_LOG\", \"BODY\", 24")
        refuse("begins with its name", "\"GAP_KEYS\"", "\"KEYS\"")
        refuse("begins with its name", "\"BODY_LOG\"", "\"LOG\"")
        refuse("a role is needed", "[\"GAP_KEYS\", \"GAP\"", "[\"ROOM_KEYS\", \"ROOM\"")
        refuse("a number of its own", "[\"GAP_KEYS\", \"GAP\"", "[\"SAFE_KEYS\", \"SAFE\"")
    }

    @Test fun `a name and a colour have their form`() {
        refuse("UPPER_CASE", "\"MONO\"", "\"bad name\"")
        refuse("UPPER_CASE", "[\"CARD\", 20", "[\"card\", 20")
        refuse("#AARRGGBB", "#FF0E1116", "#0E1116")
        refuse("a field before this one", "[\"text1\", \"#FF211C13\"", "[\"text1\", {\"ref\": \"menuInk\"}")
        refuse("WHITE or BLACK", "[\"WHITE\", \"BLACK\"]", "[\"GREY\"]")
    }
}
