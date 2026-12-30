// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.release.gapps

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.lumen.release.Checkout
import org.lumen.release.hex
import org.lumen.release.refusal
import org.lumen.release.sha256

class AddOnListTest {
    @TempDir lateinit var dir: Path
    private val lists = AddOnList.all(Checkout.root)
    private val list = lists.single { it.file.endsWith("arm32.txt") }
    private val address = "https://github.com/MindTheGapps/14.0.0-arm-ATV/releases/download/x/MindTheGapps-14.0.0-arm-ATV-1.zip"
    private val init = "on init\n    setprop ro.com.google.gmsversion 14_neutral\n"

    private fun download(name: String = "MindTheGapps-14.0.0-arm-ATV-1.zip", vararg files: Pair<String, String>): Path = dir.resolve(name).also { to ->
        ZipOutputStream(Files.newOutputStream(to)).use { zip -> for ((path, text) in files) { zip.putNextEntry(ZipEntry(path)); zip.write(text.toByteArray()) } }
    }
    private val sound = arrayOf("system/product/etc/init/gapps.rc" to init, "META-INF/x" to "no file of a system", "install.sh" to "neither",
        "system/system_ext/priv-app/GoogleServicesFramework/GoogleServicesFramework.apk" to "framework", "system/product/priv-app/Tubesky/Tubesky.apk" to "store")

    @Test fun `the lists that went out hold together`() {
        for (one in lists) assertThat(one.problems(Checkout.root)).isEmpty()
        assertThat(AddOnSteps().apply(Checkout.root.toFile(), listOf("check"))).isEmpty()
    }

    /** The same downloads for a projector with little memory: each file as in the whole list, and none of the large ones that nobody needs for the Play Store. */
    @Test fun `the lean list is a part of the whole one`() {
        val lean = lists.single { it.file.endsWith("lean.txt") }
        fun blocks(of: AddOnList) = of.read(Files.readAllLines(Checkout.root.resolve(of.file)))
        val (few, all) = blocks(lean) to blocks(list)
        assertThat(few.map { it.line }).isEqualTo(all.map { it.line })
        for ((part, whole) in few.zip(all)) {
            assertThat(whole.files.map { it.line }).containsAtLeastElementsIn(part.files.map { it.line })
            assertThat((whole.files - part.files.toSet()).map { it.path }.filter { path -> part.files.none { it.path == path } }.map { it.substringBeforeLast('/') })
                .containsExactly("product/app/GoogleTTS", "product/app/talkback", "product/priv-app/AndroidMediaShell", "product/priv-app/Backdrop", "product/priv-app/TVLauncher", "product/priv-app/TVRecommendations")
        }
        val zip = download(files = sound + ("system/product/app/talkback/talkback.apk" to "large"))
        assertThat(lean.block(zip, address).files.map { it.path }).containsExactly("product/priv-app/Tubesky/Tubesky.apk", "system_ext/priv-app/GoogleServicesFramework/GoogleServicesFramework.apk")
        assertThat(list.block(zip, address).files.map { it.path }).contains("product/app/talkback/talkback.apk")
        assertThat(lean.problems(list.block(zip, address)).single()).contains("product/app/talkback/talkback.apk is no file of Google that")
    }

    @Test fun `a block has the files that no image has, and passes its own check`() {
        val zip = download(files = sound)
        val block = list.block(zip, address)
        assertThat(block.files.map { it.path }).containsExactly("product/priv-app/Tubesky/Tubesky.apk", "system_ext/priv-app/GoogleServicesFramework/GoogleServicesFramework.apk").inOrder()
        assertThat(block.files.first().line).isEqualTo("${sha256("store".toByteArray()).hex()} 5 product/priv-app/Tubesky/Tubesky.apk")
        assertThat(block.line).isEqualTo("zip=${sha256(zip).hex()} ${zip.fileName} size=${Files.size(zip)} part=${512L shl 20} gmsversion=14_neutral url=$address")
        assertThat(list.problems(list.read(listOf("# a remark", "", block.line) + block.files.map { it.line }).single())).isEmpty()
        // A system with 32 bit cannot run the files for 64.
        assertThat(refusal { lists.first { it !== list }.block(zip, address) }).contains("gives no line of the list")
        assertThat(refusal { list.block(zip, "https://example.com/x.zip") }).contains("gives no line of the list")
        assertThat(refusal { list.block(download(files = sound.drop(1).toTypedArray()), address) }).contains("no product/etc/init/gapps.rc")
    }

    @Test fun `a damaged list is refused`() {
        val block = list.block(download(files = sound), address)
        val files = block.files.map { it.line }
        fun read(vararg lines: String) = refusal { list.read(lines.toList()) }
        assertThat(read()).contains("no download")
        assertThat(read(files[0])).contains("a file without a download")
        assertThat(read(block.line, files[0], block.line)).contains("there twice")
        assertThat(read(block.line, "${files[0]} more")).contains("line 2 is no file")
        assertThat(read(block.line.replace("size=", "size=x"))).contains("no download for this list")
        fun wrong(line: String, vararg rows: String) = list.problems(list.read(listOf(line) + rows).single()).joinToString("\n")
        assertThat(wrong(block.line)).contains("has no files")
        assertThat(wrong(block.line, files[1], files[0])).contains("not sorted")
        assertThat(wrong(block.line, files[0], files[0])).contains("a path twice")
        assertThat(wrong(block.line, files[0].replace("product/priv-app", "product/../priv-app"))).contains("leaves the partition")
        assertThat(wrong(block.line, files[0].replace("product/priv-app/Tubesky/Tubesky.apk", "product/app/Somebody/Somebody.apk"))).contains("is no file of Google")
        assertThat(wrong(block.line.replace("part=536870912", "part=536870911"), *files.toTypedArray())).contains("its files need 536870912")
        // Large files need more than the least size, in whole steps.
        assertThat(wrong(block.line, files[0].replace(" 5 ", " 600000000 "))).contains("its files need 687865856")
    }

    @Test fun `the step names the list that takes a download`() {
        val zip = download(files = sound)
        assertThat(AddOnSteps().apply(Checkout.root.toFile(), listOf("block", "$zip", address))).isEmpty()
        assertThat(AddOnSteps().apply(File("${Checkout.root}"), listOf("block", "${download("other.zip", *sound)}", address)).single()).contains("is no download for any list")
    }
}
