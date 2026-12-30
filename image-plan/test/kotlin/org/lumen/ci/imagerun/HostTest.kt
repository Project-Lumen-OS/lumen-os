// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.Test
import org.lumen.imageplan.digest

/** The room on a computer, the store of the images, and which computers there are. */
internal class HostTest : Ground() {
    @Test fun room() {
        val given = inputs("room-inputs", mapOf("g0111" to "arm64"))
        val root = place("room-state").also { Files.createFile(it.resolve(NeutralInputs.MARK)) }
        val now = Instant.parse("2026-01-01T00:00:00Z")
        fun host(slots: Int) = HostRoom(HostState(root, given), given.pool.first().copy(slots = slots))
        fun free(memory: Long, disk: Long) = HostNow(Demand(32_000, 400_000), memory, disk)
        val roomy = mutableListOf<String>()
        val two = host(2)
        same(two.take("a", now, free(20_000, 30_000)), null)
        same(two.take("a", now, free(20_000, 30_000)), null) // the same job again is not a second one
        same(two.take("b", now, free(20_000, 20_000)), Reason.INSUFFICIENT_DISK) // 20 GB are free, 14 of them are promised to a
        same(two.take("b", now, free(5_000, 90_000)), Reason.INSUFFICIENT_MEMORY)
        same(two.take("b", now, free(20_000, 30_000)), null)
        same(two.take("c", now, free(30_000, 390_000)), Reason.SLOTS_EXHAUSTED)
        same(two.giveBack("a") to two.giveBack("a"), true to false)
        same(two.take("c", now, free(30_000, 390_000)), null)
        same(two.take("d", now.plus(HostRoom.HOLD).plusSeconds(1), free(30_000, 390_000)), null) // a host that went down keeps no place for ever
        same(host(1).take("e", now, HostNow(Demand(2_000, 400_000), 2_000, 390_000)), Reason.EXCEEDS_TOTAL_CAPACITY)
        refused("not a name of a job") { two.giveBack("../a") }
        // The packages of a plan need less room than an image, and each place counts with its own.
        val three = HostRoom(HostState(place("room-shared").also { Files.createFile(it.resolve(NeutralInputs.MARK)) }, given), given.pool.first().copy(slots = 3))
        same(three.take("shared", now, free(20_000, 7_000), SHARED_DEMAND), null)
        same(three.take("a", now, free(20_000, 20_000)), Reason.INSUFFICIENT_DISK) // 6 of the 20 GB are promised to the packages
        same(three.take("a", now, free(20_000, 21_000)), null)
        same(three.take("more", now, free(20_000, 26_000), SHARED_DEMAND), Reason.INSUFFICIENT_DISK) // 6 and 14
        same(three.take("more", now, free(20_000, 27_000), SHARED_DEMAND), null)
        check(hostNow(root).run { diskMib in 1..total.diskMib && memoryMib in 1..total.memoryMib })
        for (job in images.jobs) if (job.steps.any { "-PimageRoomMinutes" in "${it["run"]}" }) {
            check(job.minutes < HostRoom.HOLD.toMinutes()) { "a place could be given away under a running job" }
            // Whoever takes room gives it back in the last step, however the job ends.
            check(job.steps.last().let { it["if"] == "always()" && "Back" in "${it["run"]}" }) { "the job ${job.name} keeps its room" }
            roomy += job.name
        }
        same(roomy, listOf("core", "store", "common", "image"))
        // The job of the packages asks for the room itself, and gives back what it has taken.
        val host = OneHost(this, "room-one", real = true)
        host.start(form("g0111"))
        host.free = free(20_000, 5_000)
        refused("no room for what 1 images share on r_1: INSUFFICIENT_DISK") { host.job("imageShared") }
        refused("INSUFFICIENT_DISK. 5000 MiB of disk and 20000 MiB of memory are free before what other jobs there hold, 6144 and 3072 are needed") { host.job("imageShared") }
        host.free = free(20_000, 7_000)
        host.job("imageShared")
        val lease = host.state.resolve("room/77.shared.tsv")
        check(Files.exists(lease) && Files.readAllLines(host.root.resolve("work/shared.args")) == SHARED_CALL)
        host.job("imageSharedBack")
        check(Files.notExists(lease)) { "the room of the packages stays taken" }
        check(Duration.ofMinutes(100) == HostRoom.HOLD)
        // Images are made in the memory of a computer that has enough of it, as many at a time as fit, and else one after the other on its disk. The ext4 one always stands there.
        val many = OneHost(this, "room-many", real = true)
        val models = "g0111 g0063 g0155 g0058"
        many.start(form("choose", models = models))
        for (abi in listOf("arm64", "arm32")) makeCommon(many.planned, abi, null, LocalRunner.neutralPackage(many.root.resolve("packages-$abi/neutral/Neutral.apk"), "neutral").parent.parent, many.hand.resolve("common/common-$abi.tsv"))
        val tmpfs = place("room-memory")
        fun host(memory: Long, inTmpfs: Long, disk: Long = 100_000) = HostNow(Demand(64_000, 400_000), memory, disk, tmpfs, inTmpfs)
        for ((now, together, disk) in listOf(Triple(host(30_000, 30_000), 3, 14_336L), Triple(host(30_000, 15_000), 2, 14_336L), Triple(host(13_000, 30_000), 1, 14_336L), Triple(host(11_000, 30_000), 0, 14_336L), Triple(host(30_000, 5_000), 0, 14_336L),
            Triple(free(20_000, 100_000), 0, 14_336L))) {
            Files.createDirectories(tmpfs.resolve("lumen-images-of-somebody")) // not ours, so it stays
            many.free = now
            many.job("imageInputs", "imageModels" to models, "imageBatch" to "1")
            val calls = (1..2).map { Files.readAllLines(many.root.resolve("work/calls/$it/image.args")) }.associateBy { call -> call.single { it.startsWith("-Pmodels=") }.substringAfter('=') }
            val shop = calls.getValue("g0111,g0063,g0155").run { check("-PimagesTogether=${maxOf(1, together)}" in this) { "$this" }; singleOrNull { it.startsWith("-PimagesIn=") }?.substringAfter('=')?.let(Path::of) }
            check((shop != null) == (together > 0) && shop?.let { it.parent == tmpfs && Files.getPosixFilePermissions(it).size == 3 } != false) { "$now: $shop" }
            check(calls.getValue("g0058").let { call -> "-PimagesTogether=1" in call && call.none { it.startsWith("-PimagesIn=") } }) { "$calls" }
            same(Table.read("hostroom-v2", many.state.resolve("room/77.1.tsv")).run { one("memory").toLong() to one("disk").toLong() }, (if (together > 0) inMemory(together).memoryMib else IMAGE_DEMAND.memoryMib) to disk)
            shop?.let { Files.writeString(it.resolve("left"), "x") }
            // What the job has left there goes with its room, and if it was killed the next one takes it away.
            if (together == 2) many.job("imageInputs", "imageModels" to models, "imageBatch" to "1") else many.job("imageRoomBack", "imageBatch" to "1")
            check(shop == null || Files.notExists(shop.resolve("left"))) { "something is left in memory" }
            check(Files.exists(tmpfs.resolve("lumen-images-of-somebody")))
            LocalRunner.wipe(many.root.resolve("work"))
            many.job("imageRoomBack", "imageBatch" to "1")
        }
        many.free = free(20_000, 5_000)
        refused("no room for g0111 g0063 on r_1: INSUFFICIENT_DISK. 5000 MiB of disk and 20000 MiB of memory are free before what other jobs there hold, 14336 and 3072 are needed") { many.job("imageInputs", "imageModels" to "g0111 g0063", "imageBatch" to "1") }
    }

