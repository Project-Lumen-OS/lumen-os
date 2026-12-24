// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.bind

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import org.lumen.imageplan.Boundary
import org.lumen.imageplan.baseproof.BaseProofReason
import org.lumen.imageplan.baseproof.BaseProofReason.*
import org.lumen.imageplan.baseproof.BaseProofResult
import org.lumen.imageplan.baseproof.BaseProofStatus
import org.lumen.imageplan.baseproof.BaseProofStatus.*
import org.lumen.imageplan.baseproof.ReviewedSystemBase
import org.lumen.imageplan.baseproof.SystemBaseProof
import org.lumen.imageplan.digest
import org.lumen.imageplan.inputreceipt.ConfirmedInput
import org.lumen.imageplan.inputreceipt.InputReceiptIssue
import org.lumen.imageplan.inputreceipt.InputReceiptPart
import org.lumen.imageplan.inputreceipt.InputReceiptPart.*
import org.lumen.imageplan.inputreceipt.InputReceiptProblem
import org.lumen.imageplan.inputreceipt.InputReceiptProblem.*
import org.lumen.imageplan.inputreceipt.InputRevision
import org.lumen.imageplan.inputreceipt.InputSubject
import org.lumen.imageplan.inputreceipt.InputUse
import org.lumen.imageplan.inputreceipt.InputUse.LOCAL_COMPARISON
import org.lumen.imageplan.inputreceipt.InputUse.PACKAGING
import org.lumen.imageplan.inputreceipt.InventoryOrigin.BUILD_STAGE
import org.lumen.imageplan.inputreceipt.InventoryOrigin.READ_FROM_IMAGE
import org.lumen.imageplan.inputreceipt.InventoryOrigin.RESTORED_STAGE
import org.lumen.imageplan.inputreceipt.InventoryRecord
import org.lumen.imageplan.inputreceipt.PresentedInput
import org.lumen.imageplan.inputreceipt.RefusedInput
import org.lumen.imageplan.inputreceipt.RestoredBase
import org.lumen.imageplan.inputreceipt.RevisionRecord
import org.lumen.imageplan.inputreceipt.SourceInput

// SHA-256 of the three contents below, written down and not computed here.
private const val ORIGINAL = "3c48f2dd254b904a3507b43834bd8019b65de7116c26e900abf3a7dcc47683c3"
private const val CHANGED = "cb8a8f51751ea3f4a9a91675ab3962ece91a7ea51b6c5701ff9e94ba537a9ec8"
private const val FOREIGN = "bced07a79bf2457b0f35ca4fdea9560eebd28d96746bca8bd904558e96e32bbd"

private fun revision(text: String) = digest(text).take(40)
private infix fun InputReceiptPart.has(problem: InputReceiptProblem) = InputReceiptIssue(this, problem)

/** One base image as a file, before anybody speaks of a tree: its bytes against the reviewed row, and then its three documents. */
internal class InputCases(private val lab: BindLab) {
    private val registry = lab.planner.registry
    private val pair = lab.layout.pair

    private val payload = ByteArray(150_007) { (it % 251).toByte() }
    private val changed = payload.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
    private fun placed(name: String = "neutral.bin"): Path = Files.write(lab.fresh().resolve(name), payload)
    private fun row(pair: Pair<String, String> = this.pair, sha: String = ORIGINAL) = ReviewedSystemBase(pair.first, pair.second, NEUTRAL_SOURCE, sha)

    /** [change] is made after the same proof has passed on the same path. */
    private fun MutableMap<String, () -> Unit>.proof(case: String, status: BaseProofStatus, reason: BaseProofReason, sha: String? = null,
        rows: List<ReviewedSystemBase> = listOf(row()), pair: Pair<String, String> = this@InputCases.pair, source: String? = NEUTRAL_SOURCE,
        change: ((Path) -> Unit)? = null, input: () -> Path? = { placed() }) = put(case) {
        val proof = SystemBaseProof(registry, rows)
        val file = input()
        fun expect(result: BaseProofResult) = proof.verify(pair.first, pair.second, source, file).let { check(it == result) { "got $it; expected $result" } }
        if (change != null) {
            expect(BaseProofResult(VERIFIED, FULL_SHA256_MATCH, ORIGINAL))
            change(checkNotNull(file))
        }
        expect(BaseProofResult(status, reason, sha))
    }

