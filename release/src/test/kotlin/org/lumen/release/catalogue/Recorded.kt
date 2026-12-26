// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.catalogue

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Json
import org.lumen.release.Checkout
import org.lumen.release.publish.HubFile
import org.lumen.release.publish.HubRelease

/**
 * What was out on 15 November 2026: `releases.json` with every release and the sizes of its files, `files/<tag>/<name>` with the small ones, which have their real signatures, and
 * `images.json` with what the images say about themselves, by their digests. A test changes [out], [files] and [images].
 */
class Recorded(private val folder: Path = Path.of(checkNotNull(Recorded::class.java.getResource("/catalogue")).toURI())) : Published {
    private fun table(name: String) = Json.parse(Files.readAllBytes(folder.resolve(name)))
    val out: MutableList<HubRelease> = (table("releases.json") as Json.Row).of.map { it as Json.Table }.mapTo(mutableListOf()) { said ->
        HubRelease(0, said.text("tag_name"), said.flag("draft"), said.flag("prerelease"), said.row("assets").map { it as Json.Table }.map { file(it.text("name"), it.number("size")) })
    }
    val files = HashMap<String, ByteArray?>()
    val images: MutableMap<String, ImageFacts?> = (table("images.json") as Json.Table).of.mapValuesTo(HashMap()) { (_, said) ->
        (said as Json.Table).let { ImageFacts(it.flag("installer"), it.flag("reads_stock"), it.row("models").map { code -> (code as Json.Text).of }) }
    }
    /** Files of the sources of a release, by `<tag>/<path>`. */
    val sources = HashMap<String, String>()
    val said = mutableListOf<String>()

    override fun releases(): List<HubRelease> = out
    override fun file(tag: String, name: String): ByteArray? = "$tag/$name".let { key -> if (key in files) files[key] else folder.resolve("files/$key").let { if (Files.isRegularFile(it)) Files.readAllBytes(it) else null } }
    override fun source(tag: String, path: String): ByteArray? = sources["$tag/$path"]?.encodeToByteArray()
    override fun look(tag: String, image: String, size: Long, sha256: String): ImageFacts? = if (sha256 in images) images[sha256] else throw IllegalStateException("nobody has looked into $tag/$image")

    /** The release [tag] after [edit]. */
    fun change(tag: String, edit: (HubRelease) -> HubRelease) = out.replaceAll { if (it.tag == tag) edit(it) else it }
    /** What the image behind [code] says after [edit]. */
    fun say(code: String, edit: (ImageFacts) -> ImageFacts?) { for ((sha256, facts) in images.toMap()) if (facts != null && code in facts.models) images[sha256] = edit(facts) }

    fun maker() = CatalogueMaker(Checkout.root, Checkout.models, this, said::add)
    fun make(serial: Long = 1): Catalogue = maker().make(serial)

    companion object { fun file(name: String, size: Long) = HubFile(0, name, size, true, null, "") }
}

fun Catalogue.row(code: String): Row = rows.single { it.code == code }
