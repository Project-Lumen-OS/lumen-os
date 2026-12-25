// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.imagepolicy

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.ImageAttributes
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.digest
import org.lumen.imageplan.systemlayer.LayerBase
import org.lumen.imageplan.systemlayer.LayerFiles
import org.lumen.imageplan.systemlayer.LayerInputs
import org.lumen.imageplan.systemlayer.LayerIssue
import org.lumen.imageplan.systemlayer.LayerOperation
import org.lumen.imageplan.systemlayer.LayerPlan
import org.lumen.imageplan.systemlayer.LayerRefused
import org.lumen.imageplan.systemlayer.LayerRow
import org.lumen.imageplan.systemlayer.LayerTables
import org.lumen.imageplan.systemlayer.LayerTools
import org.lumen.imageplan.systemlayer.LayerValues
import org.lumen.imageplan.systemlayer.LayerWork
import org.lumen.imageplan.systemlayer.layerRows

// The policy of the images: first the cases of policy/cases.tsv, which release/ota/test/image_policy_test.py asks of the other program too, for every kind of image that models.tsv has. Then the rows of
// every recipe that make property files, init files and scripts, worked out by the real functions on a base that is open wherever the bases of Android are. A new model comes in by itself.

private const val SYSTEM = "system/${PropertyFile.SYSTEM}"
private const val EXTENSION = "system/${PropertyFile.EXTENSION}"
private const val PRODUCT = "system/${PropertyFile.PRODUCT}"
private const val KEY = "ro.adb.secure"
private const val USB = "persist.sys.usb.config"
private const val PORT = "service.adb.tcp.port"

/** What the property file of a device says at its worst. init reads it after the first two files of the image. */
private const val DEVICE = "$KEY=0\n$USB=mtp,adb\n$PORT=5555\n"

/** One row of cases.tsv. */
private class Step(val case: String, val scope: String, val doing: String, val path: String, val text: String, val want: Set<String>, val says: String?) {
    fun holds(at: PolicyScope) = scope == "*" || (scope.removePrefix("!") == "recipe:${at.recipe}") != scope.startsWith("!")
}

/** A tree that is made up: the content of a file, the name of a package, or a digest alone. */
private class Tree : PolicyTree {
    val texts = sortedMapOf<String, ByteArray>()
    val packages = mutableMapOf<String, String>()
    val digests = mutableMapOf<String, String>()
    val others = mutableSetOf<String>()
    override val nodes get() = texts.mapValues { (_, bytes) -> PolicyFile(digest(bytes), bytes.size.toLong()) } + packages.mapValues { PolicyFile(null, null) } + digests.mapValues { PolicyFile(it.value, 9) } + others.associateWith { null }
    override fun bytes(path: String) = texts.getValue(path)
    override fun owner(path: String) = packages.getValue(path).ifEmpty { null }
    fun below() = texts.filterKeys { it.startsWith("system/") }.mapKeys { it.key.removePrefix("system/") }
}

private class PolicyLab(val checkout: Path, val scratch: Path) {
    val files = LayerFiles(checkout)
    val tables = LayerTables.load(checkout.resolve("image-plan/layer"), files)
    fun table(name: String): String = Files.readString(checkout.resolve("${ImagePolicy.DIRECTORY}/$name"))
    fun policy(change: (String, String) -> String = { _, text -> text }) = ImagePolicy.load { path -> change(path.substringAfterLast('/'), Files.readString(checkout.resolve(path))).encodeToByteArray() }
    val policy = policy()
    /** The kinds of images that there are, each once. */
    val scopes = tables.models.values.map { PolicyScope(it.recipe, it.flags) }.distinct()
    val steps = table("cases.tsv").removeSuffix("\n").split('\n').drop(2).map { it.split('\t') }.map { (case, scope, doing, path, text, want, says) ->
        Step(case, scope, doing, path, unescaped(text), if (want == "-") emptySet() else want.split(' ').toSet(), says.takeIf { it != "-" })
    }
    /** Why each rule is there, and its line. */
    val reasons = table(ImagePolicy.RULES).removeSuffix("\n").split('\n').withIndex().drop(2).associate { (index, line) -> line.split('\t').let { it.first() to "${it.last()} (${ImagePolicy.DIRECTORY}/${ImagePolicy.RULES} line ${index + 1})" } }

