// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.theme

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.generate.theme.RawValues.What
import org.lumen.generate.theme.RawValues.What.*

/** Which numbers of a screen are values of the look, and which are not. */
class RawValuesTest {
    @TempDir lateinit var root: File

    private fun java(body: String, file: String = "apps/x/src/org/x/A.java", taken: Map<String, Map<Int, What>> = emptyMap()) = RawJava(file, "import android.view.View;\n$body", taken)
    private fun found(body: String, file: String = "apps/x/src/org/x/A.java", taken: Map<String, Map<Int, What>> = emptyMap()) = java(body, file, taken).found.map { it.what to it.value }

    @Test fun `each kind of raw value is found, on its line`() {
        val all = """
            class A { void f(TextView t, GradientDrawable g, View v) {
                t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 22);
                g.setCornerRadius(px(24));
                g.setColor(0xFF112233);
                v.animate().setDuration(300).setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
                v.setAlpha(0.5f); paint.setAlpha(128);
                lp.leftMargin = 12;
                int f = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
                v.setPadding(0, 8,
                    0, 6);
                t.setTypeface(Typeface.create(face, 1)); MenuStyle.text(c, 22, 600, ink); int c = Color.rgb(1, 2, 3);
            } }"""
        assertThat(java(all).found.map { Triple(it.line, it.what, it.value) }).containsExactly(
            Triple(4, TEXT_SIZE, "22"), Triple(5, RADIUS, "24"), Triple(6, COLOUR, "#FF112233"), Triple(7, TIME, "300"), Triple(7, CURVE, "Path(0.2,0,0,1)"),
            Triple(8, OPACITY, "0.5"), Triple(8, OPACITY, "128 of 255"), Triple(9, SPACING, "12"), Triple(10, WINDOW, "FLAG_NOT_TOUCHABLE"), Triple(11, SPACING, "8"), Triple(11, SPACING, "6"),
            Triple(13, FACE, "Typeface.create"), Triple(13, TEXT_SIZE, "22"), Triple(13, FACE, "weight 600"), Triple(13, COLOUR, "Color.rgb(1,2,3)"))
    }

    @Test fun `a constant of the theme, nothing, all and a half are no raw values`() {
        assertThat(found("class A { void f() { v.setAlpha(1f); v.setPadding(0, px(Theme.Space.CARD_PAD_V), 0, 0); g.setCornerRadius(px(Theme.Radius.CARD) / 2f); p.setAlpha(255); } }")).isEmpty()
        assertThat(found("class A { /* v.setAlpha(0.5f); */ // v.setAlpha(0.5f)\n}")).isEmpty()
        assertWithMessage("a flag and not a colour").that(found("class A { static final int FLAG = 0x80000000; }")).isEmpty()
    }

    @Test fun `a line with its reason stays, and only that line`() {
        assertThat(found("class A { int qr = 0xFFFFFFFF; // theme: the QR code needs white\n}")).isEmpty()
        assertThat(found("class A { void f(View v) { v.animate().setDuration(1234); // theme: the vendor's timing\n} }")).isEmpty()
        assertThat(found("class A { // theme: the QR code needs white\n int qr = 0xFFFFFFFF;\n}")).containsExactly(COLOUR to "#FFFFFFFF")
    }

    @Test fun `the name of a constant says what it is`() {
        assertThat(found("final class FooStyle { static final int TITLE_SIZE = 30, PAD = 12,\n CORNER_RADIUS = 20; }")).containsExactly(TEXT_SIZE to "30", SPACING to "12", RADIUS to "20")
        assertWithMessage("a time is no gap, and one that waits for a key moves nothing").that(found("""class A {
            static final long MIN_STEP_GAP_MS = 150, SLIDER_GUARD_MS = 800, FOCUS_LOST_MS = 300, AUDIO_FADE_MS = 900;
            static final long PANEL_FADE_MS = 280; }""")).containsExactly(TIME to "280")
    }

    @Test fun `a number at a parameter that takes a value of the theme is one`() {
        val taken = RawValues.parameters(listOf("class Brush { static void fill(Canvas c, @ThemeColor int c, @ThemeDimen float r) {} void none(int a) {} }"))
        assertThat(taken).isEqualTo(mapOf("Brush.fill" to mapOf(1 to COLOUR, 2 to SIZE)))
        // a line about a key, where a hex number alone is no colour
        assertThat(found("class A { void f() { Brush.fill(KEY, 0xFF000000, 12); } }")).isEmpty()
        assertThat(found("class A { void f() { Brush.fill(KEY, 0xFF000000, 12); } }", taken = taken)).containsExactly(COLOUR to "#FF000000", SIZE to "12")
    }

