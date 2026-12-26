// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packsign

import org.lumen.imageplan.ext4reader.Ext4Name
import org.lumen.imageplan.ext4reader.Ext4Type
import org.lumen.imageplan.paxreader.PaxReaderSource
import org.lumen.imageplan.systemlayer.LayerManifest

/** The two public keys of a module: the certificate of its container, and that of its payload as apex_pubkey has it. */
internal class SignKeys(val certificate: String, val payload: ByteArray)

/**
 * That a signed file is the unsigned one with another signature and nothing else. Both are read whole, so whoever signs can neither change a package nor give back another one, and nobody has to
 * trust the computer that has the keys.
 */
internal object SignProof {
    /** The files of the first signature scheme. They are in the packages of the bases, and a new signature may take them away. */
    val signature = Regex("META-INF/(MANIFEST\\.MF|[^/]+\\.(SF|RSA|DSA|EC))")
    /** The one file that the computer with the keys adds, to the one package [HOME] and only if it came without: the key of the film database. It is not given to the computers that build. */
    const val FILM = "assets/tmdb_key"
    const val HOME = "LumenHome"
    private val film = Regex("[A-Za-z0-9._-]{16,512}")
    private const val LIBRARY = ".so"
    /** Those that Android asks for, the bigger one first. */
    private val pages = listOf(16384L, 4096L)
    private const val WORD = 4L

    /** [certificate] is the SHA-256 of the one that the signed package has to have. Only the package [home] may have [FILM] on top. */
    fun apk(unsigned: PaxReaderSource, signed: PaxReaderSource, certificate: String, home: Boolean = false) {
        val (before, after) = SignZip(unsigned) to SignZip(signed)
        val given = if (home && before.entries.none { it.name == FILM }) after.entries.singleOrNull { it.name == FILM } else null
        if (given != null) signNeed(given.size <= 512 && film.matches(after.content(given).decodeToString())) { "$FILM has something else than a key" }
        entries(before, after, given = given?.name)
        signer(after, certificate) { LayerManifest.least(after.content(after["AndroidManifest.xml"])) }
    }

    /** The container keeps its entries but the payload and its key, and the payload its files but the packages in [inner], each of which has a certificate of its own now. Gives the digest of the payload. */
    fun apex(unsigned: SignModule, signed: SignModule, keys: SignKeys, inner: Map<String, String>): ByteArray {
        entries(unsigned.zip, signed.zip, setOf(SignModule.PAYLOAD, SignModule.KEY), packed = false)
        signer(signed.zip, keys.certificate) { null }
        signNeed(signed.key.contentEquals(keys.payload)) { "${SignModule.KEY} is not the key that the payload has to have" }
        signNeed(unsigned.seal.facts == signed.seal.facts) { "the seal of the payload says something else: ${(signed.seal.facts.entries - unsigned.seal.facts.entries).joinToString(", ")}" }
        signed.seal.verify(keys.payload)
        // Most modules have no package that changes, and then the file system is the same one, byte for byte.
        val alike = unsigned.seal.files == signed.seal.files && unsigned.payload.same(0, signed.payload, 0, signed.seal.files)
        if (alike) signNeed(inner.isEmpty()) { "the package ${inner.keys.first()} in the module is not signed" } else files(unsigned, signed, inner)
        return signed.seal.root
    }

    /** A packed module has the plain one in it, which is held to the same keys. Its manifest names the digest of that one, and no other word of it changes. */
    fun capex(unsigned: PaxReaderSource, signed: PaxReaderSource, keys: SignKeys, inner: Map<String, String>) {
        val (before, after) = SignZip(unsigned) to SignZip(signed)
        entries(before, after, setOf(SignModule.ORIGINAL, SignModule.KEY, SignModule.MANIFEST), packed = false, ordered = false)
        signer(after, keys.certificate) { null }
        signNeed(after.content(after[SignModule.KEY]).contentEquals(keys.payload)) { "${SignModule.KEY} of the packed module is not the key that the payload has to have" }
        val root = apex(SignModule.unpacked(before), SignModule.unpacked(after), keys, inner)
        val (old, new) = listOf(before, after).map { SignModule.packed(it.content(it[SignModule.MANIFEST])) }
        signNeed(old.first.contentEquals(new.first)) { "${SignModule.MANIFEST} of the packed module says something else" }
        signNeed(new.second == hex(root)) { "${SignModule.MANIFEST} of the packed module names another payload than the one in it" }
    }

