// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.ota

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.packsign.SignKey
import org.lumen.release.Refused
import org.lumen.release.Wave
import org.lumen.release.hex
import org.lumen.release.sha256

/** What may go out, asked of small images: a sound one of each kind passes, and each planted fault is named and nothing beside it. */
class FinishedImageTest {
    @TempDir lateinit var dir: Path

    private fun ask(checkout: SmallCheckout, model: String, image: MadeImage): FinishedImage = FinishedCheck(checkout.root, checkout.models, checkout.wave, MadeImage::read).ask(checkout.models[model], image.write().file)

    @Test fun `a sound image of each kind passes`() {
        for ((model, version) in listOf("g0111" to "1.0.10-beta36", "g0109" to "1.0.10-beta16", "g0082" to "1.1.0-beta20", "g0130" to "1.0.10-beta41", "g0155" to "1.0.10-beta23", "g0058" to "1.0.11-beta1")) {
            val checkout = SmallCheckout(dir.resolve(model), model)
            val image = MadeImage(dir.resolve("$model/image"), checkout, model, version)
            val said = ask(checkout, model, image)
            assertThat(said.content.sha256).isEqualTo(sha256(image.file).hex())
            assertThat(said.notes.any { "health services of the vendor" in it }).isEqualTo(model != "g0109")
        }
    }

    /** On a projector with one half nobody but the image itself counts its starts. */
    @Test fun `a gate that cannot take back on one half`() {
        var number = 0
        fun wrong(plant: MadeImage.() -> Unit) = dir.resolve("half${number++}").let { place -> SmallCheckout(place, "g0058").let { checkout -> assertThrows<Refused> { ask(checkout, "g0058", MadeImage(place.resolve("image"), checkout, "g0058", "1.0.11-beta1").apply(plant)) }.message } }
        for (plant in listOf<MadeImage.() -> Unit>({ files.remove("system/etc/init/lumen_areas.rc") }, { edit("system/etc/init/lumen_areas.rc", "on init\n", "on boot\n") }, { edit("system/etc/init/lumen_areas.rc", "lumen_ota.sh early", "lumen_ota.sh count") }, { edit("system/etc/init/lumen_areas.rc", "    start lumen_ota_watch\n", "") }, { edit("system/etc/lumen/ota_gate.conf", "hal=areas", "hal=aidl") }))
            assertThat(wrong(plant)).contains("gate: /system/etc/init/lumen_areas.rc does not count and watch from init on")
        assertThat(wrong { files["system/etc/security/otacerts.zip"] = zip("ota.x509.pem" to Keys.updates.pem, "ota_next.x509.pem" to Keys.updatesNext.pem) }).contains("the one update certificate of the model")
    }

    /** The point that has to say no, a word of its answer, and the fault. */
    private class Fault(val point: String, val word: String, val plant: MadeImage.() -> Unit)

