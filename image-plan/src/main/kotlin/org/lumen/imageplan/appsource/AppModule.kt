// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.appsource

/**
 * A folder of sources that several apps share, `apps/core/<name>` or `vendors/<vendor>/modules/<name>`. Its `module.conf` says what it is:
 *
 * * `name` as the folder is called, `package` of its Java sources, `packages` with more of them,
 * * `depends`, the modules that every app has to take with it,
 * * `libraries` of others that its classes call, by their names in the bundle `apps` of gradle/libs.versions.toml. Every app that takes the module gets them,
 * * `body=yes` for a module that is the whole app, so its resources may have any names,
 * * `consent=statistics` for one that sends something under the shared consent. The image asks for that, no app does.
 *
 * An app gets its classes and assets as a whole, and of its texts and pictures the ones that it names, see [ModuleResources].
 *
 * Its components, permissions and queries are in `manifest/<name>.xml`, and every app that takes the module gets them, see [ManifestParts].
 */
internal class AppModule private constructor(private val checkout: Checkout, private val folder: String, private val said: Map<String, String>) {
    val name = said.getValue("name")
    val depends = words("depends")
    val libraries = words("libraries")
    val body = said["body"] == "yes"
    private val packages = (words("package") + words("packages")).map { "src/${it.replace('.', '/')}/" }

    private fun words(key: String) = said[key].orEmpty().split(' ').filter { it.isNotEmpty() }

    /** Its files without its own notes, tests and tools, and without those that [skips] of the recipe leave out. A table outside of assets/ is for the checkout. */
    fun files(skips: List<Pattern>): Map<String, String> = checkout.files(folder).filterKeys { name ->
        skips.none { it.skips(name) } && own.none { it.skips(name) } && (name.startsWith("assets/") || !name.endsWith(".tsv"))
    }

    /** Whatever of [files] could get into the way of an app: a foreign package, or a resource whose name another one could have. */
    fun faults(files: Map<String, String>): List<String> = files.flatMap { (name, from) ->
        val parts = name.split('/')
        when {
            name.startsWith("src/") -> if (name.substringBeforeLast('/') + "/" in packages) emptyList() else listOf("$from: not in a package of the module: ${packages.joinToString(" ")}")
            name.startsWith("assets/") || name == "${ManifestParts.PLACE}${this.name}.xml" -> emptyList()
            !name.startsWith("res/") -> listOf("$from: a module has its files in src/, res/ and assets/, and ${ManifestParts.PLACE}${this.name}.xml")
            parts.size != 3 -> listOf("$from: a resource is res/<type>/<file>")
            body -> emptyList()
            parts[1] == "values" || parts[1].startsWith("values-") -> resource.findAll(checkout.text(from)).map { it.groupValues[1] }.filterNot { it.startsWith(PREFIX) }.map { "$from: the resource $it does not begin with $PREFIX" }.toList()
            else -> if (parts[2].startsWith(PREFIX)) emptyList() else listOf("$from: its name does not begin with $PREFIX")
        }
    }

    companion object {
        private const val PREFIX = "lumen_"
        private val resources = Regex("(apps/core|vendors/[^/]+/modules)/[^/]+/res/.*")
        /** Whether the file [origin] of the checkout is a resource of a module, which an app has if it names it. */
        fun isResource(origin: String): Boolean = resources.matches(origin)
        private val own = listOf("module.conf", "README*.md", "CONTRACT.md", "test/", "tools/", "image/", "share/").map(::Pattern)
        private val keys = setOf("name", "package", "packages", "depends", "libraries", "body", "consent")
        private val java = Regex("[a-z][a-z0-9_]*([.][a-z][a-z0-9_]*)+")
        private val resource = Regex("<(?:string|string-array|plurals|color|dimen|integer|bool|style|array|integer-array|item|attr|declare-styleable|fraction|drawable|id)\\b[^>]*\\bname=\"([^\"]+)\"")

        fun read(checkout: Checkout, folder: String): AppModule {
            val file = "$folder/module.conf"
            if (!checkout.isFile(file)) refuse("the module $folder has no module.conf")
            val said = mutableMapOf<String, String>()
            for (line in checkout.text(file).lines().withIndex()) {
                val text = line.value.trim().takeUnless { it.isEmpty() || it.startsWith("#") } ?: continue
                val key = text.substringBefore('=')
                if ('=' !in text || key !in keys || said.put(key, text.substringAfter('=').trim()) != null) refuse("$file:${line.index + 1}: cannot read \"$text\"")
            }
            if (said["name"] != folder.substringAfterLast('/')) refuse("$file: the name is ${said["name"]}, and the folder is ${folder.substringAfterLast('/')}")
            if (!java.matches(said["package"].orEmpty())) refuse("$file: package names no Java package")
            if (said["body"] !in setOf(null, "yes", "no")) refuse("$file: body is yes or no")
            if (said["consent"] !in setOf(null, "statistics", "no")) refuse("$file: consent is statistics or no")
            return AppModule(checkout, folder, said)
        }
    }
}