    private fun signer(zip: SignZip, certificate: String, least: () -> Int?) = SignScheme.verified(zip, least).let { found -> signNeed(found.sha256 == certificate) { "it has the certificate $found, and $certificate was ordered" } }

    /**
     * The same entries in the same order, without the files of the first scheme. With [packed] the bytes of each of them are the same as they lie in the file, with every word of both headers. The
     * container of a module is put together anew, so there only what comes out of an entry has to be the same, and the program that packs a module has an order of its own, so there [ordered] is false.
     * [other] are the entries that somebody else asks, and [given] is one that is new.
     */
    private fun entries(before: SignZip, after: SignZip, other: Set<String> = emptySet(), packed: Boolean = true, ordered: Boolean = true, given: String? = null) {
        val (old, new) = listOf(before, after).map { zip -> zip.entries.filterNot { signature.matches(it.name) || it.name == given } }
        val (oldNames, newNames) = listOf(old, new).map { all -> all.map { it.name } }
        (oldNames - newNames.toSet()).firstOrNull()?.let { throw SignRefused("the entry $it is missing") }
        (newNames - oldNames.toSet()).firstOrNull()?.let { throw SignRefused("the entry $it is one too many") }
        signNeed(!ordered || oldNames == newNames && listOf(old, new).map { all -> all.sortedBy { it.place }.map { it.name } }.distinct().size == 1) { "the entries stand in another order" }
        for (was in old) {
            val now = after[was.name]
            signNeed(was.method == now.method) { "the entry ${was.name} is packed in another way" }
            aligned(was, now)
            if (was.name in other) continue
            val head = !packed || was.packed == now.packed && was.record.contentEquals(now.record) && was.head.contentEquals(now.head) && was.extra.contentEquals(now.extra) && was.tail.contentEquals(now.tail)
            signNeed(was.crc == now.crc && was.size == now.size && head) { "the entry ${was.name} is another one" }
            val same = was.packed == now.packed && before.source.same(was.data, after.source, now.data, was.packed)
            signNeed(same || !packed && before.content(was).contentEquals(after.content(now))) { "the entry ${was.name} has another content" }
        }
    }

    /** What Android maps out of the package has to begin where it can: a library with a page, anything else with a word. */
    private fun aligned(was: SignEntry, now: SignEntry) {
        if (was.method != 0) return
        val step = (if (was.name.endsWith(LIBRARY)) pages.firstOrNull { was.data % it == 0L } else null) ?: WORD.takeIf { was.data % it == 0L } ?: return
        signNeed(now.data % step == 0L) { "the entry ${was.name} does not begin at a multiple of $step any more" }
    }

    /** Node by node, whatever blocks they lie in. */
    private fun files(before: SignModule, after: SignModule, inner: Map<String, String>) {
        (before.names.keys - after.names.keys).firstOrNull()?.let { throw SignRefused("the file $it of the module is missing") }
        (after.names.keys - before.names.keys).firstOrNull()?.let { throw SignRefused("the file $it of the module is one too many") }
        fun said(name: Ext4Name) = name.inode.run { listOf(type, mode, uid, gid, label, capability, target, times) }
        for ((path, was) in before.names) {
            val now = after.names.getValue(path)
            signNeed(said(was) == said(now)) { "/$path in the module has another kind, owner, mode, label, target or time" }
            if (was.inode.type != Ext4Type.REGULAR) continue
            val certificate = inner[path]
            if (certificate != null) try { apk(before.open(path), after.open(path), certificate) } catch (refused: SignRefused) { throw SignRefused("the package $path in the module: ${refused.why}") }
            else signNeed(was.inode.size == now.inode.size && before.open(path).same(0, after.open(path), 0, was.inode.size)) { "the file $path in the module has another content" }
        }
        (inner.keys - before.names.keys).firstOrNull()?.let { throw SignRefused("no package $it in the module") }
    }
}
