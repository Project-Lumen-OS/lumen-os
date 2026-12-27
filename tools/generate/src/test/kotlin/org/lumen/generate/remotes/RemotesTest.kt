// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.remotes

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.generate.Tree
import org.lumen.models.TableRefused

/** Small tables of the remotes, and what is refused when one row of them says something else. */
class RemotesTest {
    @TempDir lateinit var root: File

    private val sound = mapOf(
        "remotes" to listOf("id kind names vid_pid input combo voice battery art stock lumen_kl evidence", "one ble_remote A-RC|Ä-RC 000d:3838 - HOME+BACK hid_audio gatt_bas one - 1 -", "ir ir - - - - - - - - 0 -"),
        "focus_guide" to listOf("match token stock_picture stock_text key", "B1|B2 front - - -", "B3 - - - -", "* - - - -"),
        "fixed_keys" to listOf("keycode group why", "HOME control -"),
        "keys" to listOf("remote scancode stock_label stock_action keycode bind unbound name note", "one 7 - - MACRO_1 app pick custom_1 -", "one 8 - - - no - - -", "keyboard - - - F7 app host f -"),
        "key_actions" to listOf("id keycode intent feature name hdmi icon stock note", "hdmi TV_INPUT_HDMI_1 - - input_1 2 port - -", "game - org.lumen.projector.action.GAME game_menu game 0 pad - -"))

    private fun made(tables: Map<String, List<String>> = sound): Map<String, String?> {
        for ((name, rows) in tables) File(root, "vendors/xgimi/remotes/$name.tsv").also { it.parentFile.mkdirs() }.writeText(rows.joinToString("") { it.replace(' ', '\t') + "\n" })
        return Remotes.make(Tree(root))
    }

    private fun java(file: String) = made().getValue("apps/core/lumen-remote/src/org/lumen/remote/$file.java")!!.lines().map { it.trim() }

    @Test fun `a remote becomes a row`() {
        assertThat(java("RemoteCatalog")).containsAtLeast(
            "new Row(\"one\", RemoteKind.BLE_REMOTE, new String[] {\"A-RC\", \"\\u00c4-RC\"}, 0x000d, 0x3838, \"HOME+BACK\", true, true, \"one\", true),",
            "new Row(\"ir\", RemoteKind.IR, new String[] {}, -1, -1, \"\", false, false, \"\", false),",
            "static final String[][] FOCUS_GUIDE = {", "{\"front\", \"B1\", \"B2\"},", "{\"\", \"B3\"},", "};").inOrder()
    }

    @Test fun `the keys stand in the order of their numbers, the actions in that of the table`() {
        assertThat(java("keys/KeyTable")).containsAtLeast(
            "static final int[] CODES = {137, 313};", "static final String[] LABELS = {\"F7\", \"MACRO_1\"};", "static final boolean[] REMOTE = {false, true};",
            "static final KeyUnbound[] UNBOUND = {KeyUnbound.HOST, KeyUnbound.PICK};", "static final String[] NAME = {\"f\", \"custom\"};", "static final int[] NUMBER = {7, 1};",
            "static final int[] FIXED = {3};", "static final int[] ACTION_CODES = {243, 0};", "static final String[] ACTION_INTENT = {null, \"org.lumen.projector.action.GAME\"};",
            "static final String[] ACTION_FEATURE = {null, \"game_menu\"};", "static final int[] ACTION_NUMBER = {1, 0};", "static final int[] ACTION_HDMI = {2, 0};").inOrder()
    }

    @Test fun `every remote that is left has no picture of its focus key`() {
        for (rows in listOf(listOf("B1 front - - -"), listOf("* front - - -"), listOf("* - - - -", "B1 front - - -"), listOf("B1||B2 front - - -", "* - - - -"))) {
            assertWithMessage("$rows").that(runCatching { made(sound + ("focus_guide" to listOf("match token stock_picture stock_text key") + rows)) }.exceptionOrNull()).isInstanceOf(IllegalArgumentException::class.java)
        }
    }

    @Test fun `a row that nobody may write is refused`() {
        val refused = listOf(
            Triple("remotes", "two tv - - - - - - - - 0 -", "kind is"),
            Triple("remotes", "two ir - 000d - - - - - - 0 -", "no pair of HID numbers"),
            Triple("remotes", "two ir - - - - - - - - 2 -", "lumen_kl"),
            Triple("remotes", "one ir - - - - - - - - 0 -", "twice"),
            Triple("fixed_keys", "BACK other -", "unknown group"),
            Triple("fixed_keys", "NOTHING control -", "unknown key code NOTHING"),
            Triple("fixed_keys", "HOME control -", "twice"),
            Triple("keys", "two 1 - - MACRO_2 app pick x -", "remotes.tsv has no two"),
            Triple("keys", "keyboard 1 - - F1 app host f -", "scancode"),
            Triple("keys", "one - - - MACRO_2 app pick x -", "scancode"),
            Triple("keys", "one 7 - - MACRO_2 app pick x -", "twice"),
            Triple("keys", "one 9 - - - app pick x -", "does not map"),
            Triple("keys", "one 9 - - HOME app pick x -", "fixed key"),
            Triple("keys", "one 9 - - MACRO_2 app never x -", "unbound is"),
            Triple("keys", "one 9 - - MACRO_2 app pick - -", "a name is needed"),
            Triple("keys", "one 9 - - MACRO_1 app host custom_1 -", "means something else"),
            Triple("keys", "one 9 - - F7 app host f -", "means something else"),
            Triple("keys", "one 9 - - MACRO_2 no pick - -", "neither unbound nor name"),
            Triple("keys", "one 9 - - MACRO_2 maybe - - -", "bind is app or no"),
            Triple("key_actions", "two - - - x 0 port - -", "exactly one of them"),
            Triple("key_actions", "two BACK org.lumen.a.action.B - x 0 port - -", "exactly one of them"),
            Triple("key_actions", "two - com.other.action.B - x 0 port - -", "is no org.lumen."),
            Triple("key_actions", "two MACRO_1 - - x 0 port - -", "could loop"),
            Triple("key_actions", "two BACK - Game x 0 port - -", "no row of a menu"),
            Triple("key_actions", "two BACK - - x many port - -", "hdmi"),
            Triple("key_actions", "two BACK - - x 0 - - -", "no icon"),
            Triple("key_actions", "game BACK - - x 0 port - -", "twice"),
        )
        for ((table, row, why) in refused) {
            val wrong = runCatching { made(sound + (table to sound.getValue(table) + row)) }.exceptionOrNull()
            assertWithMessage("$table $row").that(wrong).isInstanceOf(TableRefused::class.java)
            assertWithMessage("$table $row").that(wrong).hasMessageThat().contains(why)
            assertThat(wrong).hasMessageThat().contains("$table.tsv:${sound.getValue(table).size + 1}: ")
        }
    }
}
