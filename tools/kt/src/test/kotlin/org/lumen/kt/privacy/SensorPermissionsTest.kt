// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.privacy

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Path
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.Io

/** kt sensor-perms on a made-up tree: what counts as asking for a camera or a microphone, the table's rules. */
class SensorPermissionsTest {
    @TempDir
    lateinit var tmp: Path
    private lateinit var g: File
    private val tracked = ArrayList<String>()

    private fun put(rel: String, text: String) {
        File(g, rel).apply { parentFile.mkdirs(); writeText(text) }
        if (rel !in tracked) tracked += rel
    }

    private fun manifest(vararg perms: String) = "<manifest package=\"org.lumen.x\">\n" +
        perms.joinToString("") { "    <uses-permission android:name=\"$it\" />\n" } + "</manifest>\n"

    private fun table(vararg rows: String) = put(SensorPermissions.TABLE, "# path\tpermission\tapp\twhy\towner\n" +
        rows.joinToString("") { "$it\n" })

    private fun check() = SensorPermissions.check(g, tracked)

    @BeforeEach
    fun tree() {
        g = tmp.toFile()
        put("apps/home/AndroidManifest.xml", manifest("android.permission.INTERNET", "android.permission.RECORD_AUDIO"))
        put("apps/files/AndroidManifest.xml", manifest("android.permission.INTERNET"))
        table("apps/home/AndroidManifest.xml\tandroid.permission.RECORD_AUDIO\tLumen Home\tvoice search\tpending")
    }

    @Test
    fun aListedMicrophoneUserIsGreen() {
        assertThat(check()).isEmpty()
        assertThat(SensorPermissions.hits(g, tracked)).containsExactly(
            SensorPermissions.Hit("apps/home/AndroidManifest.xml", "android.permission.RECORD_AUDIO"))
    }

    @Test
    fun aNewCameraUserIsRed() {
        put("apps/files/AndroidManifest.xml", manifest("android.permission.INTERNET", "android.permission.CAMERA"))
        assertThat(check()).hasSize(1)
        assertThat(check()[0]).startsWith("apps/files/AndroidManifest.xml asks for android.permission.CAMERA")
    }

    @Test
    fun everySensorPermissionCounts() {
        for (p in SensorPermissions.SENSOR) {
            put("apps/files/AndroidManifest.xml", manifest(p))
            assertThat(check()).hasSize(1)
        }
        assertThat(SensorPermissions.SENSOR).containsAtLeast("android.permission.CAMERA", "android.permission.RECORD_AUDIO",
            "android.permission.CAPTURE_AUDIO_OUTPUT", "android.permission.CAPTURE_AUDIO_HOTWORD")
    }

    @Test
    fun aRecipeManifestAndAPrivilegedListCount() {
        put("devices/g0000/app/LumenProjector.manifest.xml", manifest("android.permission.RECORD_AUDIO"))
        put("platform/image/etc/privapp-permissions-x.xml", "<permissions>\n  <privapp-permissions package=\"org.lumen.x\">\n" +
            "    <permission name=\"android.permission.CAPTURE_AUDIO_OUTPUT\" />\n  </privapp-permissions>\n</permissions>\n")
        put("vendors/v/image/default-permissions-x.xml", "<exceptions>\n  <exception package=\"org.lumen.x\">\n" +
            "    <permission name=\"android.permission.CAMERA\" fixed=\"false\" />\n  </exception>\n</exceptions>\n")
        assertThat(check()).hasSize(3)
    }

    @Test
    fun aRecipeManifestDiffCountsItsAddedLines() {
        put("devices/g0000/app/LumenProjector.manifest.diff", "--- a/AndroidManifest.xml\n+++ b/AndroidManifest.xml\n" +
            "@@ -1,2 +1,3 @@\n-    <uses-permission android:name=\"android.permission.CAMERA\" />\n" +
            "+    <uses-permission android:name=\"android.permission.RECORD_AUDIO\" />\n" +
            "     <uses-permission android:name=\"android.permission.CAMERA\" />\n")
        assertThat(SensorPermissions.hits(g, tracked)).contains(
            SensorPermissions.Hit("devices/g0000/app/LumenProjector.manifest.diff", "android.permission.RECORD_AUDIO"))
        assertThat(check()).hasSize(1)
    }

