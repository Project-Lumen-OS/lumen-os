// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.texts

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.ToolError

/** kt texts on a small tree with one app and the shared module: each way in which a text can be wrong. */
class AppTextsTest {
    @TempDir
    lateinit var tmp: Path
    private lateinit var g: File

    private fun put(rel: String, text: String) = File(g, rel).apply { parentFile.mkdirs(); writeText(text) }
    private fun xml(rows: List<String>) = "<resources>\n${rows.joinToString("\n")}\n</resources>\n"
    private fun file(app: String, language: String) = "apps/$app/res/values${if (language.isEmpty()) "" else "-$language"}/strings.xml"
    private fun string(name: String, text: String) = "<string name=\"$name\">$text</string>"
    private fun plural(vararg forms: String) = "<plurals name=\"days\">${forms.joinToString("") { "<item quantity=\"$it\">%1\$d d</item>" }}</plurals>"
    private fun shared(language: String) = xml(listOf(string("lumen_off", if (language.isEmpty()) "Off" else "off-$language")))
    private val slavic = arrayOf("one", "few", "many", "other")
    private fun forms(language: String) = when (language) {
        "", "de", "tr", "kk" -> arrayOf("one", "other")
        "ru", "uk", "be", "pl" -> slavic
        "fr", "es", "it", "pt", "pt-rBR" -> arrayOf("one", "many", "other")
        "ar" -> arrayOf("zero", "one", "two", "few", "many", "other")
        else -> arrayOf("other")
    }

    private val rows = HashMap<String, MutableList<String>>()

    @BeforeEach
    fun tree() {
        g = tmp.toFile()
        put(TextRules.NAMES, "# a note\nAndroid\nControl Center\nHDMI\t# a cable\nLumen\nPS5\n")
        put(TextRules.RULES, "# a note\nspelling\tcolour\tcolor\njargon\t\\bslots?\\b|слот\tslot\nforeign\tapps/keyboard/res/values/strings.xml\tof AOSP\nalone\tapps/viewer\tsmall\n")
        put(file("keyboard", ""), xml(listOf(string("far", "The Colour Of A Slot"))))
        for (language in Languages.all + "") {
            put(file("core/lumen-common-strings", language), shared(language))
            rows[language] = mutableListOf(string("head", if (language.isEmpty()) "Hello %1\$s" else "$language %1\$s"), plural(*forms(language)))
        }
        rows.getValue("") += listOf(string("off", "@string/lumen_off"), "<string name=\"id\" translatable=\"false\">SLOT_X</string>".replace("SLOT_X", "x-1"))
    }

    /** What the check says with the rows of the app as they are now. */
    private fun found(): List<String> {
        for ((language, own) in rows) put(file("a", language), xml(own))
        return AppTexts.check(g).first
    }

    private fun one(word: String) = found().let { assertWithMessage(it.joinToString("\n")).that(it).hasSize(1); assertThat(it[0]).contains(word) }

    @Test
    fun aCompleteTreeIsGreen() = assertThat(found()).isEmpty()

    @Test
    fun aTextIsThereInEveryLanguage() {
        rows.getValue("ru").removeAt(0)
        one("values-ru/strings.xml: missing: head")
    }

    @Test
    fun aLanguageWithoutTheFileMissesAllOfIt() {
        rows.remove("ja")
        one("values-ja/strings.xml: missing: head days")
    }

    @Test
    fun aTranslationHasThePlaceholdersOfTheEnglish() {
        rows.getValue("de")[0] = string("head", "de %1\$d")
        one("head: has other placeholders")
        rows.getValue("de")[0] = string("head", " ")
        one("head: is empty")
    }

    @Test
    fun aPluralHasTheFormsOfItsLanguage() {
        rows.getValue("ru")[1] = plural("one", "other")
        one("the language needs one few many other")
    }

    @Test
    fun arabicSaysOneDayWithoutANumber() {
        rows.getValue("ar")[1] = plural(*forms("ar")).replace("\"one\">%1\$d d", "\"one\">day").replace("\"two\">%1\$d d", "\"two\">days")
        assertThat(found()).isEmpty()
        rows.getValue("ar")[1] = plural(*forms("ar")).replace("\"few\">%1\$d d", "\"few\">days")
        one("days: has other placeholders")
    }

    @Test
    fun aListHasAsManyItemsAsTheEnglish() {
        for ((language, own) in rows) own += "<string-array name=\"list\"><item>$language</item>${if (language == "ko") "" else "<item>b</item>"}</string-array>"
        one("list: has 1 items, the English 2")
    }

    @Test
    fun anAliasStandsInTheEnglishAlone() {
        rows.getValue("fr") += string("off", "@string/lumen_off")
        one("off: an alias or a fixed text stands in values/ alone")
        rows.getValue("fr").removeLast()
        rows.getValue("fr") += string("gone", "x")
        one("gone: there is no such English text")
    }

    @Test
    fun anAliasNamesAText() {
        rows.getValue("") += string("on", "@string/lumen_on")
        one("on: there is no text lumen_on")
    }

    @Test
    fun aQuotationMarkHasABackslash() {
        rows.getValue("it")[0] = string("head", "\"%1\$s\"")
        one("head: a quotation mark")
        rows.getValue("it")[0] = string("head", "\\\"%1\$s\\\"")
        assertThat(found()).isEmpty()
    }

    @Test
    fun aLanguageThatLumenDoesNotSpeakIsNamed() {
        rows["fi"] = mutableListOf(string("head", "fi %1\$s"))
        one("no language of Lumen OS")
    }

    @Test
    fun nobodyReadsAboutTheMachinery() {
        rows.getValue("ru")[0] = string("head", "Слоты %1\$s")
        one("slot, a word that nobody shall have to know")
        rows.getValue("ru")[0] = string("head", "ru %1\$s")
        rows.getValue("") += "<string name=\"fixed\" translatable=\"false\">slot b</string>"
        one("fixed: slot")
    }

    @Test
    fun aCharacterIsNoIcon() {
        for (mark in listOf("✓", "⚙", "\uD83D\uDE00")) {
            rows.getValue("pl")[0] = string("head", "$mark %1\$s")
            one("the character $mark")
        }
        rows.getValue("pl")[0] = string("head", "← 3840 × 2160 · %1\$s…")
        assertThat(found()).isEmpty()
    }

    @Test
    fun noTextHasALongDash() {
        rows.getValue("uk")[0] = string("head", "%1\$s — uk")
        one("head: a long dash")
    }

    private val wording by lazy { Wording(TextRules.read(g)) }

    @Test
    fun theEnglishIsAmerican() {
        assertThat(wording.english("Wall colour").single()).contains("American is color")
        assertThat(wording.english("The slot of %1\$s, see https://colour.example.com/colour")).isEmpty()
    }

    @Test
    fun aLabelHasOneCapital() {
        assertThat(wording.english("Projection Brightness").single()).contains("\"Brightness\": a label has one capital")
        for (good in listOf("Projection brightness", "Lumen on Android", "Use PS5 mode", "Input: Auto", "Open the Control Center", "Press “Continue”", "One is on. Two is off", "This Is A Sentence.", "The Words Of A Line That Has More Than Seven Of Them"))
            assertWithMessage(good).that(wording.english(good)).isEmpty()
    }

    @Test
    fun capitalsAreAKnownAbbreviation() {
        assertThat(wording.english("The IRIS is open.").single()).contains("\"IRIS\" in capitals")
        assertThat(wording.english("Over HDMI in 3D, 4K or 24P.")).isEmpty()
    }

    @Test
    fun oneTextStandsOnce() {
        for ((language, own) in rows) own += string("nothing", if (language.isEmpty()) "Off" else "off-$language")
        one("\"Off\" stands 2 times with the same translations: apps/a:nothing apps/core/lumen-common-strings:lumen_off")
        // The same word with another meaning.
        rows.getValue("de")[2] = string("nothing", "Kein")
        assertThat(found()).isEmpty()
        assertThat(Copies(TextTree.read(g), TextRules.read(g)).others()).containsExactly("Off\tapps/a:nothing apps/core/lumen-common-strings:lumen_off\tde")
    }

    @Test
    fun anAppWithoutTheModuleRepeatsAText() {
        for (language in Languages.all + "") put(file("viewer", language), shared(language))
        assertThat(found()).isEmpty()
    }

    @Test
    fun aRuleIsWhole() {
        put(TextRules.RULES, "spelling\tcolour\n")
        assertThrows(ToolError::class.java) { found() }
        put(TextRules.RULES, "foreign\tapps/gone/res/values/strings.xml\twhy\n")
        assertThat(found()).contains("${TextRules.RULES}: there is no apps/gone/res/values/strings.xml")
    }

    @Test
    fun aFileThatIsNoXmlEndsTheCheck() {
        put(file("a", ""), "<resources><string name=\"a\">x</resources>")
        assertThrows(ToolError::class.java) { AppTexts.check(g) }
        g.resolve("apps").deleteRecursively()
        assertThrows(ToolError::class.java) { AppTexts.check(g) }
    }
}
