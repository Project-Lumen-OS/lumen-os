// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.image

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Path
import kotlin.io.path.exists
import org.junit.jupiter.api.AutoClose
import org.junit.jupiter.api.Test
import org.lumen.shell.Answer
import org.lumen.shell.Projector
import org.lumen.shell.Tree

/**
 * Somebody stands before the lens, and the vendor asks for its card or for a silhouette through two pipes (nui_fifo.sh). It hears "ok" only on a model where Lumen covers the
 * picture. Everywhere else each command is refused at once, because the vendor must never believe that a cover is there which nobody draws.
 */
class EyeCardTest {
    @AutoClose private val unit = Projector(shell = "bash")   // it reads with a limit, which a plain sh cannot
    private val place = unit.folder("/data/vendor/tmp")
    private val script = Tree.file("vendors/xgimi/image/nui_fifo.sh")
    private lateinit var reader: Projector.Running

    init {
        unit.program("print") { args -> Answer(out = args.drop(2).joinToString(" ")) }   // a word of the shell of Android
    }

    /** The reader starts on [model], in an image for [models] that says [draws] about the card. */
    private fun starts(model: String, models: String = model, draws: String = "lumen") {
        unit.properties += mapOf("ro.boot.xgimi.modelname" to model, "ro.lumen.models" to models, "ro.lumen.cap.eye_card" to draws)
        startsAgain()
    }

    private fun startsAgain() {
        unit.properties.remove(STATE)
        reader = unit.start(script, with = mapOf("Z9X_NUI_DIR" to "$place"), ready = { unit.properties.containsKey(STATE) })
    }

    private val state get() = unit.properties[STATE]
    private val told get() = unit.properties[CARD]
    private fun pipe(name: String): Path = place.resolve(name)

    /** The vendor writes a command and waits for the answer. Its command has no end of a line, and the shell of a computer wants one. */
    private fun ask(command: String): String {
        FileOutputStream(pipe("nuififo").toFile()).use { it.write("$command\n".toByteArray()) }
        return heard()
    }

    private fun heard(): String = FileInputStream(pipe("retnuififo").toFile()).use { from ->
        unit.until("the vendor has its answer") { from.available() > 0 }
        ByteArray(200).let { it.decodeToString(0, from.read(it)) }
    }

    /** The word for the app when the reader has done everything for its last command. */
    private fun toldInTheEnd(): String? = ask("9;otherGraphics;{}").let { assertThat(it).isAnyOf("9;otherGraphics;ok;0", "9;none;refused;1") }.let { told }

    private fun eyes(points: String) = "protectEyesGraphics;{\"type\":2,\"config\":{\"textureType\":1,\"path\":\"/mnt/vendor/xgimiconfig/public/HD/HDNativeUI_Cutout.bmp\",\"Points\":[$points]}}"

    @Test fun theCardOfTheVendorComesAndGoes() {
        starts("G0148", models = "G0130 G0148 G0118")
        assertThat(state).isEqualTo("ready")
        assertThat(ask(UP)).isEqualTo("1;generalGraphics;ok;0")
        assertThat(toldInTheEnd()).isEqualTo("1")
        assertThat(ask("3;generalGraphics; ")).isEqualTo("3;generalGraphics;ok;0")
        assertThat(toldInTheEnd()).isEqualTo("0")
        assertThat(ask("1;otherGraphics;{}")).isEqualTo("1;otherGraphics;ok;0")
        assertThat(toldInTheEnd()).isEqualTo("0")
    }

    /** The camera of the T10 (devices/g0070/stock.tsv, eye_detector) waits for an answer to each of its cards, and none of them is a silhouette. */
    @Test fun aCameraIsAnsweredForBothOfItsCards() {
        starts("G0070")
        for ((action, picture) in listOf(1 to "HDNativeUI.bmp", 2 to "HDNativeUI_Light.bmp")) {
            assertThat(ask("$action;generalGraphics;{\"type\":2,\"config\":{\"textureType\":1,\"path\":\"/mnt/vendor/xgimiconfig/public/HD/$picture\"}}")).isEqualTo("$action;generalGraphics;ok;0")
        }
        assertThat(ask("3;generalGraphics; ")).isEqualTo("3;generalGraphics;ok;0")
        assertThat(toldInTheEnd()).isAnyOf(null, "")
    }

