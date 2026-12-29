import org.lumen.gradle.erofs.localimage.ImageNotes
import org.lumen.gradle.suite.WorkerExec

buildscript { dependencies { classpath("org.lumen.gradle:packaging-tasks") } }

// The jobs of .github/workflows/image.yml and stage.yml as Gradle tasks, the test of them and a rehearsal of both without GitHub.
// Everything they decide is in ci/src/org/lumen/ci/imagerun. No key is connected to them. What publishes is the project release, behind imageStage.
// What a computer gives them in its environment is in docs/CI.md.
val imageClasspath = extra["ciClasspath"] as FileCollection
val imageOptions = listOf("imageModels", "imageBatch", "imageRoomMinutes", "imageOrder", "imageStage")

/** [arguments] are taken when the task is configured. What is only known when it runs is added by its own action. */
fun imageTask(name: String, about: String, main: String, arguments: () -> List<Any>) = tasks.register<WorkerExec>(name) {
    group = "image workflow"
    description = about
    dependsOn("compileLocalCi")
    classpath = imageClasspath
    mainClass.set("org.lumen.ci.imagerun.${main}Kt")
    maxHeapSize = "256m"
    doNotTrackState("an answer belongs to its run")
    args(arguments())
}

for ((name, about) in linkedMapOf(
    "imageAsk" to "Check a form for the computers of the project before anything is started there, and write it as the form of the private repository.",
    "imagePlan" to "Check the form in LUMEN_IMAGE_FORM and write the plan of one start: what is built, what may be published, what is left out.",
    "imageShared" to "Ask the host for room and write the calls that make what all images of the plan share.",
    "imageNothing" to "Stands in a step for which these inputs have nothing to do.",
    "imageCommon" to "Record the packages of all images of the plan behind the tasks that make them, in a rehearsal its neutral bases and layer inputs too.",
    "imageSharedBack" to "The last step of the common job: give its room back.",
    "imageInputs" to "Compare the inputs of this runner for -PimageModels with the common part, ask the host for room as the job -PimageBatch and write the calls that make the images.",
    "imageStandIn" to "Only in a rehearsal with neutral inputs: leave what images and imageResults would leave, with -PimageOrder=yes what signOrder would, or with -PimageStage=yes what releaseStage would.",
    "imageRoomBack" to "The last step of an image job: take the trees, archives and images of this checkout away and give the room of -PimageBatch back.",
    "imageStoreRoom" to "Ask the host for room for the job that makes what Lumen Store brings.",
    "imageStoreRoomBack" to "The last step of that job: give its room back.",
    "imageCheck" to "Compare every result with the plan by SHA-256. A missing, wrong or surplus one stops the run.",
    "imageStage" to "Let one stage of a release in, LUMEN_STAGE, if the owner has pressed the button of the public repository for it, and lay the accepted images down for its programs.",
    "imageStageAsk" to "Lay down what LUMEN_STAGE asks the computer with the keys, because it only waits for a signature.")
) imageTask(name, about, "ImageJob") {
    listOf(name, projectDir, layout.buildDirectory.dir("image-run").get().asFile) +
        imageOptions.mapNotNull { option -> providers.gradleProperty(option).orNull?.let { "$option=$it" } }
}

// The tables first, as they are the reason of whatever else would be wrong. And the record is about finished packages.
tasks.named("imagePlan") { mustRunAfter("matrixCheck") }
tasks.named("imageCommon") { mustRunAfter("apps", "gmsProps") }

// Each image of a job is recorded and laid into the store as soon as it is made, while the next ones are packed, and its place on this computer is free again.
val imageResults = tasks.register("imageResults") {
    group = "image workflow"
    description = "Record the images of the task images, for the job that checks all of them, and put them into the store of the images."
}
val imageNotes = gradle.sharedServices.registerIfAbsent("imageNotes", ImageNotes::class.java)
@Suppress("UNCHECKED_CAST")
for ((model, made) in extra["imageMadeOf"] as Map<String, TaskProvider<out Task>>) {
    val result = imageTask("imageResult-$model", "Record the image of $model and put it into the store.", "ImageJob") {
        listOf("imageResult", projectDir, layout.buildDirectory.dir("image-run").get().asFile, "imageModel=$model", "imageShop=${project.extra["imageShop"]}")
    }
    result.configure {
        dependsOn(made)
        val notes = imageNotes
        usesService(notes)
        doFirst { args("imageBegan=${notes.get().of(model).began}") }
    }
    imageResults.configure { dependsOn(result) }
}

val imageCheckout: File = rootDir

// GitHub takes the words of a list only as text. This compares them with the registry, in image.yml of this checkout and, with a directory, in the forms of the
// repository with the runners, or writes both.
imageTask("imageForms", "Compare the list of the models in image.yml, and the forms in the directory -PimageForms, with these sources, or write them with -PimageFormsWrite=true. -PimageFormsCommit is the commit whose rules judge a release.", "ImageCaller") {
    listOf(imageCheckout, providers.gradleProperty("imageForms").orNull.orEmpty(), providers.gradleProperty("imageFormsWrite").getOrElse("false"), providers.gradleProperty("imageFormsCommit").orNull.orEmpty())
}

// The form is one line of JSON, with the default of ci/forms/image.yml for each field that is left out. Without -PimageReal=yes the inputs are neutral and nothing
// large is made. With it the tasks of the checkout make a real local image, for which 14 GB have to be free.
imageTask("imageRehearsal", "Run image.yml here without GitHub: -PimageForm={...} [-PimageReal=yes] [-PimagePlace=NEWDIR] [-PimageReleaseToo=yes].", "ImageRehearsal") { emptyList() }.configure {
    fun given(name: String) = providers.gradleProperty(name).orNull.orEmpty()
    val (checkout, place) = imageCheckout to given("imagePlace")
    val words = listOf(requireNotNull(gradle.gradleHomeDir), given("imageForm").ifEmpty { "{}" }, given("imageReal"), given("imageReleaseToo"), given("imageRevision").ifEmpty { "0".repeat(40) })
    doFirst {
        if (place.isEmpty()) clear(temporaryDir) // and it is made again as soon as somebody asks for it
        args(listOf(checkout, place.ifEmpty { "$temporaryDir/run" }) + words)
    }
}