    @Test
    fun theCoreUpdateTableCounts() {
        put("apps/store/core_permissions.tsv", "# kind\trecipe\tpermission\nperm\tcore\tandroid.permission.INTERNET\n" +
            "perm\tcore\tandroid.permission.RECORD_AUDIO\n")
        assertThat(check()).containsExactly("apps/store/core_permissions.tsv asks for android.permission.RECORD_AUDIO: no " +
            "Lumen app may use a camera or a microphone; a need the owner must see goes into ${SensorPermissions.TABLE} " +
            "with the app and why")
        put("apps/other/perms.tsv", "perm\tcore\tandroid.permission.RECORD_AUDIO\n")
        assertThat(check()).hasSize(1)   // only the Core update table among the tables
    }

    @Test
    fun commentsTestsResearchAndTheSdkAreNoApp() {
        put("apps/files/AndroidManifest.xml", "<manifest>\n<!-- <uses-permission android:name=\"android.permission.CAMERA\" />\n" +
            "     RECORD_AUDIO for the voice search -->\n</manifest>\n")
        put("apps/files/test/AndroidManifest.xml", manifest("android.permission.CAMERA"))
        put("research/x/AndroidManifest.xml", manifest("android.permission.CAMERA"))
        put("devices/g0000/research/AndroidManifest.xml", manifest("android.permission.CAMERA"))
        put("apps/sdk/AndroidManifest.xml", manifest("android.permission.CAMERA"))
        put("apps/airplay/third_party/x/AndroidManifest.xml", manifest("android.permission.RECORD_AUDIO"))
        put("tools/x/AndroidManifest.xml", manifest("android.permission.CAMERA"))
        assertThat(check()).isEmpty()
    }

    @Test
    fun anUntrackedFileIsNoApp() {
        File(g, "apps/loose/AndroidManifest.xml").apply { parentFile.mkdirs(); writeText(manifest("android.permission.CAMERA")) }
        assertThat(check()).isEmpty()
    }

    @Test
    fun aRowWithAStarNamesEveryFileItMatches() {
        put("apps/home/image/default-permissions-x1home.xml", "<exceptions>\n  <exception package=\"org.lumen.home\">\n" +
            "    <permission name=\"android.permission.RECORD_AUDIO\" fixed=\"false\" />\n  </exception>\n</exceptions>\n")
        assertThat(check()).hasSize(1)
        table("apps/home/AndroidManifest.xml\tandroid.permission.RECORD_AUDIO\tLumen Home\tvoice search\tpending",
            "apps/home/image/default-permissions-*.xml\tandroid.permission.RECORD_AUDIO\tLumen Home\tfirst boot grant\tpending")
        assertThat(check()).isEmpty()
        // a star never crosses a folder, and the rest of the path is literal
        assertThat(SensorPermissions.glob("apps/*/a.xml").matches("apps/x/y/a.xml")).isFalse()
        assertThat(SensorPermissions.glob("apps/*/a.xml").matches("apps/x/a.xml")).isTrue()
        assertThat(SensorPermissions.glob("apps/a.xml").matches("apps/aaxml")).isFalse()
        File(g, "apps/home/image/default-permissions-x1home.xml").delete()
        tracked.remove("apps/home/image/default-permissions-x1home.xml")
        assertThat(check()).containsExactly("${SensorPermissions.TABLE}:3: apps/home/image/default-permissions-*.xml no " +
            "longer asks for android.permission.RECORD_AUDIO: drop the row")
    }

    @Test
    fun aStaleRowIsRed() {
        put("apps/home/AndroidManifest.xml", manifest("android.permission.INTERNET"))
        assertThat(check()).containsExactly("${SensorPermissions.TABLE}:2: apps/home/AndroidManifest.xml no longer asks " +
            "for android.permission.RECORD_AUDIO: drop the row")
    }

    @Test
    fun aRowNeedsTheAppWhyAndTheOwnersState() {
        table("apps/home/AndroidManifest.xml\tandroid.permission.RECORD_AUDIO\tLumen Home\tvoice search\t")
        assertThat(check()).hasSize(1)
        table("apps/home/AndroidManifest.xml\tandroid.permission.RECORD_AUDIO\tLumen Home\t\tpending")
        assertThat(check()).hasSize(1)
        table("apps/home/AndroidManifest.xml\tandroid.permission.RECORD_AUDIO\t\tvoice search\tpending")
        assertThat(check()).hasSize(1)
    }

