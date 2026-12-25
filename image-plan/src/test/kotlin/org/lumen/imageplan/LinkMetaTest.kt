// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.Path
import org.lumen.imageplan.ImageMetadataWriter.Binding
import org.lumen.imageplan.ImageMetadataWriter.Declaration
import org.lumen.imageplan.ImageMetadataWriter.Declarations
import org.lumen.imageplan.ImageMetadataWriter.Issue
import org.lumen.imageplan.ImageMetadataWriter.Kind
import org.lumen.imageplan.ImageMetadataWriter.VerifiedInventory
import org.lumen.imageplan.ImageMetadataWriter.VerifiedNode
import org.lumen.imageplan.PrepackTreeAudit.ApprovedDelta
import org.lumen.imageplan.PrepackTreeAudit.AttributeEntry
import org.lumen.imageplan.PrepackTreeAudit.BaseInventory
import org.lumen.imageplan.PrepackTreeAudit.EffectivePolicy
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload
import org.lumen.imageplan.PrepackTreeAudit.Tree
import org.lumen.imageplan.packread.PackReadCompare

private const val LINK = "bin/alias"
private const val TARGET = "bin/tool"
private const val TOOL_TEXT = "neutral tool\n"
private const val LIBRARY_TEXT = "neutral library\n"

/** Every case by its printed name. Listed apart from the code that runs them: a case that is gone from there stays open here. */
private val linkCases = listOf(
    "links by their own path", "one rule for each path", "files and directories unchanged, with a real audit",
    "order of the inputs does not matter", "nothing is inherited from the target", "same evidence as PackReadCompare",
    "old-call", "old-call bin/alias", "old-call lib/libc++.so", "old-call lib/tools",
    "audit of another layout", "audit of another base", "audit of another partition", "declarations of another partition",
    "links without an audit of them", "one link not audited", "audited link left out", "audited under another name",
    "node below a link", "audited file called a link", "audited directory called a link", "audited link called a file",
    "audited link called a directory", "unknown kind", "root is a link", "link and file at one path",
    "path /bin/alias", "path bin/alias/", "path bin//alias", "path bin/./alias", "path lib/../bin/alias",
    "path bin/a b", "path bin/a#b", "path bin/a\\b", "path bin/\u0431",
    "link not declared", "declared by the text of the target", "declared twice", "declared again as the target",
    "attributes of the target", "another mode", "another uid", "another gid", "another label", "another mode of a file",
    "capabilities not proven", "capabilities not zero",
    "a node below a link", "an empty target", "a line break in a target"
) + listOf("no uid", "no gid", "no label", "label template", "short mode", "unknown type")
    .flatMap { listOf(it, "$it, audited value ignored") }

private val linkBinding = Binding("1".repeat(64), "2".repeat(64), "system")
private val linkAudit = PrepackTreeAudit.Binding(linkBinding.layoutId, linkBinding.baseArtifactSha256, linkBinding.partition)
private val linkTypes = setOf("sample_root", "sample_dir", "sample_exec", "sample_lib", "sample_link")

private fun owned(mode: String, uid: Int, gid: Int, type: String) = ImageAttributes(mode, uid, gid, "u:object_r:$type:s0")
private fun file(text: String) = Payload.Regular(text.length.toLong(), digest(text))

private val ordinary = listOf(
    Entry("", Node(Payload.Directory, owned("0755", 0, 0, "sample_root"))),
    Entry("bin", Node(Payload.Directory, owned("0751", 0, 2000, "sample_dir"))),
    Entry(TARGET, Node(file(TOOL_TEXT), owned("0750", 0, 2000, "sample_exec"))),
    Entry("lib", Node(Payload.Directory, owned("0755", 0, 0, "sample_dir"))),
    Entry("lib/libz.so", Node(file(LIBRARY_TEXT), owned("0644", 0, 0, "sample_lib"))),
)

/** One target is a file with other attributes, one does not exist, one is a directory. */
private val linked = ordinary + listOf(
    Entry(LINK, Node(Payload.Symlink("tool"), owned("0777", 0, 0, "sample_link"))),
    Entry("lib/libc++.so", Node(Payload.Symlink("/absent/libc++.so"), owned("0644", 1000, 1001, "sample_lib"))),
    Entry("lib/tools", Node(Payload.Symlink("../bin"), owned("0755", 0, 2000, "sample_link"))),
)