    private val faults = listOf(
        Fault("receipt", "a checking build") { without("release-candidate") },
        Fault("receipt", "not about g0111") { without("model"); receipt += listOf("model", "g0100") },
        Fault("signed", "says unsigned") { receipt += listOf("unsigned", "The files of the base are not signed.") },
        Fault("signed", "no signed table") { without("signed") },
        Fault("signed", "the platform certificate of the receipt") { without("signed-by"); receipt += listOf("signed-by", "platform", "c".repeat(64)) },
        Fault("signed", "names no signed file") { without("signed-file") },
        Fault("signed", "is not the file that was signed") { receipt += listOf("signed-file", MadeImage.VIEWER, "a".repeat(64), "e".repeat(64)) },
        // the digest in front of the signature is no proof
        Fault("signed", "is not the file that was signed") { receipt += listOf("signed-file", MadeImage.VIEWER, sha256(files.getValue(MadeImage.VIEWER)).hex(), "e".repeat(64)) },
        Fault("signed", "is not in the image") { receipt += listOf("signed-file", "system/app/Gone/Gone.apk", "a".repeat(64), "e".repeat(64)) },
        Fault("signers", "has no signature") { files["system/app/Raw/Raw.apk"] = pack("org.example.raw", null) },
        Fault("signers", "cannot be read") { files[MadeImage.VIEWER] = pack("com.android.htmlviewer", Keys.foreign).also { all -> val at = String(all, Charsets.ISO_8859_1).indexOf("htmlviewer"); all[at] = 'H'.code.toByte() } },
        Fault("signers", "certificate of the AOSP tests") { files[MadeImage.VIEWER] = pack("com.android.htmlviewer", Keys.aosp) },
        Fault("signers", "has the certificate platform of devices/g0100") { files[MadeImage.VIEWER] = pack("com.android.htmlviewer", Keys.foreign) },
        Fault("signers", "not signed with the platform key") { files["system/app/LumenFiles/LumenFiles.apk"] = pack("org.lumen.files", stranger) },
        Fault("signers", "does not name the platform certificate") { files["system/etc/selinux/plat_mac_permissions.xml"] = "<policy/>".toByteArray() },
        Fault("signers", "names the platform certificate of the AOSP tests") { files["system/etc/selinux/plat_mac_permissions.xml"] = (Keys.platform.certificate.der.hex() + Keys.aosp.certificate.der.hex().uppercase()).toByteArray() },
        // One of each kind of rule. The cases of image-plan/policy have the others.
        Fault("POLICY adb-key", "/system/system_ext/etc/build.prop:1 \"ro.adb.secure=0\", wanted 1") { edit("system/system_ext/etc/build.prop", "ro.adb.secure=1", "ro.adb.secure=0") },
        Fault("POLICY adb-port", "service.adb.tcp.port=5555") { properties["service.adb.tcp.port"] = "5555" },
        Fault("POLICY adb-set", "under \"on boot\"") { files["system/etc/init/lumen_test.rc"] = "on boot\n    setprop service.adb.tcp.port 5555\n".toByteArray() },
        Fault("POLICY adb-keys", "/system/product/etc/security/adb_keys") { files["system/product/etc/security/adb_keys"] = "key".toByteArray() },
        Fault("POLICY version-code", "wanted 1001036") { properties["ro.lumen.version_code"] = "0" },
        Fault("POLICY device-file", "the place of the Codec2 store") { files["system/system_ext/lib/libcodec2store.so"] = ByteArray(0) },
        Fault("POLICY device-file", "has a content") { files["system/lib/libcodec2_soft_common.so"] = "code".toByteArray() },
        Fault("POLICY store-app", "is $storeApp") { files["system/app/Play/Play.apk"] = pack(storeApp, stranger) },
        Fault("version", "the receipt 1.0.10-beta36") { properties += mapOf("ro.lumen.version" to "1.0.10-beta35", "ro.lumen.version_code" to "1001035", "ro.lineage.display.version" to "1.0.10-beta35 (kmuradoff)") },
        Fault("version", "ro.lumen.source_commit=null") { properties -= "ro.lumen.source_commit" },
        Fault("version", "ro.lumen.models=G0100") { properties["ro.lumen.models"] = "G0100" },
        Fault("film key", "shows no posters") { files[MadeImage.HOME] = pack("org.lumen.home", Keys.platform) },
        Fault("film key", "belongs to Lumen Home alone") { files[MadeImage.VIEWER] = pack("com.android.htmlviewer", stranger, files = listOf("assets/tmdb_key")) },
        Fault("empty_dir", "the image has no such folder") { folders.clear() },
        Fault("gate", "ro.lumen.ota.gate=0") { properties["ro.lumen.ota.gate"] = "0" },
        Fault("gate", "no /system/etc/init/lumen_ota.rc") { files -= "system/etc/init/lumen_ota.rc" },
        Fault("gate", "no service lumen_ota_health") { edit("system/etc/init/lumen_ota.rc", "service lumen_ota_health ", "service lumen_ota_wealth ") },
        Fault("gate", "does not wait for the end of the start") { edit("system/etc/init/lumen_ota.rc", "on property:sys.boot_completed=1 &&", "on property:sys.boot_completed=2 &&") },
        Fault("gate", "no /system/etc/lumen/lumen_ota.sh") { files -= "system/etc/lumen/lumen_ota.sh" },
        Fault("gate", "no /system/etc/lumen/lumen_ota_hal.sh") { files -= "system/etc/lumen/lumen_ota_hal.sh" },
        Fault("gate", "does not go back from a bad one") { edit("system/etc/lumen/lumen_ota.sh", "  restart lumen-ota-rollback\n", "") },
        Fault("gate", "ota_gate.conf") { files -= "system/etc/lumen/ota_gate.conf" },
        Fault("gate", "does not say what ends a start") { edit("system/etc/lumen/ota_gate.conf", "last=restart", "last=recovery") },
        Fault("gate", "nobody watches a start that never completes") { files -= "system/etc/init/lumen_escape.rc" },
        Fault("gate", "nobody watches a start that never completes") { files -= "system/etc/lumen/lumen_escape.sh" },
        Fault("gate", "nobody watches a start that never completes") { edit("system/etc/init/lumen_escape.rc", "on post-fs-data", "on property:sys.lumen.never=1") },
        Fault("privileged", "has no word about ${MadeImage.PRIVILEGED}") { files["system/etc/permissions/privapp-lumen.xml"] = MadeImage.words("org.lumen.home", "android.permission.INTERNET") },
        // Android reads the list of another partition for nobody.
        Fault("privileged", "com.android.tv.settings") { files -= "system/system_ext/etc/permissions/privapp-ext.xml"; files["system/etc/permissions/other.xml"] = MadeImage.words("com.android.tv.settings", MadeImage.PRIVILEGED) },
        Fault("certificates", "no /system/etc/security/otacerts.zip") { files -= "system/etc/security/otacerts.zip" },
        Fault("certificates", "not exactly the two") { files["system/etc/security/otacerts.zip"] = zip("ota.x509.pem" to Keys.updates.pem) },
        Fault("certificates", "not exactly the two") { files["system/etc/security/otacerts.zip"] = zip("ota.x509.pem" to Keys.otherUpdates.pem, "ota_next.x509.pem" to Keys.updatesNext.pem) },
        // the updater holds a channel to the first one
        Fault("certificates", "the one in use first") { files["system/etc/security/otacerts.zip"] = zip("ota_next.x509.pem" to Keys.updatesNext.pem, "ota.x509.pem" to Keys.updates.pem) },
        Fault("google", "/system/product/etc/sysconfig/google.xml belongs to the services of Google") { files["system/product/etc/sysconfig/google.xml"] = "<config/>".toByteArray() },
    )

