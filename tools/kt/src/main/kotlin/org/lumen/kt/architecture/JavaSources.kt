// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.kt.architecture

import com.sun.source.tree.ClassTree
import com.sun.source.tree.CompilationUnitTree
import com.sun.source.tree.IdentifierTree
import com.sun.source.tree.ImportTree
import com.sun.source.tree.LiteralTree
import com.sun.source.tree.MemberSelectTree
import com.sun.source.tree.Tree
import com.sun.source.util.JavacTask
import com.sun.source.util.TreeScanner
import com.sun.source.util.Trees
import java.io.File
import java.util.Locale
import javax.tools.Diagnostic
import javax.tools.DiagnosticCollector
import javax.tools.JavaFileObject
import javax.tools.ToolProvider
import org.lumen.kt.ToolError

/** A text in a source, with its line. */
internal class Words(val line: Long, val text: String)

/**
 * One Java file as the parser of the JDK reads it: the types that it declares by their full names, the names that may mean types of its own package or of a package that it imports whole ([simple] and
 * [packages]), the full names that it imports or writes out ([full]), and its texts. Comments are none of this.
 */
internal class JavaSource(val path: String, val pkg: String, val declares: Set<String>, val simple: Set<String>, val packages: Set<String>, val full: Set<String>, val texts: List<Words>) {
    /** Which of the types [known] it names. An import of a nested type or of a static member names the type around it. */
    fun names(known: Set<String>): Set<String> =
        full.mapNotNull { name -> generateSequence(name) { it.substringBeforeLast('.', "").ifEmpty { null } }.firstOrNull(known::contains) }.toSet() +
            (packages + pkg).flatMap { place -> simple.map { "$place.$it" }.filter(known::contains) }
}

internal object JavaSources {
    /** Each of [files] below [root], read without the classes that it needs. */
    fun read(root: File, files: List<File>): List<JavaSource> = files.chunked(200).flatMap { some ->
        val faults = DiagnosticCollector<JavaFileObject>()
        val compiler = ToolProvider.getSystemJavaCompiler() ?: throw ToolError("this Java has no compiler: a JDK is needed")
        compiler.getStandardFileManager(faults, Locale.ROOT, Charsets.UTF_8).use { manager ->
            val task = compiler.getTask(null, manager, faults, listOf("-proc:none"), null, manager.getJavaFileObjectsFromFiles(some)) as JavacTask
            val trees = Trees.instance(task)
            val found = task.parse().map { unit -> source(root, unit, trees) }
            faults.diagnostics.firstOrNull { it.kind == Diagnostic.Kind.ERROR }?.let { throw ToolError("${it.source?.name}:${it.lineNumber}: ${it.getMessage(Locale.ROOT)}") }
            found
        }
    }

    private fun source(root: File, unit: CompilationUnitTree, trees: Trees): JavaSource {
        val pkg = unit.packageName?.toString().orEmpty()
        val simple = mutableSetOf<String>()
        val packages = mutableSetOf<String>()
        val full = mutableSetOf<String>()
        val texts = mutableListOf<Words>()
        val own = mutableSetOf<String>()
        object : TreeScanner<Unit, Unit>() {
            override fun visitImport(tree: ImportTree, nothing: Unit?) {
                val name = written(tree.qualifiedIdentifier).orEmpty()
                if (name.endsWith(".*")) { packages += name.removeSuffix(".*"); full += name.removeSuffix(".*") } else full += name
            }
            override fun visitIdentifier(tree: IdentifierTree, nothing: Unit?) { simple += "${tree.name}" }
            override fun visitMemberSelect(tree: MemberSelectTree, nothing: Unit?) {
                val name = written(tree)
                // org.lumen.x.Y written out, and not the field of a value.
                if (name != null && WRITTEN.matches(name)) full += name else super.visitMemberSelect(tree, nothing)
            }
            override fun visitClass(tree: ClassTree, nothing: Unit?) { own += "${tree.simpleName}"; super.visitClass(tree, nothing) }
            override fun visitLiteral(tree: LiteralTree, nothing: Unit?) {
                (tree.value as? String)?.let { texts += Words(unit.lineMap.getLineNumber(trees.sourcePositions.getStartPosition(unit, tree)), it) }
            }
        }.run { unit.imports.forEach { scan(it, Unit) }; unit.typeDecls.forEach { scan(it, Unit) }; unit.packageAnnotations.forEach { scan(it, Unit) } }
        return JavaSource(File(unit.sourceFile.toUri()).relativeTo(root).invariantSeparatorsPath, pkg, unit.typeDecls.filterIsInstance<ClassTree>().map { "$pkg.${it.simpleName}" }.toSet(),
            // An imported type and one that the file declares itself stand in front of those of its package.
            simple - own - full.filterNot { it in packages }.map { it.substringAfterLast('.') }.toSet(), packages, full, texts)
    }

    /** a.b.C out of its tree, null if something else than names is in it, such as a call. */
    private fun written(tree: Tree): String? = when (tree) {
        is IdentifierTree -> "${tree.name}"
        is MemberSelectTree -> written(tree.expression)?.let { "$it.${tree.identifier}" }
        else -> null
    }

    /** The name of a package in small letters, and a type behind it. */
    private val WRITTEN = Regex("(?:[a-z][a-z0-9_]*\\.)+[A-Z]\\w*(?:\\.\\w+)*")
}