    /** The images of a run go to all computers and not to the first one, and to none that has no room. */
    @Test fun places() {
        fun host(id: String, memory: Long, disk: Long, slots: Int = 2, occupied: Int = 0) = Runner(id, Demand(100, 100), memory, disk, slots, occupied)
        val job = Demand(20, 30)
        same(spread(5, listOf(host("r_1", 100, 100), host("r_2", 100, 90)), job), listOf("r_1", "r_2", "r_1", "r_2"))
        // The one with a free half before the one with a free third, however much that one has.
        same(spread(1, listOf(host("r_1", 100, 100, slots = 3, occupied = 2), host("r_2", 40, 40, occupied = 1)), job), listOf("r_2"))
        same(spread(3, listOf(host("r_1", 19, 100), host("r_2", 100, 29), host("r_3", 100, 59)), job), listOf("r_3"))
        same(spread(1, emptyList(), job), emptyList<String>())
        same(listOf(host("r_1", 100, 100, occupied = 2), host("r_2", 10, 100), host("r_3", 100, 10), host("r_4", 100, 100)).map { it.refuses(job) }, listOf(Reason.SLOTS_EXHAUSTED, Reason.INSUFFICIENT_MEMORY, Reason.INSUFFICIENT_DISK, null))
        same(host("r_1", 100, 100, occupied = 2).refuses(Demand(101, 1)), Reason.EXCEEDS_TOTAL_CAPACITY) // no waiting helps
    }

