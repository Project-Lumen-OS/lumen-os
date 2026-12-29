// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.FileTime
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import org.lumen.imageplan.digest
import org.lumen.imageplan.ext4reader.Ext4Type
import org.lumen.imageplan.packsign.SignKeys
import org.lumen.imageplan.packsign.SignModule
import org.lumen.imageplan.packsign.SignOrder
import org.lumen.imageplan.packsign.SignOrderRow
import org.lumen.imageplan.packsign.SignProof
import org.lumen.imageplan.packsign.SignScheme
import org.lumen.imageplan.packsign.SignSeen
import org.lumen.imageplan.packsign.SignZip
import org.lumen.imageplan.packsign.hex
import org.lumen.imageplan.packsign.same
import org.lumen.imageplan.packsign.windows
import org.lumen.imageplan.paxreader.PaxReaderSource
import org.lumen.imageplan.systemlayer.LayerManifest
import org.lumen.imageplan.systemlayer.LayerSigner

/** The files that are signed already: [folder]/<digest of all that decides their bytes>/<SHA-256 of the file>. It may be deleted at any time. */
internal class Finished(private val folder: Path) {
    /** The file for [what], which [make] writes below the folder that it gets if there is none yet. */
    fun once(what: List<String>, make: (Path) -> Path): Path {
        val place = folder.resolve(digest(what.joinToString("\n")))
        return find(place) ?: folder.scratch { work ->
            val made = make(work)
            val named = Files.createDirectory(work.resolve("named"))
            Files.move(made, named.resolve(FileFact.of(made).sha256))
            // Another thread may have made the same file under another path.
            try { Files.move(named, place, ATOMIC_MOVE) } catch (failure: IOException) { if (!Files.isDirectory(place)) throw failure }
            checkNotNull(find(place))
        }
    }

    /** Takes away what no order has asked for [KEEP]. */
    fun tidy(now: Instant = Instant.now()) { for (name in folder.entries()) folder.resolve(name).let { if (Files.getLastModifiedTime(it).toInstant() < now - KEEP) it.wipe() } }

    private fun find(place: Path): Path? {
        val file = (if (Files.isDirectory(place)) place.entries().singleOrNull() else null)?.let(place::resolve) ?: return null
        if (FileFact.of(file).sha256 != "${file.fileName}") return null.also { place.wipe() }
        Files.setLastModifiedTime(place, FileTime.from(Instant.now()))
        return file
    }

    private companion object { val KEEP: Duration = Duration.ofDays(60) }
}

/** Signs one package by the second and the third scheme, and by the [first] one too if that is asked for. The bytes of it stay, but for the key of the film database that Lumen Home gets. Who asks proves it afterwards. */
internal class PackageSigner(private val tools: Tools, private val finished: Finished) {
    /** [first] looks into the package before anything is signed: null for one that has no signature yet. */
    fun signed(file: Path, sha256: String, key: Key, film: ByteArray? = null, first: (SignZip) -> Boolean?): Path =
        finished.once(listOf("package", sha256, key.certificate.sha256, tools.version, film?.let(::digest).orEmpty())) { work ->
            val old = file.zip(first)
            val whole = if (film == null) file else Files.write(work.resolve("film.apk"), file.zip { it.plus(SignProof.FILM, film) })
            val aligned = if (tools.aligned(whole)) whole else tools.align(whole, work.resolve("aligned.apk"))
            tools.sign(aligned, work.resolve("signed.apk"), key, old ?: false, if (old == null) ANDROID else null)
        }

    /** A package of the Store, which nobody has signed yet. With [check] it is only looked at. */
    fun fresh(file: Path, key: Key, check: Boolean): Path? {
        fun plain(zip: SignZip) = need(zip.signatures.isEmpty() && !zip.old) { "it is signed already" }
        if (check) return null.also { file.zip(::plain) }
        val made = signed(file, FileFact.of(file).sha256, key) { zip -> plain(zip); null }
        file.source { before -> made.source { after -> SignProof.apk(before, after, key.certificate.sha256) } }
        return made
    }

    private companion object { const val ANDROID = 34 }
}