    @Test
    fun aRowOfAnotherPermissionOrTwiceIsRed() {
        table("apps/home/AndroidManifest.xml\tandroid.permission.RECORD_AUDIO\tLumen Home\tvoice search\tpending",
            "apps/home/AndroidManifest.xml\tandroid.permission.RECORD_AUDIO\tLumen Home\tvoice search\tpending")
        assertThat(check()).containsExactly("${SensorPermissions.TABLE}:3: apps/home/AndroidManifest.xml " +
            "android.permission.RECORD_AUDIO twice")
        table("apps/home/AndroidManifest.xml\tandroid.permission.RECORD_AUDIO\tLumen Home\tvoice search\tpending",
            "apps/files/AndroidManifest.xml\tandroid.permission.INTERNET\tFiles\tnetwork\tpending")
        assertThat(check()).contains("${SensorPermissions.TABLE}:3: android.permission.INTERNET is no sensor permission " +
            "of the guard")
    }

    @Test
    fun withoutTheTableEveryUserIsRed() {
        File(g, SensorPermissions.TABLE).delete()
        assertThat(SensorPermissions.rows(g)).isEmpty()
        assertThat(check()).hasSize(1)
    }

    // ---- the code (2026-12-16: the microphone only for voice, only on a button press)
    private fun uses(vararg rows: String) = put(SensorPermissions.USES, "# path\tkind\twhen\towner\n" +
        rows.joinToString("") { "$it\n" })

    private val voice = "import android.speech.SpeechRecognizer;\nclass V {\n  void micDown() { rec.startListening(intent); }\n}\n"

    @Test
    fun aListedVoiceKeyListenerIsGreen() {
        put("apps/home/src/V.java", voice)
        uses("apps/home/src/V.java\tspeech\twhile the voice key is held\towner OK")
        assertThat(check()).isEmpty()
        assertThat(SensorPermissions.uses(g, tracked)).containsExactly(SensorPermissions.Use("apps/home/src/V.java", "speech"))
    }

    @Test
    fun aNewListenerInCodeIsRed() {
        put("apps/home/src/V.java", voice)
        assertThat(check()).containsExactly("apps/home/src/V.java listens (speech): the microphone is only for voice and " +
            "only on a button press; a use the owner must see goes into ${SensorPermissions.USES} with when it listens")
    }

    @Test
    fun everyKindCounts() {
        assertThat(SensorPermissions.codeKinds("new AudioRecord(src, 16000, ch, enc, n);")).containsExactly("record")
        assertThat(SensorPermissions.codeKinds("val r = AudioRecord.Builder()")).containsExactly("record")
        assertThat(SensorPermissions.codeKinds("MediaRecorder m = new android.media.MediaRecorder(ctx);")).containsExactly("record")
        assertThat(SensorPermissions.codeKinds("v = new android.media.audiofx.Visualizer(0);")).containsExactly("visualizer")
        assertThat(SensorPermissions.codeKinds("AlwaysOnHotwordDetector d = s.createHotwordDetector(x);")).containsExactly("hotword")
        assertThat(SensorPermissions.codeKinds("SoundTriggerManager m;")).containsExactly("hotword")
        assertThat(SensorPermissions.codeKinds(voice)).containsExactly("speech")
        assertThat(SensorPermissions.LISTEN.keys).containsExactly("speech", "record", "visualizer", "hotword").inOrder()
    }

    @Test
    fun wifiDirectListeningAndCommentsAreNoMicrophone() {
        assertThat(SensorPermissions.codeKinds("p2p.startListening(channel, listener);")).isEmpty()
        assertThat(SensorPermissions.codeKinds("// rec.startListening(i); SpeechRecognizer\nclass X {}")).isEmpty()
        assertThat(SensorPermissions.codeKinds("/* new AudioRecord(1, 2, 3, 4, 5)\n new Visualizer(0) */ class X {}")).isEmpty()
        assertThat(SensorPermissions.codeKinds("class X { Visualizer v; int AudioRecordLike; }")).isEmpty()
    }

    @Test
    fun testsResearchAndNonCodeFilesAreNoApp() {
        put("apps/home/test/V.java", voice)
        put("research/V.java", voice)
        put("apps/home/src/V.txt", voice)
        put("tools/x/V.java", voice)
        put("apps/airplay/third_party/V.kt", voice)
        assertThat(check()).isEmpty()
    }

