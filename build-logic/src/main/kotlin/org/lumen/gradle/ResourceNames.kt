// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle

import java.io.File
import java.util.SortedMap
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element

/**
 * The R classes of a module's Android classes for its host tests: every name of the res folders with an id of its own.
 * The real ones come from aapt2, a part of the Android SDK, which no host test needs. The ids are those of this run
 * only, and no resource stands behind them: org.lumen.testkit.NamedResources answers for them with their names.
 */
@CacheableTask
abstract class ResourceNames : DefaultTask() {
    /** The packages that get an R class, each with every name: an app is linked the same way. */
    @get:Input
    abstract val packages: ListProperty<String>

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
        for (pkg in packages.get()) {
            val file = output.file(pkg.replace('.', '/') + "/R.java").get().asFile
            file.parentFile.mkdirs()
            file.writeText(source(pkg, names))
        }
    }

    companion object {
        private val NEW_ID = Regex("""@\+id/(\w+)""")

        /** The names of [folders] (res folders) by their type, in the order of the alphabet. */
        fun of(folders: Iterable<File>): SortedMap<String, Set<String>> {
            val names = sortedMapOf<String, MutableSet<String>>()
            fun add(type: String, name: String) = names.getOrPut(type) { sortedSetOf() }.add(name.replace('.', '_'))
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
                .filter { it.hasAttribute("name") }.map { e ->
                    val type = when (e.tagName) {
                        "item" -> e.getAttribute("type")
                        "string-array", "integer-array" -> "array"
                        "declare-styleable" -> error("$file: a styleable, which ResourceNames does not know yet")
                        else -> e.tagName
                    }
                    type to e.getAttribute("name")
                }
        }

        /** The class R of [pkg], its ids like those of an app: 0x7f, the type, the entry. */
        fun source(pkg: String, names: SortedMap<String, Set<String>>): String = buildString {
            append("package $pkg;\n\npublic final class R {\n")
            names.entries.forEachIndexed { t, (type, entries) ->
                append("    public static final class $type {\n")
                entries.forEachIndexed { i, name ->
                    append("        public static final int $name = 0x%08x;\n".format(0x7f000000 + ((t + 1) shl 16) + i))
                }
                append("    }\n")
            }
            append("}\n")
        }
    }
}
