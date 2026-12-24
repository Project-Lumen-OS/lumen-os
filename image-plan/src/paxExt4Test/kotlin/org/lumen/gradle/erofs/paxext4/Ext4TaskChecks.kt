// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.paxext4

import org.gradle.api.Task
import org.gradle.api.internal.tasks.TaskExecutionOutcome
import org.gradle.api.internal.tasks.TaskStateInternal
import org.gradle.api.tasks.TaskProvider
import org.gradle.testfixtures.ProjectBuilder
import org.lumen.gradle.erofs.ErofsProfile
import org.lumen.gradle.erofs.PackagingTarget
import org.lumen.gradle.erofs.localimage.ImagePair
import org.lumen.gradle.erofs.localimage.LocalImage
import org.lumen.gradle.erofs.localimage.report
import org.lumen.gradle.erofs.localimage.summary
import org.lumen.gradle.erofs.PreparedErofsIdentity
import org.lumen.gradle.erofs.Scratch
import org.lumen.gradle.erofs.packwire.registerPackWire
import org.lumen.gradle.erofs.paxreceipt.registerPaxReceipt
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.packchain.PackChainSample
import org.lumen.imageplan.packchain.PackChainTables
import org.lumen.imageplan.packchain.PackExt4
import org.lumen.imageplan.packchain.PackExt4Facts
import org.lumen.imageplan.packchain.archive
import org.lumen.imageplan.packinputs.requireModel
import org.lumen.imageplan.packread.PackReadCompare
import org.lumen.imageplan.packwire.PackContainer
import org.lumen.imageplan.systemlayer.LayerGround
import org.lumen.imageplan.systemlayer.LayerModel
import org.lumen.tracks.imageanswers.AnswerRow as Row
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** The real gates and the real task in one project. The producers before them are placeholders, whose files are made by the real code. */
internal class Ext4TaskChecks(private val lab: Ext4Lab, private val tables: PackChainTables) {
    private class Wired(val pack: PaxExt4Pack, val tar: Path, val result: Path)

    private fun finish(vararg tasks: TaskProvider<out Task>) = tasks.forEach { (it.get().state as TaskStateInternal).setOutcome(TaskExecutionOutcome.EXECUTED) }