    /** The images of all hosts under their digests, on a clock and with a limit of the case. */
    @Test fun store() {
        val root = place("store")
        var now = Instant.parse("2026-01-01T00:00:00Z")
        var usable = 1L shl 40
        val store = ImageStore(root, 1, { usable }) { now } // one MiB
        fun image(name: String, size: Int) = Files.write(work.resolve("store-$name"), "$name ".toByteArray().copyOf(size)).let { it to look(it) }
        fun ImageStore.put(image: Pair<Path, Seen>, kind: Kind, model: String = image.first.fileName.toString(), ahead: Long = 0) = put(image.first, image.second, kind, model, ahead).also { now = now.plusSeconds(60) }
        fun has(image: Pair<Path, Seen>) = Files.exists(store.file(image.second.sha256))
        val (one, two, beta, large) = listOf(image("one", 400_000), image("two", 400_000), image("beta", 400_000), image("large", 2_000_000))
        check(store.put(one, Kind.CHECK) && store.put(two, Kind.CHECK) && store.put(two, Kind.CHECK) && has(one) && has(two))
        check(store.put(beta, Kind.BETA) && !has(one) && has(two)) { "the oldest check did not make room" }
        check(!store.put(large, Kind.BETA) && has(two)) { "what never fits took something away" }
        check(store.put(two, Kind.BETA) && !store.put(one, Kind.CHECK) && has(two) && has(beta)) { "a check took the place of a release" }
        now = now.plus(ImageStore.KEEP).plusSeconds(1)
        check(store.put(one, Kind.CHECK) && !has(beta) && has(two)) { "an old release did not make room" }
        // A damaged file is not taken for the image, and is put right by the next one.
        Files.writeString(store.file(two.second.sha256), "x")
        check(store.put(two, Kind.BETA) && look(store.file(two.second.sha256)) == two.second)
        same(Files.list(root).use { all -> all.filter { "${it.fileName}".startsWith(".") }.count() }, 0L)
        refused("not a digest") { store.file("../x") }
        // Two waves of all models on one day, a trial and the beta behind it, and then the next beta: each image gives way to the newer one of its model, and only when the store is full.
        for (file in Files.list(root).use { it.toList() }) Files.delete(file)
        fun wave(name: String) = listOf("g0111", "g0063").associateWith { image("$name-$it", 400_000) }
        val (trial, first, second) = listOf("trial", "first", "second").map(::wave)
        for ((images, kind) in listOf(trial to Kind.TRIAL, first to Kind.BETA, second to Kind.BETA)) for ((model, image) in images) check(store.put(image, kind, model)) { "no room for $model as $kind" }
        check(second.values.all(::has) && (trial.values + first.values).none(::has))
        // Another model finds no room there, and a check takes the place of nothing, not even in its own model.
        check(!store.put(one, Kind.BETA, "g0155") && !store.put(one, Kind.CHECK, "g0111") && second.values.all(::has)) { "something took the place of another model" }
        // A release needs room on the disk behind its images too. Then the checks go before the store is full, and nothing else does.
        for (file in Files.list(root).use { it.toList() }) Files.delete(file)
        val wide = ImageStore(root, 100, { usable }) { now }
        check(wide.put(large, Kind.CHECK, "g0155") && wide.put(two, Kind.TRIAL, "g0063"))
        same(listOf(emptyList(), listOf("g0063"), listOf("g0111")).map(wide::openMib), listOf(1L, 2L, 1L)) // the check, and what is there of the models that come
        usable = 100L shl 30
        check(wide.put(beta, Kind.BETA, "g0111", ahead = 50_000) && has(large)) { "a check went without need" }
        check(wide.put(one, Kind.BETA, "g0171", ahead = 200_000) && !has(large) && has(two) && has(beta)) { "the check has kept the room of a release" }
        check(wide.put(trial.values.last(), Kind.BETA, "g0063", ahead = 200_000) && !has(two) && has(beta) && has(one)) { "the trial has kept the room of its beta" }
        usable = 10L shl 30
        check(!wide.put(first.values.first(), Kind.BETA, "g0111")) { "the reserve of the disk was used" }
    }

