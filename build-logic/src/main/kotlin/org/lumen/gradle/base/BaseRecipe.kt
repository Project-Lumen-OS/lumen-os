// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import org.gradle.api.GradleException
import org.lumen.gradle.inputs.InputStore
import org.lumen.gradle.inputs.TomlTable

/** What is built from the sources: the system image, or single modules of it ([targets] and [prefix] of the keys in a recipe). */
enum class BasePart(val prefix: String) { SYSTEM(""), LIB("lib_") }

/**
 * A base of Android as data: the table `[base]` of a TOML file (docs/BASE.md). [name] names it in every place that a build
 * makes, [table] is the directory of its recipe in the repository.
 */
class BaseRecipe private constructor(private val root: File, val name: String, val table: String, val values: Map<String, String>, val part: BasePart,
    private val next: Boolean, val container: String) {
    private fun value(key: String) = values.getValue(if (key == "product") key else part.prefix + key)

    val product get() = value("product")
    val targets get() = words(value("targets"))
    val patchSets get() = words(value("patches"))
    /** Compiled code for the boot image and the system server and for nothing else, or none at all. */
    val dexpreopt get() = value("dexpreopt")
    /** Whether the garbage collector uses userfaultfd, empty for the default of the product. */
    val uffdGc get() = value("uffd_gc")
    /** `separate`: the sources are only read, and patches are laid over them. `tree`: the build writes into the sources. */
    val out get() = value("out")
    val attempts get() = value("attempts")
    val jobs get() = value("jobs")

    /** The patches in the order in which they are applied, each with its set and file name. */
    val patches: List<Pair<String, File>> = patchSets.flatMap { set ->
        val files = File(root, "$PATCHES/$set").listFiles { file -> file.isFile && file.name.endsWith(".patch") }.orEmpty()
        if (files.isEmpty()) throw GradleException("no patch in $PATCHES/$set, which $table names")
        files.sortedBy { it.name }.map { "$set/${it.name}" to it }
    }

    /** The variables of the build before `build/envsetup.sh` is read, and those after it. lineage/container.sh sets the same ones. */
    val early: Map<String, String> = if (out == "separate") linkedMapOf("OUT_DIR" to "/out", "PYTHONDONTWRITEBYTECODE" to "1") else emptyMap()
    val late: Map<String, String> = buildMap {
        if (dexpreopt == "boot-and-system-server") {
            put("WITH_DEXPREOPT", "true")
            put("WITH_DEXPREOPT_BOOT_IMG_AND_SYSTEM_SERVER_ONLY", "true")
        }
        put("SKIP_ABI_CHECKS", "true")
        put("ALLOW_MISSING_DEPENDENCIES", "true")
        if (uffdGc.isNotEmpty()) put("OVERRIDE_ENABLE_UFFD_GC", uffdGc)
    }

    /**
     * Everything that decides the content of the base, one line each: the manifest of the sources, the container, the patches
     * and the values of the recipe. The SHA-256 of this text is the source key of the base. The records of a base keep both.
     * The recorded bases have the digest of the manifest as it lies here in their keys, the next one that with every commit.
     */
    fun sources(): String = buildString {
        fun file(name: String) = InputStore.sha256(File(root, name).also { if (!it.isFile) throw GradleException("no $it") })
        append("manifest ${if (next) InputStore.sha256(SourceManifest.pinned(root)) else file(MANIFEST)}\ndockerfile ${file(container)}\n")
        val sets = listOf("patches", "lib_patches").flatMap { words(values.getValue(it)) }.toSortedSet()
        for (set in sets) {
            val files = File(root, "$PATCHES/$set").listFiles { file -> file.isFile && file.name.endsWith(".patch") }.orEmpty()
            for (patch in files.sortedBy { it.name }) append("patch $set/${patch.name} ${InputStore.sha256(patch)}\n")
        }
        for ((key, value) in values.toSortedMap()) if (key !in STEERING) append("base $key=$value\n")
    }

    companion object {
        const val PATCHES = "lineage/patches"
        const val MANIFEST = "lineage/manifests/lumen-lineage-21.xml"
        const val DOCKERFILE = "lineage/Dockerfile"
        const val RECORDED = "lineage/bases/recorded.tsv"
        const val NEXT = "lineage/bases/next.toml"

        /** How a build runs and not what comes out of it, so these are no part of the source key. */
        private val STEERING = setOf("jobs", "attempts", "lib_jobs", "lib_attempts")
        private const val WORD = "[A-Za-z0-9_.-]+"
        private const val WORDS = "$WORD(?: $WORD)*"

        /** Every key with its form and its default. A default with @ is the value of another key, null is no default. */
        private val KEYS = linkedMapOf(
            "product" to (WORD to null),
            "targets" to (WORDS to null),
            "patches" to ("(?:$WORDS)?" to null),
            "dexpreopt" to ("boot-and-system-server|none" to null),
            "uffd_gc" to ("(?:true|false)?" to null),
            "out" to ("tree|separate" to null),
            "attempts" to ("[1-9][0-9]*" to null),
            "jobs" to ("[1-9][0-9]*" to null),
            "lib_targets" to ("(?:$WORDS)?" to ""),
            "lib_patches" to ("(?:$WORDS)?" to "@patches"),
            "lib_dexpreopt" to ("boot-and-system-server|none" to "@dexpreopt"),
            "lib_uffd_gc" to ("(?:true|false)?" to "@uffd_gc"),
            "lib_out" to ("tree|separate" to "@out"),
            "lib_attempts" to ("[1-9][0-9]*" to "1"),
            "lib_jobs" to ("[1-9][0-9]*" to "@jobs"))

        private fun words(text: String) = text.split(' ').filter { it.isNotEmpty() }

        /**
         * The recipe of [base]: a recorded base by its name in [RECORDED], or a directory of the repository with a recipe. With
         * [next] the patch sets of [NEXT] come after its own. [targets] takes the place of the modules of the recipe.
         */
        fun load(root: File, base: String, part: BasePart = BasePart.SYSTEM, next: Boolean = false, targets: String? = null): BaseRecipe {
            val recorded = RecordedBase.read(File(root, RECORDED)).firstOrNull { it.name == base }
            val table = recorded?.table ?: base.trimEnd('/').also {
                if (it.startsWith("/") || ".." in it.split('/') || '/' !in it) {
                    throw GradleException("no base '$base'. -Pbase is one of ${RecordedBase.read(File(root, RECORDED)).joinToString(", ") { row -> row.name }} or a directory with a recipe")
                }
            }
            val name = table.substringAfterLast('/')
            val file = listOf("$name.toml", "model.toml").map { File(root, "$table/$it") }.firstOrNull { it.isFile } ?: throw GradleException("$table has no recipe")
            val own = TomlTable.read(file.readText(), "base") ?: throw GradleException("${file.relativeTo(root)} has no table [base]")
            val coming = if (next) TomlTable.read(File(root, NEXT).readText(), "next").orEmpty() else null
            fun coming(key: String) = coming?.let { it[key] ?: throw GradleException("$NEXT has no $key") }
            val more = coming("patches")
            val asked = buildMap {
                putAll(own)
                if (more != null) put("patches", "${own["patches"].orEmpty()} $more".trim())
                if (targets != null) put("${part.prefix}targets", targets)
            }
            return BaseRecipe(root, name, table, typed(table, asked), part, next, coming("container") ?: DOCKERFILE).also {
                if (it.targets.isEmpty()) throw GradleException("$table has no ${part.prefix}targets")
                if (it.out == "tree" && it.patchSets.isNotEmpty()) throw GradleException("$table: out=tree builds the sources as they are, without patches")
            }
        }

        private fun typed(table: String, own: Map<String, String>): Map<String, String> {
            val faults = (own.keys - KEYS.keys).map { "unknown key $it" }.toMutableList()
            val values = LinkedHashMap<String, String>()
            for ((key, rule) in KEYS) {
                val (form, default) = rule
                val value = own[key] ?: default?.let { if (it.startsWith("@")) values[it.drop(1)].orEmpty() else it }
                if (value == null) faults += "no $key" else if (!Regex(form).matches(value)) faults += "$key='$value' is not valid" else values[key] = value
            }
            if (faults.isNotEmpty()) throw GradleException("[base] of $table: ${faults.joinToString(", ")}")
            return values
        }
    }
}

/** A row of `lineage/bases/recorded.tsv`: [recorded] is the source key in the records of the base, [key] the one of its recipe in this repository. */
class RecordedBase(val name: String, val table: String, val recorded: String, val key: String) {
    companion object {
        private val COLUMNS = listOf("base", "recipe", "recorded-key", "key")

        fun read(file: File): List<RecordedBase> {
            val rows = file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
            if (rows.firstOrNull() != COLUMNS || rows.any { it.size != COLUMNS.size }) throw GradleException("${file.name} is not a table of ${COLUMNS.joinToString(" ")}")
            return rows.drop(1).map { (name, table, recorded, key) -> RecordedBase(name, table, recorded, key) }
        }
    }
}