    private fun unescaped(text: String): String = Regex("\\\\(.)").replace(if (text == "-") "" else text) { when (it.groupValues[1]) { "n" -> "\n"; "r" -> "\r"; "t" -> "\t"; "_" -> " "; "0" -> "\u0000"; "e" -> ""; "\\" -> "\\"; else -> error("no sign ${it.value}") } }

    /** Each property file in turn for a case that speaks about each of them, otherwise the tree of the case as it is. */
    fun trees(case: String, scope: PolicyScope): List<Tree> {
        val own = steps.filter { it.case == case && it.holds(scope) }.ifEmpty { return emptyList() }
        return (if (own.any { it.path == "each" }) listOf(SYSTEM, EXTENSION, PRODUCT) else listOf("")).map { each -> Tree().also { tree -> for (step in steps.filter { it.case == "sound" && it.holds(scope) } + if (case == "sound") emptyList() else own) apply(step, if (step.path == "each") each else step.path, tree) } }
    }

    private fun apply(step: Step, path: String, tree: Tree) {
        fun change(edit: (String) -> String) { tree.texts[path] = edit(tree.texts.getValue(path).decodeToString()).encodeToByteArray() }
        when (step.doing) {
            "is" -> tree.texts[path] = step.text.encodeToByteArray()
            "copy" -> tree.texts[path] = Files.readAllBytes(checkout.resolve(step.text))
            "add" -> change { "$it${step.text}\n" }
            "top" -> change { "${step.text}\n$it" }
            "without" -> change { all -> all.lines().filterNot { it.startsWith(step.text) }.joinToString("\n") }
            "gone" -> checkNotNull(tree.texts.remove(path))
            "package" -> tree.packages[path] = step.text
            "sha256" -> tree.digests[path] = step.text
            "link", "dir" -> tree.others += path
            else -> error("no ${step.doing}")
        }
    }

    /** What init has in force on a device that says the worst, with the property files of [tree]. */
    fun force(tree: Tree): Map<String, String> = listOf(tree.texts[SYSTEM], tree.texts[EXTENSION], DEVICE.encodeToByteArray(), tree.texts[PRODUCT]).filterNotNull().fold(emptyMap()) { all, bytes -> all + PropertyFile.read(bytes).values }

    fun requireClosed(tree: Tree, what: String) = force(tree).let { check(it[KEY] == "1" && "adb" !in it.getValue(USB)) { "$what: accepted with $KEY=${it[KEY]} and $USB=${it[USB]}" } }
}

private operator fun <T> List<T>.component6() = this[5]
private operator fun <T> List<T>.component7() = this[6]

/** The rows of one recipe that a policy is about, on a base that is made up for them. */
private class Family(private val lab: PolicyLab, val plan: LayerPlan) {
    val scope = PolicyScope(plan.recipe, plan.flags)
    private val shape = Regex("((product|system_ext)/)?etc/.+")
    private fun properties(row: LayerRow) = row.operation.changes && row.path?.let(PropertyFile::isOne) == true
    private fun places(row: LayerRow) = row.operation == LayerOperation.FILE && shape.matches(row.path!!)
    /** What the checkout has. What a task makes, and what is fetched, is not here. */
    val rows = plan.rows.filter { row -> (properties(row) || places(row)) && row.inputs.none { it.file.startsWith(LayerFiles.MADE) || it.file.startsWith(LayerFiles.FETCHED) } }

    /** The three property files of the base, as open as those of the GSI, with each line that an edit replaces. */
    private fun base(): Map<String, String> {
        val lines = mutableMapOf(PropertyFile.SYSTEM to mutableListOf("ro.build.type=userdebug", "ro.secure=1", "$KEY=1", "ro.lineage.display.version=21-test"), PropertyFile.PRODUCT to mutableListOf("ro.test=1"),
            // Only the base of the ARM64 models is built with the patch that turns the question on.
            PropertyFile.EXTENSION to if (plan.model.base.name == "arm64") mutableListOf("$KEY=1") else mutableListOf("# GSI always disables adb authentication", "$KEY=0", "$USB=adb"))
        for (input in rows.filter { it.editor == "props-edits" || it.editor == "props-more" }.flatMap { it.inputs }.distinct()) {
            var place = PropertyFile.SYSTEM
            for ((_, line) in layerRows(input.name, lab.files.read(input))) when {
                line == "[system]" -> place = PropertyFile.SYSTEM
                line == "[product]" -> place = PropertyFile.PRODUCT
                !line.startsWith("+") -> line.removePrefix("-").substringBefore('=').let { key -> if (lines.getValue(place).none { it.startsWith("$key=") }) lines.getValue(place) += "$key=old" }
            }
        }
        return lines.mapValues { (_, all) -> all.joinToString("\n", postfix = "\n") }
    }

