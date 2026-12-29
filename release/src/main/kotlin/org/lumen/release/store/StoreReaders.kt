// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.google.gson.Gson
import java.io.StringWriter
import java.lang.reflect.InvocationTargetException
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import javax.tools.ToolProvider
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.release.Git
import org.lumen.release.Refused
import org.lumen.release.need

/**
 * Every Lumen Store that is out reads a list with its own class, and refuses the whole list for one value that it does not know. So the lists are given to all of them before anybody signs them: to the class
 * Catalog out of each release tag, once for each content that it has had, and to the one of this tree. The class says itself which of the two lists its Store loads.
 */
internal class StoreReaders(private val git: Git, private val work: Path, private val key: String) {
    /** [name] is a tag that has this class. */
    private class Reader(val name: String, val format: Int, val parse: (String) -> Unit)

    private val readers: List<Reader> by lazy {
        val tags = git.run("tag", "--sort=creatordate").decodeToString().lines().filter { TAG.containsMatchIn(it) }
        val known = LinkedHashMap<List<String>, String>()
        for (tag in tags + "HEAD") sources(tag)?.let { all -> known.putIfAbsent(all.filter { OWN.containsMatchIn(it.second) }.map { it.first }.sorted(), tag) }
        known.values.map(::reader).filter { it.format >= OLDEST }.also { all -> need(all.map { it.format }.toSet() == setOf(3, 4)) { "the release tags have no Store for each of the two lists. They come with git fetch --tags" } }
    }

    /** What each Store that refuses its list says about it. */
    fun wrong(set: StoreSet): List<String> = readers.mapNotNull { reader ->
        val list = if (reader.format == 4) set.v4 else set.v3
        try { reader.parse(list.bytes.decodeToString()); null } catch (refused: InvocationTargetException) { "the Store of ${reader.name} refuses v${reader.format}: ${refused.targetException.message}" }
    }
    /** The tags whose Stores read it, each for all with the same class. */
    val names: List<String> get() = readers.map { "${it.name} (v${it.format})" }

    /** The digests and names of the files of a tree that this class is made of. Null for a tree without a Store. */
    private fun sources(tree: String): List<Pair<String, String>>? = git.run("ls-tree", "-r", tree, "--", "apps").decodeToString().lines().mapNotNull { line -> SOURCE.find(line)?.let { it.groupValues[1] to it.groupValues[2] } }
        .takeIf { all -> all.any { it.second.endsWith(CATALOG) } }

    private fun reader(tag: String): Reader {
        val place = Files.createDirectories(work.resolve(tag)).also { it.toFile().deleteRecursively() }
        val (from, to) = listOf("src", "classes").map { Files.createDirectories(place.resolve(it)) }
        for ((id, name) in sources(tag)!!) Files.write(from.resolve(PACKAGE.find(name)!!.value).also { Files.createDirectories(it.parent) }, git.run("cat-file", "blob", id))
        val (faults, gson) = StringWriter() to Path.of(Gson::class.java.protectionDomain.codeSource.location.toURI())
        val good = ToolProvider.getSystemJavaCompiler().run {
            val files = getStandardFileManager(null, null, null)
            getTask(faults, files, null, listOf("-nowarn", "-proc:none", "-implicit:class", "-d", "$to", "-classpath", "$gson", "-sourcepath", "$from"), null, files.getJavaFileObjects(from.resolve(CATALOG))).call()
        }
        if (!good) throw Refused("the Store of $tag does not compile here: ${"$faults".take(600)}")
        val type = URLClassLoader(arrayOf(to.toUri().toURL(), gson.toUri().toURL()), ClassLoader.getPlatformClassLoader()).loadClass("org.lumen.store.Catalog")
        val parse = type.getMethod("parse", String::class.java, String::class.java)
        return Reader(tag, type.getField("FORMAT").getInt(null)) { parse(null, it, key) }
    }

    private companion object {
        const val CATALOG = "org/lumen/store/Catalog.java"
        /** Stores before the one of format 3 load lists that nobody writes any more. */
        const val OLDEST = 3
        val TAG = Regex("-[0-9]+\\.[0-9]+\\.[0-9]+")
        /** What decides how a list is read: Catalog itself, the rows of a module, the digests of keys, and the reader of JSON that the first ones had. */
        val OWN = Regex("/(Catalog|ModuleRows|Signers|Json)\\.java$")
        /** These and their neighbours. */
        val SOURCE = Regex("^[0-7]+ blob ([0-9a-f]{40})\t(\\S+/org/lumen/(?:store/Catalog|moduleapi/[A-Za-z]+|control/vcontrol/Json)\\.java)$")
        val PACKAGE = Regex("org/lumen/\\S+$")
    }
}