/**
 * Signs the files of an order. The key of each file is the one that the order names by its role, and it has to have the certificate that the order says. The keys of the whole order are looked at before
 * the first signature, and at the end [SignProof] holds every signed file to the unsigned one, as the build does once more: none of the programs that signed it has a part in that.
 */
internal class OrderSigner(private val keys: Path, private val tools: Tools, private val moduleKeys: Path, private val finished: Finished, private val rules: SigningRules = SigningRules.packed) {
    /** The signed file for each row of the order of [model] below [folder], and the table that says so. Null if somebody only wants to know whether it can be signed ([check]). */
    fun sign(folder: Path, model: String, check: Boolean = false): Pair<Map<SignOrderRow, Path>, String>? {
        val order = Order(folder.resolve(model).resolve(SignOrder.NAME), model, rules)
        fun file(row: SignOrderRow) = folder.resolve(SignOrder.OBJECTS).resolve(row.sha256)
        val strays = folder.resolve(SignOrder.OBJECTS).names() - order.rows.map { it.sha256 }.toSet()
        need(strays.isEmpty()) { "the order does not name ${strays.first()}" }
        for (row in order.rows.distinctBy { it.sha256 }) need(FileFact.of(file(row)) == FileFact(row.sha256, row.size)) { "${row.path}: ${row.sha256} is not the file that its name says" }
        val own = keyFolder(keys.resolve(order.keys.folder).normalize())
        val signer = Signing(order, order.certificates.mapValues { (role, wanted) -> Key(own, role).also { key ->
            need(key.certificate.sha256 == wanted) { "the order wants the certificate $wanted for $role, and ${key.pem} has ${key.certificate.sha256}" }
            rules.requireOwn(key)
        } }, order.rows.filter { it.kind != SignSeen.APK }.associate { it.module to if (it.role == LayerSigner.RELEASE) ModuleKey(keyFolder(own.resolve("apex")), it.module, true) else ModuleKey(moduleKeys, it.module, false) }, filmKey(order, ::file))
        if (order.rows.any { it.inner.isNotEmpty() }) tools.requireApex()
        if (check) return null
        // The long ones first.
        val signed = parallel(order.rows.sortedByDescending { if (it.kind == SignSeen.APK) it.size else it.size + (1L shl 40) }) { row ->
            naming(row.path) { if (row.kind == SignSeen.APK) signer.packed(row.path, file(row), row.sha256, row.role) else signer.module(row, file(row)) }
        }
        parallel(signed.toList()) { (row, made) -> naming(row.path) { signer.prove(row, file(row), made) } }
        val table = table(listOf(listOf("lumen-signed", "1"), listOf("order", order.sha256), listOf("path", "unsigned", "signed", "size")) + order.rows.map { listOf(it.path, it.sha256, "${signed.getValue(it).fileName}", "${Files.size(signed.getValue(it))}") })
        return signed to table
    }

    /** The key of the film database for Lumen Home, which comes without it, so no build computer has it. Null if every Lumen Home of the order has one, or if a checking build goes without. */
    private fun filmKey(order: Order, file: (SignOrderRow) -> Path): ByteArray? {
        if (order.rows.none { home(it.path) && file(it).zip { zip -> SignProof.FILM !in zip } }) return null
        val place = keys.resolve("tmdb_key")
        if (!Files.isRegularFile(place)) { need(order.facts["version"] == CHECKING) { "Lumen Home has no key of the film database, and there is none in $place. A release without it would show no posters" }; return null }
        val key = Files.readString(closedFile(place)).trim()
        need(film.matches(key)) { "$place is no file with a key in one line" }
        return key.encodeToByteArray()
    }

    private val packages = PackageSigner(tools, finished)

