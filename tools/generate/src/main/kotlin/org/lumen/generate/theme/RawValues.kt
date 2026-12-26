// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.generate.theme

import java.io.File
import java.util.function.BiFunction
import org.lumen.generate.Tree
import org.lumen.generate.theme.RawValues.What.*

/**
 * No screen has a colour, a size or a duration of its own: it takes the name of one from the theme. A screen with a number of its own looks different from the others and stays as it is when the
 * look changes, and no test of the screen can tell. So this reads the sources and the resources of all apps. A value that is data and not look, such as a colour code of a vendor, says so on its
 * line: `// theme: <reason>`, in XML `<!-- theme: <reason> -->`.
 */
class RawValues : BiFunction<File, List<String>, List<String>> {
    enum class What(val words: String) {
        COLOUR("the colour"), OPACITY("the opacity"), TEXT_SIZE("the text size"), FACE("the typeface"), RADIUS("the radius"), STROKE("the stroke"), SPACING("the spacing"), SHADOW("the shadow"),
        TIME("the duration"), CURVE("the curve"), SCALE("the scale"), WINDOW("the window flag"), SIZE("the size")
    }

    /** A value that the theme should have. */
    data class Raw(val file: String, val line: Int, val what: What, val value: String)

    override fun apply(root: File, words: List<String>): List<String> {
        val tree = Tree(root)
        val made = Theme.make(tree).keys
        val files = tree.below("apps", "vendors").filter { asked(it) && it !in made }
        val taken = parameters((tree.names(THEME).filter { it.endsWith(".java") }.map { "$THEME/$it" } + files.filter { it.endsWith(".java") }).map(tree::text))
        return files.flatMap { file ->
            val text = tree.text(file)
            if (file.endsWith(".xml")) RawXml(file, text).found.map(::said)
            else RawJava(file, text, taken).let { java -> java.found.map(::said) + java.weights.map { (line, weight) -> "$file:$line: $weight alone. Take a role of Theme.Text, which has its weight" } }
        }
    }

    private fun said(raw: Raw) = "${raw.file}:${raw.line}: ${raw.what.words} ${raw.value} is not of the theme. Take a role of it (tools/theme/DESIGN.md)"

    companion object {
        private const val THEME = "apps/core/lumen-ui/src/org/lumen/ui/theme"
        /** Tests, what others built or wrote, and what is no source. */
        private val outside = setOf("tests", "out", "sdk", "stubs", "lib", "jni", "assets", "test", "build")
        private val texts = Regex(".*/res/(values-([a-z]{2}(-r[A-Z]{2})?(-[a-z]+)?|b\\+.*)/.*|values[^/]*/strings[^/]*\\.xml)")

        fun asked(file: String) = !file.startsWith("$THEME/") && file.split('/').dropLast(1).none(outside::contains) &&
            (file.endsWith(".java") || file.endsWith(".xml") && "/res/" in file && !texts.matches(file))

        private val annotations = mapOf("ThemeColor" to COLOUR, "ThemeDimen" to SIZE, "ThemeAlpha" to OPACITY, "ThemeWeight" to FACE, "ThemeMs" to TIME, "ThemeScale" to SCALE)
        private val annotated = Regex("(\\w+)\\s*\\(([^()]*@Theme[^()]*)\\)")
        private val type = Regex("\\b(?:class|interface)\\s+(\\w+)")

        /** `Class.method` to the places of its parameters that take a value of the theme (@ThemeColor and the others). */
        fun parameters(sources: List<String>): Map<String, Map<Int, What>> = buildMap {
            for (source in sources.filter { "@Theme" in it }) {
                val text = RawJava.withoutComments(source)
                val name = type.find(text)?.groupValues?.get(1) ?: continue
                for (method in annotated.findAll(text)) {
                    val takes = RawJava.parts(method.groupValues[2]).withIndex().mapNotNull { (place, one) -> annotations[one.trim().removePrefix("@").takeWhile(Char::isLetter)]?.let { place to it } }
                    if (takes.isNotEmpty()) merge("$name.${method.groupValues[1]}", takes.toMap()) { some, more -> some + more }
                }
            }
        }

        private const val DIGITS = "(?:\\d+\\.\\d*|\\.\\d+|\\d+)"
        /** A number of Java. */
        const val NUMBER = "-?$DIGITS(?:[eE][-+]?\\d+)?[fFdDlL]?"

        /** The number without its type and its zeros. */
        fun plain(number: String): String = number.trimEnd('f', 'F', 'd', 'D', 'l', 'L').toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString() ?: number

        /** Nothing, everything and "not set" are no values of a look. */
        fun isNone(number: String) = plain(number) in setOf("0", "1", "-1")

        /** #AARRGGBB of any of its short forms. */
        fun colour(hex: String): String = hex.uppercase().trimStart('#').let { digits ->
            val whole = if (digits.length < 5) digits.map { "$it$it" }.joinToString("") else digits
            "#" + if (whole.length == 6) "FF$whole" else whole
        }
    }
}