    @Test fun `each fault is named and nothing beside it`() {
        val checkout = SmallCheckout(dir, "g0111")
        for ((index, fault) in faults.withIndex()) {
            val image = MadeImage(dir.resolve("$index"), checkout, "g0111", "1.0.10-beta36").apply(fault.plant)
            val said = assertThrows<Refused>("${fault.point}: ${fault.word}") { ask(checkout, "g0111", image) }.message!!.lines().drop(1)
            assertWithMessage("${fault.point}: ${fault.word} in $said").that(said.isNotEmpty() && said.all { it.startsWith("  ${fault.point}") } && said.any { fault.word in it }).isTrue()
        }
    }

    @Test fun `only the image of its receipt is looked at`() {
        val checkout = SmallCheckout(dir, "g0111")
        val image = MadeImage(dir.resolve("image"), checkout, "g0111", "1.0.10-beta36").write()
        val check = FinishedCheck(checkout.root, checkout.models, checkout.wave, MadeImage::read)
        Files.write(image.file, Files.readAllBytes(image.file).also { it[0]++ })
        refused("the image is not the one that it was written for") { check.ask(checkout.models["g0111"], image.file) }
        Files.delete(image.file.resolveSibling(Receipt.FILE))
        refused("no summary.tsv beside the image") { check.ask(checkout.models["g0111"], image.file) }
    }

    /** A model with updates whose next version goes out as Lumen OS Live alone. */
    @Test fun `an image of Lumen OS Live alone offers no installation for good`() {
        val checkout = SmallCheckout(dir, "g0155")
        checkout.write(Wave.FILE, "g0155\t-\t-\t1.0.10-beta48\tlive\t1\tyes\n")
        fun installer(value: String?): MadeImage.() -> Unit = { files["system/priv-app/LumenDsuInstall/LumenDsuInstall.apk"] = pack("org.lumen.dsuinstall", Keys.platform); if (value != null) properties["ro.lumen.dsu_install"] = value }
        val bare: MadeImage.() -> Unit = { files -= files.keys.filter { "lumen_ota" in it || "lumen_escape" in it || "ota_gate" in it || "otacerts" in it }; properties -= "ro.lumen.ota.gate" }
        var number = 0
        fun ask(version: String, change: MadeImage.() -> Unit) = ask(checkout, "g0155", MadeImage(dir.resolve("${number++}"), checkout, "g0155", version).apply(change))
        for (change in listOf<MadeImage.() -> Unit>({}, bare, installer("0"))) ask("1.0.10-beta48", change)
        for (value in listOf("1", null)) refused("offers the installation for good") { ask("1.0.10-beta48", installer(value)) }
        // another version of the same model takes updates
        ask("9.0.0-beta1", installer("1"))
        refused("gate: ") { ask("9.0.0-beta1", bare) }
    }

    @Test fun `a model that signs everything itself keeps no test key`() {
        val checkout = SmallCheckout(dir, "g0082")
        checkout.write("tools/sign/testcerts/testkey.x509.pem", stranger.pem)
        refused("certificate of the AOSP tests") { ask(checkout, "g0082", MadeImage(dir.resolve("image"), checkout, "g0082", "1.1.0-beta20").apply { files[MadeImage.VIEWER] = pack("com.android.htmlviewer", stranger) }) }
    }

    private companion object {
        val stranger = SignKey("somebody else")
        val storeApp = String(treeFile("devices/_image/bare_apps.tsv")).lines().last { it.isNotEmpty() && !it.startsWith("#") }.split('\t')[1]
    }
}
