// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.sign.Lab.refused

/** Which order is taken, and which key each model gets. */
internal class OrderTest {
    @TempDir lateinit var t: Path
    private val rules = SigningRules.packed

    /** An installed projector takes no package with another key, so what each model has had from its first image on stays: the folder of its keys, and what gets one. */
    @Test fun `the keys of the models stay`() {
        assertThat(rules.models.filter { (model, keys) -> keys.folder != model }.mapValues { it.value.folder }).isEqualTo(mapOf("g0058" to "play6", "g0082" to ".", "g0130" to "goat_elegant"))
        val all = setOf("platform", "shared", "media", "networkstack", "releasekey", "sdk_sandbox", "bluetooth", "nfc")
        assertThat(rules.models.filter { it.value.roles != setOf("platform") }.mapValues { it.value.roles }).isEqualTo(mapOf("g0082" to all))
        assertThat(rules.models.filter { it.value.modules != "module" }.mapValues { it.value.modules }).isEqualTo(mapOf("g0058" to "changed", "g0082" to "release"))
    }

    /** The certificates of AOSP lie in the tree, each under the name of its key. */
    @Test fun `each certificate of AOSP gives way to the key of its name`() {
        val certificates = Path.of("testcerts").entries().associate { it.removeSuffix(Key.CERTIFICATE) to certificate(Path.of("testcerts").resolve(it)) } - "cts_uicc_2021"
        assertThat(certificates).hasSize(8)
        for ((name, certificate) in certificates) assertThat(rules.role(certificate)).isEqualTo(if (name == "testkey") "releasekey" else name)
        refused("is of nobody that a base knows") { rules.role(Lab.key("stranger").certificate) }
    }

    private val row = "system/app/a.apk\tapk\tplatform\t${"e".repeat(64)}\t42\t-"
    private val module = "system/apex/m.apex\tapex\tmodule\t${"f".repeat(64)}\t42\tapp/a.apk=platform"
    private fun text(vararg rows: String = arrayOf(row, row.replace("a.apk", "b.apk")), model: String = "g0063", certificates: List<String> = listOf("platform")) =
        "lumen-sign-order\t1\nmodel\t$model\nversion\t1.2.3-beta4\nbuildId\t20261225\ncommit\t${"a".repeat(40)}\nbaseSha256\t${"b".repeat(64)}\nreviewSha256\t${"c".repeat(64)}\n" +
            certificates.joinToString("") { "certificate\t$it\t${"d".repeat(64)}\n" } + "path\tkind\trole\tsha256\tsize\tinner\n" + rows.joinToString("") { "$it\n" }
    private fun order(text: String, model: String = "g0063") = Order(Lab.write(t.resolve("order.tsv"), text), model, rules)

    @Test fun `an order says what each file gets`() {
        val order = order(text(module, row))
        assertThat(order.facts["version"]).isEqualTo("1.2.3-beta4")
        assertThat(order.certificates).isEqualTo(mapOf("platform" to "d".repeat(64)))
        assertThat(order.rows.map { listOf(it.path, it.kind, it.role, it.size, it.inner) }).containsExactly(listOf("system/apex/m.apex", "apex", "module", 42L, mapOf("app/a.apk" to "platform")), listOf("system/app/a.apk", "apk", "platform", 42L, emptyMap<String, String>())).inOrder()
        assertThat(order(text("system/apex/m.capex\tcapex\trelease\t${"f".repeat(64)}\t42\t-", model = "g0082", certificates = emptyList()), "g0082").rows.single().role).isEqualTo("release")
    }

    private fun wrong(words: String, text: String, model: String = "g0063") = refused(words) { order(text, model) }
    private fun changed(words: String, from: String, to: String) = text().let { text -> check(from in text); wrong(words, text.replaceFirst(from, to)) }

    @Test fun `an order with another head is refused`() {
        changed("no order of the form", "lumen-sign-order\t1", "lumen-sign-order\t2")
        wrong("does not end with a line", text().dropLast(1))
        changed("does not end with a line", "\n", "\r\n")
        changed("the order says model, version, buildId, commit, baseSha256, and not", "reviewSha256\t${"c".repeat(64)}\n", "")
        changed("the order says", "version\t", "colour\tblue\nversion\t")
        changed("the order says", "version\t", "version\t1\nversion\t")
        changed("the order says", "1.2.3-beta4", "")
        wrong("this is the order of g0111", text(model = "g0111"))
        wrong("g0999 has no row in keys.tsv", text(model = "g0999"), "g0999")
        changed("has no table", "path\tkind", "path\tsort")
    }

    @Test fun `an order with a file that nobody can sign is refused`() {
        wrong("are not sorted, or one is there twice", text(certificates = emptyList(), rows = emptyArray()))
        wrong("are not sorted, or one is there twice", text(row.replace("a.apk", "b.apk"), row))
        wrong("are not sorted, or one is there twice", text(row, row))
        changed("this is no path in an image", "system/app/a.apk", "system/../a.apk")
        changed("this is no path in an image", "system/app/a.apk", "/system/app/a.apk")
        changed("it is no jar", "\tapk\t", "\tjar\t")
        changed("it is no apex", "\tapk\t", "\tapex\t")
        changed("no SHA-256 with a size", "\t42\t", "\t0\t")
        changed("no SHA-256 with a size", "e".repeat(64), "e".repeat(63))
        changed("a row of 5 columns", "\t42\t-", "\t42")
        changed("the packages in it are x.apk=platform", "\t42\t-", "\t42\tx.apk=platform")
    }

    @Test fun `a key that the model does not have is refused`() {
        changed("g0063 signs with the key platform alone, not with ota", "\tapk\tplatform", "\tapk\tota")
        wrong("signs with the key platform alone, not with shared", text(row, row.replace("a.apk", "b.apk").replace("platform", "shared"), certificates = listOf("platform", "shared")))
        wrong("signs with the key platform alone, not with releasekey", text(module.replace("platform", "releasekey"), certificates = listOf("releasekey")))
        wrong("and its files need those of platform", text(certificates = emptyList()))
        wrong("names the certificates of platform, media", text(certificates = listOf("platform", "media")))
        wrong("names the certificates of platform", text(certificates = listOf("platform", "platform")))
        changed("a damaged certificate", "d".repeat(64), "d".repeat(63))
    }

    @Test fun `a module is only signed in the way of its model`() {
        wrong("the role release is not for a module of this model", text(module.replace("\tmodule\t", "\trelease\t")))
        wrong("no package in it changes", text(module.replace("app/a.apk=platform", "-"), certificates = emptyList()))
        wrong("the role module is not for a module of this model", text(module, model = "g0058"), "g0058")
        wrong("no package in it changes", text(module.replace("\tmodule\t", "\trelease\t").replace("app/a.apk=platform", "-"), model = "g0058", certificates = emptyList()), "g0058")
        for (inner in listOf("app/a.apk=platform,app/a.apk=platform", "app/../a.apk=platform", "app/a.so=platform", "app/a.apk")) wrong("the packages in it are $inner", text(module.replace("app/a.apk=platform", inner)))
    }
}
