// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.digest
import org.lumen.imageplan.packsign.SignCertificate
import org.lumen.imageplan.packsign.SignOrder
import org.lumen.imageplan.packsign.SignOrderRow
import org.lumen.imageplan.packsign.SignSeen
import org.lumen.imageplan.systemlayer.LayerSigner
import org.lumen.models.Table

/** The row of a model in keys.tsv: the [folder] of its keys, the [roles] that its packages may have, what becomes of its [modules], in the words of [LayerSigner], and its [brand] and [line], by which a run can name it. */
internal class ModelKeys(val folder: String, val roles: Set<String>, val modules: String, val brand: String, val line: String?)

/** What this computer knows about the models, because it has no checkout: keys.tsv, and which certificates of AOSP give way to which key, out of the recipes in signing.tsv. */
internal class SigningRules(keys: String, signing: String) {
    val models: Map<String, ModelKeys> = Table.read("keys.tsv", keys, "model", "keys", "packages", "modules", "brand", "line").by("model")
        .mapValues { (_, row) -> ModelKeys(row["keys"], row["packages"].split(',').toSet(), row["modules"], row["brand"], row.said("line")) }
    private val recipes = rows(signing).drop(2).filter { sha.matches(it[1]) }
    /** Every certificate that a base has. */
    private val known = recipes.map { it[1] }.toSet()
    private val roles: Map<String, String> = recipes.filter { it[3] != SignOrder.NONE }.associate { it[1] to it[3] }

    fun requireOwn(key: Key) = need(key.certificate.sha256 !in known) { "${key.pem} is a public AOSP key" }

    /** The role of the key that takes the place of this certificate in a model that is signed in full. Null for one that stays everywhere. */
    fun role(certificate: SignCertificate): String? { need(certificate.sha256 in known) { "the certificate $certificate is of nobody that a base knows" }; return roles[certificate.sha256] }

    companion object {
        val sha = Regex("[0-9a-f]{64}")
        val packed by lazy { SigningRules(resource("keys.tsv"), resource("signing.tsv")) }
        private fun rows(text: String) = text.lines().filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.split('\t') }
        private fun resource(name: String) = checkNotNull(SigningRules::class.java.getResourceAsStream("/$name")) { "the signer lacks $name" }.use { it.readBytes().decodeToString() }
    }
}

/** The name that a module has, which is also that of its keys. */
internal val SignOrderRow.module get() = path.substringAfterLast('/').substringBeforeLast('.')

/** An order.tsv for [model], in the form that [SignOrder] writes. The build works the same order out again when the files come back, so nothing in it is repaired here. */
internal class Order(file: Path, val model: String, rules: SigningRules) {
    val sha256: String
    val facts: Map<String, String>
    /** The certificate that a package of each role has afterwards. */
    val certificates: Map<String, String>
    val rows: List<SignOrderRow>
    val keys: ModelKeys = rules.models[model] ?: throw Refused("$model has no row in keys.tsv")

    init {
        val bytes = Files.readAllBytes(file)
        sha256 = digest(bytes)
        val text = bytes.decodeToString(throwOnInvalidSequence = true)
        need(text.endsWith("\n") && '\r' !in text) { "the order does not end with a line" }
        val lines = text.dropLast(1).split('\n').map { it.split('\t') }
        need(lines.first() == listOf(SignOrder.KIND, SignOrder.VERSION)) { "this is no order of the form ${SignOrder.KIND} ${SignOrder.VERSION}" }
        val at = lines.indexOf(SignOrder.header)
        need(at > 0) { "the order has no table" }
        val (certified, said) = lines.subList(1, at).partition { it.first() == "certificate" }
        need(said.map { it.first() } == FACTS && said.all { it.size == 2 && it[1].isNotEmpty() }) { "the order says ${said.joinToString(", ") { it.first() }}, and not ${FACTS.joinToString(", ")}" }
        facts = said.associate { it[0] to it[1] }
        need(facts["model"] == model) { "this is the order of ${facts["model"]}" }
        rows = lines.drop(at + 1).map(::row)
        val paths = rows.map { it.path }
        need(paths.isNotEmpty() && paths == paths.distinct().sorted()) { "the files of the order are not sorted, or one is there twice" }
        need(certified.all { it.size == 3 && SigningRules.sha.matches(it[2]) }) { "the order has a damaged certificate" }
        certificates = certified.associate { it[1] to it[2] }
        val roles = rows.flatMap { row -> row.inner.values + listOfNotNull(row.role.takeIf { row.kind == SignSeen.APK }) }.toSortedSet()
        need(certified.size == certificates.size && certificates.keys == roles) { "the order names the certificates of ${certificates.keys.joinToString()}, and its files need those of ${roles.joinToString()}" }
    }

    private fun row(cells: List<String>): SignOrderRow {
        need(cells.size == SignOrder.header.size) { "the order has a row of ${cells.size} columns" }
        val (path, kind, role, sha256, size) = cells
        fun ask(good: Boolean, why: () -> String) = need(good) { "$path: ${why()}" }
        fun role(name: String) = name.also { ask(it in keys.roles) { "$model signs with the key ${keys.roles.joinToString()} alone, not with $it" } }
        ask(plain(path)) { "this is no path in an image" }
        ask(kind == SignSeen.kind(path)) { "it is no $kind" }
        ask(SigningRules.sha.matches(sha256) && number.matches(size)) { "no SHA-256 with a size" }
        val inner = if (cells[5] == SignOrder.NONE) emptyMap() else cells[5].split(',').map { it.split('=') }.let { parts ->
            ask(kind != SignSeen.APK && parts.all { it.size == 2 && plain(it[0]) && it[0].endsWith(".apk") } && parts.distinctBy { it[0] }.size == parts.size) { "the packages in it are ${cells[5]}" }
            parts.associate { it[0] to role(it[1]) }
        }
        if (kind == SignSeen.APK) role(role) else {
            ask(role == if (keys.modules == LayerSigner.KEEPS) LayerSigner.KEEPS else LayerSigner.RELEASE) { "the role $role is not for a module of this model" }
            ask(keys.modules == LayerSigner.RELEASE || inner.isNotEmpty()) { "no package in it changes, so it does not belong into an order" }
        }
        return SignOrderRow(path, kind, role, sha256, size.toLong(), inner)
    }

    private companion object {
        val FACTS = listOf("model", "version", "buildId", "commit", "baseSha256", "reviewSha256")
        val number = Regex("[1-9][0-9]{0,11}")
        val word = Regex("[A-Za-z0-9_@+.-]+")
        fun plain(path: String) = path.split('/').all { word.matches(it) && it != ".." && it != "." }
    }
}