    private inner class Signing(private val order: Order, private val roles: Map<String, Key>, private val modules: Map<String, ModuleKey>, private val film: ByteArray?) {
        /** A package gets the second and the third scheme, and the first one if it had that and runs where nobody knows the others. */
        fun packed(path: String, file: Path, sha256: String, role: String): Path {
            val key = roles.getValue(role)
            val film = film?.takeIf { home(path) && file.zip { zip -> SignProof.FILM !in zip } }
            return packages.signed(file, sha256, key, film) { zip ->
                if (zip.signatures.isEmpty() && !zip.old) return@signed null
                val certificate = SignScheme.held(zip)
                need(rules.role(certificate) == role) { "it has the certificate $certificate, which is not the one that $role replaces" }
                zip.old && (LayerManifest.least(zip.content(zip["AndroidManifest.xml"])) ?: 1) < SECOND
            }
        }

        fun module(row: SignOrderRow, file: Path): Path {
            val key = modules.getValue(row.module)
            val inner = row.inner.toSortedMap().map { (path, role) -> "$path=${roles.getValue(role).certificate.sha256}" }
            return finished.once(listOf(row.kind, row.module, row.role, row.sha256, key.certificate.sha256, digest(key.public), tools.version) + inner) { work ->
                file.zip { zip ->
                    need((SignModule.ORIGINAL in zip) == (row.kind == SignSeen.CAPEX)) { "it is no ${row.kind}" }
                    val plain = if (row.kind == SignSeen.CAPEX) SignModule.unpacked(zip) else SignModule(zip.source)
                    val certificate = SignScheme.held(plain.zip).sha256
                    if (row.kind == SignSeen.CAPEX) need(SignScheme.held(zip).sha256 == certificate) { "the packed module and the plain one in it have another signature" }
                    val payload = plain(row, plain, certificate, key, work)
                    val signed = container(plain.zip, mapOf(SignModule.PAYLOAD to Files.readAllBytes(payload.first), SignModule.KEY to key.public), key, work.resolve("signed.apex"))
                    if (row.kind == SignSeen.APEX) return@zip signed
                    // The manifest of a packed module names the digest of the payload in it, once.
                    val (before, after) = listOf(plain.seal.root, payload.second).map(::hex)
                    val manifest = zip.content(zip[SignModule.MANIFEST]).toString(Charsets.ISO_8859_1)
                    need(manifest.split(before).size == 2 && SignModule.packed(manifest.toByteArray(Charsets.ISO_8859_1)).second == before) { "the packed module does not name the payload in it" }
                    container(zip, mapOf(SignModule.ORIGINAL to Files.readAllBytes(signed), SignModule.KEY to key.public, SignModule.MANIFEST to manifest.replace(before, after).toByteArray(Charsets.ISO_8859_1)), key, work.resolve("signed.capex"))
                }
            }
        }

        /** The payload of a plain module with its new seal, and the digest that this one names. */
        private fun plain(row: SignOrderRow, module: SignModule, certificate: String, key: ModuleKey, work: Path): Pair<Path, ByteArray> {
            need(SignModule.name(module.manifest) == row.module) { "it is the module ${SignModule.name(module.manifest)}" }
            if (row.role == LayerSigner.KEEPS) need(certificate == key.certificate.sha256 && module.key.contentEquals(key.public)) { "it has other keys than ${row.module} in $moduleKeys" }
            val (seal, salt) = module.seal.facts to digest(module.manifest)
            need(seal["algorithm"] == "RSA_4096" && seal["salt"] == salt) { "it has no payload as apexer makes it" }
            for (path in module.packages - row.inner.keys) {
                val role = naming("the package $path in it") { rules.role(SignScheme.held(SignZip(module.open(path)))) }
                need(role == null || role !in order.keys.roles) { "the package $path in it has the AOSP certificate that $role replaces, and the order does not name it" }
            }
            val payload = work.resolve("payload.img")
            if (row.inner.isEmpty()) write(module.payload, module.seal.files, payload) else Files.move(rebuilt(row, module, work), payload)
            return payload to AvbFooter.append(payload, key.payload, HexFormat.of().parseHex(salt), properties = mapOf("apex.key" to (seal["property apex.key"] ?: row.module)),
                rollback = seal.getValue("rollback").substringBefore(' ').toLong(), tree = seal.getValue("tree").toBoolean())
        }

        /**
         * The file system of a module with the signed packages in it. It is first rebuilt as it is, and the result has to be the one of the base byte for byte: so the programs are proven on each module,
         * with every owner, mode, label, capability and time.
         */
        private fun rebuilt(row: SignOrderRow, module: SignModule, work: Path): Path {
            val tree = Files.createDirectory(work.resolve("tree"))
            for ((path, name) in module.names) when {
                // apexer puts the manifests in by itself.
                path.isEmpty() || path == LOST || path == SignModule.MANIFEST -> continue
                name.inode.type == Ext4Type.DIRECTORY -> Files.createDirectory(tree.resolve(path))
                name.inode.type == Ext4Type.SYMLINK -> Files.createSymbolicLink(tree.resolve(path), Path.of(name.inode.target!!))
                else -> module.open(path).let { write(it, it.size, if (path == JSON) work.resolve(JSON) else tree.resolve(path)) }
            }
            val (manifest, info) = listOf(SignModule.MANIFEST, INFO).map { Files.write(work.resolve(it), module.zip.content(module.zip[it])) }
            fun build(name: String) = tools.payload(tree, manifest, work.resolve(JSON).takeIf(Files::exists), info, work.resolve(name), work)
            val again = build("again.img")
            need(Files.size(again) == module.seal.files && again.source { made -> made.same(0, module.payload, 0, made.size) }) { "the programs of the signer do not make the payload that the base has" }
            for ((path, role) in row.inner) {
                val place = tree.resolve(path)
                need(module.names[path]?.inode?.type == Ext4Type.REGULAR) { "it has no $path" }
                val signed = naming("the package $path in it") { packed(path, place, FileFact.of(place).sha256, role) }
                Files.copy(signed, place, REPLACE_EXISTING)
            }
            return build("system.img").also { need(head(it).contentEquals(head(again))) { "the file system has another head" } }
        }

        private fun container(zip: SignZip, replaced: Map<String, ByteArray>, key: Key, to: Path) = tools.signContainer(Files.write(to.resolveSibling("${to.fileName}.unsigned"), zip.with(replaced)), to, key)

        /** That the signed file is the unsigned one with the signature that was ordered, and nothing else. */
        fun prove(row: SignOrderRow, unsigned: Path, signed: Path) = unsigned.source { before -> signed.source { after ->
            if (row.kind == SignSeen.APK) SignProof.apk(before, after, order.certificates.getValue(row.role), home(row.path)) else {
                val key = modules.getValue(row.module).let { SignKeys(it.certificate.sha256, it.public) }
                val inner = row.inner.mapValues { order.certificates.getValue(it.value) }
                if (row.kind == SignSeen.CAPEX) SignProof.capex(before, after, key, inner) else SignProof.apex(SignModule(before), SignModule(after), key, inner)
                need(after.size % PAGE == 0L) { "it does not end with a page" }
            }
        } }
    }