    @Test
    fun aStaleOrIncompleteUseRowIsRed() {
        put("apps/home/src/V.java", voice)
        uses("apps/home/src/V.java\tspeech\t\towner OK", "apps/home/src/W.java\trecord\talways\towner OK",
            "apps/home/src/V.java\tspeech\tkey\towner OK", "apps/home/src/V.java\tcamera\tkey\towner OK")
        assertThat(check()).containsExactly(
            "${SensorPermissions.USES}:2: apps/home/src/V.java speech: the row needs when it listens and the maintainer's state",
            "${SensorPermissions.USES}:3: apps/home/src/W.java no longer has a record call: drop the row",
            "${SensorPermissions.USES}:5: camera is no kind of the guard (speech, record, visualizer, hotword)",
            "${SensorPermissions.USES}:5: apps/home/src/V.java no longer has a camera call: drop the row",
            "${SensorPermissions.USES}:4: apps/home/src/V.java speech twice")
    }

    @Test
    fun theListNamesTheCodeUses() {
        put("apps/home/src/V.java", voice)
        put("apps/files/src/R.kt", "val r = AudioRecord.Builder()\n")
        uses("apps/home/src/V.java\tspeech\twhile the voice key is held\towner OK")
        fun git(vararg a: String) = ProcessBuilder(listOf("git", "-C", g.path) + a).start().waitFor()
        git("init", "-q")
        git("add", "-A")
        val out = ByteArrayOutputStream()
        val io = Io(PrintStream(out, true), PrintStream(ByteArrayOutputStream(), true))
        assertThat(SensorPermissions.main(listOf("--root", g.path, "list"), io)).isEqualTo(0)
        assertThat(out.toString()).contains("apps/home/src/V.java\tspeech\twhile the voice key is held\towner OK")
        assertThat(out.toString()).contains("apps/files/src/R.kt\trecord\t-\tNO ROW")
        out.reset()
        assertThat(SensorPermissions.main(listOf("--root", g.path, "check"), io)).isEqualTo(1)
        assertThat(out.toString()).contains("sensor-perms: 2 listening calls in code")
    }

    @Test
    fun xmlHitsReadsEveryPermissionElementOnce() {
        val x = "<manifest>\n<uses-permission android:name=\"android.permission.RECORD_AUDIO\"/>\n" +
            "<uses-permission-sdk-23 android:name = \"android.permission.CAMERA\" />\n" +
            "<uses-permission\n    android:maxSdkVersion=\"32\"\n    android:name=\"android.permission.RECORD_AUDIO\" />\n" +
            "<uses-feature android:name=\"android.hardware.camera\" />\n" +
            "<permission android:name=\"android.permission.CAPTURE_AUDIO_OUTPUT\" />\n</manifest>\n"
        assertThat(SensorPermissions.xmlHits(x)).containsExactly("android.permission.CAMERA",
            "android.permission.CAPTURE_AUDIO_OUTPUT", "android.permission.RECORD_AUDIO").inOrder()
    }

    @Test
    fun tableHitsSkipsComments() {
        assertThat(SensorPermissions.tableHits("# android.permission.CAMERA\nperm\tx\tandroid.permission.CAMERA \n"))
            .containsExactly("android.permission.CAMERA")
    }

    @Test
    fun theCommandPrintsAndExits() {
        fun git(vararg a: String) = ProcessBuilder(listOf("git", "-C", g.path) + a).start().waitFor()
        git("init", "-q")
        git("add", "-A")
        val out = ByteArrayOutputStream()
        val io = Io(PrintStream(out, true), PrintStream(ByteArrayOutputStream(), true))
        assertThat(SensorPermissions.main(listOf("--root", g.path, "check"), io)).isEqualTo(0)
        assertThat(out.toString()).contains("sensor-perms: 1 places, 0 failed")
        assertThat(out.toString()).contains("sensor-perms: 0 listening calls in code")
        out.reset()
        assertThat(SensorPermissions.main(listOf("--root", g.path, "list"), io)).isEqualTo(0)
        assertThat(out.toString()).contains("apps/home/AndroidManifest.xml\tandroid.permission.RECORD_AUDIO\tLumen Home\tpending")
        put("apps/files/AndroidManifest.xml", manifest("android.permission.CAMERA"))
        out.reset()
        assertThat(SensorPermissions.main(listOf("--root", g.path, "check"), io)).isEqualTo(1)
        assertThat(out.toString()).contains("FAIL apps/files/AndroidManifest.xml asks for android.permission.CAMERA")
        out.reset()
        SensorPermissions.main(listOf("--root", g.path, "list"), io)
        assertThat(out.toString()).contains("apps/files/AndroidManifest.xml\tandroid.permission.CAMERA\t-\tNO ROW")
    }
}