/** The raw values of a Java file, one for each line and value. Only a file that draws has any. */
class RawJava(private val file: String, source: String, private val taken: Map<String, Map<Int, RawValues.What>>) {
    private val text = withoutComments(source)
    private val lines = text.split('\n')
    private val starts = lines.runningFold(0) { at, line -> at + line.length + 1 }
    private val isStyle = STYLE.containsMatchIn(file)
    val found = LinkedHashSet<RawValues.Raw>()
    val weights: List<Pair<Int, String>> = lines.withIndex().filter { WAIVER !in it.value }.flatMap { (at, line) -> WEIGHT.findAll(line).map { at + 1 to it.value } }

    init {
        if (isStyle || DRAWS.containsMatchIn(source)) {
            lines.forEachIndexed(::ask)
            askCalls()
        }
    }

    private fun raw(line: Int, what: RawValues.What, value: String) { if (WAIVER !in lines[line]) found += RawValues.Raw(file, line + 1, what, value) }
    private fun lineOf(at: Int) = starts.binarySearch(at).let { if (it < 0) -it - 2 else it }

    /** What one line says: colours, fonts, flags of a window, margins and constants with a telling name. */
    private fun ask(at: Int, line: String) {
        if (!NO_COLOUR.containsMatchIn(line)) {
            for (one in HEX8.findAll(line)) raw(at, COLOUR, RawValues.colour(one.groupValues[1]))
            if (COLOUR_WORD.containsMatchIn(line)) for (one in HEX6.findAll(line)) raw(at, COLOUR, RawValues.colour(one.groupValues[1]))
        }
        for (one in COLOUR_TEXT.findAll(line)) raw(at, COLOUR, RawValues.colour(one.groupValues[1]))
        for (one in COLOUR_NAME.findAll(line)) raw(at, COLOUR, "Color.${one.groupValues[1]}")
        for (one in COLOUR_CALL.findAll(line)) raw(at, COLOUR, "Color.${one.groupValues[1]}(${arguments(line, one.range.last).filterNot(Char::isWhitespace)})")
        for (one in WINDOW_FLAG.findAll(line)) raw(at, WINDOW, one.groupValues.drop(1).first(String::isNotEmpty))
        for (one in TYPEFACE.findAll(line)) raw(at, FACE, one.value)
        for (it in MARGIN.findAll(line)) for (number in numbers(it.groupValues[1])) raw(at, SPACING, RawValues.plain(number))
        if (CONSTANT.containsMatchIn(line) || at > 0 && lines[at - 1].let { CONSTANT.containsMatchIn(it) && it.trimEnd().endsWith(',') })
            for (it in DECLARED.findAll(line)) {
                val (name, number) = it.destructured
                if (!RawValues.isNone(number)) CONSTANTS.firstOrNull { (words, _) -> words.containsMatchIn(name) }?.let { (_, what) -> raw(at, what, RawValues.plain(number)) }
            }
    }

