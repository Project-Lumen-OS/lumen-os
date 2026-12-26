// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packsign

import java.nio.ByteBuffer
import org.lumen.imageplan.ext4reader.Ext4Limits
import org.lumen.imageplan.ext4reader.Ext4Name
import org.lumen.imageplan.ext4reader.Ext4Reader
import org.lumen.imageplan.ext4reader.Ext4Type
import org.lumen.imageplan.paxreader.PaxReaderArray
import org.lumen.imageplan.paxreader.PaxReaderSource

/** An APEX module as it lies in the image: a signed zip, the container, around a payload with a file system and a seal of its own. Nothing is mounted or unpacked. */
internal class SignModule(source: PaxReaderSource) {
    val zip = SignZip(source)
    /** Where the payload lies as it is. Android maps it from there, so it begins with a page. */
    val payload: PaxReaderSource = zip[PAYLOAD].let { entry -> signNeed(entry.data % PAGE == 0L) { "$PAYLOAD does not begin with a page" }; zip.plain(entry) }
    /** The public key that the seal of the payload is held to. */
    val key: ByteArray = zip.content(zip[KEY])
    val manifest: ByteArray = zip.content(zip[MANIFEST])
    val seal: SignAvb by lazy { SignAvb(payload) }

    /** Every name in the payload. */
    val names: Map<String, Ext4Name> by lazy { SignPart(payload, 0, seal.files).let { files -> Ext4Reader(files, Ext4Limits(image = files.size)).read().names.associateBy { it.path } } }
    fun open(path: String): PaxReaderSource = names[path]?.inode?.takeIf { it.type == Ext4Type.REGULAR }?.let { SignPieces(payload, it) } ?: throw SignRefused("no file $path in the module")
    /** The packages in the payload, each with its own signature. */
    val packages: List<String> get() = names.values.filter { it.inode.type == Ext4Type.REGULAR && it.path.endsWith(PACKAGE) }.map { it.path }.sorted()

    companion object {
        const val PACKAGE = ".apk"
        const val PAYLOAD = "apex_payload.img"
        const val KEY = "apex_pubkey"
        const val MANIFEST = "apex_manifest.pb"
        /** The entry of a packed module that has the whole of the plain one. */
        const val ORIGINAL = "original_apex"
        private const val PAGE = 4096L

        /** The plain module in a packed one. */
        fun unpacked(packed: SignZip): SignModule = SignModule(PaxReaderArray(packed.content(packed[ORIGINAL])))

        /** The name in the [manifest] of a module, its first field. */
        fun name(manifest: ByteArray): String = fields(manifest).filter { it.number == 1 }.singleOrNull()?.value?.decodeToString() ?: throw SignRefused("$MANIFEST has no name")

        /** The manifest of a packed module without what it says about the plain one in it, and the digest that it names there. */
        fun packed(manifest: ByteArray): Pair<ByteArray, String?> {
            val (about, rest) = fields(manifest).partition { it.number == 12 }
            return rest.fold(ByteArray(0)) { all, field -> all + field.whole } to about.singleOrNull()?.value?.let(::fields)?.singleOrNull { it.number == 1 }?.value?.decodeToString()
        }

        private class Field(val number: Int, val value: ByteArray, val whole: ByteArray)

        /** The fields of a protocol buffer. The numbers among them have no [Field.value]. */
        private fun fields(bytes: ByteArray): List<Field> {
            val all = ByteBuffer.wrap(bytes)
            fun number(): Long { var value = 0L; var shift = 0; while (true) { val byte = all.get().toInt(); signNeed(shift < 64) { "a damaged $MANIFEST" }; value = value or ((byte and 0x7f).toLong() shl shift); shift += 7; if (byte and 0x80 == 0) return value } }
            return buildList {
                while (all.hasRemaining()) {
                    val from = all.position()
                    val head = number()
                    val value = when ((head and 7).toInt()) {
                        0 -> ByteArray(0).also { number() }
                        2 -> number().let { size -> signNeed(size in 0..all.remaining()) { "a damaged $MANIFEST" }; ByteArray(size.toInt()).also(all::get) }
                        else -> throw SignRefused("$MANIFEST has a field of the kind ${head and 7}")
                    }
                    add(Field((head shr 3).toInt(), value, bytes.copyOfRange(from, all.position())))
                }
            }
        }
    }
}

/** A package or a module of the tree and whose signature it has. [inner] are the packages in a module, by their place in its payload. No certificate stands for no signature. */
internal class SignSeen(val path: String, val kind: String, val certificate: SignCertificate?, val inner: Map<String, SignCertificate?>) {
    companion object {
        const val APK = "apk"
        const val APEX = "apex"
        const val CAPEX = "capex"
        fun kind(path: String): String? = path.substringAfterLast('/').substringAfterLast('.', "").takeIf { it == APK || it == APEX || it == CAPEX }

        fun certificate(module: SignModule): SignCertificate = SignScheme.claimed(module.zip) ?: throw SignRefused("the container of the module has no signature")

        /** Reads it out of the file itself. The name only says what it has to be. */
        fun of(path: String, source: PaxReaderSource): SignSeen {
            val kind = checkNotNull(kind(path))
            if (kind == APK) return SignSeen(path, kind, SignScheme.claimed(SignZip(source)), emptyMap())
            val outer = if (kind == CAPEX) SignZip(source) else null
            val module = outer?.let(SignModule::unpacked) ?: SignModule(source)
            val certificate = certificate(module)
            if (outer != null) signNeed(SignScheme.claimed(outer)?.sha256 == certificate.sha256) { "the packed module and the plain one in it have another signature" }
            return SignSeen(path, kind, certificate, module.packages.associateWith { SignScheme.claimed(SignZip(module.open(it))) })
        }
    }
}