    /** A base is accepted only by a reviewed pair, source and complete SHA-256. */
    private val proofs = buildMap<String, () -> Unit> {
        proof("exact-multi-buffer", VERIFIED, FULL_SHA256_MATCH, ORIGINAL)
        proof("changed-tail-same-path-size-time", DIGEST_MISMATCH, FULL_SHA256_MISMATCH, CHANGED, change = { file ->
            val mtime = Files.getLastModifiedTime(file)
            Files.write(file, changed)
            Files.setLastModifiedTime(file, mtime)
            check(Files.size(file) == payload.size.toLong() && Files.getLastModifiedTime(file) == mtime)
        })
        proof("foreign-bytes-same-path", DIGEST_MISMATCH, FULL_SHA256_MISMATCH, FOREIGN, change = { Files.writeString(it, "foreign-base-control\n") })
        proof("missing-file", FILE_MISSING, PATH_NOT_FOUND, change = { Files.delete(it) })
        proof("missing-input", FILE_MISSING, NO_INPUT) { null }
        proof("name-is-not-proof", VERIFIED, FULL_SHA256_MATCH, ORIGINAL) { placed("other-name.bin") }
        proof("no-source-id", UNCONFIRMED_ORIGIN, SOURCE_ID_NOT_DECLARED, source = null)
        proof("source-id-is-literal", UNCONFIRMED_ORIGIN, NO_REVIEWED_BINDING, source = NEUTRAL_SOURCE.uppercase())
        proof("declaration-only", UNCONFIRMED_ORIGIN, NO_REVIEWED_BINDING, rows = emptyList())
        val (model, stock) = pair
        proof("foreign-stock-binding-same-bytes", UNCONFIRMED_ORIGIN, NO_REVIEWED_BINDING, pair = lab.layouts.first { it.pair.first == model && it.pair != pair }.pair)
        val (one, two) = lab.layouts.groupBy { it.pair.second }.values.first { it.size > 1 }.map { it.pair }
        proof("foreign-model-binding-same-stock-and-bytes", UNCONFIRMED_ORIGIN, NO_REVIEWED_BINDING, rows = listOf(row(one)), pair = two)
        proof("stock-literal-required", UNCONFIRMED_ORIGIN, UNKNOWN_SELECTION, pair = model to stock.removePrefix("v"))
        proof("model-literal-required", UNCONFIRMED_ORIGIN, UNKNOWN_SELECTION, pair = model.uppercase() to stock)
        for ((case, sha) in listOf("matching-prefix" to ORIGINAL.take(12), "git-sha" to "a".repeat(40), "nonhex-64" to "z".repeat(64),
            "digest-with-space" to " $ORIGINAL")) proof(case, UNCONFIRMED_ORIGIN, INVALID_REVIEWED_SHA256, rows = listOf(row(sha = sha)))
        proof("ambiguous-origin", UNCONFIRMED_ORIGIN, AMBIGUOUS_BINDING, rows = listOf(row(), row(sha = FOREIGN)))
        proof("directory-is-not-an-image", FILE_UNUSABLE, NOT_REGULAR_FILE) { placed().parent }
        proof("last-component-symlink", FILE_UNUSABLE, NOT_REGULAR_FILE) { placed().let { Files.createSymbolicLink(it.resolveSibling("file-link"), it.fileName) } }
        proof("parent-symlink", FILE_UNUSABLE, NON_CANONICAL_PATH) {
            placed().let { Files.createSymbolicLink(lab.fresh().resolve("parent-link"), it.parent).resolve(it.fileName) }
        }
        proof("hold-is-not-eligible-even-with-bytes", UNCONFIRMED_ORIGIN, IMAGE_HELD, rows = listOf(row(lab.held)), pair = lab.held)
        val live = lab.layouts.first { it.declaration.boundary == Boundary.LIVE_ONLY }.pair
        proof("live-only-checks-bytes-not-authorization", VERIFIED, FULL_SHA256_MATCH, ORIGINAL, rows = listOf(row(live)), pair = live)
    }

    /** One neutral build: its sources, its image and the documents issued for exactly that image. The pair may be one that has no layout. */
    private inner class Build(tag: String, val inputs: List<SourceInput>, sourceId: String = NEUTRAL_SOURCE,
        pair: Pair<String, String> = this@InputCases.pair, text: String = "neutral image $tag") {
        val image: Path = Files.writeString(lab.fresh().resolve("image-$tag"), text, CREATE_NEW)
        val subject = InputSubject(pair.first, pair.second, sourceId, digest(text))
        val revisionId = checkNotNull(InputRevision.id(inputs))
        val inventory = digest("inventory of $tag")
        val books = books(subject, inputs, inventory)
        val presented = PresentedInput(image, inputs, inventory)
    }

