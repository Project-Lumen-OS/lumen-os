// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.store

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import org.lumen.ci.imagerun.Run
import org.lumen.ci.imagerun.StoreMade
import org.lumen.ci.imagerun.StorePlan
import org.lumen.ci.imagerun.look
import org.lumen.imageplan.packsign.SignItem
import org.lumen.imageplan.packsign.SignKey
import org.lumen.imageplan.packsign.SignLab
import org.lumen.imageplan.storelist.StoreLab
import org.lumen.imageplan.storelist.StoreLab.Companion.build
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.imageplan.systemlayer.LayerTag
import org.lumen.imageplan.systemlayer.LayerWord
import org.lumen.imageplan.systemlayer.manifest
import org.lumen.release.Certificate
import org.lumen.release.Checkout
import org.lumen.release.hex
import org.lumen.release.publish.PlayedGitHub
import org.lumen.release.publish.answerAll
import org.lumen.release.sha256

/**
 * One press for Lumen Store with everything around it: a checkout with a commit that names the modules, a repository of the modules, the server of the Store, GitHub, and keys that live as long as the test. What is live
 * are the real lists, as if these keys had signed them.
 */
internal class StoreScene(val dir: Path, bits: Int = 2048, more: (Path) -> Unit = {}) : AutoCloseable {
    val lab = StoreLab(Checkout.root)
    val hub = PlayedGitHub()
    val said = mutableListOf<String>()
    val modules = SignKey("modules", bits)
    val platforms = StoreLab.MODELS.associateWith { SignKey("platform of $it", bits) }
    /** What the server of the Store gives out, by the path behind its address. */
    val server = HashMap<String, ByteArray>()
    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange -> exchange.use {
            val bytes = synchronized(server) { server[it.requestURI.path.removePrefix("/store/")] }
            // As the real one: it gives a part of a file, and refuses HEAD whatever is there.
            val part = it.requestHeaders.getFirst("Range")?.let { range -> Regex("bytes=([0-9]+)-([0-9]+)").matchEntire(range)!!.destructured }?.let { (from, to) -> from.toInt()..to.toInt() }
            if (it.requestMethod != "GET") it.sendResponseHeaders(405, -1) else if (bytes == null) it.sendResponseHeaders(404, -1)
            else if (part != null) { it.responseHeaders.add("Content-Range", "bytes ${part.first}-${part.last}/${bytes.size}"); bytes.sliceArray(part).let { some -> it.sendResponseHeaders(206, some.size.toLong()); it.responseBody.write(some) } }
            else { it.sendResponseHeaders(200, bytes.size.toLong()); it.responseBody.write(bytes) }
        } }
        start()
    }
    val root: Path = Files.createDirectories(dir.resolve("checkout"))
    private val source: Path = Files.createDirectories(dir.resolve("lumen-modules"))
    /** The commit of the modules, and the one of lumen-os that names it. */
    val built: String
    val commit: String
    val live: StoreSet
    val desk: StoreDesk

    init {
        put(source, "apps/modules/fan/store/entry.json", StoreLab.ENTRY)
        put(source, "apps/modules/fan/AndroidManifest.xml", "<manifest package=\"org.lumen.module.fan\" android:versionCode=\"1\" android:versionName=\"1.0\">")
        put(source, "README.md", "| [`fan`](apps/modules/fan) | Cooling fan | 17 |\n")
        more(source)
        built = committed(source)
        put(root, "tools/release/store.toml", StoreLab.TABLE.replace(StoreLab.COMMIT, built))
        put(root, "apps/store/core_permissions.tsv", Checkout.text("apps/store/core_permissions.tsv"))
        for ((model, key) in platforms) put(root, "devices/$model/certs/platform.x509.pem", key.pem)
        commit = committed(root)
        hub.main += commit
        live = signed(own(lab.live))
        serve(live)
        desk = desk()
    }

    /** With [checked] this desk asks GitHub about the commit of the modules too, as every real press does. */
    fun desk(token: String? = "t", env: Map<String, String> = emptyMap(), checked: Boolean = false) = StoreDesk(root, Checkout.models, env, hub.hub(token), ModulesSource(hub.hub(null), source, checked), said::add, "http://127.0.0.1:${http.address.port}/store", "${hub.web}/releases/download/store",
        Certificate(Files.writeString(dir.resolve("modules.pem"), modules.pem)))

    fun put(name: String, text: String) = put(root, name, text)
    /** A new commit of lumen-os with everything that lies there now. */
    fun committed(): String = committed(root)
    private fun put(root: Path, name: String, text: String) { Files.writeString(root.resolve(name).also { Files.createDirectories(it.parent) }, text) }
    private fun committed(root: Path): String {
        fun git(vararg words: String): String = ProcessBuilder(listOf("git", "-C", "$root", "-c", "user.name=n", "-c", "user.email=n@n") + words).redirectErrorStream(true).start().let { git -> String(git.inputStream.readAllBytes()).also { check(git.waitFor() == 0) { it } } }
        git("init", "-q"); git("add", "--all", "--", ".", ":!image-plan/build"); git("commit", "-q", "--allow-empty", "-m", "one")
        return git("rev-parse", "HEAD").trim()
    }

    /** [set] with the keys of this scene in the place of the real ones. */
    fun own(set: StoreSet): StoreSet = lab.by(set, modules.certificate.sha256, platforms.mapValues { it.value.certificate.sha256 })
    fun signed(set: StoreSet) = StoreSet(set.v3, set.v4, modules.sign(set.v3.bytes) to modules.sign(set.v4.bytes))
    /** What the program on the server does with the lists of a press. */
    fun serve(set: StoreSet) = synchronized(server) {
        for ((name, list, said) in listOf(Triple("v3", set.v3, set.signatures!!.first), Triple("v4", set.v4, set.signatures.second))) { server["$name/catalog.json"] = list.bytes; server["$name/catalog.json.sig"] = said }
    }

    /** An unsigned package that says who it is. */
    fun packed(name: String, code: Int, more: Map<String, ByteArray> = emptyMap()): ByteArray = SignLab.zip(listOf(SignItem("AndroidManifest.xml", manifest(LayerTag("manifest", listOf(LayerWord("package", 0, 3, name), LayerWord("versionCode", 0x0101021b, 0x10, null, code)), LayerTag("uses-sdk", listOf(LayerWord("minSdkVersion", 0x0101020c, 0x10, null, 34))))), stored = false),
        SignItem("classes.dex", "$name $code".repeat(400).encodeToByteArray(), stored = false)) + more.map { (file, bytes) -> SignItem(file, bytes, stored = false) })

    /** Lays the lists of a press on the release, as [serial], with nothing beside them. */
    fun release(serial: Long, set: StoreSet) = (hub.releases.singleOrNull { it.tag == "store" } ?: hub.release("store")).let { entry ->
        for ((format, list, said) in listOf(Triple(3, set.v3, set.signatures!!.first), Triple(4, set.v4, set.signatures.second))) { entry.files["v$format-$serial.json"] = list.bytes; entry.files["v$format-$serial.json.sig"] = said }
    }

    /** Lays down in [place] what the jobs `core` and `store` would have made for the first press, [edit] may spoil the lists. */
    fun lay(place: Path, words: List<String> = listOf("fan", "core"), base: StoreSet = live, back: Boolean = false, serial: Long = 110, draft: StoreSet? = null, core: (String) -> ByteArray = { packed("org.lumen.x50.projector", 6) }, fan: Map<String, ByteArray> = emptyMap(), edit: (com.google.gson.JsonObject) -> Unit = {}): StoreFiles {
        val files = StoreFiles(Files.createDirectories(place.resolve("files")))
        val apks = if (back) emptyMap() else mapOf("fan-1.apk" to packed("org.lumen.module.fan", 1, fan)) + StoreLab.MODELS.associate { "core-host-6-$it.apk" to core(it) }
        for ((name, bytes) in apks) Files.write(Files.createDirectories(files.apk).resolve(name), bytes)
        val next = draft ?: own(lab.next(serial) { said ->
            for ((id, model) in StoreLab.MODELS.map { "core-host" to it } + ("fan" to "g0111")) said.build(id, model).let { build -> apks.getValue(StoreSeal.name(build)).let { build.addProperty("sha256", sha256(it).hex()); build.addProperty("size", it.size) } }
            edit(said)
        })
        files.write(StoreFiles.BASE, base)
        files.write(StoreFiles.DRAFT, StoreSet(next.v3, next.v4))
        Files.writeString(files.images, StoreLab.MODELS.joinToString("") { "$it\t1.0.10-beta37\t1001037\t16\thost\tyes\t5\n" })
        if (!back) Files.writeString(files.published, "# head\nfan\t1.0\tfan.set\t\n")
        val entries = lab.press(words.joinToString(" "), back = back).offers.map { it.item.id to it.models.toList() }
        StorePlan(Run("9001", 1, 1, commit), 77, if (back) "back" else "auto", words, StoreLab.MODELS.toList(), entries, look(files.images).sha256).table.write(place.resolve("plan.tsv"))
        if (!back) StoreMade(look(place.resolve("plan.tsv")).sha256, apks.keys.filter { it.startsWith("core-") }.associateWith { look(files.apk.resolve(it)) }).table.write(place.resolve(StoreMade.CORES))
        return files
    }

    /** What the computer with the keys does with every question that is open: a package gets the key of its kind, and a list its signature. */
    fun answer(place: Path) = answerAll(place) { name, bytes -> if (name.endsWith(".apk")) SignLab.sign(bytes, platforms.entries.firstOrNull { "-${it.key}." in name }?.value ?: modules) else modules.sign(bytes) }

    override fun close() { http.stop(0); hub.close() }
}