    /** What earlier presses have left on the computer that publishes. */
    @Test fun releases() {
        val root = place("releases")
        val now = Instant.parse("2026-12-29T12:00:00Z")
        fun word(n: Int) = "$n.${"$n".repeat(10)}"
        /** The folder of a press, [days] old, with these models. Those in [let] were let go. */
        fun press(n: Int, days: Long, press: Int?, models: List<String>, let: List<String> = emptyList()): Path = root.resolve(word(n)).also { folder ->
            for (model in models) { Files.createDirectories(folder.resolve("images/$model")); Files.createDirectories(folder.resolve("work/$model/kit")); if (model in let) Files.writeString(folder.resolve("work/$model/GO"), "x") }
            press?.let { Files.writeString(folder.resolve(ReleaseRoom.PRESS), "$it\n") }
            Files.setLastModifiedTime(Files.writeString(folder.resolve(ReleaseRoom.MODELS), "x"), java.nio.file.attribute.FileTime.from(now.minus(Duration.ofDays(days))))
        }
        fun left(folder: Path) = listOf("images", "work").map { name -> folder.resolve(name).let { if (Files.exists(it)) Files.list(it).use { all -> all.map { one -> "${one.fileName}" }.sorted().toList() } else null } }
        val all = listOf("g0063", "g0111", "g0155")
        val old = press(1001, 31, 1, all)
        val ended = press(1002, 1, 2, all, let = listOf("g0063"))
        val works = press(1003, 1, 3, all)
        val unknown = press(1004, 1, null, all)
        val other = Files.createDirectory(root.resolve("catalogue"))
        val own = root.resolve(word(1005))
        same(ReleaseRoom.tidy(own, listOf("g0063", "g0111"), setOf(2), now), listOf(word(1001), "${word(1002)} of g0111"))
        check(Files.notExists(old) && Files.exists(other))
        // Of a press that has ended the same models go, but for one whose publication has begun: nobody else has its files.
        same(left(ended), listOf(listOf("g0063", "g0155"), listOf("g0063", "g0155")))
        for (folder in listOf(works, unknown)) same(left(folder), listOf(all, all))
        same(ReleaseRoom.tidy(own, listOf("g0063", "g0111"), setOf(2), now), emptyList())
        // Its own folder stays, whoever has pressed for it before.
        same(ReleaseRoom.tidy(works, all, setOf(3), now), emptyList())
        same(listOf(ReleaseRoom.held(null), ReleaseRoom.held(root), ReleaseRoom.held(root.also { Files.writeString(it.resolve("releases-mib"), "61000\n") })), listOf(0L, 0L, 61_000L))
        // Every model at once, with what the disk of the first computer had free on that day beside 40 GB of checks: it says so before anything is made.
        refused("no room for a release of 34 images: the first computer needs 113216 MiB of disk for it and has 97000") { ReleaseRoom.demand(34, 97_000) }
        ReleaseRoom.demand(9, 97_000)
    }

    /** Cleaning up. */
    @Test fun wipe() {
        // What a stopped job has left is cleaned without going through a link, wherever that leads to.
        val (kept, left) = place("wipe-kept") to place("wipe-left")
        Files.writeString(kept.resolve("source"), "x")
        for (link in listOf(left.resolve("inside"), Files.createDirectory(left.resolve("deep")).resolve("deeper"))) Files.createSymbolicLink(link, kept)
        val alone = Files.createSymbolicLink(work.resolve("wipe-link"), kept)
        for (root in listOf(left, alone)) LocalRunner.wipe(root)
        check(Files.exists(kept.resolve("source")) && Files.notExists(left) && !Files.isSymbolicLink(alone)) { "cleaning went through a link" }
    }

