// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import org.junit.jupiter.api.Test
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.imageanswers.ImageFiles

internal val WAY = arrayOf("ask" to "success", "build" to "success", "publish" to "success", "offers" to "success", "report" to "success")

/** The buttons and release.yml from the form to the report, with the stages on the computer that publishes. */
internal class ReleaseGraphTest : Ground() {
    /** The button of the public repository for a check: the form is asked first, the owner lets it go, and the form of the private repository gets the same fields. */
    @Test fun graphButton() {
        val root = place("graph-button")
        // A check has the version of no release, so it asks nobody for a signature.
        val given = LocalRunner.neutralInputs(place("graph-button-inputs"), small)
        given.resolve("models.tsv").let { Files.writeString(it, Files.readString(it).replace("1.0.10-beta1", LOCAL)) }
        val host = hosts(root, given)
        val ran = host.start(LocalStart(mapOf("models" to "g0082"), 1, button = true), REVISION)
        ran.states("ask" to "success", "lumen" to "success")
        same(ran.results.filterValues { it == "skipped" }.keys, setOf("plan", "common", "image", "report")) // nothing is built on a runner of GitHub
        for (said in listOf("IMAGE PLAN kind=check images=", "IMAGE ASK check ")) ran.said("${said}1")
        // What comes back to the public page names no computer, and the private one does.
        val page = Files.readString(root.resolve("artifacts-2/public/public.md"))
        check("| g0082 | built |" in page && "word" !in page && "r_1" !in page) { page }
        check(Regex("\\| r_[123] \\|").containsMatchIn(Files.readString(root.resolve(ran.hosts.getValue("ask")).resolveSibling("r_1/summary-2.md"))))
        // A form that cannot be done asks nobody for an approval.
        val wrong = host.start(LocalStart(mapOf("models" to "g9999"), 3, button = true), REVISION)
        wrong.states("ask" to "failure")
        // What an earlier run has not finished is known there alone, and so is whether it left something open. The answer comes back.
        val again = host.start(LocalStart(mapOf("repeat" to "9002"), 4, button = true), REVISION)
        again.states("ask" to "success", "lumen" to "failure")
        check("the earlier run has made every image of its plan" in Files.readString(root.resolve("artifacts-5/public/public.md")))
    }

    /** The one button of a release, from the choice of the models to the report. The owner is asked twice, and nobody does anything else. */
    @Test fun graphRelease() {
        val root = place("graph-release")
        val host = hosts(root, LocalRunner.neutralInputs(place("graph-release-inputs"), small))
        val beta = mapOf("models" to "g0082 g0155", "kind" to "beta")
        // Nobody lets it go. Nothing starts on the computers of the project.
        host.start(LocalRelease(beta, emptyList()), REVISION).run { states("ask" to "success", "build" to "failure", "report" to "success"); said("waits for the approval of lumen-build") }
        check(Files.list(root.resolve("store")).use { it.count() } == 0L && Files.list(root.resolve("releases")).use { it.count() } == 0L)
        // The owner lets only the build go. The images are made, signed and prepared, and nothing is published.
        val half = host.release(LocalRelease(beta, listOf("lumen-build")), REVISION)
        half.upTo(null).run {
            states("ask" to "success", "build" to "success", "publish" to "failure", "report" to "success")
            said("JOB build asks for lumen-build: build $REVISION")
            said("IMAGE APPROVED take by ${LocalRunner.OWNER.login}")
            said("STAGE take done: g0082 1.0.10-beta1 g0155 1.0.10-beta1, images g0082 g0155")
            check(log.none { "STAGE release" in it })
        }
        val word = half.reached
        val first = root.resolve("releases").let { all -> Files.list(all).use { it.toList() }.single() }
        same("${first.fileName}", word)
        // The release has the images that the report has accepted.
        val accepted = Files.list(root).use { all -> all.filter { "${it.fileName}".matches(Regex("artifacts-[0-9]+")) }.toList() }.single().resolve("accepted")
        same(filesOf(first.resolve("images")).mapValues { look(it.value).sha256 }, Table.read("imageaccepted-v1", accepted.resolve("accepted.tsv")).all("image", 4).flatMap { listOf("${it[0]}/${ImageFiles.IMAGE}" to it[1], "${it[0]}/summary.tsv" to it[3]) }.toMap().toSortedMap())
        // The next day he lets the rest go, for exactly these images.
        host.start(LocalRelease(mapOf("images" to word)), REVISION).run {
            states(*WAY)
            said("JOB build asks for lumen-build: build $word")
            said("JOB publish asks for lumen-release: publish $word")
            for (stage in Button.STAGES) said("STAGE $stage done: g0082 1.0.10-beta1")
            check(log.count { "IMAGE PLAN kind=" in it } == 1) { "the images were made twice" }
        }
        // All of it in one go.
        host.start(LocalRelease(mapOf("target" to "g0111")), REVISION).run {
            states(*WAY)
            said("STAGE live-catalogue done: g0111 1.0.10-beta1")
            same(Files.readString(artifacts.resolve("after-release/summary.md")), "neutral report of g0111, ask=success,build=success,publish=success,offers=success\n")
        }
        // A trial is signed and goes no further, and nobody is asked about a publication.
        host.start(LocalRelease(mapOf("target" to "g0111", "kind" to "trial")), REVISION).run {
            states("ask" to "success", "build" to "success", "report" to "success")
            said("IMAGE PLAN kind=trial images=1")
        }
        // One that only our computers can refuse comes back with its reason, and is not tried again.
        host.start(LocalRelease(mapOf("target" to "g0058")), REVISION).run {
            states("ask" to "success", "build" to "failure", "report" to "success")
            same(log.takeLastWhile { "JOB ask" !in it }.count { "JOB plan" in it && "failure" in it }, 1)
        }
    }

    /** The one gate behind the approval asks again, whoever has started a stage and whatever he says. */
    @Test fun graphStages() {
        val root = place("graph-stages")
        val host = hosts(root, LocalRunner.neutralInputs(place("graph-stages-inputs"), small))
        for (number in 1L..2) host.start(LocalStart(mapOf("target" to "g0082", "kind" to "beta"), number), REVISION).states("plan" to "success", "common" to "success", "image" to "success", "report" to "success")
        fun stage(asked: LocalStage) = host.start(asked, REVISION).also { it.states("stage" to "failure") }
        stage(LocalStage(1, "ota", 1)).said("the stage take was not done for these images")
        stage(LocalStage(1, "take", 1, approved = false)).said("is not at work: waiting")
        host.start(LocalStage(1, "take", 2), REVISION).states("stage" to "success")
        stage(LocalStage(1, "take", 2)).said("this approval of lumen-build was used already for the stage take")
        host.start(LocalStage(1, "take", 2, again = 2), REVISION).states("stage" to "success") // the owner was asked again
        stage(LocalStage(1, "take", 3, attempt = 2)).said("this run is not started again")
        stage(LocalStage(1, "take", 4, word = "9001.${"0".repeat(40)}")).said("it has no job \"build 9001.")
        stage(LocalStage(1, "release", 5, job = "publish ${host.word(2)}")).said("so the approval is for something else")
        // The commit is enough only for the run that has made the images itself.
        stage(LocalStage(1, "take", 6, job = "build $REVISION")).said("so the approval is for something else")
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
