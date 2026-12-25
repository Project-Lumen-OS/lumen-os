// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.video

import java.io.File
import org.lumen.kt.Io
import org.lumen.kt.Kt
import org.lumen.kt.ToolError
import org.lumen.kt.Tree
import org.lumen.kt.UsageError

/**
 * kt video-plane: a decoded or HDMI video stays on its own hardware plane while a window of Lumen is up.
 *
 *   kt video-plane [--root GSI] check     the guard (part of ./gradlew guards)
 *
 * On every XGIMI family the video goes to the video plane at 10 bits, and every window of Lumen is drawn by the GPU into the one RGBA_8888 plane that is blended over it. So a window
 * costs the video nothing outside its own area (measured on the X50 with a 10-bit HDR10 ramp: the captures behind the picture processing are equal bit for bit with the signal card,
 * the menu and the volume panel on screen). Only a property of a window that makes SurfaceFlinger read or recolour the layers below it pulls the video off its plane into the 8-bit
 * path of the GPU. The picture loses precision then, and it blinks.
 *
 * It reads the Java, Kotlin and XML files below [ROOTS] without their comments. A test may build any window.
 *
 * 1. Window parameters come from one factory, [FACTORY].
 * 2. It gives translucent windows only, and no code changes the format of a window afterwards.
 * 3. No blur behind a window.
 * 4. No dim behind a window.
 * 5. No wide colour or HDR colour mode of a window.
 * 6. The colour matrix of the display is the user's own choice of accessibility, as in the stock: only [COLOUR_VISION] writes it.
 * 7. The volume panel of Android sends a blur region with every frame, also where it cannot blur, and the picture of an app blinked at each volume key (a user report, Z9X HB). The overlay
 *    [SYSTEM_UI], which every image has, switches it off, and nothing switches it on again.
 */
object VideoPlane {
    const val USAGE = "usage: kt video-plane [--root GSI] check"
    val ROOTS = listOf("apps", "vendors", "devices")
    const val FACTORY = "apps/core/lumen-ui/src/org/lumen/ui/theme/Overlays.java"
    const val COLOUR_VISION = "apps/core/lumen-system/src/org/lumen/system/ColourVision.java"
    const val SYSTEM_UI = "apps/overlays/systemui/res/values/config.xml"
    private const val PANEL_BLUR = "config_volumeDialogUseBackgroundBlur"

    /** What is wrong at a place, with the number of its rule above. */
    data class Hit(val path: String, val line: Int, val rule: Int, val what: String) {
        override fun toString() = "$path:$line rule $rule: $what"
    }

    private class Rule(val number: Int, words: String, val what: String, val except: String? = null) { val words = Regex(words) }

    private const val BLUR = "blur behind a window, and SurfaceFlinger would read the video"
    private const val COLOUR = "a wide colour or HDR colour mode of a window"
    private val code = listOf(
        Rule(1, "\\bnew\\s+(?:android\\.view\\.)?WindowManager\\.LayoutParams\\s*\\(", "window parameters outside the one factory (Overlays of lumen-ui)", FACTORY),
        Rule(2, "\\.format\\s*=\\s*PixelFormat\\.|\\bsetFormat\\s*\\(\\s*PixelFormat\\.", "a format of a window set outside the factory", FACTORY),
        Rule(3, "\\bFLAG_BLUR_BEHIND\\b|\\bsetBlurBehindRadius\\s*\\(|\\bsetBackgroundBlurRadius\\s*\\(", BLUR),
        Rule(4, "\\bFLAG_DIM_BEHIND\\b|\\bsetDimAmount\\s*\\(", "dim behind a window"),
        Rule(5, "\\bgetWindow\\(\\)\\s*\\.\\s*setColorMode\\s*\\(|\\bCOLOR_MODE_(?:WIDE_COLOR_GAMUT|HDR)\\b", COLOUR),
        Rule(6, "accessibility_display_daltonizer|accessibility_display_inversion_enabled", "the colour matrix of the display written outside ColourVision", COLOUR_VISION),
    )
    private val xml = listOf(
        Rule(3, "windowBlurBehindEnabled\"?>\\s*true|windowBlurBehindEnabled=\"true\"|windowBlurBehindRadius|windowBackgroundBlurRadius", BLUR),
        Rule(4, "backgroundDimEnabled\"\\s*>\\s*true|backgroundDimEnabled=\"true\"", "dim behind a window"),
        Rule(5, "colorMode\\s*=\\s*\"(?:wideColorGamut|hdr)\"|colorMode\"\\s*>\\s*(?:wideColorGamut|hdr)", COLOUR),
        Rule(7, "name=\"$PANEL_BLUR\"\\s*>\\s*true", "the blur of the volume panel switched on again, and the video under it blinks"),
    )
    private val opaque = Regex("PixelFormat\\.(?!TRANSLUCENT\\b|TRANSPARENT\\b)\\w+")
    private val codeComment = Regex("/\\*.*?\\*/|//[^\\n]*", RegexOption.DOT_MATCHES_ALL)
    private val xmlComment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val blurOff = Regex("<bool\\s+name=\"$PANEL_BLUR\"\\s*>\\s*false\\s*</bool>")
    private val outside = setOf("test", "tests", "build", "out", ".git", "third_party")

    fun main(args: List<String>, io: Io): Int {
        val root = when {
            args.size == 1 -> Kt.defaultRoot()
            args.size == 3 && args[0] == "--root" -> File(args[1])
            else -> throw UsageError(USAGE, "check is the one command")
        }
        if (args.last() != "check") throw UsageError(USAGE, "unknown command ${args.last()}")
        val hits = check(root)
        hits.forEach(io.out::println)
        io.out.println("video plane: ${if (hits.isEmpty()) "every window leaves the video alone" else "${hits.size} places take the video off its plane"}")
        return if (hits.isEmpty()) 0 else 1
    }

    fun check(root: File): List<Hit> {
        if (!File(root, FACTORY).isFile) throw ToolError("$FACTORY is missing, the one factory of the windows")
        val overlay = File(root, SYSTEM_UI)
        val panel = if (overlay.isFile && blurOff.containsMatchIn(without(overlay.readText(), xmlComment))) emptyList() else listOf(Hit(SYSTEM_UI, 1, 7, "$PANEL_BLUR is not switched off"))
        return panel + ROOTS.flatMap { files(File(root, it)) }.flatMap { file -> hits(file.relativeTo(root).invariantSeparatorsPath, file.readText()) }
    }

    private fun files(top: File): List<File> = top.walkTopDown().onEnter { it == top || it.name !in outside && !Tree.isLink(it) }.filter { it.extension in setOf("java", "kt", "xml") && it.isFile }.sortedBy { it.path }.toList()

    private fun hits(path: String, text: String): List<Hit> {
        val isXml = path.endsWith(".xml")
        val body = without(text, if (isXml) xmlComment else codeComment)
        fun line(at: Int) = 1 + body.substring(0, at).count { it == '\n' }
        val found = (if (isXml) xml else code).filter { it.except != path }.flatMap { rule -> rule.words.findAll(body).map { Hit(path, line(it.range.first), rule.number, rule.what) } }
        return if (path != FACTORY) found else found + opaque.findAll(body).map { Hit(path, line(it.range.first), 2, "the factory gives another format than translucent: ${it.value}") }
    }

    /** [text] without its comments, with the same lines. */
    private fun without(text: String, comment: Regex) = comment.replace(text) { "\n".repeat(it.value.count { c -> c == '\n' }) }
}