    @Test fun `a class that draws nothing has none, unless it keeps measures`() {
        val measures = "class A { static final int PAD = 12; }"
        assertThat(RawJava("apps/x/src/A.java", measures, emptyMap()).found).isEmpty()
        assertThat(RawJava("apps/x/src/PageStyle.java", measures, emptyMap()).found).hasSize(1)
    }

    @Test fun `a resource file has them too`() {
        val file = """
            <shape xmlns:android="http://schemas.android.com/apk/res/android">
                <corners android:radius="12dp" />
                <solid android:color="#FF202020" />
                <stroke android:width="2dp" android:color="@color/lumen_dark_panel" />
                <!-- <padding android:left="4dp"
                    android:paddingTop="4dp" /> -->
                <solid android:color="#FFFFFFFF" /> <!-- theme: a QR card -->
            </shape>
            <dimen name="gap">8dp</dimen><dimen name="hint_text">12sp</dimen><color name="ink">#abc</color>"""
        fun ask(text: String) = RawXml("apps/x/res/a.xml", text).found.map { Triple(it.line, it.what, it.value) }
        assertThat(ask(file)).containsExactly(Triple(3, RADIUS, "12dp"), Triple(4, COLOUR, "#FF202020"), Triple(5, STROKE, "2dp"), Triple(10, SPACING, "8dp"), Triple(10, TEXT_SIZE, "12sp"), Triple(10, COLOUR, "#FFAABBCC"))
        assertWithMessage("the drawing of a vector").that(ask("<vector><path android:fillColor=\"#FFFFFFFF\" android:strokeWidth=\"2\" android:fillAlpha=\"0.4\"/></vector>")).isEmpty()
    }

    @Test fun `the theme, tests, translations and what others wrote are not asked`() {
        assertThat(listOf("apps/home/src/org/lumen/home/RowView.java", "apps/home/res/layout/row.xml", "vendors/xgimi/hal/gmpf/src/A.java", "apps/home/res/values-night/colors.xml").filterNot(RawValues::asked)).isEmpty()
        assertThat(listOf("apps/core/lumen-ui/src/org/lumen/ui/theme/Ui.java", "apps/home/test/java/RowTest.java", "apps/home/res/values-ru/strings.xml", "apps/home/res/values/strings_row.xml", "apps/home/res/values-b+sr+Latn/a.xml",
            "apps/home/AndroidManifest.xml", "apps/home/assets/res/a.xml", "apps/sdk/A.java").filter(RawValues::asked)).isEmpty()
    }

    @Test fun `the guard names the file, the line and the value, and does not ask what the theme writes`() {
        fun file(name: String, text: String) = File(root, name).run { parentFile.mkdirs(); writeText(text) }
        file("tools/theme/tokens.json", """{"palette": {"doc": "", "groups": [{"doc": "", "fields": [["ink", "#FF000000", "#FFFFFFFF"]]}]}, "color": {"doc": "", "values": []}, "type": {"doc": "", "family": ""}, "text": {"doc": ""},
            ${listOf("alpha", "radius", "stroke", "space", "elevation", "size", "motion", "focus").joinToString("") { "\"$it\": {\"doc\": \"\", \"scale\": [0, 1]}, " }}
            "xml": {"outputs": [{"path": "apps/x/res/values/look.xml", "about": "It.", "values": []}]}}""")
        file("apps/x/res/values/look.xml", "<dimen name=\"gap\">12dp</dimen>")
        file("apps/x/res/values/dimens.xml", "<dimen name=\"gap\">12dp</dimen>")
        file("apps/x/src/A.java", "import android.view.View;\nclass A { Object f() { return Inter.of(c, Theme.Weight.BOLD, 20); } }")
        file("apps/core/lumen-ui/src/org/lumen/ui/theme/Ui.java", "class Ui { static void fill(@ThemeColor int c) { p.setAlpha(0.5f); } }")
        assertThat(RawValues().apply(root, emptyList())).containsExactly(
            "apps/x/res/values/dimens.xml:1: the spacing 12dp is not of the theme. Take a role of it (tools/theme/DESIGN.md)",
            "apps/x/src/A.java:2: Theme.Weight.BOLD alone. Take a role of Theme.Text, which has its weight")
    }
}
