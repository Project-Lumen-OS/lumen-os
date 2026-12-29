// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.lumen.imageplan.approval.Asked
import org.lumen.imageplan.digest
import org.lumen.imageplan.imageanswers.ImageFiles

private val REHEARSED = mapOf("LUMEN_IMAGE_REHEARSAL" to "yes")

/** Takes the result of [model] away from what its job has left. */
private fun lose(artifacts: Path, model: String) = Files.walk(artifacts, 2).use { it.toList() }.single { "${it.fileName}" == "image-$model" }.let(LocalRunner::wipe)

/** image.yml from its first job to the last, with neutral files. bash and step.sh are the real ones, only Gradle is a small program that calls the same job at once. */
internal class GraphTest : Ground() {
    @Test fun graphCheck() {
        val ran = graph("graph-check", LocalStart(mapOf("target" to "all"), 1))
        ran.states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
        ran.said("IMAGE NOTHING to do in this step")
        ran.said("IMAGE CHECK PASS images=${small.size} published=nothing")
        same(ran.hosts.filterKeys { it.startsWith("image ") }.values.toSet(), setOf("r_1", "r_2", "r_3"))
        // Nothing large stays behind on a host, and no place is held there.
        for (host in listOf("r_1", "r_2", "r_3").map(work.resolve("graph-check")::resolve)) {
            check(listOf("images", "tmp").none { Files.exists(host.resolve("checkout/image-plan/build/$it")) }) { "trees are left on $host" }
            same(Files.list(host.resolve("state/room")).use { all -> all.map { "${it.fileName}" }.toList() }, listOf(".lock"))
        }
        // GitHub gets the records alone. The images are in the store of these hosts, each one under its digest.
        val large = filesOf(ran.artifacts).filterValues { Files.size(it) > 100_000 || "${it.fileName}" == ImageFiles.IMAGE }.keys
        check(large.isEmpty()) { "too large for an artifact: $large" }
        val made = Table.read("imageaccepted-v1", ran.artifacts.resolve("accepted/accepted.tsv")).all("image", 4).map { it[1] }.toSet()
        same(Files.list(work.resolve("graph-check/store")).use { all -> all.map { "${it.fileName}" }.toList() }.filter { it.endsWith(".img") }.map { it.removeSuffix(".img") }.toSet(), made)
    }

    /** The checkout is the input: the tasks of the root build make the packages and the image. */
    @Test fun graphCheckout() {
        val own = LocalRunner(source, place("graph-checkout"), stub, null, 3, REHEARSED).start(LocalStart(mapOf("models" to "g0111 g0155"), 1), REVISION)
        own.states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
        own.said("IMAGE CHECK PASS images=2 published=nothing")
        check(own.log.count { "IMAGE COMMON " in it } == 2) // one record for each ABI
        same(own.results.filterValues { it == "skipped" }.keys, setOf("ask", "lumen"))
        // A package that is made in another way than in the common part is found where the image was made.
        val other = LocalRunner(source, place("graph-other"), stub, null, 2, REHEARSED) { job, artifacts ->
            if (job == "common") artifacts.resolve("common/common-arm64.tsv").let { Files.writeString(it, Files.readString(it).replace(Regex("(package\t\\S+\t)[0-9a-f]{8}")) { row -> row.groupValues[1] + "00000000" }) }
        }.start(LocalStart(mapOf("target" to "g0111"), 1), REVISION)
        other.states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure")
        other.said("packages differ from the common part")
    }