private fun nodes(entries: List<Entry>) = entries.map { (path, node) ->
    VerifiedNode(path, when (node.payload) {
        Payload.Directory -> Kind.DIRECTORY
        is Payload.Regular -> Kind.REGULAR
        is Payload.Symlink -> Kind.SYMLINK
    }, 0uL)
}

private fun census(nodes: List<VerifiedNode>) = VerifiedInventory(linkBinding, nodes, linkTypes)
private fun declared(entries: List<Entry>) = Declarations(linkBinding, entries.map { Declaration(it.path, it.node.attributes) })
private fun List<Entry>.changed(path: String, change: (Node) -> Node) = map { if (it.path == path) it.copy(node = change(it.node)) else it }
private fun List<Entry>.owner(path: String, change: (ImageAttributes) -> ImageAttributes) =
    changed(path) { it.copy(attributes = change(it.attributes)) }
private fun List<VerifiedNode>.node(path: String, change: (VerifiedNode) -> VerifiedNode) =
    map { if (it.relativePath == path) change(it) else it }

private fun audit(root: Path, entries: List<Entry>) = PrepackTreeAudit.verify(root, linkAudit, BaseInventory(linkAudit, entries),
    ApprovedDelta(linkAudit, emptyList()), EffectivePolicy(linkAudit, entries.map { AttributeEntry(it.path, it.node.attributes) }))

/** A real audit of real files. The tree has no links, because this test creates none on disk. */
private fun auditedFiles(scratch: Path): PrepackTreeAudit.Checked {
    val root = Files.createDirectory(scratch.toRealPath().resolve("stage"))
    Files.createDirectory(root.resolve("bin"))
    Files.createDirectory(root.resolve("lib"))
    Files.writeString(root.resolve(TARGET), TOOL_TEXT)
    Files.writeString(root.resolve("lib/libz.so"), LIBRARY_TEXT)
    return audit(root, ordinary)
}

/** Stands in for an audit that read links. Product code cannot do this: the class is private and its
 * interface is sealed. The class comes from a real audit, so the stand-in is what the audit would issue.
 */
private class LinkMetaStandIn(real: Tree) {
    private val constructor = real.javaClass.getDeclaredConstructor(PrepackTreeAudit.Binding::class.java, List::class.java)
        .apply { isAccessible = true }

    fun tree(entries: List<Entry>, binding: PrepackTreeAudit.Binding = linkAudit) = constructor.newInstance(binding, entries) as Tree
}

private fun text(bytes: ByteArray) = bytes.decodeToString()

