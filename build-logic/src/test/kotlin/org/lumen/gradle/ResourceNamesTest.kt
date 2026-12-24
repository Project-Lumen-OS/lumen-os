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
    fun `a styleable is refused, not left out`() {
        values("res/values", """<declare-styleable name="Row"/>""")
        assertTrue("styleable" in refusal<IllegalStateException> { ResourceNames.of(listOf(File(dir, "res"))) })
    }
}
