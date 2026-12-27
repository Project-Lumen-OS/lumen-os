// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.privacy

import java.io.File
import org.lumen.kt.Io
import org.lumen.kt.Tree
import org.lumen.kt.Words

/**
 * kt sensor-perms: no Lumen app may open a camera or a microphone, or capture what other apps play or hear, unless the
 * owner sees it in a reviewed row (maintainer promise 2026-12-15: "no Lumen app has camera or microphone permission").
 *
 *   kt sensor-perms [--root GSI] check     the guard (part of ./gradlew guards)
 *   kt sensor-perms [--root GSI] list      every place that asks for such a permission, with its row
 *
 * It reads every tracked manifest and permission list of the Lumen apps: the XML files under apps/, devices/,
 * vendors/ and platform/ (an app's AndroidManifest.xml, a recipe's *.manifest.xml or the lines its *.manifest.diff adds,
 * the image's privapp-permissions and default-permissions lists; XML comments do not count) and the Core update table
 * apps/store/core_permissions.tsv (what a Store update of Core may request). Test fixtures, stock analysis notes, the SDK
 * headers and third-party trees are no app. Every place that names one of [SENSOR] must be a row of [TABLE] (path,
 * permission, the app, why, the maintainer's state), and every row must still name a place: a new microphone user is red
 * until it is written down, and a removed one takes its row with it.
 *
 * The code too (2026-12-16: the microphone only for voice, only when the user presses the voice button): every
 * call in the apps' Java or Kotlin code that opens a microphone or reads audio ([LISTEN]: a speech recogniser's
 * startListening, AudioRecord or MediaRecorder, a Visualizer, a hotword or sound trigger detector) must be a row of
 * [USES] (path, kind, when it listens, the maintainer's state), and every row must still name such a call. Comments do not
 * count; startListening counts only in a file that names SpeechRecognizer (Wi-Fi Direct has a startListening too).
 */
object SensorPermissions {
    const val USAGE = "usage: kt sensor-perms [--root GSI] (check | list)"
    const val TABLE = "tools/privacy/sensor_permissions.tsv"

    /** The permissions that open a camera or a microphone, or capture what other apps play, show or hear. */
    val SENSOR: Set<String> = listOf(
        "CAMERA", "SYSTEM_CAMERA", "BACKGROUND_CAMERA", "CAMERA_HEADLESS_SYSTEM_USER", "CAMERA_OPEN_CLOSE_LISTENER",
        "RECORD_AUDIO", "RECORD_BACKGROUND_AUDIO", "CAPTURE_AUDIO_OUTPUT", "CAPTURE_MEDIA_OUTPUT",
        "CAPTURE_VOICE_COMMUNICATION_OUTPUT", "CAPTURE_AUDIO_HOTWORD", "CAPTURE_TUNER_AUDIO_INPUT",
        "MANAGE_SOUND_TRIGGER", "SOUND_TRIGGER_RUN_IN_BATTERY_SAVER", "BIND_HOTWORD_DETECTION_SERVICE",
        "BIND_VISUAL_QUERY_DETECTION_SERVICE", "ACCESS_ULTRASOUND", "CAPTURE_VIDEO_OUTPUT", "CAPTURE_SECURE_VIDEO_OUTPUT",
    ).map { "android.permission.$it" }.toSet()

    /** Where the Lumen apps' manifests and permission lists live. */
    val ROOTS = listOf("apps/", "devices/", "vendors/", "platform/")

    /** The table of the calls in the apps' code that open a microphone or read audio. */
    const val USES = "tools/privacy/mic_uses.tsv"