    /** What the computers say about themselves, on the clock of now. */
    @Test fun hostsNow() {
        val pool = place("pool")
        fun host(id: String, minutes: Long, free: Long, slots: Int = 1, bases: String = "arm64,arm32-legacy") = Files.writeString(pool.resolve("$id.tsv"), "runner\tseen\tslots\tmemory-mib\tdisk-mib\tfree-disk-mib\tbases\n$id\t${Instant.now().minusSeconds(minutes * 60).epochSecond}\t$slots\t60000\t400000\t$free\t$bases\n")
        fun seen() = CheckoutInputs(mapOf("LUMEN_IMAGE_POOL" to "$pool"), registry, emptyMap())
        refused("no computer of the pool has said anything for 15 minutes: none is listed") { seen().slots }
        host("r_1", 2, 90_000, slots = 2)
        host("r_2", 3, 9_000, bases = "-")
        host("r_3", 60, 300_000)
        same(seen().run { hosts.map { it.runner.id to it.bases } to slots }, listOf("r_1" to listOf("arm64", "arm32-legacy"), "r_2" to emptyList<String>()) to 2) // r_3 is off, and r_2 has no room
        Files.move(pool.resolve("r_2.tsv"), pool.resolve("r_4.tsv"))
        refused("the list of the computers has a damaged row") { seen().hosts }
        Files.delete(pool.resolve("r_4.tsv"))
        host("r_1", 60, 90_000)
        refused("no computer of the pool") { seen().hosts }
        // Alone, as in a fork, it is this computer.
        same(CheckoutInputs(mapOf("LUMEN_IMAGE_SLOTS" to "4"), registry, emptyMap()).hosts.map { it.runner.id to it.runner.slots }, listOf("r_1" to 4))
        for (env in listOf(emptyMap(), mapOf("LUMEN_KNOWN_RELEASES" to "${pool.resolve("releases.tsv")}"))) refused("nobody has asked GitHub what is out") { CheckoutInputs(env, registry, emptyMap()).releases(registry, Kind.BETA) }
        same(CheckoutInputs(emptyMap(), registry, emptyMap()).releases(registry), emptyList())
    }

    /** Which images a job makes: every one once, those of one version and one base together, and all jobs about as long as each other. */
    @Test fun batches() {
        val given = inputs("batches-inputs")
        fun rows(models: List<String>, slots: Int, versions: Map<String, String> = emptyMap()): List<List<String>> {
            val plan = plan(form("choose", models = models.joinToString(" ")), given)
            val images = plan.images.map { image -> versions[image.model]?.let { image.copy(made = image.made + ("version" to it)) } ?: image }
            return ImagePlan(plan.run, plan.kind, plan.version, true, slots, plan.releases, images, emptyMap()).batches().map { batch -> batch.map { it.model } }
        }
        val all = registry.planned().map { it.id }
        rows(all, 3).let { jobs ->
            same(jobs.flatten().sorted(), all.sorted())
            same(jobs.size, (all.size + ImagePlan.MOST - 1) / ImagePlan.MOST)
            val long = jobs.map { job -> plan(form("choose", models = job.joinToString(" ")), given).images.sumOf { it.seconds } }
            check(long == long.sortedDescending() && long.first() < long.last() * 1.5) { "$long" }
        }
        // As many jobs as there are places, but none without an image.
        same(rows(listOf("g0111"), 3), listOf(listOf("g0111")))
        same(rows(listOf("g0111", "g0063", "g0155"), 3).map { it.size }, listOf(1, 1, 1))
        same(rows(listOf("g0111", "g0063", "g0155", "g0171"), 1).size, 1)
        // Images of one version stand together, because one call makes them.
        same(rows(listOf("g0063", "g0067", "g0070", "g0111"), 2, mapOf("g0063" to "1.0.10-beta2", "g0067" to "1.0.10-beta1", "g0070" to "1.0.10-beta2", "g0111" to "1.0.10-beta1")).map { it.toSet() }.toSet(), setOf(setOf("g0067", "g0111"), setOf("g0063", "g0070")))
        val handed = plan(form("choose", models = "g0111 g0155"), given).outputs(sha(1)).getValue("images")
        same(rowsOf(com.google.gson.JsonParser.parseString(handed)).map { it.keySet() }, List(2) { setOf("batch", "models") })
    }
}