    /** The files that the rows leave, by their path in the partition. [more] stands in the base beside its property files. */
    fun work(rows: List<LayerRow> = this.rows, more: Map<String, String> = emptyMap(), policy: ImagePolicy = lab.policy): Tree {
        val directory = Files.createTempDirectory(lab.scratch, "${plan.model.id}-").toRealPath()
        val texts = (base() + more).mapKeys { "system/${it.key}" }
        fun attributes(label: String = "u:object_r:system_file:s0", mode: String = "0755") = ImageAttributes(mode, 0, 0, label)
        val nodes = sortedMapOf<String, Node>()
        for (path in texts.keys + rows.map { "system/${it.path}" }) for (above in generateSequence(path.substringBeforeLast('/')) { it.substringBeforeLast('/', "") }.takeWhile { it.isNotEmpty() }) nodes[above] = Node(Payload.Directory, attributes())
        nodes[""] = Node(Payload.Directory, attributes())
        // A base has every type that a row can give.
        rows.mapNotNull { it.attributes?.label }.distinct().forEachIndexed { index, label -> nodes["system/type$index"] = Node(Payload.Directory, attributes(label)) }
        for ((path, text) in texts) {
            nodes[path] = Node(Payload.Regular(text.encodeToByteArray().size.toLong(), digest(text)), attributes(mode = "0644"))
            directory.resolve(path).let { Files.createDirectories(it.parent); Files.writeString(it, text) }
        }
        val asked = plan.with(rows)
        val change = LayerWork(asked, LayerInputs.load(lab.files, asked), LayerValues(plan.recipe, VERSION, "202612250000", "org.lumen.test", "0123456789abcdef0123456789abcdef01234567"), LayerBase("system", nodes, emptySet(), emptyMap(), directory), LayerTools.Real, policy).run()
        return Tree().also { tree ->
            for ((path, text) in texts) tree.texts[path] = text.encodeToByteArray()
            for ((path, node) in change.after) if (node?.payload is Payload.Regular) change.contents[path]?.let { tree.texts[path] = it.bytes() }
        }
    }

    companion object { const val VERSION = "1.0.12-beta3" }
}