    private fun wired(profile: ErofsProfile = ErofsProfile.PAX_EXT4_V1, revision: String = "unsigned", version: String = E2FS_VERSION, maker: String = MKE2FS.sha, lost: Boolean = true, confirmed: Boolean = true): Wired {
        val sample = PackChainSample(tables, "eye000", "v1.0.1", true, capabilities = mapOf("bin/neutral-ping" to 0xc0uL, "bin/neutral-run" to 0xc0uL),
            moreDirectories = if (lost) setOf(LOST) else emptySet())
        val root = lab.fresh()
        val plan = root.resolve("plan.txt").also(sample::plan)
        sample.deliver(root)
        archive(root)
        val (documents, archives, report) = listOf("documents", "archive", "report.tsv").map(root::resolve)
        val project = ProjectBuilder.builder().withProjectDir(lab.fresh().toFile()).withGradleUserHomeDir(lab.fresh().toFile()).build()
        fun producer(name: String, output: Path, inputs: List<Path> = emptyList()) = project.tasks.register(name) {
            it.inputs.files(inputs)
            it.outputs.file(output)
        }
        fun document(name: String) = documents.resolve(name).toFile()
        val planned = producer("plan", plan)
        val metadata = producer("metadata", documents)
        val archived = producer("archive", archives, listOf("inventory.tsv", "declarations.tsv", "fs_config", "file_contexts").map(documents::resolve))
        val audit = producer("audit", report)
        finish(planned, metadata, archived)
        val identity = PreparedErofsIdentity(PackagingTarget("local", sample.pair, revision), EPOCH, UUID, "neutral-${sample.pair}", version, version)
        val wire = project.registerPackWire(identity, planned) {
            it.preparedTree.set(root.resolve("tree").toFile())
            it.fsConfig.set(document("fs_config"))
            it.fileContexts.set(document("file_contexts"))
            it.layoutRecord.set(document("layout.txt"))
            it.profile.set(profile)
            it.mkfsSha256.set(maker)
            it.fsckSha256.set(E2FSCK.sha)
        }
        val receipt = project.registerPaxReceipt(sample.pair, planned, metadata, archived, wire.prepare) {
            it.archiveDirectory.set(archives.toFile())
            it.inventory.set(document("inventory.tsv"))
            it.declarations.set(document("declarations.tsv"))
            it.fsConfig.set(document("fs_config"))
            it.fileContexts.set(document("file_contexts"))
            it.layoutRecord.set(document("layout.txt"))
            it.packwireRecord.set(wire.prepare.flatMap { task -> task.record })
            it.epochSeconds.set(EPOCH)
        }
        val pack = project.tasks.register("pack", PaxExt4Pack::class.java) {
            it.bindPaxExt4(wire, receipt, audit)
            it.hashSeed.set(SEED)
            it.reserve.set(1L shl 20)
            it.reader.from(lab.classes.split(':'))
            it.destination.set(root.resolve("ext4").toFile())
        }.get()
        Files.createDirectories(wire.prepare.get().record.get().asFile.toPath().parent)
        wire.prepare.get().prepare()
        finish(wire.prepare)
        wire.requireMetadata.get().requireMetadata()
        receipt.get().verify()
        val exact = sample.check(sample.audit(root), archives)
        Files.write(report, listOf(exact.summary()) + exact.rows())
        exact.requireExact()
        finish(wire.requireMetadata, audit)
        if (confirmed) finish(receipt)
        return Wired(pack, archives.resolve("image.tar"), root.resolve("ext4"))
    }

    /** All actions of the task in their order, as Gradle runs them. */
    private fun pack(w: Wired): PaxExt4Published {
        for (action in w.pack.actions.toList()) action.execute(w.pack)
        w.pack.state.setOutcome(TaskExecutionOutcome.EXECUTED)
        return w.pack.published()
    }

    /** A refusal has to take an earlier result with it, leave no stage and publish nothing. */
    private fun fails(reason: String, w: Wired) {
        if (Files.notExists(w.result)) Files.createDirectory(w.result)
        Files.writeString(w.result.resolve("image.ext4"), "NEUTRAL MARKER OF AN EARLIER RESULT, NOT AN IMAGE\n")
        lab.refusedAs({ it == reason || it.endsWith(reason) && it.startsWith(":paxReceipt") }, reason) { pack(w) }
        val stages = w.pack.temporaryDir.toPath().resolve("stages")
        check(Files.notExists(w.result, NOFOLLOW_LINKS) && runCatching { w.pack.published() }.isFailure) { "a result is there after '$reason'" }
        check(Files.notExists(stages) || Files.list(stages).use { it.count() } == 0L) { "left behind after '$reason'" }
    }