private fun accepted(checked: PrepackTreeAudit.Checked, standIn: LinkMetaStandIn, passed: MutableSet<String>) {
    fun ok(name: String) {
        println("LINKMETA OK $name")
        check(passed.add(name)) { "repeated case $name" }
    }
    val output = ImageMetadataWriter.renderAudited(census(nodes(linked)), declared(linked), standIn.tree(linked))
    check(text(output.fsConfig) == """
        system 0 0 0755 capabilities=0x0
        system/bin 0 2000 0751 capabilities=0x0
        system/bin/alias 0 0 0777 capabilities=0x0
        system/bin/tool 0 2000 0750 capabilities=0x0
        system/lib 0 0 0755 capabilities=0x0
        system/lib/libc++.so 1000 1001 0644 capabilities=0x0
        system/lib/libz.so 0 0 0644 capabilities=0x0
        system/lib/tools 0 2000 0755 capabilities=0x0
    """.trimIndent() + "\n")
    check(text(output.fileContexts) == """
        /system\z -d u:object_r:sample_root:s0
        /system/bin\z -d u:object_r:sample_dir:s0
        /system/bin/alias\z -l u:object_r:sample_link:s0
        /system/bin/tool\z -- u:object_r:sample_exec:s0
        /system/lib\z -d u:object_r:sample_dir:s0
        /system/lib/libc\+\+\.so\z -l u:object_r:sample_lib:s0
        /system/lib/libz\.so\z -- u:object_r:sample_lib:s0
        /system/lib/tools\z -l u:object_r:sample_link:s0
    """.trimIndent() + "\n")
    ok("links by their own path")

    // Read the rules as a consumer does: exactly one of them matches each path, with its own type and label.
    val tokens = mapOf(Kind.DIRECTORY to "-d", Kind.REGULAR to "--", Kind.SYMLINK to "-l")
    val rules = text(output.fileContexts).trimEnd().lines().map { it.split(' ') }
    for ((path, node) in linked) {
        val name = if (path.isEmpty()) "/system" else "/system/$path"
        val kind = nodes(linked).single { it.relativePath == path }.kind
        check(rules.single { Regex(it[0]).matches(name) }.drop(1) == listOf(tokens[kind], node.attributes.label))
    }
    check(rules.none { Regex(it[0]).matches("/system/lib/libcxx.so") || Regex(it[0]).matches("/system/bin/alias/x") })
    ok("one rule for each path")

    // Files and directories: the old call without the links gives the same lines, byte for byte.
    val before = ImageMetadataWriter.render(census(nodes(ordinary)), declared(ordinary))
    val paths = linked.filter { it.node.payload is Payload.Symlink }.map { "system/${it.path} " }
    fun without(bytes: ByteArray, isLink: (String) -> Boolean) = text(bytes).lines().filterNot(isLink).joinToString("\n").encodeToByteArray()
    check(without(output.fsConfig) { line -> paths.any(line::startsWith) }.contentEquals(before.fsConfig))
    check(without(output.fileContexts) { " -l " in it }.contentEquals(before.fileContexts))
    val same = ImageMetadataWriter.renderAudited(census(nodes(ordinary)), declared(ordinary), requireNotNull(checked.tree))
    check(same.fsConfig.contentEquals(before.fsConfig) && same.fileContexts.contentEquals(before.fileContexts))
    ok("files and directories unchanged, with a real audit")

    val reordered = ImageMetadataWriter.renderAudited(census(nodes(linked).reversed()), declared(linked.shuffled(java.util.Random(1))),
        standIn.tree(linked.sortedByDescending { it.path }))
    check(reordered.fsConfig.contentEquals(output.fsConfig) && reordered.fileContexts.contentEquals(output.fileContexts))
    ok("order of the inputs does not matter")

    // Only the target changes: its own line follows, the line of the link does not.
    val moved = linked.owner(TARGET) { owned("0700", 5, 6, "sample_lib") }
    val after = ImageMetadataWriter.renderAudited(census(nodes(moved)), declared(moved), standIn.tree(moved))
    fun lines(bytes: ByteArray) = text(bytes).lines()
    check((lines(output.fsConfig) - lines(after.fsConfig).toSet()) == listOf("system/bin/tool 0 2000 0750 capabilities=0x0"))
    check((lines(output.fileContexts) - lines(after.fileContexts).toSet()) == listOf("/system/bin/tool\\z -- u:object_r:sample_exec:s0"))
    ok("nothing is inherited from the target")

    // The same census and tree are a usable reference for the comparison after packaging.
    val subject = PackReadCompare.Subject("model", "stock", linkAudit, "3".repeat(64))
    val gaps = PackReadCompare.compare(PackReadCompare.Reference(subject, linked, census(nodes(linked))),
        PackReadCompare.Readback(null, null, null, emptyList())).gaps
    check(gaps.none { it.side == PackReadCompare.Side.REFERENCE })
    ok("same evidence as PackReadCompare")
}