    /** What is given to a call that draws, over all lines of its arguments. A number belongs to the first of the three kinds of calls that has it. */
    private fun askCalls() {
        val claimed = mutableListOf<IntRange>()
        fun calls(pattern: Regex, ask: (name: String, arguments: String, line: Int) -> Unit) {
            for (call in pattern.findAll(text)) {
                val arguments = arguments(text, call.range.last)
                if (pattern !== CALL && claimed.any { call.range.first in it }) continue
                claimed += call.range.last + 1..<call.range.last + 1 + arguments.length
                ask(call.groupValues[1], arguments, lineOf(call.range.first))
            }
        }
        calls(CALL) { name, arguments, line ->
            when (val what = CALLS.getValue(name)) {
                null -> Unit
                CURVE -> parts(arguments).map { RawValues.plain(it.trim()) }.let { if (it.isNotEmpty() && it.all(POINT::matches)) raw(line, CURVE, "${name.removeSuffix("Interpolator")}(${it.joinToString(",")})") }
                // Paint.setAlpha counts to 255, which is opaque
                OPACITY -> for (it in numbers(arguments)) if (name != "setAlpha" || '.' in it || it.last() in "fF") raw(line, OPACITY, RawValues.plain(it)) else if (it != "255") raw(line, OPACITY, "$it of 255")
                else -> for (it in numbers(arguments)) raw(line, what, RawValues.plain(it))
            }
        }
        // MenuStyle.text(c, 22, 600, ink): a number from 100 on is a weight, a smaller one a size
        calls(TEXT_CALL) { _, arguments, line ->
            for (number in numbers(arguments).map(RawValues::plain)) when (number.toDouble()) {
                in 100.0..1000.0 -> if ('.' !in number) raw(line, FACE, "weight $number")
                in 6.0..<100.0 -> raw(line, TEXT_SIZE, number)
            }
        }
        if (taken.isNotEmpty()) calls(Regex("(?<![\\w.])(${taken.keys.joinToString("|", transform = Regex::escape)})\\s*\\(")) { name, arguments, line ->
            val given = parts(arguments)
            for ((place, what) in taken.getValue(name)) given.getOrNull(place)?.let { one ->
                if (what == COLOUR) for (it in HEX8.findAll(one)) raw(line, COLOUR, RawValues.colour(it.groupValues[1])) else for (it in numbers(one)) raw(line, what, RawValues.plain(it))
            }
        }
    }

