// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.gradle.erofs.localimage

import java.io.File
import org.junit.jupiter.api.Test
import org.lumen.gradle.modelText
import org.lumen.gradle.modelsOf
import org.lumen.imageplan.imageanswers.IMAGE_DISK_MIB
import org.lumen.imageplan.systemlayer.layerImageUuid

// What an image is ordered as, and which images somebody means, as texts: no image and no packer.
private const val BUILD = "202612170949"
private const val OWN = "2c1d0e9f-8a7b-4c6d-9e5f-4a3b2c1d0e9f"
private const val SEED = "7a6b5c4d-3e2f-4d1c-8b9a-0f1e2d3c4b5a"
private val BASE = "a".repeat(64)
private val OTHER = "d".repeat(64)

private fun refused(text: String, block: () -> Unit) {
    val error = runCatching(block).exceptionOrNull()
    check(error is IllegalArgumentException && error.message.orEmpty().startsWith(text)) { "expected '$text', got $error" }
    println("  REFUSED ${error.message}")
}

/** What some models say about their images, `model|key|value`. */
private val MODELS = """
    g0111|recipe|neutral
    g0111|base|arm64
    g0111|tag|x50-{v}-pub
    g0111|uuid|lumen-x50:{tag}:{bid}:{base_sha256}
    g0111|epoch|1230768000
    g0111|budget|2500000000
    g0082|base|arm64
    g0082|tag|z9x-{v}
    g0082|uuid|lumen-x50:{tag}:{bid}:{base_sha256}
    g0082|epoch|1230768000
    g0082|budget|2500000000
    g0063|uuid|lumen-{TAGP}:{tag}:{bid}:{base_sha256}
    g0063|word.TAGP|rs20plus
    g0063|tag|{TAGP}-{v}
    g0063|epoch|{bidepoch}
    g0063|budget|2500000000
    g0114|uuid|lumen-{TAGP}:{tag}:{bid}:{base_sha256}
    g0114|word.TAGP|rs30ultra-g0114
    g0114|tag|{TAGP}-{v}-pub
    g0114|epoch|{bidepoch}
    g0114|budget|3072716800
    g0130|tag|hb-{v}-release
    g0130|uuid|lumen-hb:{tag}:{base_sha256}
    g0130|epoch|{bidepoch}
    g0058|recipe|neutral
    g0058|uuid|$OWN
    g0058|epoch|{bidepoch}
    g0058|word.hash_seed|$SEED
    g0058|word.reserve|67108864
""".trimIndent()
private fun models(rows: String = MODELS, container: String = "erofs") = modelsOf(rows.lines().map { it.split('|', limit = 3) }.filter { it.size == 3 }.groupBy { it[0] }.mapValues { (id, own) -> modelText(id, mapOf("image_fs" to container), own.associate { it[1] to it[2] }) })

private fun image(model: String, base: String = BASE, models: String = MODELS, container: String = "erofs", version: String = "0.0.0", build: String = BUILD, file: String = base) =
    LocalImage.of(models(models, container)[model], version, build, base, file)

