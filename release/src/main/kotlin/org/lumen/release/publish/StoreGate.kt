// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import org.lumen.imageplan.line
import org.lumen.imageplan.number
import org.lumen.imageplan.readJson
import org.lumen.imageplan.tables
import org.lumen.imageplan.textOrNull
import org.lumen.imageplan.texts
import org.lumen.release.Certificate
import org.lumen.release.Refused
import org.lumen.release.sha256

/**
 * The Store side of a release. Some apps have left every image, `devices/_image/bare_apps.tsv` has them, and their users get them from Lumen Store. So an image goes out only while the
 * Store serves each of them for its model, at least in the version of the table:
 *  - in `store/v3`, the catalog of the images that still have the apps inside, if it names the model at all: as a preinstalled app. So those projectors take the copy of the Store first,
 *    which survives the image that has the app no more,
 *  - in `store/v4`, the catalog of the images without them: as an app that the Store installs.
 *
 * A catalog counts only with the signature that the Store itself asks for.
 */
class StoreGate(private val root: Path, private val store: String = "https://api.lumen-os.net/store", private val certificate: Certificate = Certificate(root.resolve("keys/public/lumen-module.x509.pem")),
                private val second: Duration = Duration.ofSeconds(1)) {
    private class App(val id: String, val name: String, val least: Long)

    private val apps: List<App> = Files.readAllLines(root.resolve(TABLE)).filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
        val cells = line.split('\t')
        App(cells[0], cells.getOrNull(1).orEmpty(), cells.getOrNull(2)?.toLongOrNull() ?: throw Refused("$TABLE: \"$line\" is no id, package and version code"))
    }

    /** What the Store lacks for [model], nothing if a release may go out. */
    fun lacks(model: String): List<String> = Catalog.entries.flatMap { catalog ->
        val said = read(catalog)
        when {
            said == null -> listOf("$catalog has no catalog with the signature of the Store")
            said["format"] != JsonPrimitive(catalog.format) -> listOf("$catalog has the format ${said["format"]?.line()}, not ${catalog.format}")
            // No projector of this model reads this one, so there is nothing to carry over.
            catalog.preinstalled && said.modules().none { module -> module.builds().any { model in it.models() } } -> emptyList()
            else -> apps.mapNotNull { app -> lack(app, catalog, said.modules(), model)?.let { "$catalog: $it" } }
        }
    }

    private fun lack(app: App, catalog: Catalog, modules: List<JsonObject>, model: String): String? {
        val entry = modules.firstOrNull { it["package"].textOrNull() == app.name }?.takeIf { it["kind"].textOrNull() == "app" && (it["preinstalled"] == JsonPrimitive(true)) == catalog.preinstalled }
            ?: return "${app.id} (${app.name}) is not ${if (catalog.preinstalled) "a preinstalled app" else "an app that the Store installs"}"
        val newest = entry.builds().filter { build -> build.models().let { "*" in it || model in it } }.maxOfOrNull { it.number("version_code") } ?: return "${app.id} has no build for $model"
        return if (newest >= app.least) null else "${app.id} for $model is $newest, and $TABLE wants ${app.least} or newer"
    }

    private fun JsonObject.modules() = tables("modules")
    private fun JsonObject.builds() = if (has("builds")) tables("builds") else emptyList()
    private fun JsonObject.models() = if (has("models")) texts("models") else emptyList()

    private fun read(catalog: Catalog): JsonObject? {
        val address = "$store/${catalog.name.lowercase()}/catalog.json"
        val bytes = fetch(address)
        val signature = fetch("$address.sig")
        return if (bytes == null || signature == null || !certificate.signed(sha256(bytes), signature)) null else readJson(bytes) as? JsonObject
    }

    /** The bytes at [address], null for a 404. Any other answer says nothing about the catalog. The server counts the questions of a client, so there is a pause before each. */
    private fun fetch(address: String): ByteArray? {
        var why = ""
        for (n in 1..4) {
            Thread.sleep(second.multipliedBy(n.toLong()).toMillis())
            why = try {
                val answer = client.send(HttpRequest.newBuilder(URI("$address?t=${System.nanoTime()}")).timeout(Duration.ofMinutes(1)).build(), BodyHandlers.ofByteArray())
                when (answer.statusCode()) { 200 -> return answer.body(); 404 -> return null; else -> "it says ${answer.statusCode()}" }
            } catch (broken: IOException) { "$broken" }
        }
        throw Refused("$address cannot be read, so nothing is known about the Store: $why")
    }

    private val client by lazy { HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(30)).build() }

    private enum class Catalog(val format: Int, val preinstalled: Boolean) {
        V3(3, true), V4(4, false);
        override fun toString() = "store/${name.lowercase()}"
    }

    private companion object { const val TABLE = "devices/_image/bare_apps.tsv" }
}
