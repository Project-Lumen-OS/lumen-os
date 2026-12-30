// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import org.junit.jupiter.api.Test
import org.lumen.imageplan.approval.Approver
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.imageanswers.ImageFiles

internal val WAY = arrayOf("ask" to "success", "build" to "success", "publish" to "success", "offers" to "success", "report" to "success", "next" to "success")

/** The buttons and release.yml from the form to the report, with the stages on the computer that publishes. */
internal class ReleaseGraphTest : Ground() {
    /** The button of the public repository for a check: the form is asked first, and the form of the private repository gets the same fields. */
    @Test fun graphButton() {
        val root = place("graph-button")
        // A check has the version of no release, so it asks nobody for a signature.
        val given = LocalRunner.neutralInputs(place("graph-button-inputs"), small)
        given.resolve("models.tsv").let { Files.writeString(it, Files.readString(it).replace("1.0.10-beta1", LOCAL)) }
        val host = hosts(root, given)
        val ran = host.start(LocalStart(mapOf("models" to "g0082"), 1, button = true), REVISION)
        ran.states("ask" to "success", "lumen" to "success")
        same(ran.results.filterValues { it == "skipped" }.keys, setOf("plan", "core", "store", "common", "image", "report")) // nothing is built on a runner of GitHub
        for (said in listOf("IMAGE PLAN kind=check images=", "IMAGE ASK check ")) ran.said("${said}1")
        // What comes back to the public page names no computer, and the private one does.
        val page = Files.readString(root.resolve("artifacts-2/public/public.md"))
        check("| g0082 | built |" in page && "word" !in page && "r_1" !in page) { page }
        check(Regex("\\| r_[123] \\|").containsMatchIn(Files.readString(root.resolve(ran.hosts.getValue("ask")).resolveSibling("r_1/summary-2.md"))))
        // A form that cannot be done starts nothing.
        val wrong = host.start(LocalStart(mapOf("models" to "g9999"), 3, button = true), REVISION)
        wrong.states("ask" to "failure")
        // What an earlier run has not finished is known there alone, and so is whether it left something open. The answer comes back.
        val again = host.start(LocalStart(mapOf("repeat" to "9002"), 4, button = true), REVISION)
        again.states("ask" to "success", "lumen" to "failure")
        check("the earlier run has made every image of its plan" in Files.readString(root.resolve("artifacts-5/public/public.md")))
    }

    /** The one button of a release, from the choice of the models to the report. The owner presses it once, and nobody does anything else. */
    @Test fun graphRelease() {
        val root = place("graph-release")
        val given = LocalRunner.neutralInputs(place("graph-release-inputs"), small)
        val host = hosts(root, given)
        val beta = mapOf("models" to "g0082 g0155", "kind" to "beta")
        // Somebody else presses it. Nothing starts on the computers of the project, and his run does not become a good one when the owner starts it again.
        val foreign = host.release(LocalRelease(beta, Approver("somebody", 9)), REVISION)
        for (ran in listOf(foreign.upTo(null), foreign.again(LocalRunner.OWNER))) ran.run { states("ask" to "success", "build" to "failure", "report" to "success"); said("nothing was started: only the owner presses this button") }
        check(Files.list(root.resolve("store")).use { it.count() } == 0L && Files.list(root.resolve("releases")).use { it.count() } == 0L)
        // The first half: the images are made, signed and prepared, and nothing is published.
        val half = host.release(LocalRelease(beta), REVISION)
        half.upTo("build").run {
            states("ask" to "success", "build" to "success")
            said("JOB build behind lumen-build: build $REVISION")
            said("IMAGE STAGE take pressed by ${LocalRunner.OWNER.login}")
            said("STAGE take done: g0082 1.0.10-beta1 g0155 1.0.10-beta1, images g0082 g0155")
            check(log.none { "STAGE release" in it })
        }
        val word = half.reached
        // Nobody else goes on with his run.
        half.again(Approver("somebody", 9)).run { states("ask" to "success", "build" to "success", "publish" to "failure", "report" to "success"); check(log.none { "STAGE release" in it }) }
        val first = root.resolve("releases").let { all -> Files.list(all).use { it.toList() }.single() }
        same("${first.fileName}", word)
        // The release has the images that the report has accepted.
        val accepted = Files.list(root).use { all -> all.filter { "${it.fileName}".matches(Regex("artifacts-[0-9]+")) }.toList() }.single().resolve("accepted")
        same(filesOf(first.resolve("images")).mapValues { look(it.value).sha256 }, Table.read("imageaccepted-v1", accepted.resolve("accepted.tsv")).all("image", 4).flatMap { listOf("${it[0]}/${ImageFiles.IMAGE}" to it[1], "${it[0]}/summary.tsv" to it[3]) }.toMap().toSortedMap())
        // That run breaks off, and the next day the owner presses the button for exactly these images.
        // What he fills in beside their word has to be what they were made for, or a release would have other models than its title says.
        host.start(LocalRelease(beta + mapOf("models" to "g0082", "images" to word)), REVISION).run {
            states("ask" to "success", "build" to "failure", "report" to "success")
            said("these images were made for \"beta g0082 g0155, delivery as_allowed, version auto\", and run ")
        }
        host.start(LocalRelease(beta + ("images" to word)), REVISION).run {
            states(*WAY)
            said("JOB build behind lumen-build: build $word")
            said("JOB publish behind lumen-release: publish $word")
            for (stage in Button.STAGES) said("STAGE $stage done: g0082 1.0.10-beta1")
            check(log.count { "IMAGE PLAN kind=" in it } == 1) { "the images were made twice" }
        }
        // All of it in one go.
        host.start(LocalRelease(mapOf("target" to "g0111")), REVISION).run {
            states(*WAY)
            said("STAGE live-catalogue done: g0111 1.0.10-beta1")
            same(Files.readString(artifacts.resolve("after-release/summary.md")), "neutral report of g0111, ask=success,build=success,publish=success,offers=success\n")
        }
        // A trial is signed and goes no further.
        host.start(LocalRelease(mapOf("target" to "g0111", "kind" to "trial")), REVISION).run {
            states("ask" to "success", "build" to "success", "report" to "success")
            said("IMAGE PLAN kind=trial images=1")
        }
        // What cannot be done is refused before anything is started.
        host.start(LocalRelease(mapOf("target" to "g0058")), REVISION).run {
            states("ask" to "failure", "report" to "success")
            check(log.takeLastWhile { "JOB ask" !in it }.none { "JOB plan" in it })
        }
        // One that only our computers can refuse, because the version has come out since, comes back with its reason, and is not tried again.
        host.release(LocalRelease(mapOf("target" to "g0111")), REVISION).run {
            upTo("ask").states("ask" to "success")
            given.resolve("releases.tsv").let { Files.writeString(it, Files.readString(it) + listOf("x50-1.0.10-beta1", "x50-1.0.10").joinToString("") { tag -> release(tag, "g0111") + "\n" }) }
            upTo(null).run {
                states("ask" to "success", "build" to "failure", "report" to "success")
                same(log.takeLastWhile { "JOB ask" !in it }.count { "JOB plan" in it && "failure" in it }, 1)
            }
        }
    }

