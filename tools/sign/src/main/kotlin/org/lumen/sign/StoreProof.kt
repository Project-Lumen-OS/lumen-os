// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.approval.Button
import org.lumen.imageplan.approval.StorePress
import org.lumen.imageplan.storelist.StoreChange
import org.lumen.imageplan.storelist.StoreList
import org.lumen.imageplan.storelist.StoreSet
import org.lumen.imageplan.storelist.StoreSets
import org.lumen.imageplan.systemlayer.LayerManifest

/**
 * What one press for Lumen Store may ask: the packages that [press] names, whose name, kind and models are read at the approved commit, and lists that differ from those that are out in nothing else.
 * [sets] and [names] are what this computer has got itself over https, and [before] is the newest set of it: nothing of that comes from whoever asks.
 */
internal class StoreProof(private val press: StorePress, private val before: StoreSet?, private val sets: StoreSets, private val names: Collection<String>, private val module: String, private val platform: (String) -> String?) {
    fun requireOwn(question: Question, asked: Path) {
        when (question.kind) {
            QuestionKind.PACKAGES -> for (name in question.files.keys) naming(name) { packages(question.model, name, asked.resolve(name)) }
            QuestionKind.STORE -> lists(asked)
            else -> throw Refused("a press for the Store asks no question of the kind ${question.kind.word}")
        }
    }

    /** That the commit has this entry for this key and model, and that the package is the one that it names. */
    private fun packages(model: String, name: String, file: Path) {
        need(!press.back) { "the way back needs no new package" }
        val id = checkNotNull(Regex(StoreKeys.FILE).matchEntire(name)).groupValues[1]
        val offer = press.offers.singleOrNull { it.item.id == id } ?: throw Refused("the press does not name $id")
        need(if (model == StoreKeys.MODULES) !offer.item.core else offer.item.core && model in offer.models) { "the press does not name $id for $model" }
        val owner = LayerManifest.identity(file)?.owner
        need(owner == offer.item.pkg) { "it is $owner, and the commit has ${offer.item.pkg} as $id" }
    }

    private fun lists(asked: Path) {
        val was = before ?: throw NotYet("nobody has asked for the lists of the Store")
        fun list(name: String, old: StoreList) = asked.resolve(name).let { if (Files.isRegularFile(it)) StoreList(Files.readAllBytes(it)) else old }
        val wrong = StoreChange(was, StoreSet(list(StoreKeys.V3, was.v3), list(StoreKeys.V4, was.v4)), press, module, platform, { sets.all(names) }).problems()
        need(wrong.isEmpty()) { "the lists are not those of ${was.serial} with this press: ${wrong.take(3).joinToString(". ")}" }
    }

    companion object {
        /** Everything is asked before anything goes out. */
        val KINDS = mapOf(Button.TAKE to setOf(QuestionKind.PACKAGES, QuestionKind.STORE))
        const val MODULES_REPOSITORY = "Project-Lumen-OS/lumen-modules"
    }
}
