// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ci.imagerun

import java.nio.file.Files
import org.junit.jupiter.api.Test
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.approval.Pressed

/** What the form takes and what it refuses. */
internal class FormTest : Ground() {
    @Test fun formIsOne() {
        val forms = ImageCaller.forms(source, registry)
        same(forms.keys, setOf("image.yml", "stage.yml"))
        val caller = ImageCaller(forms.getValue("image.yml"))
        caller.fits(images, JOBS)
        // Nobody has looked at a commit yet, so the form of a stage names none. A name that can be moved is refused.
        val stages = ImageCaller(forms.getValue("stage.yml")).also { it.fits(Workflow(stageText), STAGE) }
        val pinned = ImageCaller.forms(source, registry, REVISION).getValue("stage.yml")
        same(ImageCaller.pin(forms.getValue("stage.yml")) to ImageCaller.pin(pinned), null to REVISION)
        for (loose in listOf("main", "v1", REVISION.take(12))) refused("something else than $STAGE of one full commit") { ImageCaller(pinned.replace(REVISION, loose)).fits(Workflow(stageText), STAGE) }
        // The buttons of the public repository have the same fields and words, and their list is the one of the registry. One is for a check alone, the other for all that is signed.
        for (name in ImageCaller.BUTTONS) check(ImageCaller.button(source, registry, name) == Files.readString(source.resolve(name))) { "the list of the models in $name is another one, write it with :image-plan:imageForms -PimageFormsWrite=true" }
        val release = Workflow(releaseText, setOf("workflow_dispatch"))
        same(images.fields.keys.toList(), listOf("target", "models", "revision", "repeat"))
        // The field store is for what goes into Lumen Store, whose form StoreForm of the project release reads.
        same(release.fields.keys.toList() - "store", ImageForm.defaults.keys.toList() - "repeat" + Button.IMAGES)
        for (button in listOf(images, release)) for ((name, field) in button.fields) if (name !in setOf("kind", Button.IMAGES)) same(field["options"] to field["default"], caller.fields.getValue(name)["options"] to caller.fields.getValue(name)["default"])
        same(release.fields.getValue("kind").let { it["options"] to it["default"] }, listOf("beta", "stable", "trial", "store") to "beta")
        same(stages.fields.getValue("stage")["options"], Button.STAGES)
        // The fields and their words are those that the plan reads. The last one is written by a button, and no button has it.
        same(caller.defaults, ImageForm.defaults + mapOf(ImageForm.APPROVAL to "", "store" to ""))
        fun words(name: String) = caller.fields.getValue(name)["options"]
        same(words("target"), Choice.words(registry))
        same(words("kind"), listOf("check", "trial", "beta", "stable", "store"))
        same(words("delivery"), ImageForm.ways.keys.toList())
        // Nobody starts an image by pressing the button alone, and nothing but a check is the default.
        refused("choose a model, a family, a brand or all") { read("""{"target":"choose"}""") }
        same(read("""{"models":"g0111"}"""), ImageForm(Choice.Model("g0111"), Kind.CHECK, null, null)) // so a fork needs only some of the fields
        same(listOf("auto", "trial12").map { read(form("g0111", kind = "trial", version = it)) }, listOf(1, 12).map { ImageForm(Choice.Model("g0111"), Kind.TRIAL, null, null, trial = it) })
        // From the public button to the private one: the same images, and nothing of a list that may be behind there.
        for (asked in listOf(form("g0111"), form("all"), form("choose", models = "g0111 g0063"), form("family-titan", kind = "beta", delivery = "live"))) {
            val handed = ImageForm.handOn(asked, REVISION)
            same(read(handed), read(asked))
            check("\"target\":\"choose\"" in handed && "\"revision\":\"$REVISION\"" in handed && '\n' !in handed) { handed } // the commit, not the word main
        }
        // The number of the run that has started it, and nothing else in its place.
        same(read(form("g0111").dropLast(1) + ""","approval":"9700001"}""").approval, 9_700_001L)
        refused("approval is the number of a run") { read(form("g0111").dropLast(1) + ""","approval":"g0111"}""") }
        // Images that are there already are not made again. The form says what they were made for.
        same(read(form("g0111").dropLast(1) + ""","images":""}"""), read(form("g0111")))
        val there = read(form("g0111").dropLast(1) + ""","images":"9001.${"0".repeat(40)}"}""")
        same(there, read(form("g0111")).copy(images = "9001.${"0".repeat(40)}"))
        refused("nothing is left to make") { planImages(rules, there, inputs("form-there"), run) }
        refused("images is the number of a run") { read(form("g0111").dropLast(1) + ""","images":"9001"}""") }
        // The words of a form are the same in the title of the run, in the plan and for the computer with the keys, whichever field they were filled into.
        for ((asked, words) in listOf(form("family-titan", kind = "beta", delivery = "live") to "beta family-titan, delivery live, version auto", form("choose", kind = "stable", version = "1.0.10", models = "g0111,  brand-jmgo all") to "stable g0111 brand-jmgo all, delivery as_allowed, version 1.0.10"))
            same(read(ImageForm.handOn(asked, REVISION)).run { Pressed(kind.name.lowercase(), this.words, way, "${version ?: "auto"}") } to Pressed.read("release $words, from main")?.toString(), Pressed.read("release $words, from main") to words)
        // What belongs into the Store is no image. An empty field of it is nothing, and it is not handed on, so a form over there that does not have it yet takes the images as before.
        same(read(form("g0111").dropLast(1) + ""","store":""}"""), read(form("g0111")))
        same(ImageForm.handOn(form("g0111").dropLast(1) + ""","store":""}""", REVISION), ImageForm.handOn(form("g0111"), REVISION))
        refused("the field store is for the kind store alone") { read(form("g0111").dropLast(1) + ""","store":"fan"}""") }
        refused("the kind store has no images") { read(form("g0111", kind = "store")) }
        // Several of them at a time, each one built once.
        same(read(form("choose", models = "g0111, g0063 family-titan")).choice, Choice.Several(listOf(Choice.Model("g0111"), Choice.Model("g0063"), Choice.Family("titan"))))
        val several = read(form("choose", models = "h0063 family-titan")).declared(registry).map { it.id }
        same(several to several.distinct().size, read(form("family-titan")).declared(registry).map { it.id } to several.size)

        fun fits(old: String, new: String) = check(old in formText).let { ImageCaller(formText.replace(old, new)).fits(images, JOBS) }
        refused("the form has to give form runner") { fits("      runner: lumen-infra\n", "") }
        refused("two are the same") { fits("common_runner: lumen-infra-common", "common_runner: lumen-infra") }
        refused("not one plain word") { fits("runner: lumen-infra", "runner: ubuntu-26.04") }
        refused("something else than to call the workflow") { fits("    with:\n", "    secrets: inherit\n    with:\n") }
        refused("the triggers have to be workflow_dispatch") { fits("  workflow_dispatch:\n", "  push:\n    branches: [main]\n  workflow_dispatch:\n") }
        refused("calls something else than $JOBS of main") { fits("image.yml@main", "image.yml@other") }
        refused("asks for more than it needs") { fits("  contents: read\n", "  contents: write\n") }
    }

