// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.privacy

import java.io.File
import org.lumen.kt.Io
import org.lumen.kt.Kt
import org.lumen.kt.Tree
import org.lumen.kt.UsageError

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

    /** One call in the code that listens: the file and the kind of [LISTEN]. */
    data class Use(val path: String, val kind: String)

    /** One row of [USES]: the file, the kind, when it listens, the maintainer's state. */
    data class UseRow(val path: String, val kind: String, val trigger: String, val owner: String, val line: Int)

    /** Tables of permissions besides the XML lists: the Core recipes' requests a Store Core update may repeat. */
    val TABLES = listOf("apps/store/core_permissions.tsv")

    /** No app: test fixtures, stock analysis notes, the SDK's header jars, third-party source trees. */
    private val NOT_APP = Regex("(^|/)(test|tests|research|third_party)/|^apps/sdk/")

    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val ELEMENT = Regex("<(uses-permission|uses-permission-sdk-23|permission)\\b[^>]*?\\bname\\s*=\\s*\"([^\"]+)\"")

    /** One place that asks for a sensor permission. */
    data class Hit(val path: String, val permission: String)

    /** One row of the table: the place, the app it belongs to, why it needs it, the maintainer's state. */
    data class Row(val path: String, val permission: String, val app: String, val why: String, val owner: String, val line: Int) {
        /**
         * The row's place: its path, where `*` stands for any part of one file or folder name (a file whose name holds a
         * model word is written with `*` there, so the table names no model: kt rename guard).
         */
        fun names(h: Hit): Boolean = h.permission == permission && glob(path).matches(h.path)
    }

    /** A path with `*` (any characters but '/') as a regex of the whole path. */
    fun glob(path: String): Regex = Regex(path.split('*').joinToString("[^/]*") { Regex.escape(it) })

    fun main(args: List<String>, io: Io): Int {
        var root = Kt.defaultRoot()
        val rest = ArrayList<String>()
        var i = 0
        while (i < args.size) {
            if (args[i] == "--root") {
                root = File(args.getOrNull(i + 1) ?: throw UsageError(USAGE, "--root needs a folder"))
                i += 2
            } else {
                rest.add(args[i++])
            }
        }
        if (rest.size != 1) throw UsageError(USAGE, "one of check, list")
        val tracked = Tree.tracked(root)
        return when (rest[0]) {
            "check" -> {
                val problems = check(root, tracked)
                problems.forEach { io.out.println("FAIL $it") }
                io.out.println("sensor-perms: ${hits(root, tracked).size} places, ${problems.size} failed ($TABLE)")
                io.out.println("sensor-perms: ${uses(root, tracked).size} listening calls in code ($USES)")
                if (problems.isEmpty()) 0 else 1
            }
            "list" -> {
                val rows = rows(root)
                for (h in hits(root, tracked)) {
                    val r = rows.firstOrNull { it.names(h) }
                    io.out.println("${h.path}\t${h.permission}\t${r?.app ?: "-"}\t${r?.owner ?: "NO ROW"}")
                }
                val urs = useRows(root)
                for (u in uses(root, tracked)) {
                    val r = urs.firstOrNull { it.path == u.path && it.kind == u.kind }
                    io.out.println("${u.path}\t${u.kind}\t${r?.trigger ?: "-"}\t${r?.owner ?: "NO ROW"}")
                }
                0
            }
            else -> throw UsageError(USAGE, "unknown ${rest[0]}")
        }
    }

    /** Every tracked place of the apps that names a sensor permission, sorted. */
    fun hits(root: File, tracked: Collection<String>): List<Hit> {
        val out = sortedSetOf(compareBy<Hit>({ it.path }, { it.permission }))
        for (p in tracked) {
            if (ROOTS.none { p.startsWith(it) } || NOT_APP.containsMatchIn(p)) continue
            val f = File(root, p)
            if (!f.isFile) continue
            when {
                p.endsWith(".xml") -> xmlHits(f.readText(Charsets.UTF_8)).forEach { out.add(Hit(p, it)) }
                p.endsWith(".manifest.diff") -> xmlHits(added(f.readText(Charsets.UTF_8))).forEach { out.add(Hit(p, it)) }
                p in TABLES -> tableHits(f.readText(Charsets.UTF_8)).forEach { out.add(Hit(p, it)) }
            }
        }
        return out.toList()
    }

    /** Every call of the apps' code that listens (one per file and kind), sorted. */
    fun uses(root: File, tracked: Collection<String>): List<Use> {
        val out = sortedSetOf(compareBy<Use>({ it.path }, { it.kind }))
        for (p in tracked) {
            if (ROOTS.none { p.startsWith(it) } || NOT_APP.containsMatchIn(p)) continue
            if (!p.endsWith(".java") && !p.endsWith(".kt")) continue
            val f = File(root, p)
            if (!f.isFile) continue
            codeKinds(f.readText(Charsets.UTF_8)).forEach { out.add(Use(p, it)) }
        }
        return out.toList()
    }

    /** The kinds of [LISTEN] a source file calls (comments left out; speech only next to SpeechRecognizer). */
    fun codeKinds(text: String): Set<String> {
        val code = CODE_COMMENT.replace(text, "")
        return LISTEN.filter { (kind, rx) -> rx.containsMatchIn(code) && (kind != "speech" || "SpeechRecognizer" in code) }
            .keys.toSortedSet()
    }

    /** The rows of [USES] (none when it is missing). */
    fun useRows(root: File): List<UseRow> {
        val f = File(root, USES)
        if (!f.isFile) return emptyList()
        val out = ArrayList<UseRow>()
        f.readLines(Charsets.UTF_8).forEachIndexed { n, line ->
            if (line.isBlank() || line.startsWith("#")) return@forEachIndexed
            val c = line.split('\t')
            out.add(UseRow(c.getOrElse(0) { "" }, c.getOrElse(1) { "" }, c.getOrElse(2) { "" }, c.getOrElse(3) { "" }, n + 1))
        }
        return out
    }

    /** The problems of the code side: every listening call has its row, every row still names one. */
    fun checkUses(root: File, tracked: Collection<String>): List<String> {
        val uses = uses(root, tracked)
        val rows = useRows(root)
        val out = ArrayList<String>()
        for (r in rows) {
            if (r.kind !in LISTEN) out.add("$USES:${r.line}: ${r.kind} is no kind of the guard (${LISTEN.keys.joinToString()})")
            if (r.trigger.isBlank() || r.owner.isBlank()) {
                out.add("$USES:${r.line}: ${r.path} ${r.kind}: the row needs when it listens and the maintainer's state")
            }
            if (uses.none { it.path == r.path && it.kind == r.kind }) {
                out.add("$USES:${r.line}: ${r.path} no longer has a ${r.kind} call: drop the row")
            }
        }
        val seen = HashSet<Pair<String, String>>()
        for (r in rows) if (!seen.add(r.path to r.kind)) out.add("$USES:${r.line}: ${r.path} ${r.kind} twice")
        for (u in uses) {
            if (rows.none { it.path == u.path && it.kind == u.kind }) {
                out.add("${u.path} listens (${u.kind}): the microphone is only for voice and only on a button press; a " +
                    "use the owner must see goes into $USES with when it listens")
            }
        }
        return out
    }

    /** The lines a recipe's manifest diff adds to the shared manifest (its "+" lines, the file header left out). */
    fun added(diff: String): String = diff.lineSequence()
        .filter { it.startsWith("+") && !it.startsWith("+++") }
        .joinToString("\n") { it.substring(1) }

    /** The sensor permissions an XML file asks for or lists (uses-permission, permission rows), comments left out. */
    fun xmlHits(text: String): Set<String> =
        ELEMENT.findAll(COMMENT.replace(text, "")).map { it.groupValues[2].trim() }.filter { it in SENSOR }.toSortedSet()

    /** The sensor permissions a table names in any column of a row (comment lines left out). */
    fun tableHits(text: String): Set<String> = text.lineSequence()
        .filter { !it.startsWith("#") }
        .flatMap { it.split('\t').asSequence() }
        .map { it.trim() }
        .filter { it in SENSOR }
        .toSortedSet()

    /** The rows of the table (none when it is missing). */
    fun rows(root: File): List<Row> {
        val f = File(root, TABLE)
        if (!f.isFile) return emptyList()
        val out = ArrayList<Row>()
        f.readLines(Charsets.UTF_8).forEachIndexed { n, line ->
            if (line.isBlank() || line.startsWith("#")) return@forEachIndexed
            val c = line.split('\t')
            out.add(Row(c.getOrElse(0) { "" }, c.getOrElse(1) { "" }, c.getOrElse(2) { "" }, c.getOrElse(3) { "" },
                c.getOrElse(4) { "" }, n + 1))
        }
        return out
    }

    /** The guard's problems, empty when green. */
    fun check(root: File, tracked: Collection<String>): List<String> {
        val hits = hits(root, tracked)
        val rows = rows(root)
        val out = ArrayList<String>()
        for (r in rows) {
            if (r.permission !in SENSOR) out.add("$TABLE:${r.line}: ${r.permission} is no sensor permission of the guard")
            if (r.app.isBlank() || r.why.isBlank() || r.owner.isBlank()) {
                out.add("$TABLE:${r.line}: ${r.path} ${r.permission}: the row needs the app, why and the maintainer's state")
            }
            if (hits.none { r.names(it) }) {
                out.add("$TABLE:${r.line}: ${r.path} no longer asks for ${r.permission}: drop the row")
            }
        }
        val seen = HashSet<Pair<String, String>>()
        for (r in rows) if (!seen.add(r.path to r.permission)) out.add("$TABLE:${r.line}: ${r.path} ${r.permission} twice")
        for (h in hits) {
            if (rows.none { it.names(h) }) {
                out.add("${h.path} asks for ${h.permission}: no Lumen app may use a camera or a microphone; a need the " +
                    "owner must see goes into $TABLE with the app and why")
            }
        }
        out += checkUses(root, tracked)
        return out
    }
}