private fun refused(checked: PrepackTreeAudit.Checked, standIn: LinkMetaStandIn, passed: MutableSet<String>): Int {
    val names = mutableSetOf<String>()
    fun reject(name: String, want: Issue, action: () -> Unit) {
        val failure = runCatching(action).exceptionOrNull()
        check(failure is ImageMetadataWriter.Rejected && failure.issue == want) { "$name: expected $want, got $failure" }
        check(names.add(name) && passed.add(name))
        println("LINKMETA REJECT $name $want")
    }
    fun refuse(name: String, want: Issue, nodes: List<VerifiedNode> = nodes(linked), declared: Declarations = declared(linked),
               tree: Tree = standIn.tree(linked)) =
        reject(name, want) { ImageMetadataWriter.renderAudited(census(nodes), declared, tree) }

    // The old call has no evidence of targets. It refuses what the explicit mode has just accepted.
    reject("old-call", Issue.UNSUPPORTED_KIND) { ImageMetadataWriter.render(census(nodes(linked)), declared(linked)) }
    for ((path, node) in linked) if (node.payload is Payload.Symlink) {
        val one = ordinary + Entry(path, node)
        reject("old-call $path", Issue.UNSUPPORTED_KIND) { ImageMetadataWriter.render(census(nodes(one)), declared(one)) }
    }

    refuse("audit of another layout", Issue.BINDING, tree = standIn.tree(linked, linkAudit.copy(layoutId = "4".repeat(64))))
    refuse("audit of another base", Issue.BINDING, tree = standIn.tree(linked, linkAudit.copy(baseArtifactSha256 = "4".repeat(64))))
    refuse("audit of another partition", Issue.BINDING, tree = standIn.tree(linked, linkAudit.copy(partition = "vendor")))
    refuse("declarations of another partition", Issue.BINDING, declared = declared(linked).copy(binding = linkBinding.copy(partition = "vendor")))

    refuse("links without an audit of them", Issue.AUDIT_NODES, tree = requireNotNull(checked.tree))
    refuse("one link not audited", Issue.AUDIT_NODES, tree = standIn.tree(linked.filter { it.path != LINK }))
    refuse("audited link left out", Issue.AUDIT_NODES, nodes = nodes(linked).filter { it.relativePath != LINK })
    refuse("audited under another name", Issue.AUDIT_NODES,
        tree = standIn.tree(linked.map { if (it.path == LINK) it.copy(path = "bin/other") else it }))
    refuse("node below a link", Issue.AUDIT_NODES, nodes = nodes(linked) + VerifiedNode("lib/tools/tool", Kind.REGULAR, 0uL))

    refuse("audited file called a link", Issue.AUDIT_KIND, tree = standIn.tree(linked.changed(LINK) { it.copy(payload = file("x")) }))
    refuse("audited directory called a link", Issue.AUDIT_KIND, tree = standIn.tree(linked.changed(LINK) { it.copy(payload = Payload.Directory) }))
    refuse("audited link called a file", Issue.AUDIT_KIND, nodes = nodes(linked).node(LINK) { it.copy(kind = Kind.REGULAR) })
    refuse("audited link called a directory", Issue.AUDIT_KIND, nodes = nodes(linked).node("lib/tools") { it.copy(kind = Kind.DIRECTORY) })
    refuse("unknown kind", Issue.UNSUPPORTED_KIND, nodes = nodes(linked).node(LINK) { it.copy(kind = Kind.OTHER) })
    refuse("root is a link", Issue.ROOT, nodes = nodes(linked).node("") { it.copy(kind = Kind.SYMLINK) })
    refuse("link and file at one path", Issue.DUPLICATE_NODE, nodes = nodes(linked) + VerifiedNode(LINK, Kind.REGULAR, 0uL))
    for (path in listOf("/$LINK", "$LINK/", "bin//alias", "bin/./alias", "lib/../$LINK", "bin/a b", "bin/a#b", "bin/a\\b", "bin/\u0431")) {
        refuse("path $path", Issue.PATH, nodes = nodes(linked).node(LINK) { it.copy(relativePath = path) })
    }

    val link = linked.single { it.path == LINK }
    val target = linked.single { it.path == TARGET }
    fun extra(path: String, attributes: ImageAttributes) = declared(linked).run { copy(entries = entries + Declaration(path, attributes)) }
    refuse("link not declared", Issue.MISSING_DECLARATION, declared = declared(linked - link))
    refuse("declared by the text of the target", Issue.EXTRA_DECLARATION, declared = extra("tool", link.node.attributes))
    refuse("declared twice", Issue.DUPLICATE_DECLARATION, declared = extra(LINK, link.node.attributes))
    refuse("declared again as the target", Issue.CONFLICTING_DECLARATION, declared = extra(LINK, target.node.attributes))
    refuse("attributes of the target", Issue.AUDIT_ATTRIBUTES, declared = declared(linked.owner(LINK) { target.node.attributes }))
    refuse("another mode", Issue.AUDIT_ATTRIBUTES, declared = declared(linked.owner(LINK) { it.copy(mode = "0755") }))
    refuse("another uid", Issue.AUDIT_ATTRIBUTES, declared = declared(linked.owner(LINK) { it.copy(uid = 1) }))
    refuse("another gid", Issue.AUDIT_ATTRIBUTES, declared = declared(linked.owner(LINK) { it.copy(gid = 1) }))
    refuse("another label", Issue.AUDIT_ATTRIBUTES, declared = declared(linked.owner(LINK) { it.copy(label = "u:object_r:sample_lib:s0") }))
    refuse("another mode of a file", Issue.AUDIT_ATTRIBUTES, declared = declared(linked.owner(TARGET) { it.copy(mode = "0755") }))

    // Unspecified stays refused even if the audit says the same: nothing has a default.
    fun unspecified(name: String, want: Issue, change: (ImageAttributes) -> ImageAttributes) = linked.owner(LINK, change).let {
        refuse(name, want, declared = declared(it), tree = standIn.tree(it))
        refuse("$name, audited value ignored", want, declared = declared(it))
    }
    unspecified("no uid", Issue.UID) { it.copy(uid = null) }
    unspecified("no gid", Issue.GID) { it.copy(gid = null) }
    unspecified("no label", Issue.LABEL) { it.copy(label = null) }
    unspecified("label template", Issue.LABEL) { it.copy(label = "{LABEL}") }
    unspecified("short mode", Issue.MODE) { it.copy(mode = "777") }
    unspecified("unknown type", Issue.UNRESOLVED_TYPE) { it.copy(label = "u:object_r:sample_unknown:s0") }
    refuse("capabilities not proven", Issue.CAPABILITY_UNPROVEN, nodes = nodes(linked).node(LINK) { it.copy(verifiedCapabilityMask = null) })
    refuse("capabilities not zero", Issue.CAPABILITY_UNSUPPORTED, nodes = nodes(linked).node(LINK) { it.copy(verifiedCapabilityMask = 1uL) })
    return names.size
}