    private fun sources(host: String = "one", core: String = "core") = listOf(
        SourceInput("system/core", revision(core), Path.of("/hosts/$host/tree/system/core")),
        SourceInput("vendor/neutral", revision("vendor"), Path.of("/hosts/$host/tree/vendor/neutral")),
        SourceInput("patches/0001.patch", digest("patch"), Path.of("/hosts/$host/patches/0001.patch")))

    /** One source ID, two actual revisions, two images. */
    private fun two() = Build("a", sources()) to Build("b", sources(core = "core, later"))

    private fun verify(books: Books, subject: InputSubject, presented: PresentedInput, use: InputUse = PACKAGING) =
        books.receipt(registry).verify(subject, use, presented)

    private fun accept(books: Books, build: Build, presented: PresentedInput = build.presented, use: InputUse = PACKAGING): ConfirmedInput {
        val result = verify(books, build.subject, presented, use)
        check(result is ConfirmedInput && result.subject == build.subject && result.revisionId == build.revisionId &&
            result.inventorySha256 == build.inventory && result.use == use) { "expected a confirmed input, got $result" }
        return result
    }

    private fun refuse(books: Books, subject: InputSubject, presented: PresentedInput, vararg issues: InputReceiptIssue, use: InputUse = PACKAGING) {
        val result = verify(books, subject, presented, use)
        check(result == RefusedInput(issues.toSet())) { "expected ${issues.toList()}, got $result" }
        lab.refused++
    }

    private fun refuseImage(books: Books, subject: InputSubject, presented: PresentedInput, reason: BaseProofReason, actual: String? = null) {
        val result = verify(books, subject, presented)
        check(result is RefusedInput && result.issues == setOf(IMAGE has BASE_PROOF) &&
            result.proof?.reason == reason && result.proof.actualSha256 == actual) { "expected $reason $actual, got $result" }
        lab.refused++
    }

