// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import org.lumen.imageplan.number
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.models.Model
import org.lumen.models.ReleaseVersion
import org.lumen.release.Refused

/**
 * The updates over the air that the projectors of users have taken. Nobody writes them down: after an update has started, and its first setup is behind it, the system says once from which version it came
 * and how, if its user has left the statistics on (apps/core/lumen-stats). The server gives everybody the sums of it, for a model and not for a projector, and this reads nothing else.
 */
class FieldUpdates(private val sums: () -> ByteArray = ::fromServer) {
    /** What is known about [model] in words, null if none of its projectors has taken such an update yet. */
    fun of(model: Model): String? {
        val said = try { readJsonObject(sums()) } catch (broken: IOException) { throw Refused("the statistics server does not say who has taken an update: $broken") } catch (_: IllegalArgumentException) { throw Refused("the statistics server gives no numbers that anybody can read") }
        // An update from a USB stick or a new installation does not go through the channel, and a system that is no release proves nothing about one.
        val rows = said.tables("pairs").filter { it.text("model") == model.knownAs && it.text("method") in OVER_THE_AIR && ReleaseVersion.read(it.text("to_version")) != null }
        val last = rows.maxByOrNull { ReleaseVersion.read(it.text("to_version"))!! } ?: return null
        // One projector counts once for each step that it has made.
        return "the statistics of ${said.text("day")}: ${rows.sumOf { it.number("units") }} updates over the air in 90 days, the newest from ${last.text("from_version")} to ${last.text("to_version")}"
    }

    private companion object {
        const val SERVER = "https://stats.lumen-os.net/lumen/v1/stats"
        val OVER_THE_AIR = setOf("ota_full", "ota_delta")

        fun fromServer(): ByteArray = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build()
            .send(HttpRequest.newBuilder(URI(SERVER)).timeout(Duration.ofMinutes(1)).build(), BodyHandlers.ofByteArray())
            .let { if (it.statusCode() == 200) it.body() else throw IOException("it says ${it.statusCode()}") }
    }
}
