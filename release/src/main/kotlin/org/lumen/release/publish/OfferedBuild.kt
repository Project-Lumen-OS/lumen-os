// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.readJsonObject
import org.lumen.imageplan.tables
import org.lumen.imageplan.text
import org.lumen.models.ReleaseVersion
import org.lumen.release.Certificate
import org.lumen.release.Refused
import org.lumen.release.ReleaseFacts
import org.lumen.release.SUMS
import org.lumen.release.Wave
import org.lumen.release.need
import org.lumen.release.publicAddress
import org.lumen.release.sha256

/**
 * Brings the build that people run now into [folder]: the image of the release that the channel of the updater offers, with its signed sums. A package that holds only what is newer starts
 * from it, because an updater takes such a package on exactly this build alone.
 */
fun offeredBuild(facts: ReleaseFacts.Updates, hub: GitHub, own: Certificate, folder: Path, say: (String) -> Unit) {
    val channel = facts.channels.single { it.packages }
    val (offer, signature) = listOf(channel.file, "${channel.file}.sig").map { hub.file(facts.channelTag, it) ?: throw Refused("${facts.channelTag}/$it is not out, so there is no build to start from") }
    need(own.signed(sha256(offer), signature)) { "the live ${channel.file} is not signed with ${own.file}" }
    val said = readJsonObject(offer)
    val old = ReleaseVersion.read(said.text("version"))?.let { ReleaseFacts.of(facts.model, it, Wave(emptyList())) } as? ReleaseFacts.Updates ?: throw Refused("${channel.file} offers ${said.text("version")}, which is no release")
    need(old.version < facts.version) { "${channel.file} offers ${old.version}, which is not older than ${facts.version}" }
    need(said.tables("packages").any { it.text("url") == publicAddress(old.tag, old.fullPackage) }) { "${channel.file} does not name the package of ${old.tag}" }
    Files.createDirectories(folder)
    for (name in listOf(SUMS, "$SUMS.sig")) Files.write(folder.resolve(name), hub.file(old.tag, name) ?: throw Refused("${old.tag}/$name is not out"))
    hub.download(old.tag, old.image, folder.resolve(old.image))
    say("ok   ${old.tag} is the build that ${channel.file} offers now, and its image is here")
}
