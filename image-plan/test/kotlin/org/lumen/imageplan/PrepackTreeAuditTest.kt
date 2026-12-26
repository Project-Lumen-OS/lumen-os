// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.imageplan

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions.fromString
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.lumen.imageplan.PrepackTreeAudit.ApprovedDelta
import org.lumen.imageplan.PrepackTreeAudit.AttributeEntry
import org.lumen.imageplan.PrepackTreeAudit.BaseInventory
import org.lumen.imageplan.PrepackTreeAudit.Binding
import org.lumen.imageplan.PrepackTreeAudit.Edit
import org.lumen.imageplan.PrepackTreeAudit.EffectivePolicy
import org.lumen.imageplan.PrepackTreeAudit.Entry
import org.lumen.imageplan.PrepackTreeAudit.Issue
import org.lumen.imageplan.PrepackTreeAudit.Node
import org.lumen.imageplan.PrepackTreeAudit.Payload

/** Synthetic fixture only; the fixed commitments never read the stage to make a reference. */
internal class PrepackTreeAuditTest {
    @TempDir lateinit var place: Path

    private val binding = Binding(
        "872f554d2e4172d211a8d7857c0d01d50fcee3c4a5578e2c0f43a5d1c61c310d",
        "500b4b735a38a143d0d10702aad1249105a4f97d8abf178eddbd5d7494ff19e9", "neutral",
    )
    private val dirs = ImageAttributes("0750", 12345, 23456, "u:object_r:neutral_dir:s0")
    private val data = ImageAttributes("0640", 12345, 23456, "u:object_r:neutral_data:s0")
    private val replaced = data.copy(mode = "0600")
    private val links = ImageAttributes("0777", 12345, 23456, "u:object_r:neutral_link:s0")
    private val absoluteTarget = "/neutral-audit/no-target"
    private val dir = Node(Payload.Directory, dirs)
    private val before = Node(Payload.Regular(7, "9160d4be34c8695bd172a76c7c7966587ea5a4d991ad22c87b2b91af54aa9ebb"), data)
    private val retired = Node(Payload.Regular(7, "611353cb1567517d2329afa6bc430c6bcff3b3a612314e6dca3beaeee103753f"), data)
    private val after = Node(Payload.Regular(6, "7b9a72466d3960eb2aacccfc848939453490db0678bd4725def3f789b891c919"), replaced)
    private val added = Node(Payload.Regular(4, "87623ceab830648b4f91539f54b7d3d6ef9bbdb04a1442dcfbf90103dd60e73e"), data)
    private val base = BaseInventory(binding, listOf(
        Entry("", dir), Entry("doc", dir), Entry("idle", dir),
        Entry("doc/base", Node(Payload.Regular(5, "f34848ca92665c342abd5816c9e3eda0e82180671195362bcd0080544a3bc2ac"), data)),
        Entry("doc/change", before), Entry("retired", retired),
        Entry("ref", Node(Payload.Symlink("doc/base"), links)), Entry("anchor", Node(Payload.Symlink(absoluteTarget), links)),
    ))
    private val delta = ApprovedDelta(binding, listOf(
        Edit("doc/change", before, after), Edit("retired", retired, null), Edit("doc/added", null, added),
    ))
    private val policy = EffectivePolicy(binding, listOf(
        AttributeEntry("", dirs), AttributeEntry("anchor", links), AttributeEntry("doc", dirs),
        AttributeEntry("doc/base", data), AttributeEntry("doc/change", replaced),
        AttributeEntry("doc/added", data), AttributeEntry("idle", dirs), AttributeEntry("ref", links),
    ))

    private fun policyChange(change: (ImageAttributes) -> ImageAttributes) = policy.copy(
        entries = policy.entries.map { if (it.path == "doc/base") it.copy(attributes = change(it.attributes)) else it },
    )