    fun all() {
        val w = wired()
        val made = pack(w)
        val report = Files.readString(w.result.resolve("report.txt"))
        check(made.image.toPath() == w.result.resolve("image.ext4") && digest(Files.readAllBytes(made.image.toPath())) == made.sha256 && made.capabilities == 2)
        check("imageSha256=${made.sha256}\n" in report && report.startsWith("schema=pax-ext4-pack-v1\npurpose=local-unsigned-image-not-an-approval\npairId=eye000-v1.0.1\n"))
        check(pack(w).sha256 == made.sha256) { "packed again, another image" }

        val sound = Files.readAllBytes(w.tar)
        Files.write(w.tar, sound.copyOf(sound.size - 512))
        fails("Archive does not end after the current inventory", w)
        Files.write(w.tar, sound)
        w.pack.programs = Ext4Programs(mke2fs = lab.standIn(MKE2FS, "exit 3"))
        fails("mke2fs exited 3", w)
        w.pack.programs = Ext4Programs()
        check(pack(w).sha256 == made.sha256)
        // The budget of a model decides before the image is written, and the summary asks for the one that was allowed.
        val blocks = Files.size(made.image.toPath()) / 4096
        w.pack.budget.set(made.size - 1)
        lab.refusedAs({ Regex("Image of [0-9]+ blocks, at most ${blocks - 1}").matches(it) }, "budget") { pack(w) }
        w.pack.budget.set(0)
        lab.refused("No budget of 0 bytes for an image") { pack(w) }
        w.pack.budget.set(1L shl 30)
        check(pack(w).run { sha256 == made.sha256 && budget == 1L shl 30 } && "imageBudget=${1L shl 30}\n" in Files.readString(w.result.resolve("report.txt")))
        w.pack.budget.set(null as Long?)
        check(pack(w).run { sha256 == made.sha256 && budget == Ext4Writer.MOST_IMAGE } && made.budget == Ext4Writer.MOST_IMAGE)
        Files.writeString(w.result.resolve("note.txt"), "neutral\n")
        lab.refused("Not a result of :pack: ext4/[note.txt]") { pack(w) }

        fails("The target of an ext4 image has to be local and unsigned", wired(revision = "signed"))
        fails("Declared tools are not the ones of the profile", wired(version = "1.47.1"))
        fails("Declared tools are not the ones of the profile", wired(maker = "0".repeat(64)))
        // Without its receipt the task is stopped before its own action, and the earlier image has to go all the same.
        fails(" did not complete in this build: not executed", wired(confirmed = false))
        fails(":pack does not implement PAX_LZ4HC_NOINLINE_V1", wired(ErofsProfile.PAX_LZ4HC_NOINLINE_V1))
        fails("mke2fs always makes lost+found, and the documents do not name it", wired(lost = false))
    }
}

/** The way of a model with ext4 from its audited tree to the answer about its image, and the answers themselves. */
internal class Ext4ChainChecks(private val lab: Ext4Lab, private val tables: PackChainTables) {
    private fun sample(model: String, stock: String, container: PackContainer, change: (String, Node) -> Node = { _, node -> node }) =
        PackChainSample(tables, model, stock, true, change = change, capabilities = mapOf("bin/neutral-ping" to 0xc0uL), moreDirectories = setOf(LOST), container = container)

    fun containers() {
        // Neither container is taken for the other one, whichever is asked for.
        lab.refused("not an ext4 layout") { sample("eye000", "v1.0.1", PackContainer.EXT4).deliver(lab.fresh()) }
        lab.refused("not an EROFS layout") { sample("ext4000", "v1.0.2", PackContainer.EROFS).deliver(lab.fresh()) }
        for (stock in listOf("v1.0.1", "v1.0.2")) chain(stock)
    }