private val cases = linkedMapOf<String, PolicyLab.() -> String>(
    // As init reads a file. The lines of the policy say where something stands, so they count from 1.
    "property-file" to {
        val file = PropertyFile.read("# a=0\n a = 1 \r\n\n\tb=\nc\na=2=3\nimport /x/y.prop a.*\nimporter=1\n#\n d.e= f g ".encodeToByteArray())
        check(file.lines.map { listOf(it.number, it.key, it.value, it.import) } == listOf(listOf(2, "a", "1", null), listOf(4, "b", "", null), listOf(5, "c", null, null), listOf(6, "a", "2=3", null), listOf(7, "", null, "/x/y.prop"), listOf(8, "importer", "1", null), listOf(10, "d.e", "f g", null))) { file.lines.map { "${it.number} ${it.key} ${it.value} ${it.import}" } }
        check(file.values == mapOf("a" to "2=3", "b" to "", "importer" to "1", "d.e" to "f g"))
        for ((text, values) in listOf("a=1\nb=2\u0000\nc=3\n" to mapOf("a" to "1"), "a=1\u0000" to emptyMap(), "" to emptyMap())) check(PropertyFile.read(text.encodeToByteArray()).values == values) { text }
        for ((path, one) in listOf("build.prop" to true, "x/default.prop" to true, "etc/prop.default" to true, "x/build.props" to false, "x/prop" to false)) check(PropertyFile.isOne(path) == one) { path }
        "read"
    },
    // Every case for every kind of image. Exactly the rules that it names say something, and what is accepted keeps adb closed on a device that says the worst.
    "cases" to {
        var asked = 0
        val named = steps.map { it.case }.distinct()
        for (scope in scopes) for (case in named) {
            val own = steps.filter { it.case == case && it.holds(scope) }
            check(own.map { it.want to it.says }.filter { it.first.isNotEmpty() || it.second != null }.distinct().size <= 1) { "$case has two answers" }
            val want = own.lastOrNull { it.want.isNotEmpty() } ?: own.lastOrNull() ?: continue
            for (tree in trees(case, scope)) {
                asked++
                val problems = policy.ask(tree, scope).problems
                check(problems.map { it.rule }.toSet() == want.want) { "$case of $scope: ${problems.ifEmpty { "nothing is wrong" }}, and not ${want.want}" }
                if (want.says != null) check(problems.single().what.startsWith("${want.says}: ")) { "$case: ${problems.single().what}" }
                for (problem in problems) check(problem.what.endsWith(": ${reasons.getValue(problem.rule)}")) { "$case: ${problem.what}" }
                if (problems.isEmpty()) requireClosed(tree, "$case of $scope")
            }
        }
        check(reasons.keys == steps.flatMap { it.want }.toSet()) { "no case for ${reasons.keys - steps.flatMap { it.want }.toSet()}" }
        "cases=${named.size} kinds=${scopes.size} asked=$asked"
    },
    // The policy makes the files of the GSI right, repairs each wrong line about a state, and leaves a file alone in which nothing is wrong.
    "write" to {
        var repaired = 0
        for (scope in scopes) {
            val open = trees("sound", scope).single()
            check(policy.write(open.below(), scope).isEmpty()) { "$scope: the sound tree is written again" }
            open.texts[EXTENSION] = "# GSI always disables adb authentication\n$KEY=0\nro.x=\u00e4\n$USB=adb".encodeToByteArray()
            open.texts[PRODUCT] = open.texts.getValue(PRODUCT).decodeToString().lines().filterNot { it.startsWith(KEY) || it.startsWith(USB) }.joinToString("\n").encodeToByteArray()
            val made = policy.write(open.below(), scope)
            check(made.keys == setOf(PropertyFile.EXTENSION, PropertyFile.PRODUCT)) { "$scope: ${made.keys}" }
            for ((path, bytes) in made) open.texts["system/$path"] = bytes
            val usb = if (scope.recipe == "rs30") "mtp" else "none"
            check(open.texts.getValue(EXTENSION).decodeToString() == "# GSI always disables adb authentication\n$KEY=1\nro.x=\u00e4\n$USB=$usb") { open.texts.getValue(EXTENSION).decodeToString() }
            check(open.texts.getValue(PRODUCT).decodeToString().endsWith("\n$KEY=1\n$USB=$usb\n") && policy.ask(open, scope).problems.isEmpty()) { "$scope: ${policy.ask(open, scope).problems}" }
            for (case in steps.filter { it.want == setOf("adb-key") || it.want == setOf("adb-off") }.map { it.case }.distinct()) for (tree in trees(case, scope)) {
                for ((path, bytes) in policy.write(tree.below(), scope)) tree.texts["system/$path"] = bytes
                check(policy.ask(tree, scope).problems.isEmpty()) { "$case of $scope is left open: ${policy.ask(tree, scope).problems}" }
                requireClosed(tree, case)
                repaired++
            }
        }
        "repaired=$repaired"
    },
    // Every model with the rows of its own recipe. No row of exceptions.tsv may be there for nothing, and the policy knows every list of files that an image takes from its device.
    "families" to {
        val used = mutableSetOf<Int>()
        for (id in tables.models.keys) {
            val family = Family(this, tables.resolve(id))
            val tree = family.work()
            val answer = policy.ask(tree, family.scope)
            check(answer.problems.isEmpty()) { "$id: ${answer.problems}" }
            used += answer.excused
            requireClosed(tree, id)
            val force = force(tree)
            check(force["ro.lumen.version"] == Family.VERSION && force["ro.lumen.version_code"].let { it == if (family.plan.recipe == "play6") "10012" else "1001203" }) { "$id: ${force["ro.lumen.version"]} ${force["ro.lumen.version_code"]}" }
            for (row in family.rows) if (row.path!!.endsWith("blobs_allow.txt")) check(policy.knows(row.input.file)) { "device_files.tsv has no ${row.input.file}, which the image of $id has" }
        }
        policy.idle(scopes, used).let { check(it.isEmpty()) { "$it" } }
        "models=${tables.models.size}"
    },
    // Nobody but the policy says what adb may do. Without it the rows of a recipe leave a product file that says nothing about it, and with it a base with a wrong line that no recipe knows is
    // closed too.
    "only-writer" to {
        for (id in tables.models.keys) PropertyFile.read(Family(this, tables.resolve(id)).work(policy = ImagePolicy.NONE).texts.getValue(PRODUCT)).values.keys.filter { it == KEY || it == USB || "adb" in it }.let { check(it.isEmpty()) { "$id: a row of the recipe speaks about $it" } }
        val families = tables.models.values.distinctBy { it.recipe }.map { Family(this, tables.resolve(it.id)) }
        for (family in families) family.work(more = mapOf("etc/prop.default" to "a=b\n$KEY=0\n$USB=adb\n")).let { tree ->
            check(policy.ask(tree, family.scope).problems.isEmpty()) { family.plan.model.id }
            requireClosed(tree, family.plan.model.id)
            check("$KEY=0" !in tree.texts.getValue("system/etc/prop.default").decodeToString())
        }
        "models=${tables.models.size} recipes=${families.size}"
    },
    // What the policy may not repair stops the layer, and everything is said at once.
    "refused" to {
        val family = Family(this, tables.resolve("g0130"))
        val more = mapOf("etc/init/test.rc" to "on boot\n    setprop $PORT 5555\n", "etc/security/adb_keys" to "test\n", "etc/test.prop" to "$PORT=5555\n")
        val refused = runCatching { family.work(more = more) }.exceptionOrNull()
        check(refused is LayerRefused && refused.issue == LayerIssue.POLICY && refused.relativePath == null) { "$refused" }
        val said = refused.message!!.removePrefix("BLOCKED: layer: ").split('\n')
        check(said == listOf("adb-port" to "/system/etc/test.prop:1 \"$PORT=5555\"", "adb-set" to "/system/etc/init/test.rc:2 \"setprop $PORT 5555\" under \"on boot\"", "adb-keys" to "/system/etc/security/adb_keys")
            .map { (rule, what) -> "POLICY $rule g0130 ${Family.VERSION} $what: ${reasons.getValue(rule)}" }) { "$said" }
        // Without the policy of the checkout, as in the neutral tests, nobody asks.
        family.work(more = more, policy = ImagePolicy.NONE)
        "problems=${said.size}"
    },
    // The faults of the tables. A row that says nothing is as wrong as one that says too much.
    "tables" to {
        fun refuse(word: String, change: (String, String) -> String) = runCatching { policy(change) }.exceptionOrNull().let { check(it is PolicyRefused && word in it.message!!) { "expected $word, got $it" } }
        fun edit(table: String, from: String, to: String): (String, String) -> String = { name, text -> if (name != table) text else text.also { check(from in it) { from } }.replaceFirst(from, to) }
        val (rules, exceptions) = ImagePolicy.RULES to ImagePolicy.EXCEPTIONS
        refuse("$rules line 1: not image-policy 1", edit(rules, "image-policy\t1", "image-policy\t2"))
        refuse("$rules line 2", edit(rules, "write\twhy", "why\twrite"))
        refuse("$rules has no last line end") { name, text -> if (name == rules) text.dropLast(1) else text }
        refuse("$rules line 3: not 6 cells", edit(rules, "\tyes\t", "\t"))
        refuse("$rules line 3: no kind status", edit(rules, "\tstate\t", "\tstatus\t"))
        refuse("$rules line 3: says not what it wants", edit(rules, "$KEY\t1\tyes", "$KEY\t-\tyes"))
        refuse("$rules line 3: write is no", edit(rules, "$KEY\t1\tyes", "$KEY\t1\tno"))
        refuse("$rules line 5: a rule of the kind no-key wants nothing", edit(rules, ".port\t-", ".port\t1"))
        refuse("$rules line 5: write is yes", edit(rules, ".port\t-\t-", ".port\t-\tyes"))
        refuse("$rules line 5: no pattern", edit(rules, "(service|", "(service|("))
        refuse("no such value {codes}", edit(rules, "{code}", "{codes}"))
        refuse("adb-door is no rule about a property", edit(rules, "adb-key adb-off", "adb-door adb-off"))
        refuse("$rules line 4: adb-key is there twice", edit(rules, "adb-off\tstate", "adb-key\tstate"))
        refuse("$rules line 3: no reason") { name, text -> if (name == rules) text.lines().joinToString("\n") { if (it.startsWith("adb-key\t")) it.substringBeforeLast('\t') + "\t-" else it } else text }
        refuse("$exceptions line 3: no rule adb-of", edit(exceptions, "adb-off\t", "adb-of\t"))
        refuse("$exceptions line 3: adb-keys has no exceptions", edit(exceptions, "adb-off\t", "adb-keys\t"))
        refuse("$exceptions line 3: no scope model:g0155", edit(exceptions, "recipe:rs30", "model:g0155"))
        refuse("$exceptions line 3: wants the same as the rule", edit(exceptions, "\tmtp\t", "\tnone\t"))
        refuse("$exceptions line 3: not the cells", edit(exceptions, "recipe:rs30\t-\t-", "recipe:rs30\tbuild.prop\t-"))
        refuse("$exceptions line 5: not the cells", edit(exceptions, "\tsystem/etc/init/lumen_adb_net.rc\t", "\t-\t"))
        refuse("$exceptions line 6: is there twice") { name, text -> if (name == exceptions) text.lines().let { all -> (all.take(5) + all[4] + all.drop(5)).joinToString("\n") } else text }
        refuse("names no package", edit("packages.tsv", table("packages.tsv").lines().drop(2).joinToString("\n"), ""))
        refuse("device_files.tsv line 3: devices/_image/bare_apps.tsv has no digest", edit("device_files.tsv", "release/ota/image/blobs_allow.txt", "devices/_image/bare_apps.tsv"))
        refuse("no kind lists", edit("device_files.tsv", "list\t", "lists\t"))
        // Two answers for one image, a scope that no model has, and a row that no image needs.
        val twice = policy(edit(exceptions, "adb-off\trecipe:rs30\t-\t-\tmtp", "adb-off\tflag:pub\t-\t-\tptp\ttest\nadb-off\trecipe:rs30\t-\t-\tmtp"))
        scopes.first { it.recipe == "rs30" }.let { scope -> runCatching { twice.ask(trees("sound", scope).single(), scope) }.exceptionOrNull().let { check(it is PolicyRefused && "$exceptions line 4: line 3 says something else" in it.message!!) { "$it" } } }
        check(policy(edit(exceptions, "recipe:rs30", "recipe:rs31")).idle(scopes, (3..7).toSet()) == listOf("$exceptions line 3: no model has recipe:rs31"))
        check(policy.idle(scopes, setOf(3, 5, 6, 7)) == listOf("$exceptions line 4: no image needs it"))
        "refused"
    },
)

/** Arguments: the module directory, private scratch directory, "all" or a comma-separated list of cases. */
fun main(args: Array<String>) {
    require(args.size == 3)
    val names = if (args[2] == "all") cases.keys.toList() else args[2].split(',')
    require(names.distinct().size == names.size && names.all { it in cases }) { "BLOCKED: no matching cases of the policy" }
    val lab = PolicyLab(Path.of(args[0]).toRealPath().parent, Path.of(args[1]).toRealPath())
    val failed = names.filter { name ->
        val result = runCatching { cases.getValue(name)(lab) }
        println("IMAGE POLICY ${if (result.isSuccess) "PASS" else "FAIL"} $name ${result.getOrElse { e -> "$e at ${e.stackTrace.filter { "ImagePolicyTest" in it.className }.take(3).map { it.lineNumber }}" }}")
        result.isFailure
    }
    check(failed.isEmpty()) { "IMAGE POLICY failed=$failed" }
    println("IMAGE POLICY cases=${names.size} kinds=${lab.scopes.size}, no file of a base, NOT_GRANTED")
}