class LocalImageTest {
    /**
     * The UUID and the time that the recipe of a model gives an image. The vectors are not from this code: they were worked
     * out by hand for version 0.0.0 and this build id, and Python made the UUID of the text.
     */
    @Test fun facts() {
        val one = "c".repeat(64)
        val other = "b".repeat(64)
        for ((model, base, text, uuid) in listOf(
            listOf("g0111", one, "lumen-x50:x50-0.0.0-pub:202612170949:$one", "f669a662-592b-5ebc-82f1-1abc08aba389"),
            listOf("g0082", one, "lumen-x50:z9x-0.0.0:202612170949:$one", "85fbb673-ad88-52a0-8621-dcaf65b103de"),
            listOf("g0063", one, "lumen-rs20plus:rs20plus-0.0.0:202612170949:$one", "fdd5e5a4-cea2-5afa-af58-ca947b05267c"),
            listOf("g0114", other, "lumen-rs30ultra-g0114:rs30ultra-g0114-0.0.0-pub:202612170949:$other", "fe18e223-c135-500f-ba2a-6086855878af"),
            // This one has no build id in its name.
            listOf("g0130", other, "lumen-hb:hb-0.0.0-release:$other", "0bef1f03-289f-52ed-9481-48e7d2617194"))) {
            val made = image(model, base)
            check(made.stamp.source == text && made.stamp.uuid == uuid) { "${made.stamp.source} ${made.stamp.uuid}, expected $text $uuid" }
            // It is called after the recorded image, whatever file is read for it.
            check(image(model, base, file = OTHER).run { stamp.uuid == uuid && stamp.source == text && baseFile == OTHER && this.base == base })
            println("  UUID ${made.stamp.uuid} ${made.stamp.source}")
        }
        // Not ASCII: the bytes are UTF-8, as in Python.
        check(layerImageUuid("\u00fc") == "b704e3d7-b35f-5eed-b433-38a8f4dcac1c") { layerImageUuid("\u00fc") }

        // The time is fixed, or the one of calendar.timegm for the build id.
        check(image("g0111").run { stamp.epoch == 1230768000L && budget == 2_500_000_000L && !ext4 && !clusters })
        check(image("g0114").run { stamp.epoch == 1797500940L && budget == 3_072_716_800L })
        check(image("g0063", build = "202402292359").stamp.epoch == 1709251140L)
        for (build in listOf("202613170949", "202602290949", "202612172460", "lumen")) refused("BLOCKED: [image] of g0063: the build id $build is no time") { image("g0063", build = build) }

        // With ext4 the model has the UUIDs themselves.
        image("g0058", container = "ext4").run { check(ext4 && stamp.uuid == OWN && stamp.hashSeed == SEED && reserve == 67108864L && stamp.source == null && budget == 2_500_000_000L) }
        fun changed(from: String, to: String) = MODELS.replace(from, to).also { check(it != MODELS) }
        refused("BLOCKED: [image] of g0058: the image has erofs, and its uuid is that of an ext4 image") { image("g0058") }
        refused("BLOCKED: [image] of g0111: the image has ext4, and its uuid is a text") { image("g0111", container = "ext4") }
        refused("BLOCKED: [image] of g0058: the reserve is missing, and an ext4 image needs whole blocks") { image("g0058", container = "ext4", models = changed("g0058|word.reserve|67108864", "")) }
        refused("BLOCKED: [image] of g0058: an ext4 image needs a hash seed") { image("g0058", container = "ext4", models = changed("g0058|word.hash_seed|$SEED\n", "")) }
        refused("BLOCKED: [image] of g0058: the reserve is {free}, which is no number of bytes") { image("g0058", container = "ext4", models = changed("67108864", "{free}")) }
        refused("BLOCKED: [image] of g0058: the reserve is 33554433, and an ext4 image needs whole blocks") { image("g0058", container = "ext4", models = changed("67108864", "33554433")) }
        refused("BLOCKED: [image] of g0058: an ext4 image needs a hash seed, and another one than the uuid") { image("g0058", container = "ext4", models = changed(SEED, OWN)) }
        refused("BLOCKED: [image] of g0058: the time needs more than the 32 bits of an old kernel") { image("g0058", container = "ext4", models = changed("g0058|epoch|{bidepoch}", "g0058|epoch|4294967295")) }

        refused("BLOCKED: [image] of g0111: nobody says which time the image has") { image("g0111", models = changed("g0111|epoch|1230768000\n", "")) }
        refused("BLOCKED: [image] of g0111: nobody says what the uuid of the image is") { image("g0111", models = changed("g0111|uuid|lumen-x50:{tag}:{bid}:{base_sha256}\n", "")) }
        refused("BLOCKED: [image] of g0063: nobody says what the time {day} is") { image("g0063", models = changed("{bidepoch}", "{day}")) }
        refused("BLOCKED: devices/g0111/model.toml: [image] budget is {size}") { image("g0111", models = changed("budget|2500000000", "budget|{size}")) }
        for ((name, reason) in listOf("lumen-{WORD}" to "BLOCKED: [image] of g0111: nobody says what {WORD} is in the UUID", "neutral {env:TAG|none}" to "BLOCKED: [image] of g0111: neutral {env:TAG|none} cannot be the name of an image", "a b" to "BLOCKED: [image] of g0111: a b cannot be the name of an image"))
            refused(reason) { image("g0111", models = changed("lumen-x50:{tag}:{bid}:{base_sha256}", name)) }
        check(LocalImage.baseOf(models()["g0082"]) == "arm64")
        refused("BLOCKED: [image] of g0130: it has no base") { LocalImage.baseOf(models()["g0130"]) }

        // The room for an image: what a small project says it has, or else the disk itself.
        val here = File(".").absoluteFile
        check(imageNoRoom(here, IMAGE_DISK_MIB) == null && imageNoRoom(here, 13277) == "It has 13277 MiB of free disk, and one image needs 14336")
        check(imageNoRoom(here).let { it == null || it.endsWith(" MiB of free disk, and one image needs 14336") })
    }