/** What the evidence type guarantees by itself. These audits stop before they look at any file. */
private fun evidence(checked: PrepackTreeAudit.Checked, scratch: Path, passed: MutableSet<String>) {
    check(PrepackTreeAudit.Checked(8, 2, 3).tree == null && checked.copy().tree == null)
    fun invalid(name: String, entries: List<Entry>) {
        val failure = runCatching { audit(scratch.resolve("not-there"), entries) }.exceptionOrNull()
        check(failure is PrepackTreeAudit.Mismatch && failure.issue == PrepackTreeAudit.Issue.INVENTORY) { "$name: $failure" }
        println("LINKMETA AUDIT REFUSES $name")
        check(passed.add(name)) { "repeated case $name" }
    }
    invalid("a node below a link", linked + Entry("lib/tools/tool", ordinary.single { it.path == TARGET }.node))
    invalid("an empty target", linked.changed(LINK) { it.copy(payload = Payload.Symlink("")) })
    invalid("a line break in a target", linked.changed(LINK) { it.copy(payload = Payload.Symlink("tool\nsystem")) })
}

fun main() {
    val passed = mutableSetOf<String>()
    val scratch = Files.createTempDirectory("linkmeta-")
    try {
        val checked = auditedFiles(scratch)
        val standIn = LinkMetaStandIn(requireNotNull(checked.tree))
        accepted(checked, standIn, passed)
        val refused = refused(checked, standIn, passed)
        check(refused == 53) { "cases: $refused" }
        evidence(checked, scratch, passed)
        check(passed == linkCases.toSet()) { "cases: ${linkCases - passed} left out, ${passed - linkCases.toSet()} unknown" }
        println("LINKMETA PASSED accepted=6 refused=$refused audit=3; links on disk and image inodes NOT_TESTED")
    } finally {
        scratch.toFile().deleteRecursively()
    }
}
