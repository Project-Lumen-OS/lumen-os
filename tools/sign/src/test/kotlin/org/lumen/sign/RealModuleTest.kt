// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.sign

import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import org.lumen.imageplan.digest
import org.lumen.imageplan.packsign.SignCertificate
import org.lumen.imageplan.packsign.SignModule
import org.lumen.imageplan.packsign.SignOrder
import org.lumen.imageplan.packsign.SignOrderRow
import org.lumen.imageplan.packsign.SignSeen

/**
 * A real module of a base, whose payload the programs of AOSP rebuild. The project does not give either of them out, so a person starts this one after a change of them or of [OrderSigner]:
 *
 *     LUMEN_APEX_TOOLS=<out/host/linux-x86 of the build of the base> LUMEN_MODULE=<com.android.permission.capex of it> ./gradlew :signer:test --tests '*RealModuleTest'
 *
 * The reader of image-plan holds every file, owner, mode, label, capability and time of the signed module to the unsigned one, and no program that made the module has a part in that.
 */
@EnabledIfEnvironmentVariable(named = "LUMEN_MODULE", matches = ".+")
internal class RealModuleTest {
    @TempDir lateinit var t: Path
    private val file = Path.of(System.getenv("LUMEN_MODULE").orEmpty())
    private val name = "${file.fileName}".substringBeforeLast('.')
    private val programs = Path.of(System.getenv("LUMEN_APEX_TOOLS").orEmpty())
    private val keys by lazy { Lab.closed(t.resolve("keys")) }
    /** The keys of the Z9X and of the Play 6, one model that keeps the keys of its modules, and one that changes nothing but these keys. */
    private val rules = resource("signing.tsv").let { signing -> SigningRules("model\tkeys\tpackages\tmodules\tbrand\tline\nfull\t.\tplatform,shared,media,networkstack,releasekey,sdk_sandbox,bluetooth,nfc\trelease\tb\t-\nkeeps\tk\tplatform\tmodule\tb\t-\nown\to\tplatform\tchanged\tb\t-\nother\tx\tnone\trelease\tb\t-\n", signing) }
    private fun resource(name: String) = checkNotNull(javaClass.getResource("/$name")).readText()

    private fun sign(model: String, kind: String, bytes: ByteArray, inner: Map<String, String>, tools: Path = programs): Path {
        val folder = Files.createTempDirectory(t, "order")
        Lab.write(folder.resolve("objects").resolve(digest(bytes)), bytes)
        val row = SignOrderRow("system/apex/$name.$kind", kind, if (model == "keeps") "module" else "release", digest(bytes), bytes.size.toLong(), inner)
        val home = keys.resolve(rules.models.getValue(model).folder).normalize()
        val certificates: Map<String, SignCertificate> = inner.values.toSet().associateWith { Lab.lay(home, it, Lab.key("$model $it")).certificate }
        if (model != "keeps") Lab.lay(Lab.closed(home).resolve("apex"), name, Lab.key("$model module"), Lab.key("$model payload", 4096))
        Lab.write(folder.resolve(model).resolve("order.tsv"), SignOrder(model, listOf("version" to "0.0.0", "buildId" to "1", "commit" to "a", "baseSha256" to "b", "reviewSha256" to "c"), certificates, listOf(row)).text)
        val signer = OrderSigner(keys, Tools(Path.of(System.getenv("ANDROID_HOME"), "build-tools", "36.0.0"), tools), keys.resolve("x/apex"), Finished(Files.createTempDirectory(t, "finished")), rules)
        return checkNotNull(signer.sign(folder, model)).first.values.single()
    }
    private fun seen(file: Path, kind: String) = file.source { SignSeen.of("$name.$kind", it) }

    @Test fun `a module is signed in the three ways of the models`() {
        val whole = Files.readAllBytes(file)
        val kind = "${file.fileName}".substringAfterLast('.')
        val packages = seen(file, kind).inner.mapNotNull { (path, certificate) -> rules.role(certificate!!)?.let { path to it } }.toMap()
        val platform = packages.filterValues { it == "platform" }
        assertThat(platform).isNotEmpty()

        val full = seen(sign("full", kind, whole, packages), kind)
        assertThat(full.certificate!!.sha256).isEqualTo(Lab.key("full module").sha256)
        assertThat(full.inner.filterKeys { it in packages }.mapValues { it.value!!.sha256 }).isEqualTo(packages.mapValues { Lab.key("full ${it.value}").sha256 })

        val plain = if (kind == SignSeen.CAPEX) file.zip { it.content(it[SignModule.ORIGINAL]) } else whole
        val own = seen(sign("own", SignSeen.APEX, plain, platform), SignSeen.APEX)
        assertThat(listOf(own.certificate!!.sha256) + own.inner.filterKeys { it in platform }.values.map { it!!.sha256 }).isEqualTo(listOf(Lab.key("own module").sha256) + platform.map { Lab.key("own platform").sha256 })

        // The keys that a base has are those of somebody else. Here they are the ones of the model other.
        val base = Files.readAllBytes(sign("other", SignSeen.APEX, plain, emptyMap()))
        val kept = sign("keeps", SignSeen.APEX, base, platform)
        assertThat(seen(kept, SignSeen.APEX).certificate!!.sha256).isEqualTo(Lab.key("other module").sha256)
        assertThat(Files.readAllBytes(sign("keeps", SignSeen.APEX, base, platform))).isEqualTo(Files.readAllBytes(kept))

        // A program that writes another time makes another payload.
        val tools = t.resolve("tools")
        for (tool in Tools.APEX) Files.createSymbolicLink(Files.createDirectories(tools.resolve("bin")).resolve(tool), programs.resolve("bin").resolve(tool).toRealPath())
        Files.delete(tools.resolve("bin/e2fsdroid"))
        Lab.write(tools.resolve("bin/e2fsdroid"), "#!/bin/bash\na=(\"\$@\")\nfor i in \"\${!a[@]}\"; do [ \"\${a[\$i]}\" != -T ] || a[i+1]=1230768000; done\nexec '${programs.resolve("bin/e2fsdroid").toRealPath()}' \"\${a[@]}\"\n").let { Lab.mode(it, "rwx------") }
        Lab.refused("do not make the payload that the base has") { sign("own", SignSeen.APEX, plain, platform, tools) }
    }
}
