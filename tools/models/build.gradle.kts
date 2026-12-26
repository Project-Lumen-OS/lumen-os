// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// tools/models: what every projector model is, out of the files of devices/ and vendors/ (devices/README.md). Nothing else reads them.
//   ./gradlew models          the model codes and the names that users see
//   ./gradlew :models:check   the tests of the reader. Whether the real models hold together is asked by :image-plan:modelTables, a part of guards
// image-plan compiles the same sources into its own classes, because no part of an image waits for a library of this build.
plugins { id("lumen.kotlin") }

tasks.register<JavaExec>("models") {
    group = "help"
    description = "The model codes and the names that users see."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "org.lumen.models.ModelsKt"
    args(rootDir)
}
