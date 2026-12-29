// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import org.junit.jupiter.api.assertThrows
import org.lumen.imageplan.packsign.SignItem
import org.lumen.imageplan.packsign.SignKey
import org.lumen.imageplan.packsign.SignLab
import org.lumen.imageplan.systemlayer.LayerTag
import org.lumen.imageplan.systemlayer.LayerWord
import org.lumen.imageplan.systemlayer.manifest

/** Keys that live as long as the tests, and small files that are signed with them. Nothing of a key is in the tree. */
internal object Lab {
    private val keys = mutableMapOf<String, SignKey>()
    /** The key of this name, the same one each time. */
    fun key(name: String, bits: Int = 2048): SignKey = synchronized(keys) { keys.getOrPut("$name $bits") { SignKey(name, bits) } }

    fun mode(file: Path, mode: String) { Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(mode)) }
    fun closed(folder: Path): Path = folder.also { Files.createDirectories(it); mode(it, "rwx------") }

    /** Lays the key into [folder] as [name], and with [payload] the one for the payload of a module beside it. */
    fun lay(folder: Path, name: String, key: SignKey, payload: SignKey? = null): Key {
        closed(folder)
        fun write(end: String, bytes: ByteArray) = Files.write(folder.resolve(name + end), bytes).also { mode(it, "rw-------") }
        write(".pk8", key.pair.private.encoded)
        write(Key.CERTIFICATE, key.pem.encodeToByteArray())
        if (payload != null) { write(ModuleKey.PAYLOAD, NewKeys.pem("PRIVATE KEY", payload.pair.private.encoded).encodeToByteArray()); write(ModuleKey.PUBLIC, payload.payload) }
        return Key(folder, name)
    }

    fun write(file: Path, text: String): Path = write(file, text.encodeToByteArray())
    fun write(file: Path, bytes: ByteArray): Path = file.also { Files.createDirectories(it.parent); Files.write(it, bytes) }

    /** A package for Android [least] with a packed and a stored file and a library. With [step] 1 nothing in it begins where Android wants it. */
    fun items(name: String, least: Int = 34, step: Int = 4, code: Int? = null) = listOf(SignItem("AndroidManifest.xml", about(name, least, code), stored = false), SignItem("classes.dex", name.repeat(500).encodeToByteArray(), stored = false), SignItem("a", "x".encodeToByteArray(), step = step),
        SignItem("lib/arm64-v8a/a.so", ByteArray(400) { it.toByte() }, step = if (step == 1) 1 else 16384), SignItem("res/b", name.encodeToByteArray(), step = step))
    fun about(name: String, least: Int, code: Int? = null): ByteArray = manifest(LayerTag("manifest", listOf(LayerWord("package", 0, 3, name)) + listOfNotNull(code?.let { LayerWord("versionCode", 0x0101021b, 0x10, null, it) }), LayerTag("uses-sdk", listOf(LayerWord("minSdkVersion", 0x0101020c, 0x10, null, least)))))
    fun packed(name: String, key: SignKey? = null, least: Int = 34, step: Int = 4, code: Int? = null): ByteArray = SignLab.zip(items(name, least, step, code)).let { if (key == null) it else SignLab.sign(it, key) }

    /** That [block] is refused, for a reason that has these [words]. */
    fun refused(words: String, block: () -> Unit) { assertThat(assertThrows<IllegalArgumentException>(block)).hasMessageThat().contains(words) }
}