    /** The one gate before a stage asks again, whoever has started it and whatever he says. */
    @Test fun graphStages() {
        val root = place("graph-stages")
        val host = hosts(root, LocalRunner.neutralInputs(place("graph-stages-inputs"), small))
        for (number in 1L..2) host.start(LocalStart(mapOf("target" to "g0082", "kind" to "beta"), number), REVISION).states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
        fun stage(asked: LocalStage) = host.start(asked, REVISION).also { it.states("stage" to "failure") }
        stage(LocalStage(1, "ota", 1)).said("the stage take was not done for these images")
        stage(LocalStage(1, "take", 1, works = false)).said("is not at work: waiting")
        stage(LocalStage(1, "take", 1, by = Approver("somebody", 9))).said("it was started by somebody, who may not release")
        // The same press starts a stage as often as it has to, in its next attempt too.
        for (again in listOf(1, 1, 2)) host.start(LocalStage(1, "take", 2, again = again), REVISION).states("stage" to "success")
        stage(LocalStage(1, "take", 3, attempt = 2)).said("this run is not started again")
        stage(LocalStage(1, "take", 4, word = "9001.${"0".repeat(40)}")).said("it has no job \"build 9001.")
        stage(LocalStage(1, "release", 5, job = "publish ${host.word(2)}")).said("so it was pressed for something else")
        // The commit is enough only for the run that has made the images itself.
        stage(LocalStage(1, "take", 6, job = "build $REVISION")).said("so it was pressed for something else")
        // The image of the one model with ext4 has another name. No way of delivery is open for it, so its image is only checked.
        val ext4 = hosts(place("graph-ext4"), LocalRunner.neutralInputs(place("graph-ext4-inputs"), mapOf("g0058" to "arm32-legacy")))
        ext4.start(LocalStart(mapOf("target" to "g0058"), 1), REVISION).states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
    }

    /** One model of a start is at its last beta and the other one is not. Then its number is raised by the form. */
    @Test fun graphRaised() {
        val root = place("graph-raised")
        val given = LocalRunner.neutralInputs(place("graph-raised-inputs"), small, listOf(release("z9x-1.1.0-beta49", "g0082"), release("x50-1.0.10-beta3", "g0111")))
        val host = hosts(root, given)
        fun start(number: Long, vararg form: Pair<String, String>) = host.start(LocalStart(mapOf("kind" to "beta", *form), number), REVISION)
        start(1, "target" to "brand-xgimi", "delivery" to "ota").said("IMAGE LEFT OUT g0082: 1.1.0-beta50 has no code: a beta goes to 49 and a candidate to 48. $RAISE 1.1.1")
        val stopped = start(2, "target" to "g0082")
        stopped.states("plan" to "failure")
        check("$RAISE 1.1.1" in Files.readString(root.resolve("r_1/summary-2.md")))
        start(3, "target" to "g0082", "version" to "1.1.1").states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
    }
}
