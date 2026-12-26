// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.image

import com.google.common.truth.Truth.assertThat
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.appendText
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Projector
import org.lumen.shell.Tree
import org.lumen.shell.done
import org.lumen.shell.refuse
import org.lumen.shell.say

/** The word `keep` of the script that comes with a release of Lumen OS Live (vendors/xgimi/trial.sh.in): another image goes into the installed one, whose apps and settings stay. */
class TrialScriptTest {
    @AutoClose private val unit = Projector()
    private val image = "another system".repeat(1000).toByteArray()
    private val place = unit.folder("/data/local/tmp")
    private val dsu = unit.folder("/data/gsi/dsu")
    private val armed = unit.folder("/metadata/gsi/dsu").resolve("one_shot_boot")
    private val written = dsu.resolve("system_gsi")
    private val script = unit.beside.resolve("trial.sh")
    /** The stock tool writes over the data of the user. */
    private var hurts = false

    init {
        unit.write("/data/local/tmp/system_dsu.img", image)
        val words = mapOf("SIZE" to "${image.size}", "SIZE_KIB" to "14", "SHA256" to HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(image)), "MODEL" to "G0111")
        script.writeText(words.entries.fold(Tree.file("vendors/xgimi/trial.sh.in").readText()) { all, (word, value) -> all.replace("@$word@", value) }.replace("/data/gsi/dsu", "$dsu").replace("/metadata/gsi/dsu", "${armed.parent}"))
        unit.properties += mapOf("ro.boot.xgimi.modelname" to "G0111", "ro.boot.verifiedbootstate" to "orange")
        unit.program("id") { say("0") }
        unit.program("asked") { args ->
            when {
                args == listOf("status") -> say(if (dsu.resolve("userdata_gsi.img").exists()) "normal\ninstalled" else "normal")
                args == listOf("create-partition") -> refuse(said = "Partition size must be greater than zero")
                args.first() == "create-partition" -> done.also { if (hurts) dsu.resolve("userdata_gsi.0001").appendText("more") }
                else -> done.also { armed.writeText("") }
            }
        }
        // What comes in goes to the partition, before the test is asked.
        unit.standIn("gsi_tool").run { writeText("#!/bin/sh\ncase \"\$*\" in 'create-partition '*) cat > '$written' ;; esac\nexec '${unit.standIn("asked")}' \"\$@\"\n"); toFile().setExecutable(true) }
    }

    private fun installed() { for ((name, text) in listOf("userdata_gsi.img" to "userdata_gsi.0000\nuserdata_gsi.0001\n", "userdata_gsi.0000" to "apps", "userdata_gsi.0001" to "settings")) dsu.resolve(name).writeText(text) }

    /** The last line of its log, and what it has let the stock tool do. */
    private fun keep(): Pair<String, List<String>> {
        val ended = unit.run(script, "root-keep", with = mapOf("TRIAL_DIR" to "$place"))
        val last = place.resolve("trial.log").readText().trim().lines().last()
        assertThat(ended.exit == 0).isEqualTo(last == "DONE")
        return last to unit.calls("asked").filter { it != "status" && it != "create-partition" }
    }

    @Test fun `the system is another one and the rest stays`() {
        installed()
        assertThat(keep()).isEqualTo("DONE" to listOf("create-partition --partition-name system --size ${image.size}", "enable --single-boot"))
        assertThat(written.readBytes()).isEqualTo(image)
    }

    @Test fun `without an installed Live nothing is done`() = assertThat(keep()).isEqualTo("FAIL: no trial to replace" to emptyList<String>())

    @Test fun `a Live whose data has changed is not started`() {
        installed()
        hurts = true
        val (last, calls) = keep()
        assertThat(last).isEqualTo("FAIL: the userdata is another one now")
        assertThat(calls).hasSize(1)
        assertThat(armed.exists()).isFalse()
    }

    @Test fun `a damaged image is not written`() {
        installed()
        unit.write("/data/local/tmp/system_dsu.img", ByteArray(image.size) { 'x'.code.toByte() })
        val (last, calls) = keep()
        assertThat(last).contains("sha256 is")
        assertThat(calls).isEmpty()
    }
}