    /** One image is tied to its exact revision, inventory and permission. */
    private val documents = linkedMapOf<String, () -> Unit>(
        // What SystemBaseProof answers on its own. Correct for bytes, and the reason for a second check.
        "proof-alone" to {
            val (a, b) = two()
            fun row(s: InputSubject, sha: String = s.imageSha256) = ReviewedSystemBase(s.model, s.stock, s.sourceId, sha)
            fun reason(rows: List<ReviewedSystemBase>, s: InputSubject, file: Path) =
                SystemBaseProof(registry, rows).verify(s.model, s.stock, s.sourceId, file).reason
            // Two images of one ID cannot both be reviewed: even the right file is refused.
            for (build in listOf(a, b)) check(reason(listOf(row(a.subject), row(b.subject)), build.subject, build.image) == AMBIGUOUS_BINDING)
            // For two pairs of one ID, rows swapped together with the files are accepted.
            val c = Build("c", sources(), pair = lab.layouts.first { it.pair.first != pair.first }.pair)
            val swapped = listOf(row(a.subject, c.subject.imageSha256), row(c.subject, a.subject.imageSha256))
            check(reason(swapped, a.subject, a.image) == FULL_SHA256_MISMATCH)
            check(reason(swapped, a.subject, c.image) == FULL_SHA256_MATCH)
            check(reason(swapped, c.subject, a.image) == FULL_SHA256_MATCH)
            // One image is accepted under any two IDs. Nothing says which revision it was built from.
            val renamed = a.subject.copy(sourceId = "another-id")
            for (s in listOf(a.subject, renamed)) check(reason(listOf(row(a.subject), row(renamed)), s, a.image) == FULL_SHA256_MATCH)
        },
        "input-exact" to {
            val (a, b) = two()
            check(a.subject.sourceId == b.subject.sourceId && a.subject.imageSha256 != b.subject.imageSha256)
            val books = a.books + b.books
            check(accept(books, a) != accept(books, b))
            check(accept(books, a).decision == "neutral-decision")
        },
        "swapped-images" to {
            val (a, b) = two()
            val books = a.books + b.books
            refuseImage(books, a.subject, a.presented.copy(candidate = b.image), FULL_SHA256_MISMATCH, b.subject.imageSha256)
            refuseImage(books, b.subject, b.presented.copy(candidate = a.image), FULL_SHA256_MISMATCH, a.subject.imageSha256)
            // Asking for one image with everything that belongs to the other.
            refuse(books, a.subject, b.presented, REVISION has DIFFERENT_REVISION, INVENTORY has DIFFERENT_INVENTORY)
        },
        "swapped-records" to {
            val (a, b) = two()
            val books = a.books + b.books
            fun other(s: InputSubject) = if (s == a.subject) b.subject else a.subject
            val revisions = books.revisions.map { it.copy(subject = other(it.subject)) }
            val inventories = books.inventories.map { it.copy(subject = other(it.subject)) }
            val uses = books.uses.map { it.copy(subject = other(it.subject)) }
            for (build in listOf(a, b)) {
                refuse(books.copy(revisions = revisions), build.subject, build.presented,
                    REVISION has DIFFERENT_REVISION, INVENTORY has DIFFERENT_REVISION, USE has DIFFERENT_REVISION)
                refuse(books.copy(inventories = inventories), build.subject, build.presented,
                    INVENTORY has DIFFERENT_REVISION, INVENTORY has DIFFERENT_INVENTORY, USE has DIFFERENT_INVENTORY)
                refuse(books.copy(uses = uses), build.subject, build.presented, USE has DIFFERENT_REVISION, USE has DIFFERENT_INVENTORY)
                // All three moved: only what the run holds still tells the images apart.
                refuse(Books(revisions, inventories, uses), build.subject, build.presented,
                    REVISION has DIFFERENT_REVISION, INVENTORY has DIFFERENT_INVENTORY)
            }
        },
        // The boundary of the check, not a desired feature: the register itself has to be trusted.
        "consistent-relabel-is-accepted" to {
            val (a, b) = two()
            fun moved(from: Build, to: InputSubject) = Books(from.books.revisions.map { it.copy(subject = to) },
                from.books.inventories.map { it.copy(subject = to) }, from.books.uses.map { it.copy(subject = to) })
            val result = verify(moved(a, b.subject) + moved(b, a.subject), a.subject, b.presented.copy(candidate = a.image))
            check(result is ConfirmedInput && result.revisionId == b.revisionId) { "$result" }
        },
        "one-revision-two-images" to {
            // The same sources, not reproducible to the byte. Permission for one image is not for the other.
            val a = Build("a", sources())
            val again = Build("again", sources())
            check(a.revisionId == again.revisionId && a.subject != again.subject)
            accept(a.books + again.books, a)
            accept(a.books + again.books, again)
            refuse(a.books, again.subject, again.presented, REVISION has NOT_RECORDED, INVENTORY has NOT_RECORDED, USE has NOT_RECORDED)
            refuse((a.books + again.books).copy(uses = a.books.uses), again.subject, again.presented, USE has NOT_RECORDED)
            // Moved between the two, the inventory and the permission still name the other image.
            val moved = (a.books + again.books).run {
                fun other(s: InputSubject) = if (s == a.subject) again.subject else a.subject
                copy(inventories = inventories.map { it.copy(subject = other(it.subject)) }) to copy(uses = uses.map { it.copy(subject = other(it.subject)) })
            }
            for (build in listOf(a, again)) {
                refuse(moved.first, build.subject, build.presented, INVENTORY has DIFFERENT_INVENTORY, USE has DIFFERENT_INVENTORY)
                refuse(moved.second, build.subject, build.presented, USE has DIFFERENT_INVENTORY)
            }
        },
        "one-image-two-sources" to {
            val a = Build("a", sources(), "id-1", text = "same bytes")
            val b = Build("b", sources(core = "comment only"), "id-2", text = "same bytes")
            check(a.subject.imageSha256 == b.subject.imageSha256 && a.revisionId != b.revisionId)
            val books = a.books + b.books
            check(accept(books, a).revisionId != accept(books, b).revisionId)
            // The bytes are right in both refusals. The claimed revision is not.
            refuse(books, a.subject, a.presented.copy(inputs = b.inputs), REVISION has DIFFERENT_REVISION)
            refuse(a.books, b.subject, b.presented, REVISION has NOT_RECORDED, INVENTORY has NOT_RECORDED, USE has NOT_RECORDED)
        },
        "missing-evidence" to {
            val a = Build("a", sources())
            val none = Books(emptyList(), emptyList(), emptyList())
            // No file there: had the image been opened first, the answer would be BASE_PROOF.
            val unread = a.presented.copy(candidate = a.image.resolveSibling("absent"))
            refuse(none, a.subject, unread, REVISION has NOT_RECORDED, INVENTORY has NOT_RECORDED, USE has NOT_RECORDED)
            refuse(a.books.copy(revisions = emptyList()), a.subject, unread, REVISION has NOT_RECORDED)
            refuse(a.books.copy(inventories = emptyList()), a.subject, unread, INVENTORY has NOT_RECORDED)
            refuse(a.books.copy(uses = emptyList()), a.subject, unread, USE has NOT_RECORDED)
            refuse(a.books, a.subject, unread.copy(inputs = null), REVISION has NOT_PRESENTED)
            refuse(a.books, a.subject, unread.copy(inventorySha256 = null), INVENTORY has NOT_PRESENTED)
            refuse(a.books, a.subject.copy(sourceId = "another-id"), unread,
                REVISION has NOT_RECORDED, INVENTORY has NOT_RECORDED, USE has NOT_RECORDED)
            refuseImage(a.books, a.subject, unread, PATH_NOT_FOUND)
            refuseImage(a.books, a.subject, a.presented.copy(candidate = null), NO_INPUT)
        },
        "duplicate-records" to {
            val a = Build("a", sources())
            refuse(a.books.run { copy(revisions = revisions + revisions) }, a.subject, a.presented, REVISION has AMBIGUOUS)
            refuse(a.books.run { copy(inventories = inventories + inventories) }, a.subject, a.presented, INVENTORY has AMBIGUOUS)
            refuse(a.books.run { copy(uses = uses + uses) }, a.subject, a.presented, USE has AMBIGUOUS)
        },
        "paths-of-equal-inputs" to {
            val a = Build("a", sources())
            val first = accept(a.books, a)
            // Another host: other directories, another order, another file name for the same image.
            val copy = Files.copy(a.image, lab.fresh().resolve("renamed.bin"))
            check(first == accept(a.books, a, a.presented.copy(candidate = copy, inputs = sources(host = "two").reversed())))
            check(first == accept(a.books, a, a.presented.copy(inputs = a.inputs.map { it.copy(location = null) })))
            fun changed(inputs: List<SourceInput>, problem: InputReceiptProblem = DIFFERENT_REVISION) =
                refuse(a.books, a.subject, a.presented.copy(inputs = inputs), REVISION has problem)
            // The same directories with other content, and the same content in another place of the tree.
            changed(sources(core = "core, edited in place"))
            changed(a.inputs.map { if (it.name == "system/core") it.copy(name = "system/core2") else it })
            changed(a.inputs.drop(1))
            changed(a.inputs + SourceInput("extra", revision("extra")))
            // Two revisions exchanged between two names.
            changed(a.inputs.mapIndexed { i, input -> if (i < 2) input.copy(revision = a.inputs[1 - i].revision) else input })
            // A host path is not a name.
            changed(a.inputs.map { it.copy(name = it.location.toString()) }, MALFORMED)
        },
        "exact-revision-only" to {
            val a = Build("a", sources())
            val core = a.inputs.first()
            val bad = listOf("main", "HEAD", "refs/heads/main", core.revision.take(12), core.revision.uppercase(),
                core.revision + "-dirty", "0".repeat(40), "").map { listOf(core.copy(revision = it)) + a.inputs.drop(1) } +
                listOf("", "../core", "system//core", "./core", "a\tb", "a\nb").map { listOf(core.copy(name = it)) + a.inputs.drop(1) } +
                listOf(emptyList(), a.inputs + core)
            for (inputs in bad) {
                refuse(a.books, a.subject, a.presented.copy(inputs = inputs), REVISION has MALFORMED)
                refuse(a.books.copy(revisions = listOf(RevisionRecord(a.subject, inputs))), a.subject, a.presented, REVISION has MALFORMED)
            }
            // The ID is the SHA-256 of a plain table, so it can be checked without this code.
            val table = "patches/0001.patch\t${digest("patch")}\nsystem/core\t${revision("core")}\nvendor/neutral\t${revision("vendor")}\n"
            check(a.revisionId == digest(table))
        },
        "inventory-of-the-image" to {
            val a = Build("a", sources())
            fun with(change: InventoryRecord.() -> InventoryRecord) = a.books.run { copy(inventories = inventories.map(change)) }
            refuse(with { copy(origin = READ_FROM_IMAGE) }, a.subject, a.presented, INVENTORY has NOT_INDEPENDENT)
            refuse(with { copy(sha256 = sha256.take(12)) }, a.subject, a.presented.copy(inventorySha256 = a.inventory.take(12)),
                INVENTORY has MALFORMED, USE has DIFFERENT_INVENTORY)
            refuse(a.books, a.subject, a.presented.copy(inventorySha256 = digest("another tree")), INVENTORY has DIFFERENT_INVENTORY)
        },
        // The record of the build is lost, and a decision accepts what was restored in its place, for one image and one source.
        "restored-stage" to {
            val a = Build("a", sources())
            val row = RestoredBase(a.subject.imageSha256, a.subject.sourceId, "neutral-restore")
            fun with(change: InventoryRecord.() -> InventoryRecord) = a.books.run { copy(inventories = inventories.map(change)) }
            val books = with { copy(origin = RESTORED_STAGE, decision = "neutral-restore") }
            fun answer(books: Books, vararg rows: RestoredBase) = books.receipt(registry, *rows).verify(a.subject, PACKAGING, a.presented)
            val sound = answer(books, row, row.copy(imageSha256 = digest("another image")))
            check(sound is ConfirmedInput && sound.origin == RESTORED_STAGE) { "$sound" }
            check(accept(a.books, a).origin == BUILD_STAGE)
            fun no(books: Books, vararg rows: RestoredBase, problem: InputReceiptIssue = INVENTORY has NOT_ACCEPTED) = answer(books, *rows).let { check(it == RefusedInput(setOf(problem))) { "$it" }; lab.refused++ }
            no(books)
            no(books, row, row)
            for (other in listOf(row.copy(imageSha256 = digest("another image")), row.copy(sourceId = "another-id"), row.copy(decision = "another-decision"))) no(books, other)
            for (decision in listOf(null, "", " ", "another-decision")) no(with { copy(origin = RESTORED_STAGE, decision = decision) }, row)
            no(with { copy(origin = RESTORED_STAGE, decision = " ") }, row.copy(decision = " "))
            // The same image never has a build stage beside it, no build stage brings a decision, and a reading of the image stays one.
            no(a.books, row)
            no(with { copy(decision = "neutral-restore") })
            for (decision in listOf(null, "neutral-restore")) no(with { copy(origin = READ_FROM_IMAGE, decision = decision) }, row, problem = INVENTORY has NOT_INDEPENDENT)
        },
        "permission" to {
            val a = Build("a", sources())
            val packaging = a.books.uses.single()
            val comparison = a.books.copy(uses = listOf(packaging.copy(use = LOCAL_COMPARISON)))
            accept(comparison, a, use = LOCAL_COMPARISON)
            refuse(comparison, a.subject, a.presented, USE has OTHER_USE)
            refuse(a.books, a.subject, a.presented, USE has OTHER_USE, use = LOCAL_COMPARISON)
            val both = a.books.copy(uses = comparison.uses + packaging)
            for (use in InputUse.entries) accept(both, a, use = use)
            refuse(a.books.copy(uses = listOf(packaging.copy(decision = " "))), a.subject, a.presented, USE has MALFORMED)
            // Issued for an earlier inventory or revision of the same image name.
            refuse(a.books.copy(uses = listOf(packaging.copy(inventorySha256 = digest("earlier")))), a.subject, a.presented, USE has DIFFERENT_INVENTORY)
            refuse(a.books.copy(uses = listOf(packaging.copy(revisionId = digest("earlier")))), a.subject, a.presented, USE has DIFFERENT_REVISION)
        },
        "held-model" to {
            // Complete documents do not lift a hold or invent a stock.
            val a = Build("a", sources(), pair = lab.held)
            refuseImage(a.books, a.subject, a.presented, IMAGE_HELD)
            val b = Build("b", sources(), pair = pair.first to "v0.0.1")
            refuseImage(b.books, b.subject, b.presented, UNKNOWN_SELECTION)
        },
        "frozen-records" to {
            val a = Build("a", sources())
            val inputs = a.inputs.toMutableList()
            val uses = a.books.uses.toMutableList()
            val receipt = a.books.copy(revisions = listOf(RevisionRecord(a.subject, inputs)), uses = uses).receipt(registry)
            inputs.clear()
            uses.clear()
            check(receipt.verify(a.subject, PACKAGING, a.presented) is ConfirmedInput)
        },
    )

    val all = together(proofs, documents)
}
