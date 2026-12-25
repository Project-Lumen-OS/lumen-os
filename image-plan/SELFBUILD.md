# An image on a base of your own

The project does not give out the three Android bases that `inputs.lock` names. So everybody else builds one, and makes the image on it. An Android build does not repeat byte for byte, so your base has another SHA-256 than ours.
The image goes through the same steps, tables and questions, and every answer about it says `SELF_BUILD` with the SHA-256 of your base.

1. **Build the base** as [BASE.md](../docs/BASE.md) says. That needs Docker, 400 GB of disk and some hours.

   ```sh
   ./gradlew baseSources
   ./gradlew buildBase -Pbase=arm64 -PbaseOut=/big/arm64
   ```

2. **Make its records**, right after the build and as the same user: the times of the files are compared.

   ```sh
   ./gradlew :image-plan:baseRecords -PbaseName=arm64 -PbaseBuild=/big/arm64
   cp -r image-plan/build/base-records /big/my-arm64
   ```

   `-PbaseName` is the recorded base in whose place yours stands: `arm64` for the recipe `arm64`, `g0155` for `arm32`, `arm32` for `arm32-legacy`.
   The directory has `system.img`, the list of files of the Android build, `base.tsv`, which says what your base is, and the records about every node. It is all that an image needs. The task refuses a build whose lists, log, image and staged tree do not
   belong together.

3. **Make the image.**

   ```sh
   ./gradlew image -Pmodel=g0082 -Pbase=/big/my-arm64
   ```

   `reviewDraft` takes the same words. Its `delta.tsv` has every path that the image changes in your base. The rows of `reviews.tsv` are about the recorded base, so an image on another one always differs from them, and the build says where.

## What does not work

* **The recipes in `lineage/bases` are ahead of the recorded bases.** They have fixes built in that the step for an image still makes by itself, and it stops at a package that has them already. This ends with the
  next recorded bases. Until then build the base and the image from the revision `3efd3b41` of this repository, whose recipes are those of the recorded bases.
* The base has to be of the kind that the model needs: the same product and ABI. `layer/models.tsv` names the base of each model, `layer/bases.tsv` the product.
* If the layer asks for something that your base does not have, the build names the row of the recipe. Without our patches (`lineage/bases`) an image can be made and still not work on a projector. Nobody asks for them.
* The Play 6 (`g0058`) cannot stand on another base. Its layer has code that is compiled for the boot classes of the recorded one.
* Three packages of the base get fixes in their classes (`layer/base-fixes.tsv`, [tools/base_patch](../tools/base_patch/README.md)). They are written for the classes that the sources and patches of `lineage/bases` give. If yours are other ones, the task `baseFixes` names the package and stops.
* The image is unsigned, like every image here, and there is no step yet that signs it with your keys. The certificates and the address for updates in it are ours, and `ro.lumen.keys=release` is not true before it is signed.
* The version is always 0.0.0. A release stands on a recorded base.
* So far this way was only walked with a small synthetic build and with a recorded base in the place of a foreign one. Nobody has put an image on a base with really different bytes yet.
