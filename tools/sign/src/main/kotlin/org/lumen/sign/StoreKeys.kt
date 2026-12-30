// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.nio.file.Path
import java.security.cert.X509Certificate
import org.lumen.imageplan.packsign.SignCertificate
import org.lumen.imageplan.systemlayer.LayerManifest

/**
 * Which key may sign what for Lumen Store. This is said by the program itself, so a change of main alone gives no key to a package of another kind: the key of the modules, whose certificate is [module],
 * signs the packages of modules and the lists, and the platform key of a model signs its Lumen Core and nothing else.
 */
internal class StoreKeys(val module: String, private val rules: SigningRules) {
    /** Refuses a [question] with the certificate of another key. For a model the place of its key says enough, see [places]. */
    fun requireKey(question: Question) {
        need(question.kind != QuestionKind.STORE || question.model == MODULES) { "the lists of the Store have the key of the modules" }
        need(question.model != MODULES || question.certificate == module) { "the key of the modules has the certificate $module" }
    }

    /** Where the key lies for the packages of [model], below the folder of all keys: that of the modules is known by its certificate alone, whatever its folder is called. */
    fun places(model: String): List<String> = if (model == MODULES) listOf("*", "*/*") else listOf("${(rules.models[model] ?: throw Refused("$model has no row in keys.tsv")).folder.takeIf { it != "." }?.let { "$it/" }.orEmpty()}platform")

    /** That the package [file] is one that the key for [model] may sign, and that it is what its [name] says. */
    fun requireOwn(model: String, name: String, file: Path) {
        val said = LayerManifest.identity(file) ?: throw Refused("it is no package")
        need(if (model == MODULES) said.owner.startsWith(OF_MODULES) && said.owner !in OTHERS else said.owner in CORES) { "the key ${if (model == MODULES) "of the modules" else "of $model"} signs no ${said.owner}" }
        val (code, of) = checkNotNull(Regex(FILE).matchEntire(name)).groupValues.let { it[2] to it[3] }
        need("${said.code}" == code && of == (if (model == MODULES) "" else model)) { "it is ${said.owner} ${said.code}, and its name says something else" }
    }

    companion object {
        /** In the place of a model: what is signed with the key of the modules. */
        const val MODULES = "modules"
        const val V3 = "v3/catalog.json"
        const val V4 = "v4/catalog.json"
        /** The name of a package: the entry, the version code, and for a Lumen Core the model. */
        const val FILE = "([a-z][a-z0-9-]{1,39}?)-([1-9][0-9]{0,8})(?:-([a-z][a-z0-9]{2,16}))?\\.apk"
        private const val OF_MODULES = "org.lumen.module."
        /** The network control has the name of a module and the key of its projector: it steers it as the remote does. */
        private val OTHERS = setOf("org.lumen.module.netapi")
        private val CORES = setOf("org.lumen.projector", "org.lumen.x50.projector")

        /** keys/public/lumen-module.x509.pem, which lies in the jar. */
        private val own by lazy { SignCertificate.pem(checkNotNull(StoreKeys::class.java.getResourceAsStream("/lumen-module.x509.pem")) { "the signer lacks the certificate of the modules" }.use { it.readBytes() }) }
        val certificate: X509Certificate get() = own.x509
        val packed by lazy { StoreKeys(own.sha256, SigningRules.packed) }
    }
}