    private companion object {
        /** The version of a checking build. */
        const val CHECKING = "0.0.0"
        /** The Android that brought the second scheme. */ const val SECOND = 24
        const val PAGE = 4096L
        const val LOST = "lost+found"
        const val JSON = "apex_manifest.json"
        const val INFO = "apex_build_info.pb"
        val film = Regex("[A-Za-z0-9._-]{16,512}")

        fun home(path: String) = path.substringAfterLast('/') == "${SignProof.HOME}.apk"
        fun write(source: PaxReaderSource, size: Long, to: Path) = Files.newOutputStream(to).use { out -> source.windows(0, size) { bytes, _ -> out.write(bytes) } }
        /** The head of a file system without its sizes: features, UUID, times, the owner of the reserve and the seed of the hashes. */
        fun head(system: Path) = system.source { it.bytes(1024 + 44, 156) + it.bytes(1024 + 236, 32) }

        /** The result for each of [all], worked out by all processors. The first refusal ends the rest. */
        fun <A, B> parallel(all: List<A>, work: (A) -> B): Map<A, B> {
            val pool = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors())
            try { return all.map { one -> one to pool.submit(Callable { work(one) }) }.associate { (one, result) -> one to result.get() } } catch (failure: ExecutionException) { throw failure.cause ?: failure } finally { pool.shutdownNow(); pool.close() }
        }
    }
}
