// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ResourceNamesTest {
    @TempDir
    lateinit var dir: File

    private fun values(folder: String, vararg rows: String) = dir.put("$folder/a.xml", "<resources>${rows.joinToString("")}</resources>")

    @Test
    fun `every name of the folders gets one id`() {
        values("res/values", """<string name="title">A</string>""", """<style name="Theme.Store"/>""", """<item type="id" name="row"/>""",
            """<string-array name="days"><item>one</item></string-array>""")
        values("res/values-de", """<string name="title">B</string>""")
        values("other/values", """<string name="body">C</string>""")
        dir.put("res/drawable/icon.xml", """<vector android:id="@+id/part"/>""")
        dir.put("res/drawable-xhdpi/shot.9.png", "")
        val names = ResourceNames.of(listOf(File(dir, "res"), File(dir, "other")))
        assertEquals(mapOf("array" to setOf("days"), "drawable" to setOf("icon", "shot"), "id" to setOf("part", "row"),
            "string" to setOf("body", "title"), "style" to setOf("Theme_Store")), names)
        val source = ResourceNames.source("org.example", names)
        assertTrue(source.startsWith("package org.example;\n"))
        assertTrue("int body = 0x7f040000;" in source && "int title = 0x7f040001;" in source && "int icon = 0x7f020000;" in source, source)
    }

    @Test
    fun `a styleable is a list and the places in it`() {
        values("res/values", """<declare-styleable name="Row"><attr name="tone" format="color"/><attr name="android:text"/></declare-styleable>""")
        val names = ResourceNames.of(listOf(File(dir, "res")))
        assertEquals(setOf("tone"), names["attr"])
        val source = ResourceNames.source("org.example", names)
        assertTrue("int[] Row = new int[2];" in source && "int Row_android_text = 0;" in source && "int Row_tone = 1;" in source, source)
    }

    @Test
    fun `an R is made for each package that somebody names`() {
        assertEquals(setOf("org.a", "org.b", "org.c"), ResourceNames.packagesOf(listOf(
            "package org.a;\nclass A { int x = R.string.title; }",
            "package org.x;\nimport org.b.R;\nclass B { int x = R.string.title, y = android.R.id.content; }",
            "package org.y;\nclass C { int x = org.c.R.id.row, y = com.android.internal.R.string.ok; }")))
    }
}