    /** What the code calls to listen, by kind; matched in the code with its comments removed. */
    val LISTEN: Map<String, Regex> = linkedMapOf(
        "speech" to Regex("\\.startListening\\s*\\("),
        "record" to Regex("\\bnew\\s+(?:android\\.media\\.)?(?:AudioRecord|MediaRecorder)\\s*\\(|\\bAudioRecord\\.Builder\\b"),
        "visualizer" to Regex("\\bnew\\s+(?:android\\.media\\.audiofx\\.)?Visualizer\\s*\\("),
        "hotword" to Regex("\\b(?:AlwaysOnHotwordDetector|HotwordDetectionService|SoundTriggerManager|createHotwordDetector)\\b"),
    )

    /** Java and Kotlin comments (a block or the rest of a line). */
    private val CODE_COMMENT = Regex("/\\*.*?\\*/|//[^\\n]*", RegexOption.DOT_MATCHES_ALL)

    /** Tables of permissions besides the XML lists: the Core recipes' requests a Store Core update may repeat. */
    val TABLES = listOf("apps/store/core_permissions.tsv")

    /** No app: test fixtures, stock analysis notes, the SDK's header jars, third-party source trees. */
    private val NOT_APP = Regex("(^|/)(test|tests|research|third_party)/|^apps/sdk/")

    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val ELEMENT = Regex("<(uses-permission|uses-permission-sdk-23|permission)\\b[^>]*?\\bname\\s*=\\s*\"([^\"]+)\"")

    /** A file of the apps and [what] it has: the permission that it asks for, or the kind of [LISTEN] that it calls. */
    data class Hit(val path: String, val what: String)

    /**
     * A row of a table: a place, and behind it [words] with what somebody has to know about it, the maintainer's state last. In [path] a `*` stands for any part of one file or folder name (a file whose
     * name holds a model word is written with `*` there, so the table names no model).
     */
    class Row(val path: String, val what: String, val words: List<String>, val line: Int) {
        private val places = glob(path)
        fun names(hit: Hit): Boolean = hit.what == what && places.matches(hit.path)
    }

    /** A path with `*` (any characters but '/') as a regex of the whole path. */
    fun glob(path: String): Regex = Regex(path.split('*').joinToString("[^/]*") { Regex.escape(it) })

    /** The two tables. A place without a row is refused, and so is a row without a place. A row has so many [words] behind its place, of which it [needs] every one. */
    private enum class Ledger(val table: String, val words: Int, val known: Set<String>, val unknown: String, val needs: String, val gone: (String) -> String, val new: (String) -> String) {
        MANIFESTS(TABLE, 3, SENSOR, "is no sensor permission of the guard", "the app, why and the maintainer's state", { "asks for $it" },
            { "asks for $it: no Lumen app may use a camera or a microphone; a need the owner must see goes into $TABLE with the app and why" }),
        CODE(USES, 2, LISTEN.keys, "is no kind of the guard (${LISTEN.keys.joinToString()})", "when it listens and the maintainer's state", { "has a $it call" },
            { "listens ($it): the microphone is only for voice and only on a button press; a use the owner must see goes into $USES with when it listens" });

        /** None when the table is missing. */
        fun rows(root: File): List<Row> = File(root, table).takeIf { it.isFile }?.readLines().orEmpty().withIndex().filter { (_, line) -> line.isNotBlank() && !line.startsWith("#") }.map { (index, line) ->
            val cells = line.split('\t') + List(2 + words) { "" }
            Row(cells[0], cells[1], cells.subList(2, 2 + words), index + 1)
        }

        fun faults(rows: List<Row>, hits: List<Hit>): List<String> {
            val twice = rows.groupBy { it.path to it.what }.values.flatMap { it.drop(1) }.map { "$table:${it.line}: ${it.path} ${it.what} twice" }
            return rows.flatMap { row ->
                listOfNotNull("${row.what} $unknown".takeIf { row.what !in known }, "${row.path} ${row.what}: the row needs $needs".takeIf { row.words.any(String::isBlank) },
                    "${row.path} no longer ${gone(row.what)}: drop the row".takeIf { hits.none(row::names) }).map { "$table:${row.line}: $it" }
            } + twice + hits.filter { hit -> rows.none { it.names(hit) } }.map { "${it.path} ${new(it.what)}" }
        }
    }

