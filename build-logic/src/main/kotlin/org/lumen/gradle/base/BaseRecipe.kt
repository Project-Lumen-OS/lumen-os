// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.base

import java.io.File
import org.gradle.api.GradleException
import org.lumen.gradle.inputs.InputStore
import org.lumen.models.Toml
import org.lumen.models.TomlValue

/**
 * A base of Android as data: `lineage/bases/<name>.toml` (docs/BASE.md). It names sets of patches, and [SETS] says which directories of
 * [PATCHES] are in a set, so a patch for every base stands in one place. With [modules] these modules of Android are built and no system image.
 */
class BaseRecipe private constructor(private val root: File, val name: String, private val values: Map<String, String>, directories: List<String>, val modules: List<String>?) {
    /** Its file in the repository. */
    val file = "$BASES/$name.toml"
    val product get() = values.getValue("product")
    /** Whether the boot classes are compiled for the garbage collector with userfaultfd. The kernel decides which one runs. */
    val uffdGc get() = values.getValue("uffd_gc")
    val targets = modules ?: listOf("systemimage")

    /** The patches in the order in which they are applied, each with its directory and file name. */
    val patches: List<Pair<String, File>> = directories.flatMap { directory ->
        val files = File(root, "$PATCHES/$directory").listFiles { file -> file.isFile && file.name.endsWith(".patch") }.orEmpty()
        if (files.isEmpty()) throw GradleException("no patch in $PATCHES/$directory, which $SETS names")
        files.sortedBy { it.name }.map { "$directory/${it.name}" to it }
    }

    /** The variables of the build after `build/envsetup.sh` is read. lineage/container.sh sets the same ones. */
    val variables: Map<String, String> = linkedMapOf("WITH_DEXPREOPT" to "true", "WITH_DEXPREOPT_BOOT_IMG_AND_SYSTEM_SERVER_ONLY" to "true", "SKIP_ABI_CHECKS" to "true",
        "ALLOW_MISSING_DEPENDENCIES" to "true", "OVERRIDE_ENABLE_UFFD_GC" to uffdGc)

    /**
     * Everything that decides the content of the base, one line each: the sources with every project at its commit, the container, the patches
     * and how it is built. The SHA-256 of this text is the source key of the base. The records of a base keep both.
     */
    fun sources(): String = buildString {
        append("manifest ${InputStore.sha256(SourceManifest.pinned(root))}\ndockerfile ${InputStore.sha256(File(root, DOCKERFILE).also { if (!it.isFile) throw GradleException("no $it") })}\n")
        for ((name, patch) in patches.sortedBy { it.first }) append("patch $name ${InputStore.sha256(patch)}\n")
        append("base product=$product\nbase targets=${targets.joinToString(" ")}\n")
        for ((key, value) in variables) append("base $key=$value\n")
    }

    companion object {
        const val PATCHES = "lineage/patches"
        const val MANIFEST = "lineage/manifests/lumen-lineage-21.xml"
        const val DOCKERFILE = "lineage/Dockerfile"
        const val BASES = "lineage/bases"
        const val SETS = "$BASES/sets.toml"
        const val RECORDED = "$BASES/recorded.tsv"

        /** Every key of a recipe with its form. */
        private val KEYS = linkedMapOf("product" to Regex("[a-z][a-z0-9_]*"), "sets" to Regex("[a-z0-9]+(?: [a-z0-9]+)*"), "uffd_gc" to Regex("true|false"))

        /** The bases that have a recipe. */
        fun names(root: File): List<String> = File(root, BASES).listFiles().orEmpty().filter { it.isFile && it.extension == "toml" && it != File(root, SETS) }.map { it.nameWithoutExtension }.sorted()

        /** The recipe of [base]. [modules] are built instead of the system image. */
        fun load(root: File, base: String, modules: List<String>? = null): BaseRecipe {
            if (base !in names(root)) throw GradleException("no base '$base'. -Pbase is one of ${names(root).joinToString(", ")}")
            if (modules != null && modules.isEmpty()) throw GradleException("baseTargets names no module")
            val own = table(root, "$BASES/$base.toml", "base")
            val faults = (own.keys - KEYS.keys).map { "unknown key $it" } + KEYS.mapNotNull { (key, form) -> own[key].let { if (it == null) "no $key" else if (!form.matches(it)) "$key='$it' is not valid" else null } }
            if (faults.isNotEmpty()) throw GradleException("[base] of $BASES/$base.toml: ${faults.joinToString(", ")}")
            val sets = table(root, SETS, "sets")
            val directories = own.getValue("sets").split(' ').flatMap { set -> words(sets[set] ?: throw GradleException("$base.toml names the set $set, and $SETS has ${sets.keys.joinToString(", ")}")) }
            directories.groupBy { it }.values.firstOrNull { it.size > 1 }?.let { throw GradleException("$base.toml has the patches of ${it[0]} twice") }
            return BaseRecipe(root, base, own, directories, modules)
        }

        /** The keys of one table of [file] that are a text. */
        private fun table(root: File, file: String, name: String): Map<String, String> = (Toml.parse(File(root, file).readText(), file).tables[name] ?: throw GradleException("$file has no table [$name]"))
            .mapValues { (key, value) -> (value as? TomlValue.Str)?.value ?: throw GradleException("[$name] $key of $file is no text") }

        private fun words(text: String) = text.split(' ').filter { it.isNotEmpty() }
    }
}

/**
 * A row of `lineage/bases/recorded.tsv`: the recorded base of the recipe [name] was built from the source key [recorded]. [key] is what the recipe
 * gives in this repository, for its next build.
 */
class RecordedBase(val name: String, val recorded: String, val key: String) {
    companion object {
        private val COLUMNS = listOf("base", "recorded-key", "key")

        fun read(file: File): List<RecordedBase> {
            val rows = file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
            if (rows.firstOrNull() != COLUMNS || rows.any { it.size != COLUMNS.size }) throw GradleException("${file.name} is not a table of ${COLUMNS.joinToString(" ")}")
            return rows.drop(1).map { (name, recorded, key) -> RecordedBase(name, recorded, key) }
        }
    }
}