    /** Which images the words of a person mean. */
    @Test fun selection() {
        fun model(id: String, brand: String, recipe: String, line: String? = null, decision: String = "OPEN") =
            id to modelText(id, mapOf("brand" to brand, "vendor_firmware" to "v1.2.99 v1.3.38") + if (line == null) emptyMap<String, String>() else mapOf("family" to "horse"), mapOf("recipe" to recipe), line, decision)
        val all = ImageSelection(modelsOf(mapOf(model("g0001", "xgimi", "x50", "big"), model("g0002", "xgimi", "z9x", "bigger"), model("kd11cn", "jmgo", "x50", decision = "LIVE_ONLY"),
            model("g0153", "dangbei", "rs30", "big", "HOLD"), "g0092" to modelText("g0092", mapOf("image" to "none")))))
        fun many(names: String? = null, family: String? = null, brand: String? = null, every: Boolean = false) = all.many(names, family, brand, every).joinToString(" ")
        fun same(found: String, wanted: String) = check(found == wanted) { "$found, expected $wanted" }
        // A model has one image, however many stocks it has.
        same("${all.one("g0001")} ${all.one("G0001")} ${all.one("kd11cn")}", "g0001 g0001 kd11cn")
        same(many("g0002, g0001,g0002"), "g0002 g0001")
        same(many(every = true), "g0001 g0002 kd11cn")
        check(all.every().joinToString(" ") == many(every = true))
        // A family is a recipe, a line or what the stock calls itself, and all words have to fit.
        same("${many(family = "x50")} | ${many(family = "bigger")} | ${many(family = "horse")}", "g0001 kd11cn | g0002 | g0001 g0002")
        same(many(family = "x50", brand = "jmgo"), "kd11cn")
        refused("BLOCKED: say which images") { many() }
        refused("BLOCKED: the registry has no model g0093. It has g0001, g0002, g0153, kd11cn") { all.one("g0093") }
        refused("BLOCKED: g0092 is in preparation and has no image yet. ./gradlew :image-plan:modelGaps -Pmodel=g0092 says what it lacks") { all.one("g0092") }
        for (held in listOf({ all.one("g0153") }, { many("g0001,g0153") }, { many("g0153") })) refused("BLOCKED: g0153 is on hold, no image is made of it") { held() }
        refused("BLOCKED: the registry has no family rs99, only big, bigger, horse, rs30, x50, z9x") { many(family = "rs99") }
        refused("BLOCKED: the registry has no brand sony") { many(brand = "sony") }
        refused("BLOCKED: no model of the registry fits all of these words") { many(family = "z9x", brand = "jmgo") }
        refused("BLOCKED: no model of the registry fits all of these words") { many(family = "rs30") } // its only model is on hold
    }
}
