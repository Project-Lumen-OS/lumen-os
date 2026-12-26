// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.util.SortedMap
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element

/**
 * The R classes that the sources of a module and its tests name, for the host tests: every name of the res folders with an id of its own, each R with all of them, as an app is linked.
 * The real ones come from aapt2, a part of the Android SDK, which no host test needs. The ids are those of this run
 * only, and no resource stands behind them: org.lumen.testkit.NamedResources answers for them with their names.
 */
@CacheableTask
abstract class ResourceNames : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val folders: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:javax.inject.Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun write() {
        files.delete { delete(output) }
        val names = of(folders.files)
        for (pkg in packagesOf(sources.asFileTree.files.filter { it.extension == "java" }.map(File::readText))) {
            val file = output.file(pkg.replace('.', '/') + "/R.java").get().asFile
            file.parentFile.mkdirs()
            file.writeText(source(pkg, names))
        }
    }

    companion object {
        const val TASK = "resourceNames"
        private val FOREIGN = Regex("""\b([a-z]\w*(?:\.[a-z]\w*)+)\.R\b""")
        private val OWN = Regex("""(?<![\w.])R\.[a-z]+\.\w""")
        private val PACKAGE = Regex("""^package ([\w.]+);""", RegexOption.MULTILINE)
        private const val STYLEABLE = "styleable"
        private val NEW_ID = Regex("""@\+id/(\w+)""")

        /** The packages whose R one of [texts] names, or that it lies in and takes the R beside itself. The resources of Android have their own. */
        fun packagesOf(texts: Iterable<String>): Set<String> = texts.flatMap { text ->
            val foreign = FOREIGN.findAll(text).map { it.groupValues[1] }.toList()
            if (foreign.none { "import $it.R;" in text } && OWN.containsMatchIn(text)) foreign + listOfNotNull(PACKAGE.find(text)?.groupValues?.get(1)) else foreign
        }.filterNot { it.startsWith("com.android.internal") }.toSortedSet()

        /** The names of [folders] (res folders) by their type, in the order of the alphabet. */
        fun of(folders: Iterable<File>): SortedMap<String, Set<String>> {
            val names = sortedMapOf<String, MutableSet<String>>()
            fun add(type: String, name: String) = names.getOrPut(type) { sortedSetOf() }.add(name.replace(Regex("[.:]"), "_"))
            for (file in folders.flatMap { it.walkTopDown().filter(File::isFile).toList() }) {
                val type = file.parentFile.name.substringBefore('-')
                if (type == "values") {
                    if (file.extension == "xml") values(file).forEach { (t, n) -> add(t, n) }
                    continue
                }
                add(type, file.name.substringBefore('.'))
                if (file.extension == "xml") NEW_ID.findAll(file.readText()).forEach { add("id", it.groupValues[1]) }
            }
            return names.mapValuesTo(sortedMapOf()) { it.value }
        }

        private fun values(file: File): List<Pair<String, String>> {
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
            return (0 until root.childNodes.length).mapNotNull { root.childNodes.item(it) as? Element }
                .filter { it.hasAttribute("name") }.flatMap { e ->
                    val name = e.getAttribute("name")
                    when (e.tagName) {
                        "item" -> listOf(e.getAttribute("type") to name)
                        "string-array", "integer-array" -> listOf("array" to name)
                        // Foo is the list of its attributes, and Foo_bar the place of one of them in it
                        "declare-styleable" -> e.getElementsByTagName("attr").let { all -> List(all.length) { (all.item(it) as Element).getAttribute("name") } }
                            .flatMap { listOf("attr" to it, STYLEABLE to "$name.$it") }.filterNot { (type, said) -> type == "attr" && ':' in said } + (STYLEABLE to "$name[]")
                        else -> listOf(e.tagName to name)
                    }
                }
        }

        /** The class R of [pkg], its ids like those of an app: 0x7f, the type, the entry. */
        fun source(pkg: String, names: SortedMap<String, Set<String>>): String = buildString {
            append("package $pkg;\n\npublic final class R {\n")
            names.entries.forEachIndexed { t, (type, entries) ->
                append("    public static final class $type {\n")
                if (type == STYLEABLE) for (list in entries.filter { it.endsWith("[]") }.map { it.removeSuffix("[]") }) {
                    val own = entries.filter { it.startsWith("${list}_") }
                    append("        public static final int[] $list = new int[${own.size}];\n")
                    own.forEachIndexed { i, name -> append("        public static final int $name = $i;\n") }
                } else entries.forEachIndexed { i, name ->
                    append("        public static final int $name = 0x%08x;\n".format(0x7f000000 + ((t + 1) shl 16) + i))
                }
                append("    }\n")
            }
            append("}\n")
        }
    }
}