    companion object {
        private const val WAIVER = "// theme:"
        private val TOKEN = Regex("\"\"\"(?s:.*?)\"\"\"|\"[^\"\\\\\n]*+(?:\\\\.[^\"\\\\\n]*+)*+\"|'[^'\\\\\n]*+(?:\\\\.[^'\\\\\n]*+)*+'|//[^\n]*|/\\*(?s:.*?)\\*/")

        /** The source with blanks in place of its comments, so that every line stays where it is. A waiver stays too. */
        fun withoutComments(source: String) = TOKEN.replace(source) { token ->
            val isComment = token.value[0] == '/' && !token.value.trimStart('/', ' ').startsWith("theme:")
            if (isComment) token.value.map { if (it == '\n') it else ' ' }.joinToString("") else token.value
        }

        /** What stands in the parentheses that open [at]. */
        private fun arguments(text: String, at: Int): String {
            var open = 0
            for (place in at until text.length) when (text[place]) { '(' -> open++; ')' -> if (--open == 0) return text.substring(at + 1, place) }
            return text.substring(at + 1)
        }

        /** The arguments one by one. */
        fun parts(arguments: String): List<String> {
            val parts = mutableListOf(StringBuilder())
            var open = 0
            for (char in arguments) {
                if (char in "(<[{") open++ else if (char in ")>]}") open--
                if (char == ',' && open == 0) parts += StringBuilder() else parts.last().append(char)
            }
            return parts.map(StringBuilder::toString).let { if (it.last().isBlank()) it.dropLast(1) else it }
        }

        private val TEXTS = Regex("\"[^\"]*\"")
        private val ALONE = Regex("(?<![\\w.])(${RawValues.NUMBER})(?![\\w.])")

        /** The numbers of an argument. A half or the double of something is arithmetic. */
        private fun numbers(arguments: String): List<String> = TEXTS.replace(arguments, "").let { text ->
            ALONE.findAll(text).filter { number ->
                val before = text.substring(0, number.range.first).trimEnd()
                val doubled = RawValues.plain(number.value) == "2" && (before.endsWith('*') || text.substring(number.range.last + 1).trimStart().startsWith('*'))
                !RawValues.isNone(number.value) && !before.endsWith('/') && !doubled
            }.map(MatchResult::value).toList()
        }

        private val DRAWS = Regex("(?m)^import\\s+android\\.(graphics|view|widget|animation|text)\\b")
        /** A class that holds measures by name. */
        private val STYLE = Regex("(Style|Look|Theme|Tokens|Place|Sizes|Metrics|Dims)\\.java$")
        private val WEIGHT = Regex("(?<![\\w.])(?:Theme\\.)?Weight\\.[A-Z][A-Z0-9_]*\\b")

        private val HEX8 = Regex("\\b0[xX]([0-9A-Fa-f]{8})\\b")
        private val HEX6 = Regex("\\b0[xX]([0-9A-Fa-f]{6})\\b")
        private val COLOUR_TEXT = Regex("\"(#[0-9A-Fa-f]{6}(?:[0-9A-Fa-f]{2})?)\"")
        private val COLOUR_CALL = Regex("(?<![\\w.])Color\\.(rgb|argb|parseColor|valueOf)\\s*\\(")
        private val COLOUR_NAME = Regex("(?<![\\w.])(?:android\\.graphics\\.)?Color\\.(WHITE|BLACK|GRAY|DKGRAY|LTGRAY|RED|GREEN|BLUE|YELLOW|CYAN|MAGENTA)\\b")
        /** Here a number with eight digits is a flag, a mask, an id or a code of the hardware. */
        private val NO_COLOUR = Regex("FLAG|[Ff]lags?\\b|MASK|[Mm]ask|privateFlags|SYSTEM_UI|addFlags|setFlags|Intent|[&^~]\\s*0[xX]|0[xX][0-9A-Fa-f]+\\s*[&^]|<<|>>|\\bR\\.|0[xX]7[fF][0-9A-Fa-f]{6}|hash|Hash|" +
            "crc|CRC|magic|MAGIC|seed|SEED|\\bcode\\b|CODE|TRANSACTION|Binder|Parcel|byte|Byte|\\bkey\\b|KEY|usage|Usage|vid|pid|VID|PID|scan|offset|OFFSET|Integer\\.MAX|Long\\.|serial|nonce")
        /** Here one with six digits is a colour. */
        private val COLOUR_WORD = Regex("[Cc]olou?r|COLOU?R|Paint|paint|\\bink\\b|INK|Tint|tint|BG|[Bb]ackground|FILL|[Ff]ill|TEXT|[Tt]ext|SCRIM|[Ss]crim|ACCENT|[Aa]ccent|RING|[Rr]ing|SHADOW|[Ss]hadow|" +
            "PANEL|[Pp]anel|TILE|[Tt]ile|STROKE|[Ss]troke|TRACK|[Tt]rack|DIM|GLOW|LINE|SURFACE|int\\[\\]")

        private val MARGIN = Regex("\\.(?:left|right|top|bottom)Margin\\s*=\\s*([^;]+);")
        /** A window over others is made by Overlays of the theme. */
        private val WINDOW_FLAG = Regex("\\b(?:WindowManager\\.)?LayoutParams\\.(TYPE_APPLICATION_OVERLAY|TYPE_SYSTEM_OVERLAY|FLAG_NOT_TOUCHABLE|FLAG_DIM_BEHIND)\\b|\\b(dimAmount)\\s*=|" +
            "\\b(setDimAmount)\\s*\\(|\\b(setTrustedOverlay)\\s*\\(")
        private val TYPEFACE = Regex("\\bTypeface\\.(?:create|DEFAULT_BOLD|BOLD|ITALIC|BOLD_ITALIC|MONOSPACE|SERIF|SANS_SERIF)\\b|\\bsetFakeBoldText\\s*\\(\\s*true|'wght'\\s*\"?\\s*\\+?\\s*\\d+")

        private val CONSTANT = Regex("\\bstatic\\s+final\\s+(?:int|float|long|double)\\s+[A-Z]")
        private val DECLARED = Regex("\\b([A-Z][A-Z0-9_]*)\\s*=\\s*(${RawValues.NUMBER})\\s*(?=[;,])")
        /** What the name of a constant says. A time that waits for a key, a sound or an answer moves nothing on the screen. */
        private val CONSTANTS = listOf(
            "(^|_)(TEXT_SIZE|TITLE_SIZE|SIZE_TEXT|FONT)$|(TITLE|TEXT|LABEL|VALUE|BODY|CAPTION|HEADER|DESC)_SIZE$|^(HINT|TITLE|LABEL|VALUE|SMALL|SECTION|BODY|CAPTION|NOTE|SUBTITLE)$" to TEXT_SIZE,
            "(^|_)(RADIUS|R|CORNER|RAD)(_|$)|RADIUS" to RADIUS,
            "STROKE|_LINE_W|^RING_W|BORDER" to STROKE,
            "^(?!.*_MS$)(.*_)?(PAD|PADDING|MARGIN|GAP|INSET|SPACING|SPACE)(_|$)" to SPACING,
            "ELEVATION|SHADOW_Y|SHADOW_BLUR|SHADOW_R" to SHADOW,
            ("^(?!.*(POLL|TIMEOUT|DELAY|HOLD|RETRY|REPEAT|WAIT|PERIOD|INTERVAL|TICK|DEBOUNCE|IDLE|LONG|PRESS|AUTO))(?!(.*_)?(GUARD|COMMIT|LOST|GAP|KEY|AUDIO|SOUND)(_|$))" +
                "(?=.*(FADE|ANIM|ENTER|EXIT|SLIDE|FOCUS|SCROLL|THEME|PANEL|DURATION|MOVE|PULSE|STAGGER|SWAP|SHOW|HIDE|_IN_|_OUT_|_IN$|_OUT$))(?=.*(_MS$|^MS_|DURATION))") to TIME,
            "SCALE" to SCALE,
            "ALPHA|OPACITY" to OPACITY,
        ).map { (words, what) -> Regex(words) to what }

        /** The calls whose numbers are values of the look. The letter spacing is only claimed: a number there is no text size. */
        private val CALLS: Map<String, RawValues.What?> = listOf(
            "setTextSize" to TEXT_SIZE,
            "setLetterSpacing" to null,
            "setCornerRadius setCornerRadii drawRoundRect setRoundRect addRoundRect RoundRectShape" to RADIUS,
            "setStroke setStrokeWidth" to STROKE,
            "setPadding setPaddingRelative setMargins setMarginStart setMarginEnd setMinimumHeight setMinimumWidth setMinHeight setMinWidth setCompoundDrawablePadding setLineSpacing" to SPACING,
            "setElevation setTranslationZ translationZ setShadowLayer BlurMaskFilter" to SHADOW,
            "setDuration setStartDelay" to TIME,
            "PathInterpolator DecelerateInterpolator AccelerateInterpolator OvershootInterpolator AnticipateInterpolator" to CURVE,
            "scaleX scaleY setScaleX setScaleY scaleXBy scaleYBy" to SCALE,
            "setAlpha alpha withAlpha setDimAmount" to OPACITY,
        ).flatMap { (names, what) -> names.split(' ').map { it to what } }.toMap()
        private val CALL = Regex("(?<![\\w.])(?:new\\s+)?(?:[\\w.]*\\.)?(${CALLS.keys.joinToString("|")})\\s*\\(")
        private val TEXT_CALL = Regex("(?<![\\w])(?:[\\w]+\\.)?(text|textPaint|font|inter|label|caption|title)\\s*\\(")
        private val POINT = Regex("-?[\\d.]+")
    }
}