    @Test fun formRefuses() {
        val good = form("g0111")
        val wrong = listOf(
            form("g9999") to "unknown model or family", form("") to "choose a model", form("choose", models = " , ") to "choose a model", form("G0111") to "unknown model or family", form("family-rs99") to "unknown model or family",
            form("family-rs20,family-rs30") to "belong into the field models", form("family-rs20 family-rs30") to "belong into the field models", form("choose", models = "g0111;g0100") to "belong into the field models",
            form("g0111", models = "g0100") to "both filled in", form("choose", models = "g0111 g0111") to "names something twice", form("choose", models = "g0111 g0092") to "g0092 is only described and has no image",
            good.replace("{", "{\"where\":\"github\",") to "other fields", good.replace("{", "{\"where\":\"lumen\",") to "other fields",
            form("g0111", repeat = "77") to "repeat takes its images from the earlier run", form("choose", repeat = "last") to "repeat is the number", form("choose", repeat = "77") to "nobody gave the plan",
            good.replace("\"main\"", "\"--upload-pack=x\"") to "revision is main, a tag or a commit", good.replace("\"main\"", "\"a..b\"") to "revision is main, a tag or a commit",
            form("g0092") to "g0092 is only described and has no image", form("g0118") to "g0118 runs the image of g0130, choose g0130", form("g0148") to "choose g0130",
            form("g0111", kind = "live") to "Lumen Live is a way to deliver", form("g0111", kind = "test") to "kind is check, trial, beta or stable", form("g0111", kind = "Beta") to "kind is check",
            form("g0111", delivery = "live") to "a check build is not delivered", form("g0111", kind = "beta", delivery = "usb") to "delivery is as_allowed, live, ota",
            form("g0111", kind = "stable") to "a stable needs its version", form("g0111", kind = "stable", version = "1.0") to "version is auto, three numbers",
            form("g0111", kind = "beta", version = "1.1.1-beta1") to "version is auto, three numbers", form("g0111", version = "1.0.10") to "only a stable takes a version",
            form("g0111", kind = "trial", version = "1.0.10") to "only a stable takes a version", form("g0111", kind = "beta", version = "trial2") to "only a trial has the number of a trial", form("g0111", kind = "trial", version = "trial0") to "version is auto",
            form("g0111", kind = "trial", delivery = "live") to "a trial build is not delivered",
            good.replace("{", "{\"kind\":\"beta\",") to "each field once", good.replace("{", "{\"k\\u0069nd\":\"beta\",") to "each field once", good.replace("{", "{\"publish\":\"yes\",") to "other fields",
            good.replace("\"check\"", "true") to "kind is not a text", good + "x" to "not one flat object", "" to "empty or too long", "{}" to "choose a model")
        for ((raw, reason) in wrong) refused(reason) { read(raw) }
        same(read(form("family-titan")).declared(registry).map { it.id }, listOf("h0061", "h0062", "h0063"))
        // The form of the private repository may be an older one, with a field for the stock. An image is for every stock of its model, so nobody can choose one.
        fun former(stock: String) = good.replace("{", "{\"stock\":\"$stock\",")
        same(read(former("all")) to ImageForm.handOn(former("all"), REVISION), read(good) to ImageForm.handOn(good, REVISION))
        refused("a model has one image for all of its stocks") { read(former("v1.3.38")) }
        // Nothing of what was typed comes back in a refusal.
        check(wrong.none { (raw, _) -> "9999" in runCatching { read(raw) }.exceptionOrNull()?.message.orEmpty() })
    }
}