    @ParameterizedTest
    @ValueSource(strings = ["exact", "missing-base", "missing-delta", "missing-policy", "missing-policy-row", "extra-policy-row", "unresolved-policy", "unresolved-reference", "mode", "uid", "gid", "context",
        "foreign-policy", "unannounced-content", "unannounced-length", "extra", "missing", "link-text", "linked-directory", "linked-root", "hardlink", "duplicate-delta", "stale-delta", "orphan"])
    fun theStagedTreeIsTheBaseWithItsApprovedChange(case: String) {
        val run = place.toRealPath()
        var root = Files.createDirectory(run.resolve("stage"))
        val doc = Files.createDirectory(root.resolve("doc"))
        val idle = Files.createDirectory(root.resolve("idle"))
        val baseFile = Files.writeString(doc.resolve("base"), "base\n")
        Files.writeString(doc.resolve("change"), "after\n")
        Files.writeString(doc.resolve("added"), "add\n")
        val ref = Files.createSymbolicLink(root.resolve("ref"), Path.of("doc/base"))
        Files.createSymbolicLink(root.resolve("anchor"), Path.of(absoluteTarget))
        val hostMode = fromString("rw-------")
        Files.setPosixFilePermissions(baseFile, hostMode)
        check(Files.getPosixFilePermissions(baseFile, NOFOLLOW_LINKS) == hostMode)

        var b: BaseInventory? = base
        var d: ApprovedDelta? = delta
        var p: EffectivePolicy? = policy
        val want = when (case) {
            "exact" -> null
            "missing-base" -> Issue.NO_BASE.also { b = null }
            "missing-delta" -> Issue.NO_DELTA.also { d = null }
            "missing-policy" -> Issue.NO_POLICY.also { p = null }
            "missing-policy-row" -> Issue.POLICY_MISSING.also { p = policy.copy(entries = policy.entries.dropLast(1)) }
            "extra-policy-row" -> Issue.POLICY_EXTRA.also { p = policy.copy(entries = policy.entries + AttributeEntry("extra", data)) }
            "unresolved-policy" -> Issue.POLICY_ENTRY.also { p = policyChange { it.copy(label = "{LABEL}") } }
            "unresolved-reference" -> Issue.INVENTORY.also {
                b = base.copy(entries = base.entries.map { if (it.path == "doc/base")
                    it.copy(node = it.node.copy(attributes = data.copy(uid = null))) else it })
            }
            "mode" -> Issue.POLICY_DIFFERENT.also { p = policyChange { it.copy(mode = "0600") } }
            "uid" -> Issue.POLICY_DIFFERENT.also { p = policyChange { it.copy(uid = 34567) } }
            "gid" -> Issue.POLICY_DIFFERENT.also { p = policyChange { it.copy(gid = 34567) } }
            "context" -> Issue.POLICY_DIFFERENT.also { p = policyChange { it.copy(label = "u:object_r:other_data:s0") } }
            "foreign-policy" -> Issue.BINDING.also { p = policy.copy(binding = binding.copy(partition = "other")) }
            "unannounced-content" -> Issue.DIGEST.also { Files.writeString(baseFile, "BASE\n") }
            "unannounced-length" -> Issue.LENGTH.also { Files.writeString(baseFile, "longer\n") }
            "extra" -> Issue.EXTRA.also { Files.writeString(root.resolve("retired"), "retire\n") }
            "missing" -> Issue.MISSING.also { Files.delete(baseFile) }
            "link-text" -> Issue.LINK_TARGET.also {
                Files.delete(ref); Files.createSymbolicLink(ref, Path.of("./doc/base")) // Same referent, different text.
            }
            "linked-directory" -> Issue.KIND.also {
                Files.delete(idle); Files.createSymbolicLink(idle, Path.of("doc"))
            }
            "linked-root" -> Issue.ROOT.also { root = Files.createSymbolicLink(run.resolve("alias"), root.fileName) }
            "hardlink" -> Issue.HARD_LINK.also { Files.createLink(run.resolve("alias"), baseFile) } // No extra key under stage.
            "duplicate-delta" -> Issue.DELTA.also { d = delta.copy(edits = delta.edits + delta.edits.first()) }
            "stale-delta" -> Issue.DELTA.also { d = delta.copy(edits = listOf(Edit("doc/change", retired, after))) }
            "orphan" -> Issue.DELTA.also { d = delta.copy(edits = delta.edits + Edit("doc", dir, null)) }
            else -> error("unknown case")
        }
        val actual = try {
            val checked = PrepackTreeAudit.verify(root, binding, b, d, p)
            check(checked == PrepackTreeAudit.Checked(8, 3, 2))
            null
        } catch (m: PrepackTreeAudit.Mismatch) {
            m.issue
        }
        check(actual == want) { "expected=$want observed=$actual" }
    }
}
