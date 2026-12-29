// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir

/** What a package says about itself. The fault: it says one name here and another one to Android, and a key signs it for the name that was read here. */
internal class LayerManifestTest {
    @TempDir lateinit var dir: Path
    private val lab by lazy { LayerPackages(dir) }
    private fun identity(manifest: ByteArray) = LayerManifest.identity(lab.zip("app.apk", "AndroidManifest.xml" to manifest))
    private fun refused(words: String, manifest: ByteArray) = assertThat(assertThrows<LayerEditRefused> { identity(manifest) }).hasMessageThat().contains(words)

    private val code = LayerWord("versionCode", 0x0101021b, 0x10, null, 6)
    private fun name(text: String, space: String? = null, raw: String? = null) = LayerWord("package", 0, 3, text, space = space, raw = raw)
    private fun top(vararg words: LayerWord) = LayerTag("manifest", words.toList())

    @Test fun `a plain package`() {
        for (raw in listOf(null, CORE)) assertWithMessage("$raw").that(identity(manifest(top(name(CORE, raw = raw), code)))).isEqualTo(org.lumen.imageplan.PackageIdentity(CORE, 6, null))
        // An element of the same name further down is another thing.
        assertThat(identity(manifest(LayerTag("manifest", listOf(name(CORE), code), top(name(OTHER)))))?.owner).isEqualTo(CORE)
        refused("no package name", manifest(top(code)))
    }

    @Test fun `one that Android reads under another name`() {
        // Android takes the attribute without a namespace, wherever it stands.
        refused("package is there more than once", manifest(top(name(CORE, space = "urn:x"), name(OTHER), code)))
        refused("package is there more than once", manifest(top(name(OTHER), name(CORE), code)))
        refused("package has a namespace", manifest(top(name(CORE, space = "urn:x"), code)))
        // It knows this one by its name alone, and we once passed over an attribute with a number.
        refused("package is there more than once", manifest(top(LayerWord("package", 0x01010001, 3, OTHER), name(CORE), code)))
        // It takes the text as it was written before the value that was made of it.
        refused("package says two things", manifest(top(name(CORE, raw = OTHER), code)))
        // And the first element at the top.
        refused("not one element manifest at the top", manifest(top(name(OTHER), code), top(name(CORE), code)))
        refused("not one element manifest at the top", manifest(LayerTag("other", emptyList()), top(name(CORE), code)))
        refused("versionCode is there more than once", manifest(top(name(CORE), code, LayerWord("versionCode", 0x0101021b, 0x10, null, 7))))
    }

    /** The parts of a [manifest] with their types. */
    private fun parts(manifest: ByteArray): List<Pair<Int, ByteArray>> = buildList {
        val all = ByteBuffer.wrap(manifest).order(LITTLE_ENDIAN)
        var at = 8
        while (at < manifest.size) all.getInt(at + 4).let { size -> add(all.getShort(at).toInt() to manifest.copyOfRange(at, at + size)); at += size }
    }
    private fun whole(vararg parts: ByteArray): ByteArray = parts.fold(ByteArray(0), ByteArray::plus).let { ByteBuffer.allocate(8 + it.size).order(LITTLE_ENDIAN).putShort(3).putShort(8).putInt(8 + it.size).put(it).array() }

    @Test fun `parts in an order that no program writes`() {
        val (one, two) = listOf(OTHER, CORE).map { parts(manifest(top(name(it), code))) }
        val (strings, ids, start, end) = one.map { it.second }
        assertThat(identity(whole(strings, ids, start, end))?.owner).isEqualTo(OTHER)
        // Android keeps the strings that it had when the first tag began. Here an empty namespace is in front of them.
        val space = ByteBuffer.allocate(24).order(LITTLE_ENDIAN).putShort(0x0100).putShort(16).putInt(24).putInt(1).putInt(-1).putInt(0).putInt(0).array()
        refused("strings behind the first tag", whole(strings, ids, space, two[0].second, start, end))
        refused("strings behind the first tag", whole(strings, space, ids, start, end))
        // An end without a tag would lift the first element out of sight.
        refused("an end without a tag", whole(strings, ids, end, start, end, start, end))
    }

    private companion object { const val CORE = "org.lumen.projector"; const val OTHER = "com.example.other" }
}
