#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""dsu_slotset_mutate.py: mutants of the slot-set rule of the in-trial installer (apps/live-installer: SlotSet,
the Z9X marks and vendorPaired of Profile, the chain and marks of Revisions, the property descriptors of Avb, the
static-partition loop of Engine, the kernel identity of Kernel). Each mutant breaks one rule in a scratch copy; the cases "z9x: slot set" of
DsuTests (SlotSetTests.java) must turn red for every one of them. The runner is dsu_z9x_mutate.main.

    python3 tools/devices/test/dsu_slotset_mutate.py
    MUT_ONLY=ss_kernel python3 tools/devices/test/dsu_slotset_mutate.py
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import dsu_z9x_mutate  # noqa: E402  (the runner: scratch copy, javac, DsuTests, kill count)

S = "src/org/lumen/dsuinstall/"
SS, P, R, E, A = S + "SlotSet.java", S + "Profile.java", S + "Revisions.java", S + "Engine.java", S + "Avb.java"
X, K, SP, RM, KN = S + "Ext4.java", S + "KnownParts.java", S + "SlotPart.java", S + "RootMain.java", S + "Kernel.java"

MUTANTS = [
    # ---- the profile data
    ("ss_z9x_no_marks", P, "        this.marks = marks; this.vendorPaired = vendorPaired;", "        this.marks = Collections.emptyList(); this.vendorPaired = vendorPaired;"),
    ("ss_vendor_paired_optee", P, '            Collections.singletonList("xgimiconfig"));', '            Arrays.asList("optee", "xgimiconfig"));'),
    ("ss_mark_tvconfig_dropped", P, '                    new SlotMark("tvconfig", MarkKind.EXT4_SHA256, "config/dtbo_mapping.ini"),\n', ''),
    ("ss_mark_dtbo_dropped", P, '                    new SlotMark("dtbo", MarkKind.AVB_PROP, "com.android.build.dtbo.fingerprint"),\n', ''),
    # ---- the table
    ("ss_rev_19_no_chain", R, '", Z9X_CHAIN,\n                    "boot", Z9X_FP + "10140135"', '", null,\n                    "boot", Z9X_FP + "10140135"'),
    ("ss_rev_19_mboot_id", R, '"mboot", "01.01.251014"', '"mboot", "01.01.251015"'),
    ("ss_rev_label_not_found", R, '            if (!ANY.equals(r.version) && r.version.equals(version)) return r;   // a build named by its date\n', ''),
    ("ss_rev_factory_no_chain", R, '", Z9X_CHAIN,\n                    "tvconfig", "2cc0ea76', '", null,\n                    "tvconfig", "2cc0ea76'),
    ("ss_rev_version_any_part", R, 'value.equals(r.marks.get(part))', 'r.marks.containsValue(value)'),
    # ---- the rule
    ("ss_running_not_checked", SS, '            if (!running.equals(x.version))\n                return no(n + s', '            if (false)\n                return no(n + s'),
    ("ss_running_unknown_accepted", SS, '            if (x.version == null)\n                return no("what " + n + s', '            if (false)\n                return no("what " + n + s'),
    ("ss_unknown_accepted", SS, '                seenT.put(n, "?");\n                return no(', '                seenT.put(n, "?");\n                if (false) return no('),
    ("ss_mixed_accepted", SS, 'if (builds.size() != 1) return no(', 'if (false) return no('),
    ("ss_chain_ignored", SS, 'if (other == null || other.chain == null || !other.chain.equals(run.chain))', 'if (other == null)'),
    ("ss_kernel_ignored", SS, '        if (why != null)\n            return no("the kernel of boot"', '        if (false)\n            return no("the kernel of boot"'),
    ("ss_kernel_no_banner_accepted", SS, ': kt == null ? "it holds no plain banner" : kt.differsFrom(ks);', ': kt == null ? null : kt.differsFrom(ks);'),
    ("ss_vendor_paired_kept", SS, 'for (String c : differing) if (pr.vendorPaired.contains(c)) out.add(c);', 'for (String c : differing) if (false) out.add(c);'),
    ("ss_ext4_not_read", SS, 'return ext4Sha256(Ext4.of(b), size, m.key);', 'return m.key;'),
    # the beta4 bug: a block device is 0 bytes long to java.io.File on Android
    ("ss_ext4_java_length", SS, 'return ext4Sha256(Ext4.of(b), size, m.key);', 'return ext4Sha256(Ext4.of(d.file(path)), size, m.key);'),
    ("ss_ext4_src_length0", X, '            @Override public long length() throws IOException { return k.size(); }', '            @Override public long length() throws IOException { return 0; }'),
    # ---- the kernel of slot t against the running one (Kernel)
    ("ks_release", KN, 'if (!release.equals(run.release)) return', 'if (false) return'),
    ("ks_compiler", KN, 'if (!compiler.equals(run.compiler)) return', 'if (false) return'),
    ("ks_stamp_ignored", KN, 'if (!zoneless(stamp).equals(zoneless(run.stamp))) return', 'if (false) return'),
    ("ks_zone_only_hkt", KN, ') [A-Z]{2,5} (', ') HKT ('),
    ("ks_zone_time_too", KN, 'replaceFirst("$1 * $2")', 'replaceFirst("* $2")'),
    ("ks_config_ignored", KN, 'if (config != null && !config.equals(run.config))', 'if (false)'),
    ("ks_config_one_side", KN, 'if ((config == null) != (run.config == null))', 'if (false)'),
    ("ks_abi_ignored", KN, 'if (abi != null && !abi.equals(run.abi)) return', 'if (false) return'),
    ("ks_abi_one_side", KN, 'if ((abi == null) != (run.abi == null))', 'if (false)'),
    ("ks_digest_no_crc", KN, 'names[j], ns[j], crc).getBytes', 'names[j], ns[j], 0L).getBytes'),
    ("ks_digest_no_gpl", KN, 'j < gplFrom ? "std" : "gpl"', '"std"'),
    ("ks_crc_shifted", KN, 'long crc = Bin.u32le(k, end + 4 * j);', 'long crc = Bin.u32le(k, end + 4 * j + 4);'),
    ("ks_no_stray_end", KN, 'for (int e = 0; e <= STRAY && e < best; e++)', 'for (int e = 0; e <= 0 && e < best; e++)'),
    ("ks_crc_end_unchecked", KN, 'c > count && low == to + 4L * c)', 'c > count)'),
    ("ks_min_symbols", KN, 'if (best < MIN_SYMBOLS) {', 'if (best < 1) {'),
    ("ks_lists_unchecked", KN, 'if (gplFrom != count) { t.why', 'if (false) { t.why'),
    ("ks_ns_zero_as_offset", KN, 'ns[j] = s32(k, p + 8) == 0 ? "" : name(k, nsAt(k, p), true);', 'ns[j] = name(k, p + 8L + s32(k, p + 8), true);',
     "equivalent: offset 0 points at its own four zero bytes, which read as the empty name"),
    ("ks_ns_zero_dropped", KN, 'ns[j] = s32(k, p + 8) == 0 ? "" : name(k, nsAt(k, p), true);', 'ns[j] = name(k, nsAt(k, p), true);'),
    ("ks_nsat_zero", KN, 'return o == 0 ? Long.MAX_VALUE : p + 8L + o;', 'return p + 8L + o;'),
    ("ks_config_not_read", KN, '            config = config(k);\n', '            config = config(new byte[0]);\n'),
    ("ks_banner_decoy", KN, "if (d >= k.length || k[d] < '0' || k[d] > '9') continue;", 'if (d >= k.length) continue;'),
    ("ks_report_no_kernel", RM, '        for (Map.Entry<String, Kernel> k : p.kernels.entrySet()) lines.add(k.getValue().reportLine(k.getKey()));\n', ''),
    ("ks_engine_no_other", E, '            if (v.other != null) p.kernels.put("boot" + p.t, v.other);\n', ''),
    # ---- the known images (KnownParts) and the partition facts (SlotPart)
    ("ss_known_ignored", K, '            if (r.sha256.equals(have)) return r;', '            if (false) return r;'),
    ("ss_known_any_model", K, '            if (!r.profile.equals(profile) || !r.model.equals(model) || !r.part.equals(part)) continue;\n            String have',
     '            if (!r.profile.equals(profile) || !r.part.equals(part)) continue;\n            String have'),
    ("ss_known_any_part", K, '            if (!r.profile.equals(profile) || !r.model.equals(model) || !r.part.equals(part)) continue;\n            String have',
     '            if (!r.profile.equals(profile) || !r.model.equals(model)) continue;\n            String have'),
    ("ss_known_prefix_as_whole", K, 'String have = r.bytes == size ? sha256 : r.bytes < size ? prefix.get(r.bytes) : null;', 'String have = sha256;'),
    ("ss_known_longer_row", K, 'String have = r.bytes == size ? sha256 :', 'String have = r.bytes >= size ? sha256 :'),
    ("ss_known_no_cuts", K, '&& r.bytes > 0 && r.bytes < size) out.add(r.bytes);', '&& r.bytes > 0 && r.bytes < 0) out.add(r.bytes);'),
    ("ss_known_table_19_tvconfig", K, '"7d70f3fbf1c55c1349b37ac8fbe5c5b9c3881791af1b0ddb81295c04f4f63f33", "6.15.19"', '"7d70f3fbf1c55c1349b37ac8fbe5c5b9c3881791af1b0ddb81295c04f4f63f33", "6.15.58"'),
    ("ss_prefix_off_by_one", SP, '                    int upto = (int) (cut - off);', '                    int upto = (int) (cut - off) - 1;'),
    ("ss_identify_hash_skipped", SP, '        KnownParts.Row r = KnownParts.find(pr.id, model, part, bytes, sha256, prefix);', '        KnownParts.Row r = null;'),
    ("ss_head_shifted", SP, 'if (off == 0) System.arraycopy(buf, 0, head, 0, head.length);', 'if (off == 0) System.arraycopy(buf, 1, head, 0, head.length - 1);'),
    ("ss_format_ext4_offset", SP, 'Bin.u16le(h, 1024 + 0x38) == Ext4.MAGIC', 'Bin.u16le(h, 0x38) == Ext4.MAGIC'),
    ("ss_format_no_footer", SP, '        if (ascii(tail, 0, 4).equals("AVBf")) f += " + AVB footer";\n', ''),
    ("ss_report_no_head", SP, ' + " via=" + via + "\\thead=" + Bin.hex(head);', ' + " via=" + via;'),
    ("ss_report_not_saved", RM, "            rep.append(l).append('\\n');\n", ''),
    ("ss_report_one_slot", E, '        p.parts.put(sp.name(), sp);', '        if (slot.equals(p.s)) p.parts.put(sp.name(), sp);'),
    # ---- the readers
    ("ss_avb_props_dropped", A, 'v.props.put(k, new String(', 'if (false) v.props.put(k, new String('),
    # ---- the engine
    ("ss_engine_differ_as_same", E, '            else differ.add(n);\n', '            else p.same.add(n);\n'),
    ("ss_engine_copy_all", E, 'leave.removeAll(SlotSet.copies(p.profile, differ));', 'leave.clear();'),
    ("ss_engine_keep_vendor_too", E, 'leave.removeAll(SlotSet.copies(p.profile, differ));', ''),
    ("ss_engine_same_build_kept", E, 'if (v.refusal == null && !v.version.equals(p.stock)) {', 'if (v.refusal == null) {'),
    ("ss_engine_unbootable_other_kept", E, 'boolean whole = (other.tries > 0 || other.successful == 1) && p.fw.fenced().isEmpty();',
     'boolean whole = p.fw.fenced().isEmpty();'),
    ("ss_engine_fence_ignored", E, 'boolean whole = (other.tries > 0 || other.successful == 1) && p.fw.fenced().isEmpty();',
     'boolean whole = other.tries > 0 || other.successful == 1;'),
    ("ss_engine_chain_as_kept", E, '                p.kept.removeAll(chainDiffer);\n', ''),
    ("ss_engine_no_set", E, 'if (!chainDiffer.isEmpty() && whole) {', 'if (false) {'),
]

if __name__ == "__main__":
    sys.exit(dsu_z9x_mutate.main(MUTANTS, cases="z9x: slot set"))