    private fun chain(stock: String) {
        val sound = sample("ext4000", stock, PackContainer.EXT4)
        val root = lab.fresh()
        val receipt = sound.deliver(root)
        val tar = Files.readAllBytes(archive(root).resolve("image.tar"))
        val items = ext4Items(root.resolve("documents/inventory.tsv"), root.resolve("documents/declarations.tsv"))
        val stage = Scratch(lab.fresh())
        val made = Ext4Writer(lab.order, Ext4Programs(), lab.classes).write(stage, Files.write(stage.dir.resolve("in.tar"), tar), digest(tar), items)
        var facts: PackExt4Facts? = null
        val report = PackExt4.check(sound.layout, receipt, sound.evidence, made.sha256, made.image.toRealPath()) { facts = it }
        report.requireExact()
        check(facts!!.run { uuid == UUID && files == made.files && capabilities == 1 } && report.nodes == items.size)
        // The image is also held to the facts of its model, whatever the caller asked for.
        fun model(uuid: String? = UUID, vararg words: Pair<String, String> = arrayOf("hash_seed" to SEED, "reserve" to "1048576")) =
            LayerModel("ext4000", "neutral", LayerGround("neutral", "0".repeat(64), "0".repeat(64), "neutral"), setOf("pub"), mapOf(*words), mark = null, uuid = uuid, tag = null, epoch = null, budget = null, contexts = true)
        facts.requireModel(model())
        fun other(reason: String, model: LayerModel) = lab.refused("BLOCKED: pack inputs: IMAGE_MODEL $reason for ext4000") { facts.requireModel(model) }
        other("the image has uuid $UUID, and models.tsv $SEED", model(uuid = SEED))
        other("the image has uuid $UUID, and models.tsv none", model(uuid = null))
        other("the image has hash_seed $SEED, and models.tsv $UUID", model(words = arrayOf("hash_seed" to UUID, "reserve" to "1048576")))
        other("the image has hash_seed $SEED, and models.tsv none", model(words = arrayOf("reserve" to "1048576")))
        other("models.tsv has no reserve", model(words = arrayOf("hash_seed" to SEED)))
        lab.refusedAs({ it.startsWith("BLOCKED: pack inputs: IMAGE_MODEL the image has ") && it.endsWith(" free blocks, and models.tsv wants 67108864 bytes for ext4000") }, "free blocks") { facts.requireModel(model(words = arrayOf("hash_seed" to SEED, "reserve" to "67108864"))) }
        // Another digest than the packer reported, and an image of another tree of the same pair.
        check(PackExt4.check(sound.layout, receipt, sound.evidence, "0".repeat(64), made.image.toRealPath()).verdict == PackReadCompare.Verdict.REJECTED)
        val other = sample("ext4000", stock, PackContainer.EXT4) { path, node -> if (path == "etc/neutral.conf") node.copy(attributes = node.attributes.copy(mode = "0600")) else node }
        val difference = PackExt4.check(other.layout, other.deliver(lab.fresh()), other.evidence, made.sha256, made.image.toRealPath())
        check(difference.gaps.isEmpty() && difference.differences.map { it.field } == listOf(PackReadCompare.Field.MODE)) { "${difference.gaps} ${difference.differences}" }
        println("  ${report.summary()}")
    }

