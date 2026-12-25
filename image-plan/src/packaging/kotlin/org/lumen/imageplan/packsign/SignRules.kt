// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan.packsign

import org.lumen.imageplan.systemlayer.LayerFiles
import org.lumen.imageplan.systemlayer.LayerInput
import org.lumen.imageplan.systemlayer.LayerSigner
import org.lumen.imageplan.systemlayer.LayerTables

/** What layer/signing.tsv says about the images of one [model], with the public certificates of the checkout behind it. No key is needed or known here. */
internal class SignRules(private val tables: LayerTables, private val files: LayerFiles, private val model: String) {
    private val rows = tables.signers(tables.models.getValue(model).recipe).associateBy { it.found }
        .also { signNeed(it.isNotEmpty()) { "layer/${LayerTables.SIGNING} has no row for ${tables.models.getValue(model).recipe}, so nobody has said how an image of $model is signed" } }

    private fun read(file: String) = SignCertificate.pem(files.read(LayerInput(file)))
    /** The certificate that a file of each role has afterwards. */
    val certificates: Map<String, SignCertificate> = rows.values.filter { it.found != LayerSigner.MODULE && it.role != null }.associate { it.role!! to it.certificate(model)!! }.toSortedMap().mapValues { read(it.value) }
    /** What is signed anew with which role: null if a package with this [certificate] stays as it is. */
    fun role(certificate: SignCertificate): String? = (rows[certificate.sha256] ?: throw SignRefused("the certificate $certificate, which layer/${LayerTables.SIGNING} does not know")).role
    /** The role of a package of Lumen OS, which has no signature yet. */
    val own: String = rows.getValue(LayerSigner.UNSIGNED).role!!

    private val modules = rows.getValue(LayerSigner.MODULE)
    /** The role of a module in an order, null if it stays as it is because no package in it changes. */
    fun module(changes: Boolean): String? = modules.role!!.takeIf { changes || it == LayerSigner.RELEASE }?.let { if (it == LayerSigner.CHANGED) LayerSigner.RELEASE else it }
    /** The keys of the module [name], if it gets its own ones. Otherwise the ones that it has stay. */
    fun keys(name: String): SignKeys? = modules.certificate(model, name)?.let { file -> SignKeys(read(file).sha256, files.read(LayerInput(file.removeSuffix(LayerSigner.CERTIFICATE) + LayerSigner.PAYLOAD_KEY))) }

    /** Certificates that nothing in a signed image may have, by their owner: those that give way to ours, and those of every other model. */
    val gone: Map<String, String> = rows.values.filter { it.role != null && it.found != LayerSigner.UNSIGNED && it.found != LayerSigner.MODULE }.associate { it.found to it.what }
    private val foreign: Map<String, String> by lazy {
        val own = certificates.values.map { it.sha256 }.toSet()
        (tables.models.values - tables.models.getValue(model)).flatMap { other -> tables.signers(other.recipe).filter { it.found != LayerSigner.MODULE }.mapNotNull { it.certificate(other.id) }.distinct().filter(files::knows).map { read(it).sha256 to "the key of ${other.id}" } }.toMap() - own
    }

    /** The last question about a finished tree, which the proof of each single file cannot answer: whether one was forgotten. */
    fun require(seen: SignSeen) {
        fun ask(certificate: SignCertificate?, where: String) {
            signNeed(certificate != null) { "$where has no signature" }
            (gone[certificate!!.sha256] ?: foreign[certificate.sha256])?.let { throw SignRefused("$where is signed by $it") }
        }
        ask(seen.certificate, if (seen.kind == SignSeen.APK) "it" else "its container")
        for ((path, certificate) in seen.inner) ask(certificate, "the package $path in it")
    }

    /** Every file of the checkout behind the certificates, for whoever asks later whether an image is still the one of its inputs. */
    fun files(): List<String> = rows.values.filter { it.found != LayerSigner.MODULE }.mapNotNull { it.certificate(model) }.distinct().sorted()
}

/** The table by which Android gives a package its place in the policy: by the certificate, written out in full. Only our build knows which one that is, so nobody signs this file or sends it anywhere. */
internal object SignSeinfo {
    const val PLACE = "etc/selinux/plat_mac_permissions.xml"
    private const val PLATFORM = "platform"
    private val signer = Regex("(signature=\")([0-9a-fA-F]+)(\")")

    /** The same table of another partition. It can name whomever it wants, but nobody whose certificate gives way: then its row would be about no package any more. */
    fun requireOther(text: String, rules: SignRules) = signer.findAll(text).map(::certificate).firstOrNull { it.sha256 in rules.gone }.let { signNeed(it == null) { "it names the certificate $it, which gives way to another one, and only $PLACE is written anew" } }

    fun signed(text: String, rules: SignRules): String {
        signNeed(signer.findAll(text).count { rules.role(certificate(it)) == PLATFORM } == 1) { "the platform certificate has to stand in it once" }
        return signer.replace(text) { found -> rules.role(certificate(found))?.let { "${found.groupValues[1]}${hex(rules.certificates.getValue(it).der)}${found.groupValues[3]}" } ?: found.value }
    }

    private fun certificate(found: MatchResult) = found.groupValues[2].let { text -> signNeed(text.length % 2 == 0) { "a damaged certificate" }; SignCertificate(java.util.HexFormat.of().parseHex(text)) }
}
