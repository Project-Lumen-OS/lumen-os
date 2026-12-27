// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertThrows
import org.lumen.imageplan.jsonObject
import org.lumen.models.Models
import org.lumen.models.ReleaseVersion

/** The files of this checkout that the tests ask, first of all the real models. */
object Checkout {
    val root: Path = Path.of(System.getProperty("lumen.tree"))
    val models: Models = Models.of(root)
    val wave: Wave = Wave.read(text(Wave.FILE))
    fun text(name: String): String = Files.readString(root.resolve(name))

    /** The real models, but for [edit] of the file [name]. */
    fun with(name: String, edit: (String) -> String): Models = Models.reader(root).let { read -> Models(Models.folders(root), { asked -> read(asked)?.let { if (asked == name) edit(it) else it } }) }
}

fun version(said: String): ReleaseVersion = checkNotNull(ReleaseVersion.read(said)) { said }

/** The same table with another value for [key], in its place or at the end. */
fun JsonObject.with(key: String, value: Any?): JsonObject = jsonObject(asMap() + (key to value))

/** Why [act] refuses to go on. */
fun refusal(act: () -> Unit): String = "${assertThrows(Exception::class.java, act).message}"