    fun answers() {
        val pair = ImagePair("ext4000", "v1.0.2")
        val base = "a".repeat(64)
        fun image(reserve: Long = Ext4Order.SYSTEM_RESERVE) = LocalImage.of(listOf("layer-models\t2", "model\tkey\tvalue", "ext4000\tepoch\t$EPOCH", "ext4000\tuuid\t$UUID", "ext4000\tword.hash_seed\t$SEED", "ext4000\tword.reserve\t$reserve").joinToString("\n", postfix = "\n"),
            pair, "ext4", "0.0.0", "202612170949", base)
        val order = image()
        check(order.identity.mkfsVersion == E2FS_VERSION && order.identity.target == PackagingTarget("local", "$pair", "unsigned") && order.makers == (MKE2FS.sha to E2FSCK.sha))
        val text = "NEUTRAL TEXT, NOT AN IMAGE\n".toByteArray()
        val file = Files.write(lab.fresh().resolve("image.ext4"), text).toFile()
        val image = digest(text)
        fun published(size: Long = text.size.toLong(), reserve: Long = Ext4Order.SYSTEM_RESERVE, free: Long = 16349) = PaxExt4Published(file, image, size, 100, "b".repeat(64), 45, 20, 2, reserve, free)
        val nodes = "PACKREAD EXACT pair=$pair partition=system image=$image read=$image nodes=45 inodes=NOT_TESTED -\n"
        val header = "image\t$image\nuuid\t$UUID\nhash-seed\t$SEED\nepoch\t$EPOCH\nforeign-times\t0\nfiles\t20\ncapabilities\t2\nblocks\t20000\nfree-blocks\t16349\n"
        val report = order.report(published(), nodes, header)
        check(report.startsWith("IMAGE MATCH pair=$pair image=$image uuid=$UUID epoch=$EPOCH files=20 capabilities=2 free-blocks=16349 local, unsigned, ") && report.endsWith(nodes))
        for ((name, value, other) in listOf(Triple("uuid", UUID, SEED), Triple("hash-seed", SEED, UUID), Triple("epoch", "$EPOCH", "1"), Triple("foreign-times", "0", "1"), Triple("files", "20", "21"), Triple("capabilities", "2", "1")))
            lab.refused("BLOCKED: the image has $name $other, not $value") { order.report(published(), nodes, header.replace("$name\t$value\n", "$name\t$other\n")) }
        lab.refusedAs({ it.startsWith("BLOCKED: header of the image") }, "header") { order.report(published(), nodes, header.replace("\nblocks\t20000\n", "\n")) }
        // The free room of the model, in the order and in the image.
        lab.refused("BLOCKED: the image was ordered with 0 free bytes, not 67108864") { order.report(published(reserve = 0), nodes, header) }
        for ((counted, read) in listOf(16349 to 16350, 15619 to 15619, 759 to 759))
            lab.refused("BLOCKED: the image has $read free blocks, the packer counted $counted, and 15620 are the reserve") { order.report(published(free = counted.toLong()), nodes, header.replace("free-blocks\t16349", "free-blocks\t$read")) }
        order.report(published(free = 15620), nodes, header.replace("free-blocks\t16349", "free-blocks\t15620"))
        check(image(33554432).report(published(reserve = 33554432, free = 7600), nodes, header.replace("free-blocks\t16349", "free-blocks\t7600")).startsWith("IMAGE MATCH "))
        lab.refused("BLOCKED: the image was ordered with 67108864 free bytes, not 33554432") { image(33554432).report(published(), nodes, header) }
        lab.refusedAs({ it.startsWith("BLOCKED: no exact comparison") }, "nodes") { order.report(published(), nodes.replace("45", "44"), header) }
        val layer = Row.layer.filter { it != Row.LAYER_SOURCE_COMMIT }.map { row -> when (row) { Row.LAYER -> "layer\tneutral\t$image"; Row.LAYER_VERSION -> "layer-version\t0.0.0\t202612170949"; else -> "${row.word}\t1" } }
        val stage = (listOf("packstage\t1", "pair\text4000\tv1.0.2", "image\t$base", "origin\tBUILD_STAGE", "commit\tnone", "review\tnone\t0\tnone", "authorization\tNOT_GRANTED", "nodes\t45", "build-list\t${"e".repeat(64)}") + layer).joinToString("") { "$it\n" }.toByteArray()
        val summary = order.summary(published(), digest(stage), stage, report).lines().map { it.split('\t') }
        val names = "image-summary note pair base base-file stage origin commit review archive container image budget nodes files capabilities".split(' ') + layer.map { it.substringBefore('\t') } +
            "mke2fs debugfs e2fsck libext2fs.so.2 epoch uuid hash-seed reserve free-blocks build authorization".split(' ') + ""
        check(summary.map { it.first() } == names) { "${summary.map { it.first() }}" }
        check(listOf("container", "ext4") in summary && listOf("debugfs", E2FS_VERSION, DEBUGFS.sha) in summary && listOf("libext2fs.so.2", E2FS_VERSION, LIBEXT2FS.sha) in summary && listOf("reserve", "67108864") in summary && listOf("free-blocks", "16349") in summary && listOf("hash-seed", SEED) in summary && listOf("authorization", "NOT_GRANTED") in summary)
        lab.refused("BLOCKED: stage.tsv is not the one that the stage of this build wrote") { order.summary(published(), image, stage, report) }
        lab.refused("BLOCKED: the image is no longer the one that was compared") { order.summary(published(size = 1), digest(stage), stage, report) }
    }
}