    fun main(args: List<String>, io: Io): Int {
        val words = Words(USAGE, args)
        val (root, command) = words.root to words.command("check", "list")
        val tracked = Tree.tracked(root)
        val found = mapOf(Ledger.MANIFESTS to hits(root, tracked), Ledger.CODE to uses(root, tracked))
        if (command == "list") {
            for ((ledger, hits) in found) ledger.rows(root).let { rows ->
                for (hit in hits) rows.firstOrNull { it.names(hit) }.let { row -> io.out.println("${hit.path}\t${hit.what}\t${row?.words?.first() ?: "-"}\t${row?.words?.last() ?: "NO ROW"}") }
            }
            return 0
        }
        val problems = check(root, tracked)
        problems.forEach { io.out.println("FAIL $it") }
        io.out.println("sensor-perms: ${found.getValue(Ledger.MANIFESTS).size} places, ${problems.size} failed ($TABLE)")
        io.out.println("sensor-perms: ${found.getValue(Ledger.CODE).size} listening calls in code ($USES)")
        return if (problems.isEmpty()) 0 else 1
    }

    /** The guard's problems, empty when green. */
    fun check(root: File, tracked: Collection<String>): List<String> = Ledger.MANIFESTS.faults(Ledger.MANIFESTS.rows(root), hits(root, tracked)) + Ledger.CODE.faults(Ledger.CODE.rows(root), uses(root, tracked))

    /** What [read] finds in the tracked files of the apps, by their path and text, sorted. */
    private fun ask(root: File, tracked: Collection<String>, read: (path: String, text: () -> String) -> Set<String>): List<Hit> =
        tracked.filter { path -> ROOTS.any(path::startsWith) && !NOT_APP.containsMatchIn(path) && File(root, path).isFile }.sorted().flatMap { path -> read(path) { File(root, path).readText() }.sorted().map { Hit(path, it) } }

    /** Every place of the apps that names a sensor permission. */
    fun hits(root: File, tracked: Collection<String>): List<Hit> = ask(root, tracked) { path, text ->
        when {
            path.endsWith(".xml") -> xmlHits(text())
            path.endsWith(".manifest.diff") -> xmlHits(added(text()))
            path in TABLES -> tableHits(text())
            else -> emptySet()
        }
    }

    /** Every call of the apps' code that listens, one for each file and kind. */
    fun uses(root: File, tracked: Collection<String>): List<Hit> = ask(root, tracked) { path, text -> if (path.endsWith(".java") || path.endsWith(".kt")) codeKinds(text()) else emptySet() }

    /** The kinds of [LISTEN] a source file calls (comments left out; speech only next to SpeechRecognizer). */
    fun codeKinds(text: String): Set<String> {
        val code = CODE_COMMENT.replace(text, "")
        return LISTEN.filter { (kind, call) -> call.containsMatchIn(code) && (kind != "speech" || "SpeechRecognizer" in code) }.keys
    }

    /** The lines a recipe's manifest diff adds to the shared manifest (its "+" lines, the file header left out). */
    private fun added(diff: String): String = diff.lines().filter { it.startsWith("+") && !it.startsWith("+++") }.joinToString("\n") { it.drop(1) }

    /** The sensor permissions an XML file asks for or lists (uses-permission, permission rows), comments left out. */
    fun xmlHits(text: String): Set<String> = ELEMENT.findAll(COMMENT.replace(text, "")).map { it.groupValues[2].trim() }.filter { it in SENSOR }.toSortedSet()

    /** The sensor permissions a table names in any column of a row (comment lines left out). */
    fun tableHits(text: String): Set<String> = text.lines().filter { !it.startsWith("#") }.flatMap { it.split('\t') }.map { it.trim() }.filter { it in SENSOR }.toSortedSet()
}