/** The raw values of a resource file. The colours and keyframes of a vector are its drawing. */
class RawXml(private val file: String, text: String) {
    private val isVector = listOf("<vector", "<animated-vector", "<objectAnimator").any { it in text }
    val found = LinkedHashSet<RawValues.Raw>()

    init {
        // blanks in place of the comments, so that every line stays where it is
        val lines = COMMENT.replace(text) { comment -> comment.value.map { if (it == '\n') it else ' ' }.joinToString("") }.split('\n')
        text.split('\n').forEachIndexed { at, said -> if ("<!-- theme:" !in said) ask(at, lines[at]) }
    }

    private fun raw(line: Int, what: RawValues.What, value: String) { found += RawValues.Raw(file, line + 1, what, value) }
    private fun measures(line: Int, what: RawValues.What, text: String) {
        for (it in MEASURE.findAll(text)) it.destructured.let { (number, unit) -> if (number != "0") raw(line, what, RawValues.plain(number) + unit) }
    }

    private fun ask(at: Int, line: String) {
        for (it in ATTRIBUTE.findAll(line)) {
            val (attribute, value) = it.destructured
            if (value.startsWith('@') || value.startsWith('?')) continue
            if (!isVector) for (code in COLOUR_CODE.findAll(value)) raw(at, COLOUR, RawValues.colour(code.value))
            val name = attribute.substringAfterLast(':')
            val what = if (name == "strokeWidth" && !isVector || name == "width" && "<stroke" in line) STROKE else ATTRIBUTES.firstOrNull { (names, _) -> names.containsMatchIn(name) }?.second ?: continue
            val moves = what == TIME || what == OPACITY || what == SCALE
            if (isVector && moves) continue
            if (MEASURE.containsMatchIn(value)) measures(at, what, value) else if ((moves || what == FACE) && value.isNotEmpty() && !RawValues.isNone(value)) raw(at, what, value)
        }
        if (!isVector) for (one in COLOUR_ELEMENT.findAll(line)) raw(at, COLOUR, RawValues.colour(one.groupValues[1]))
        for (it in VALUE_ELEMENT.findAll(line)) {
            val (name, value) = it.destructured
            val named = name.lowercase()
            measures(at, if (SP.containsMatchIn(value) || "text" in named) TEXT_SIZE else if ("radius" in named || "corner" in named) RADIUS else SPACING, value)
        }
    }

