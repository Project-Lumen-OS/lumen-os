// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.storelist

import com.google.gson.JsonObject
import java.security.Signature
import java.security.SignatureException
import java.security.cert.X509Certificate
import org.lumen.imageplan.number
import org.lumen.imageplan.pretty
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.imageplan.texts

/** One list of Lumen Store as it lies on the server, with the bytes that are signed. */
internal class StoreList(val bytes: ByteArray) {
    val said: JsonObject = readJsonObject(bytes)
    val serial: Long = said.number("serial")
    /** The entries by their ids, in their order. */
    val entries: Map<String, JsonObject> = said.tables("modules").let { all -> all.associateBy { it.text("id") }.also { require(it.size == all.size) { "an entry of a list is there twice" } } }

    companion object {
        /** The form in which every list was written since the first one, so that a new one differs only in what is new. */
        fun write(said: JsonObject): String = said.pretty(1)
        /** The name of a package on the server and on the release: the entry, its version code, and for a Lumen Core the [model]. */
        fun apk(id: String, code: Long, model: String? = null): String = "$id-$code${if (model == null) "" else "-$model"}.apk"
        fun builds(entry: JsonObject?): List<JsonObject> = entry?.tables("builds").orEmpty()
        fun JsonObject.models(): List<String> = texts("models")
        fun JsonObject.isFor(models: Set<String>): Boolean = models().any { it in models }
    }
}

/** The two lists that belong together: [v4] for the Stores of today, and [v3] for the first ones. [signatures] are those of v3 and v4, null for lists that nobody has signed yet. */
internal class StoreSet(val v3: StoreList, val v4: StoreList, val signatures: Pair<ByteArray, ByteArray>? = null) {
    val serial get() = v4.serial
    fun same(other: StoreSet) = v3.bytes.contentEquals(other.v3.bytes) && v4.bytes.contentEquals(other.v4.bytes)
}

/** The lists that are there cannot be read, or do not fit together. Whoever asks again may get an answer. */
internal class StoreUnread(message: String) : Exception(message)

/**
 * Where the signed lists are: what the server of the Store gives out now, and what the button has laid on the release `store` of lumen-os, `v3-<N>.json` and `v4-<N>.json` with their signatures, of which N is the serial of
 * v4. The server takes them from there after some minutes. Neither place is believed: a list counts only with the signature by the key of [certificate], that of the modules. [get] gives the bytes at
 * an address, null if there is nothing.
 */
internal class StoreSets(private val certificate: X509Certificate, private val server: String = SERVER, private val release: String = RELEASE, private val get: (String) -> ByteArray?) {
    /** What every projector gets now. The server swaps a signature and its list one after the other, so what does not fit is asked again. */
    fun live(): StoreSet {
        for (attempt in 1..TRIES) set("$server/v3/catalog.json", "$server/v4/catalog.json")?.let { return it }
        throw StoreUnread("the lists of the Store at $server have no right signature, or are not there")
    }
    /** The set [serial] of the release. */
    fun released(serial: Long): StoreSet = set("$release/${name(3, serial)}", "$release/${name(4, serial)}")?.takeIf { it.serial == serial } ?: throw StoreUnread("the lists $serial on the release $TAG have no right signature, or are not there")

    /**
     * The newest set of both places, from which the next one is made. The server may not have taken the last one of the release yet, and whoever began from the one of before would lose its entries.
     * [names] are those of the files on the release.
     */
    fun newest(names: Collection<String>): StoreSet {
        val live = live()
        val last = serials(names).firstOrNull() ?: return live
        if (last < live.serial) return live
        return released(last).also { if (last == live.serial && !it.same(live)) throw StoreUnread("the server and the release have other lists of the serial $last") }
    }
    /** Every set of the release, the newest first. */
    fun all(names: Collection<String>): Sequence<StoreSet> = serials(names).asSequence().map(::released)

    private fun set(vararg addresses: String): StoreSet? {
        val (v3, v4) = addresses.map { address ->
            val (bytes, said) = (get(address) ?: return null) to (get("$address.sig") ?: return null)
            if (!signed(bytes, said)) return null
            StoreList(bytes) to said
        }
        return StoreSet(v3.first, v4.first, v3.second to v4.second)
    }

    /** Whether the key of the modules has signed exactly these [bytes]. */
    fun signed(bytes: ByteArray, signature: ByteArray): Boolean = try { Signature.getInstance("SHA256withRSA").run { initVerify(certificate.publicKey); update(bytes); verify(signature) } } catch (_: SignatureException) { false }

    companion object {
        const val SERVER = "https://api.lumen-os.net/store"
        const val TAG = "store"
        const val RELEASE = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/$TAG"
        private const val TRIES = 3
        fun name(format: Int, serial: Long) = "v$format-$serial.json"
        private val whole = Regex("v4-([1-9][0-9]{0,8})\\.json\\.sig")
        /** The serials of the sets that are whole among the files with these [names], the highest first. The signature of v4 is laid down last. */
        fun serials(names: Collection<String>): List<Long> = names.mapNotNull { whole.matchEntire(it)?.groupValues?.get(1)?.toLong() }
            .filter { serial -> listOf(name(3, serial), "${name(3, serial)}.sig", name(4, serial)).all(names::contains) }.sortedDescending()
    }
}
