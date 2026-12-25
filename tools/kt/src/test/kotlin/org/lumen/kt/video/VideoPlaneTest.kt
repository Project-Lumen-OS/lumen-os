// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.video

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.kt.ToolError

/** kt video-plane on a made-up tree: each way that a window can take a video off its plane, wherever the file lies. */
class VideoPlaneTest {
    @TempDir
    lateinit var tmp: Path
    private lateinit var g: File

    private fun put(rel: String, text: String) = File(g, rel).apply { parentFile.mkdirs(); writeText(text) }

    private val card = "apps/core/lumen-demo/src/org/lumen/demo/Card.java"
    private val theme = "apps/core/lumen-demo/res/values/themes.xml"
    private val manifest = "devices/g0082/probe/AndroidManifest.xml"
    private val vendor = listOf("vendors/xgimi/apps/eyeguard/src/a/Cover.java", "vendors/xgimi/modules/lumen-hal/src/a/Probe.kt", "vendors/xgimi/hal/mt9681-aidl/src/a/Family.java")
    private val switch = "<bool name=\"config_volumeDialogUseBackgroundBlur\">false</bool>"

    @BeforeEach
    fun tree() {
        g = tmp.toFile()
        put(VideoPlane.FACTORY, "final class Overlays { Object p = new WindowManager.LayoutParams(w, h, type, flags, PixelFormat.TRANSLUCENT); }\n")
        put(VideoPlane.COLOUR_VISION, "class ColourVision { String key = \"accessibility_display_daltonizer_enabled\"; }\n")
        put(VideoPlane.SYSTEM_UI, "<resources>\n    $switch\n</resources>\n")
        put(card, "/** Not here: FLAG_DIM_BEHIND, new WindowManager.LayoutParams( */\nfinal class Card {\n    // x.format = PixelFormat.OPAQUE\n    FrameLayout.LayoutParams child = new FrameLayout.LayoutParams(1, 1);\n    HERE\n}\n")
        put(theme, "<resources>\n    <!-- android:backgroundDimEnabled=\"true\" -->\n    <style name=\"Card\">\n        <item name=\"android:backgroundDimEnabled\">false</item>\n        HERE\n    </style>\n</resources>\n")
        put(manifest, "<manifest><application><activity android:name=\".A\" HERE /></application></manifest>\n")
        for (file in vendor) put(file, "class V { HERE }\n")
        // A test may build any window it likes.
        for (file in listOf("apps/core/lumen-demo/test/Fake.java", "vendors/xgimi/modules/lumen-hal/test/Fake.java")) put(file, "class Fake { Object o = new WindowManager.LayoutParams(); int f = FLAG_DIM_BEHIND; }\n")
    }

    /** The rules that are broken with [text] at the marked place of [path]. */
    private fun with(path: String, text: String): List<Int> {
        val file = File(g, path)
        val before = file.readText()
        file.writeText(before.replace("HERE", text))
        return VideoPlane.check(g).also { hits -> assertThat(hits.map { it.path }.toSet() - path).isEmpty() }.map { it.rule }.also { file.writeText(before) }
    }

    @Test
    fun aTreeWhoseWindowsAreTranslucentIsGreen() {
        assertThat(VideoPlane.check(g)).isEmpty()
    }

    @Test
    fun aWindowThatReadsWhatIsUnderItIsRed() {
        val faults = mapOf(
            "return new WindowManager.LayoutParams(1, 1, 2038, 0, PixelFormat.TRANSLUCENT);" to 1,
            "x.format = PixelFormat.RGBA_8888;" to 2, "getWindow().setFormat(PixelFormat.OPAQUE);" to 2,
            "x.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;" to 3, "x.setBlurBehindRadius(40);" to 3, "getWindow().setBackgroundBlurRadius(20);" to 3,
            "x.flags |= WindowManager.LayoutParams.FLAG_DIM_BEHIND;" to 4, "getWindow().setDimAmount(0.5f);" to 4,
            "getWindow().setColorMode(ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT);" to 5,
            "Settings.Secure.putInt(cr, \"accessibility_display_daltonizer_enabled\", 1);" to 6,
        )
        for (file in vendor + card) for ((text, rule) in faults) assertWithMessage("$file: $text").that(with(file, text).toSet()).containsExactly(rule)
        for (text in listOf("sound.setFormat(value, cb);", "int w = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;")) assertThat(with(card, text)).isEmpty()
    }

    @Test
    fun aThemeAndAManifestAreReadToo() {
        assertThat(with(theme, "<item name=\"android:windowBlurBehindEnabled\">true</item>")).containsExactly(3)
        assertThat(with(theme, "<item name=\"android:windowBackgroundBlurRadius\">40dp</item>")).containsExactly(3)
        assertThat(with(theme, "<item name=\"android:backgroundDimEnabled\">true</item>")).containsExactly(4)
        assertThat(with(theme, "<bool name=\"config_volumeDialogUseBackgroundBlur\">true</bool>")).containsExactly(7)
        for (mode in listOf("hdr", "wideColorGamut")) assertThat(with(manifest, "android:colorMode=\"$mode\"")).containsExactly(5)
    }

    @Test
    fun theFactoryGivesTranslucentWindowsOnly() {
        put(VideoPlane.FACTORY, "final class Overlays { Object p = new WindowManager.LayoutParams(w, h, type, flags | FLAG_DIM_BEHIND, PixelFormat.OPAQUE); }\n")
        assertThat(VideoPlane.check(g).map { it.rule }).containsExactly(4, 2)
        File(g, VideoPlane.FACTORY).delete()
        assertThrows(ToolError::class.java) { VideoPlane.check(g) }
    }

    @Test
    fun theBlurOfTheVolumePanelStaysOff() {
        for (text in listOf("<resources />", "<resources><!-- $switch --></resources>")) {
            put(VideoPlane.SYSTEM_UI, text)
            assertThat(VideoPlane.check(g).map { it.rule }).containsExactly(7)
        }
        File(g, VideoPlane.SYSTEM_UI).delete()
        assertThat(VideoPlane.check(g).map { it.rule }).containsExactly(7)
    }
}
