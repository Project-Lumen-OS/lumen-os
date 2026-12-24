// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.systemlayer

import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/** What the update client of the HB family gets from data files: its properties for one channel and the certificates that it trusts. */
internal object LayerEditUpdate {
    private const val RELEASES = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x-hb/update-"
    private const val PUBLISHED = "hb-nogms"
    private val channels = setOf(PUBLISHED, "hb-test")

    /** The partitions that an update copies. Neither the boot loader nor vbmeta is one of them. */
    private val properties = listOf(
        "ro.product.ab_ota_partitions" to "armfw,boot,bootdata,dtbo,optee,tvconfig,tvservice,vbmeta_system",
        "ro.lumen.ota.last_copy" to "xgimiconfig",
        "ro.lumen.ota.gate" to "1",
        "ro.lumen.ota.device" to "hb",
        "ro.lumen.ota.manifest_url" to "$RELEASES$PUBLISHED.json",
    )
    private val certificates = listOf("ota.x509.pem", "ota_next.x509.pem")
    private const val BEGIN = "-----BEGIN "
    private const val KEY_BITS = 4096
    private const val MAX_PEM = 1 shl 16

    /** What is wrong with a [channel]. The device, its certificates and its address stand here and in the pinned files, so an update of another device is new code. */
    fun unknown(channel: String): String? = "update properties: unknown channel $channel".takeIf { channel !in channels }

    /** The lines of [file], which has to hold exactly the ones above in their order, with the manifest of [channel]. */
    fun channel(file: ByteArray, channel: String): List<String> {
        val rows = layerRows("update properties", file).map { (_, line) -> line }
        layerDemand(rows == properties.map { (key, value) -> "$key=$value" }) { "update properties: other keys, order or values" }
        unknown(channel)?.let(::layerRefuse)
        return rows.dropLast(1) + "${properties.last().first}=$RELEASES$channel.json"
    }

    /** Two different RSA-4096 certificates, stored and in this order. */
    fun certificates(archive: ByteArray): List<X509Certificate> {
        val name = "update certificates"
        val own = read(name, archive)
        layerDemand(own.map { it.first.name } == certificates) { "$name: other entries" }
        layerDemand(own.all { (entry, pem) -> entry.method == ZipEntry.STORED && pem.startsWith("${BEGIN}CERTIFICATE-----") && pem.split(BEGIN).size == 2 }) { "$name: not one stored certificate in each entry" }
        val ours = own.map { (_, pem) -> certificate(name, pem) }
        for (one in ours) layerDemand((one.publicKey as? RSAPublicKey)?.modulus?.bitLength() == KEY_BITS) { "$name: not RSA with $KEY_BITS bits" }
        layerDemand(ours[0] != ours[1]) { "$name: twice the same" }
        return ours
    }

    /** The same, and none of them is in [base], the archive that they replace. The base trusts the public test key of Android. */
    fun certificates(archive: ByteArray, base: ByteArray) {
        val ours = certificates(archive)
        val old = read("base certificates", base).map { (_, pem) -> certificate("base certificates", pem) }
        layerDemand(old.isNotEmpty() && ours.none(old::contains)) { "update certificates: one of the base" }
    }

    private fun read(name: String, archive: ByteArray): List<Pair<ZipEntry, String>> = try {
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            generateSequence { zip.nextEntry }.map { entry ->
                val pem = zip.readNBytes(MAX_PEM + 1)
                layerDemand(pem.size <= MAX_PEM) { "$name: ${entry.name} is too long" }
                entry to pem.toString(Charsets.ISO_8859_1)
            }.toList()
        }
    } catch (_: IOException) {
        layerRefuse("$name: not a readable archive")
    }

    private fun certificate(name: String, pem: String): X509Certificate = try {
        CertificateFactory.getInstance("X.509").generateCertificate(pem.byteInputStream(Charsets.ISO_8859_1)) as X509Certificate
    } catch (_: GeneralSecurityException) {
        layerRefuse("$name: no certificate")
    }
}
