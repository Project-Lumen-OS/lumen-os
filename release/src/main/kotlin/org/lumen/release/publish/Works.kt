// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.publish

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.models.Models
import org.lumen.release.Certificates
import org.lumen.release.ReleaseFacts
import org.lumen.release.Wave
import org.lumen.release.notes.Notes
import org.lumen.release.ota.FieldUpdates
import org.lumen.release.ota.FinishedPackage
import org.lumen.release.ota.ReleaseFiles
import org.lumen.release.ota.UpdateRules
import org.lumen.sign.QuestionKind

/** What stands behind the steps of the queue: the parts of this project, for the checkout [root] and the real GitHub. */
class Works(private val root: Path, private val models: Models, private val wave: Wave, private val certificates: Certificates, private val hub: GitHub, private val signatures: Signatures,
    private val files: ReleaseFiles = ReleaseFiles(root, models, wave, certificates, hub::file), private val field: FieldUpdates = FieldUpdates(),
    private val store: (String) -> List<String> = { StoreGate(root).lacks(it) }) : Work {
    override fun finished(facts: ReleaseFacts, image: Path, say: (String) -> Unit): String = files.finished(facts, image, say)

    override fun notes(facts: ReleaseFacts, to: Path, say: (String) -> Unit) {
        val notes = Notes.of(root, models, wave)
        val release = wave[facts.model.id]!!
        Files.createDirectories(to)
        Files.writeString(to.resolve("notes.md"), notes.page(release))
        Files.writeString(to.resolve("changelog.json"), notes.changelog(release))
        say("ok   ${notes.of(release).size} notes for ${facts.tag}")
    }

    override fun unsigned(facts: ReleaseFacts, image: Path, out: Path, say: (String) -> Unit) = files.unsigned(facts, image, out, say)
    override fun finish(facts: ReleaseFacts, image: Path, out: Path, notes: Path, say: (String) -> Unit) = files.finish(facts, image, out, notes, say)
    override fun delta(facts: ReleaseFacts, image: Path, out: Path, from: Path, say: (String) -> Unit) = files.delta(facts, image, out, from, { signatures.digests(facts, it) }, say)
    override fun kit(facts: ReleaseFacts, image: Path, out: Path, notes: Path, kit: Path, say: (String) -> Unit) = files.kit(facts, image, out, notes, kit, say)
    override fun digests(facts: ReleaseFacts, out: Path) = signatures.digests(facts, out)
    override fun sums(facts: ReleaseFacts, kit: Path) = signatures.sums(facts, kit)
    override fun verify(facts: ReleaseFacts, kit: Path, say: (String) -> Unit) = verified(facts, say)(kit, kit.resolve("channel"))
    override fun publication(facts: ReleaseFacts, kit: Path, say: (String) -> Unit) = Publication(facts, kit, hub, store, verified(facts, say), say)
    override fun open(facts: ReleaseFacts, say: (String) -> Unit) { if (facts is ReleaseFacts.Updates) UpdateRules(root, facts).requireOpen(facts.stable.name, field::of)?.let { seen -> say("ok   $seen") } }
    override fun stable(facts: ReleaseFacts, work: Path, say: (String) -> Unit) = stable(facts, work, true, say)
    override fun <T> patiently(step: () -> T): T = signatures.patiently(step)

    fun stable(facts: ReleaseFacts, work: Path, really: Boolean, say: (String) -> Unit) = Stable(facts, work, hub, certificates.of(facts), { open(it, say) },
        { folder, name -> signatures.sign(QuestionKind.STABLE, facts.model.id, "${facts.version}", certificates.of(facts), folder, listOf(name)) }, say).run(really)

    private fun verified(facts: ReleaseFacts, say: (String) -> Unit): (Path, Path) -> Unit = { folder, channels -> Verification(facts, folder, channels, certificates, { pack, keys -> FinishedPackage(pack, null).signer(keys) }, say).demand() }
}