    /** A detector with a silhouette, in the order of its vendor (devices/g0063/stock.tsv, eye_detector). The word is there before the answer, because the light stays on. */
    @Test fun theSilhouetteIsAMaskUntilNobodyIsThere() {
        starts("G0063")
        assertThat(told).isNull()
        fun plays(what: String, action: Int, points: String, word: String) {
            assertWithMessage(what).that(ask("$action;${eyes(points)}")).isEqualTo("$action;protectEyesGraphics;ok;0")
            assertWithMessage(what).that(told).isEqualTo(word)
        }
        plays("the detector starts", 0, "", "clear")
        plays("its first look", 2, "", "clear")
        plays("somebody comes, first the empty picture", 0, "", "clear")
        plays("then the silhouette", 2, PERSON, "mask")
        plays("the person moves", 2, "{\"x\":700,\"y\":300,\"w\":420,\"h\":780}", "mask")
        plays("a second one comes", 2, "$PERSON,{\"x\":100,\"y\":310,\"w\":400,\"h\":770}", "mask")
        assertThat(ask("3;generalGraphics; ")).isEqualTo("3;generalGraphics;ok;0")   // another picture of the vendor goes
        assertThat(toldInTheEnd()).isEqualTo("mask")
        // the vendor cuts a long list off, and one that is cut off is somebody
        plays("everybody has gone", 2, "", "clear")
        assertThat(ask("2;${eyes("$PERSON,".repeat(40))}".take(1023))).isEqualTo("2;protectEyesGraphics;ok;0")
        assertThat(told).isEqualTo("mask")
    }

    @Test fun aReaderThatDiedLosesNeitherItsWordNorWhatTheVendorAskedMeanwhile() {
        starts("G0063")
        ask("2;${eyes(PERSON)}")
        unit.start(script, "hold", with = mapOf("Z9X_NUI_DIR" to "$place"), ready = { unit.calls("log").any { "holder" in it } })   // the second service
        reader.signal("KILL")
        FileOutputStream(pipe("nuififo").toFile()).use { it.write("2;${eyes("")}\n".toByteArray()) }
        assertThat(told).isEqualTo("mask")
        startsAgain()
        assertThat(heard()).isEqualTo("2;protectEyesGraphics;ok;0")
        assertThat(told).isEqualTo("clear")
        ask("2;${eyes(PERSON)}")
        assertThat(told).isEqualTo("mask")
    }

    private fun refuses(model: String, models: String = model, draws: String = "lumen") {
        starts(model, models, draws)
        assertThat(state).isEqualTo("refused")
        for (again in 1..2) assertThat(ask(UP)).isEqualTo("1;none;refused;1")
        assertThat(ask("2;${eyes(PERSON)}")).isEqualTo("2;none;refused;1")
        assertThat(toldInTheEnd()).isNull()
        assertThat(pipe("nuififo").exists()).isTrue()
    }

    @Test fun theProgramOfTheVendorDrawsTheCard() = refuses("G0111", draws = "vendor")
    @Test fun nobodyDrawsTheCard() = refuses("G0110", draws = "none")
    @Test fun theImageDoesNotSayWho() = refuses("G0082", draws = "")
    @Test fun theImageIsForAnotherModel() = refuses("G0082", models = "G0130")
    @Test fun theCodeIsAPartOfAnotherOne() = refuses("G013", models = "G0130")
    @Test fun theProjectorDoesNotSayItsModel() = refuses("", models = "")

    private companion object {
        const val STATE = "sys.lumen.nui_fifo"
        const val CARD = "sys.lumen.eyecard"
        const val UP = "1;generalGraphics;{\"page\":\"HDNativeUI_MultTof\"}"
        const val PERSON = "{\"x\":812,\"y\":300,\"w\":420,\"h\":780}"
    }
}