    private companion object {
        val COMMENT = Regex("(?s)<!--.*?-->")
        val COLOUR_CODE = Regex("#(?:[0-9A-Fa-f]{8}|[0-9A-Fa-f]{6}|[0-9A-Fa-f]{3,4})\\b")
        val MEASURE = Regex("(-?\\d+(?:\\.\\d+)?)(dp|dip|sp|px|pt|mm|in)\\b")
        val SP = Regex("\\dsp\\b")
        val ATTRIBUTE = Regex("([\\w:]+)\\s*=\\s*\"([^\"]*)\"")
        val COLOUR_ELEMENT = Regex(">\\s*(#[0-9A-Fa-f]{3,8})\\s*<")
        val VALUE_ELEMENT = Regex("<(?:dimen|integer|fraction|item)\\s+name=\"([^\"]+)\"[^>]*>([^<]*)<")
        val ATTRIBUTES = listOf(
            "textSize$" to TEXT_SIZE,
            "(textStyle|fontFamily|textFontWeight|letterSpacing|fontWeight|typeface)$" to FACE,
            "[Rr]adius$" to RADIUS,
            "(padding\\w*|layout_margin\\w*|drawablePadding|lineSpacingExtra|minHeight|minWidth|horizontalSpacing|verticalSpacing)$" to SPACING,
            "(elevation|translationZ|shadowRadius|shadowDx|shadowDy)$" to SHADOW,
            "(duration|startOffset|interpolator|controlX1|controlX2|controlY1|controlY2)$" to TIME,
            "(alpha|fromAlpha|toAlpha|backgroundDimAmount|disabledAlpha)$" to OPACITY,
            "(scaleX|scaleY|fromXScale|toXScale|fromYScale|toYScale)$" to SCALE,
        ).map { (names, what) -> Regex(names) to what }
    }
}