    /** One image fails. The button of GitHub makes it again in the same run, and the field repeat does it in a new one. The good images are not made twice. */
    @Test fun graphRepeat() {
        val root = place("graph-repeat")
        val given = LocalRunner.neutralInputs(place("graph-repeat-inputs"), small)
        val lost = "g0155"
        var broken = true
        val run = hosts(root, given, spoil = { job, artifacts -> if (job == "image" && broken) lose(artifacts, lost) }).images(LocalStart(mapOf("target" to "all"), 1), REVISION)
        run.upTo(null).states("plan" to "success", "common" to "success", "image" to "success", "report" to "failure")
        val next = graph("", LocalStart(mapOf("repeat" to "9001"), 2), given, root)
        next.states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
        same(next.hosts.keys.filter { it.startsWith("image ") }.map { it.split(' ')[2] }, listOf(lost))
        same(Table.read("imageresults-v1", next.artifacts.resolve("results/results.tsv")).all("result", 3).map { it.take(2) }, listOf(listOf(lost, "PASS")))
        broken = false
        val after = graph("", LocalStart(mapOf("repeat" to "9002"), 3), given, root)
        after.said("the earlier run has made every image of its plan")
        // A job that failed goes on from what the good ones have left.
        val spoiled = place("graph-again")
        var full = true
        val again = hosts(spoiled, LocalRunner.neutralInputs(place("graph-again-inputs"), small), spoil = { job, artifacts -> if (job == "common" && full) Files.move(artifacts.resolve("common"), spoiled.resolve("away")) }).images(LocalStart(mapOf("target" to "g0111"), 1), REVISION)
        again.upTo(null).states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure")
        full = false
        Files.move(spoiled.resolve("away"), spoiled.resolve("artifacts-1/common"))
        again.again().states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
        // Of the images of one job only the one that has failed is made again. That job begins with what its first attempt has left, wherever it runs.
        val part = place("graph-part")
        var bad = true
        val jobs = hosts(part, LocalRunner.neutralInputs(place("graph-part-inputs"), small), spoil = { job, artifacts ->
            if (job == "common" && bad) artifacts.resolve("common/common-arm32.tsv").let { Files.copy(it, part.resolve("good")); Files.writeString(it, "damaged\n") }
        }).images(LocalStart(mapOf("models" to "g0111 g0155"), 1), REVISION)
        val batches = part.resolve("artifacts-1")
        jobs.upTo(null).states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure")
        same(Table.read("imageresults-v1", batches.resolve("results/results.tsv")).all("result", 3).associate { it[0] to it[1] }.getValue("g0111"), "PASS")
        bad = false
        Files.move(part.resolve("good"), batches.resolve("common/common-arm32.tsv"), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        jobs.again().run { states("plan" to "success", "common" to "success", "image" to "success", "report" to "success"); check(log.count { "IMAGE BUILT g0111 " in it } == 1 && log.any { "1 made before" in it }) { "$log" } }
    }

    @Test fun graphRefused() {
        for ((form, reason) in listOf(emptyMap<String, String>() to "choose a model, a family, a brand or all",
            mapOf("target" to "g0104", "kind" to "beta", "delivery" to "ota") to "delivery ota is not open for this model, only live", mapOf("models" to "g9999") to "unknown model or family")) {
            val ran = graph("graph-refused-${reason.hashCode()}", LocalStart(form, 1))
            ran.states("plan" to "failure")
            ran.said(reason)
            // The person who pressed the button reads the reason on the page of the run.
            check(reason in Files.readString(work.resolve("graph-refused-${reason.hashCode()}/r_1/summary-1.md")))
        }
        refused("target is not one of the words of the form") { graph("graph-word", LocalStart(mapOf("target" to "family-rs20,family-rs30"), 1)) }
    }

    @Test fun graphSpoiled() {
        val beta = LocalStart(mapOf("target" to "g0111", "kind" to "beta"), 1)
        val before = arrayOf("plan" to "success", "common" to "success")
        val missing = graph("spoil-missing", beta) { job, artifacts -> if (job == "image") lose(artifacts, "g0111") }
        missing.states(*before, "image" to "success", "report" to "failure")
        missing.said("no result from the image job")
        val common = graph("spoil-common", beta) { job, artifacts -> if (job == "common") artifacts.resolve("common/common-arm64.tsv").let { Files.writeString(it, Files.readString(it).replace(Regex("(package\t\\S+\t)[0-9a-f]{8}"), "$1ffffffff")) } }
        common.states(*before, "image" to "failure", "report" to "failure")
        common.said("packages differ from the common part")
        val plan = graph("spoil-plan", beta) { job, artifacts -> if (job == "plan") Files.writeString(artifacts.resolve("plan/plan.tsv"), Files.readString(artifacts.resolve("plan/plan.tsv")).replace("BETA", "CHECK")) }
        plan.states("plan" to "success", "common" to "failure")
        plan.said("the plan is not the one of the plan job")
        // What somebody changes in the store between the report and the release is found by the gate.
        val root = place("spoil-bytes")
        val given = LocalRunner.neutralInputs(place("spoil-bytes-inputs"), small)
        graph("", beta, given, root).states(*before, "image" to "success", "report" to "success")
        val image = Files.list(root.resolve("store")).use { all -> all.filter { "$it".endsWith(".img") }.toList() }.single()
        Files.writeString(image, "neutral bytes for g0112\n")
        val again = hosts(root, given)
        val bytes = again.start(LocalRelease(mapOf("images" to again.word(1))), REVISION)
        bytes.states("ask" to "success", "build" to "failure", "report" to "success")
        bytes.said("another SHA-256 than the accepted one")
    }

    /** A computer goes off in the middle of its job. Its images go to the others, and nobody presses anything. */
    @Test fun graphAway() {
        val given = LocalRunner.neutralInputs(place("graph-away-inputs"), small)
        val ran = LocalRunner(source, place("graph-away"), stub, given, 3, away = { it == "r_2" }).start(LocalRelease(mapOf("target" to "all")), REVISION)
        ran.states(*WAY)
        ran.said("the runner has lost its contact with GitHub")
        check(ran.log.filter { " on r_2 " in it }.all { "failure" in it }) { "a computer that is off has made something" }
        same(ran.log.count { "IMAGE PLAN kind=" in it }, 1) // only what has failed is made again
    }

    /** The computer with the keys is off, or refuses. The run ends instead of waiting on a runner, says who waits, and goes on where it stopped. */
    @Test fun graphWaits() {
        val root = place("graph-waits")
        val given = LocalRunner.neutralInputs(place("graph-waits-inputs"), small)
        var signs = false
        val host = hosts(root, given, signs = { signs })
        // Started by a person over there: nobody could prove an approval, so a person answers.
        val run = host.images(LocalStart(mapOf("models" to "g0082 g0155", "kind" to "beta"), 1), REVISION)
        val first = run.upTo(null)
        first.states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure")
        for (model in listOf("g0082", "g0155")) first.said("$model waits for its signature")
        first.said("2 of 2 images wait for their signature")
        check("2 of them wait for their signature: g0082 g0155. Start `signer.jar`" in Files.readString(root.resolve("artifacts-1/public/public.md")))
        // Each model asks one question, and no image was made without its answer.
        val asked = { Files.list(root.resolve("handover")).use { all -> all.map { "${it.fileName}" }.sorted().toList() } }
        same(asked().map { it.substringBeforeLast('-') }, listOf("files-g0082", "files-g0155"))
        same(Files.list(root.resolve("store")).use { it.count() }, 0L)
        // The person at that computer has answered, and the failed jobs start again. The question is the same one, so nobody is asked twice.
        val before = asked()
        LocalRunner.neutralSigner(root.resolve("handover"))
        run.again().states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
        same(asked(), before)

        // Started by the button: the questions become one table, whose name the public run hangs out. Without an answer it stops, and its own button goes on with the same images.
        val button = place("graph-waits-button")
        val waiting = hosts(button, given, signs = { signs }).release(LocalRelease(mapOf("models" to "g0082 g0155")), REVISION)
        val stopped = waiting.upTo(null)
        stopped.states("ask" to "success", "build" to "failure", "report" to "success")
        stopped.said("the computer with the keys does not answer asked-")
        val name = Files.list(stopped.artifacts).use { all -> all.map { "${it.fileName}" }.filter { it.startsWith("asked-") }.toList() }.single()
        val table = button.resolve("handover/$name.tsv").let { Asked.read("${it.fileName}", Files.readString(it)) }
        same(listOf(table.commit, table.images, table.stage, table.questions.size), listOf(REVISION, null, "images", 2))
        for ((question, sha256) in table.questions) same(look(button.resolve("handover/$question/job.tsv")).sha256, sha256)
        check("The computer with the keys is asked for it as `$name`" in Files.readString(stopped.artifacts.resolve("$name/asked.md")) && "It has never looked here by itself" in Files.readString(stopped.artifacts.resolve("$name/asked.md")))
        LocalRunner.neutralSigner(button.resolve("handover"), table.questions.keys)
        signs = true
        // Two stages wait for a signature too. Each gives its approval back, and the same one is good again.
        for (stage in listOf("take", "live-catalogue")) Files.createFile(button.resolve("releases/waits-$stage"))
        waiting.again().run {
            states(*WAY)
            for (stage in listOf("take", "live-catalogue")) { said("STAGE $stage waits"); said("IMAGE APPROVAL of $stage given back"); said("STAGE $stage done") }
            said("IMAGE ASKED 1 questions as asked-")
            same(log.count { "IMAGE PLAN kind=" in it }, 1)
        }

        // An answer that somebody has changed is found by whoever takes it.
        val spoiled = place("graph-waits-spoiled")
        signs = false
        val other = hosts(spoiled, given, signs = { signs }).images(LocalStart(mapOf("models" to "g0155", "kind" to "beta"), 1), REVISION)
        other.upTo(null)
        LocalRunner.neutralSigner(spoiled.resolve("handover"))
        val object1 = Files.walk(spoiled.resolve("handover")).use { all -> all.filter { "/answer/objects/" in "$it" }.toList() }.single()
        Files.writeString(object1, "something else\n")
        other.again().run { states("plan" to "success", "common" to "success", "image" to "failure", "report" to "failure"); said("the signed files of g0155 are refused") }
    }
}
