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
 *
 * These classes run here, on the computer that publishes, and a tag needs no pull request. So a tag only says which of them are out: nothing is compiled whose digest is not in [LIST] of [programs], the checkout
 * of the commit whose programs do this. In a stage of a release that is the one that the owner has looked at, and [git] has the tables of main. A Store with a new class waits until he has taken a commit with its row.
 */
internal class StoreReaders(private val git: Git, private val programs: Git, private val work: Path, private val key: String) {
    /** [name] is a tag that has this class. */
    private class Reader(val name: String, val format: Int, val parse: (String) -> Unit)
    /** One source: the digest that git gives it, and its place below the folder of its sources. */
    private data class Source(val blob: String, val file: String)

    /** The sources that may run here. For a Catalog the format of the list that it reads. */
    private val listed: Map<Source, Int?> by lazy {
        (programs.file("HEAD", LIST) ?: throw Refused("there is no $LIST")).lines().filter { it.isNotBlank() && !it.startsWith("#") }.associate { line ->
            val row = ROW.matchEntire(line) ?: throw Refused("$LIST has a damaged row: $line")
            Source(row.groupValues[2], row.groupValues[3]) to row.groupValues[1].toIntOrNull()
        }
    }

    private val readers: List<Reader> by lazy {
        val tags = git.run("tag", "--sort=creatordate").decodeToString().lines().filter { TAG.containsMatchIn(it) }
        val known = LinkedHashMap<Set<Source>, Pair<String, Int>>()
        for (tag in tags + "HEAD") {
            val all = sources(tag)
            val catalog = all.firstOrNull { it.file == CATALOG } ?: continue
            val format = listed[catalog] ?: throw Refused("the Store of $tag is not in $LIST of the commit whose programs run here, and nothing of it was started. A Store that is out has a row there. If main has the row, stage.yml of the private repository needs a newer commit first (docs/CI.md). If this is no release, take the tag away")
            if (format >= OLDEST) known.putIfAbsent(all.filter(listed::containsKey).toSet(), tag to format)
        }
        need(known.values.map { it.second }.toSet() == setOf(3, 4)) { "the release tags have no Store for each of the two lists. They come with git fetch --tags" }
        known.map { (sources, of) -> reader(of.first, of.second, sources) }
    }

    /** What each Store that refuses its list says about it. */
    fun wrong(set: StoreSet): List<String> = readers.mapNotNull { reader ->
        val list = if (reader.format == 4) set.v4 else set.v3
        try { reader.parse(list.bytes.decodeToString()); null } catch (refused: InvocationTargetException) { "the Store of ${reader.name} refuses v${reader.format}: ${refused.targetException.message}" }
    }
    /** The tags whose Stores read it, each for all with the same class. */
    val names: List<String> get() = readers.map { "${it.name} (v${it.format})" }

    /** What this class and its neighbours are in a tree. None for a tree without a Store. */
    private fun sources(tree: String): List<Source> = git.run("ls-tree", "-r", tree, "--", "apps").decodeToString().lines().mapNotNull { line -> SOURCE.find(line)?.let { Source(it.groupValues[1], it.groupValues[2]) } }

    private fun reader(tag: String, format: Int, sources: Set<Source>): Reader {
        val place = Files.createDirectories(work.resolve(tag)).also { it.toFile().deleteRecursively() }
        val (from, to) = listOf("src", "classes").map { Files.createDirectories(place.resolve(it)) }
        for ((blob, file) in sources) Files.write(from.resolve(file).also { Files.createDirectories(it.parent) }, git.run("cat-file", "blob", blob))
        val (faults, gson) = StringWriter() to Path.of(Gson::class.java.protectionDomain.codeSource.location.toURI())
        val good = ToolProvider.getSystemJavaCompiler().run {
            val files = getStandardFileManager(null, null, null)
            getTask(faults, files, null, listOf("-nowarn", "-proc:none", "-implicit:class", "-d", "$to", "-classpath", "$gson", "-sourcepath", "$from"), null, files.getJavaFileObjects(from.resolve(CATALOG))).call()
        }
        if (!good) throw Refused("the Store of $tag does not compile here with the sources that $LIST has in the commit whose programs run here: ${"$faults".take(600)}")
        val type = URLClassLoader(arrayOf(to.toUri().toURL(), gson.toUri().toURL()), ClassLoader.getPlatformClassLoader()).loadClass("org.lumen.store.Catalog")
        need(type.getField("FORMAT").getInt(null) == format) { "the Store of $tag reads another list than v$format, which $LIST says" }
        val parse = type.getMethod("parse", String::class.java, String::class.java)
        return Reader(tag, format) { parse(null, it, key) }
    }

    companion object {
        const val LIST = "apps/store/readers.tsv"
        private const val CATALOG = "org/lumen/store/Catalog.java"
        /** Stores before the one of format 3 load lists that nobody writes any more. */
        private const val OLDEST = 3
        private val TAG = Regex("-[0-9]+\\.[0-9]+\\.[0-9]+")
        /** Catalog itself and what it may need. Which of them it does need the compiler says, and [LIST] has those. */
        private val SOURCE = Regex("^[0-7]+ blob ([0-9a-f]{40})\t\\S+/(org/lumen/(?:store/Catalog|moduleapi/[A-Za-z]+|control/vcontrol/Json)\\.java)$")
        private val ROW = Regex("([1-9]|-)\t([0-9a-f]{40})\t(org/lumen/[A-Za-z/]+\\.java)")
    }
}
