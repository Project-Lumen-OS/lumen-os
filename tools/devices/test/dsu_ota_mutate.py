#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""dsu_ota_mutate.py: mutants of how the in-trial installer (apps/live-installer) reads the stock update in
/metadata/ota and tells an update still being finished from the -cow leftovers of a finished one (Snapshots.java and
its two places in Engine.check). Each mutant breaks one rule in a scratch copy of the app; the "ota:" cases of
DsuTests (OtaTests.java, -Donly=ota:) must turn red for every one of them. Never touches the tree it reads.

    python3 tools/devices/test/dsu_ota_mutate.py                 every mutant
    MUT_ONLY=dm_ python3 tools/devices/test/dsu_ota_mutate.py    only mutants whose name starts so
    LF_COW_HEADS="z9x:/path/z9x_head.bin rs30:/path/rs30_head.bin"   required: the real super heads of the clearing
                                                                  cases (without them it refuses to start)
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import dsu_z9x_mutate  # noqa: E402  (the runner: scratch copy, javac, DsuTests, kill count)

S = "src/org/lumen/dsuinstall/"
N, E, L, MI, DC = S + "Snapshots.java", S + "Engine.java", S + "Lp.java", S + "Misc.java", S + "DmCtl.java"
U = dsu_z9x_mutate.MODULE + "UpdateState.java"   # the stock update state, shared with Lumen Installer
DM = '"-base", "-src", "-cow-img", "-user-cow", "-user-cow-init"'

# name, file, old, new (one anchor each, must occur exactly once)
MUTANTS = [
    # ---- what counts as an update still being finished
    ("pending_no_boot_indicator", N, "u.bootIndicator = d.exists(BOOT_INDICATOR) || u.files.contains(UpdateState.BOOT_INDICATOR);", "u.bootIndicator = false;"),
    ("pending_only_merging", U, "return state == UNVERIFIED || state == MERGING || state == MERGE_NEEDS_REBOOT || state == MERGE_FAILED;", "return state == MERGING;"),
    ("pending_not_unverified", U, "return state == UNVERIFIED || state == MERGING", "return state == MERGING"),
    ("pending_not_needs_reboot", U, " || state == MERGE_NEEDS_REBOOT || state == MERGE_FAILED;", " || state == MERGE_FAILED;"),
    ("pending_not_merge_failed", U, " || state == MERGE_FAILED;", ";"),
    ("pending_from_initiated", U, "return state == UNVERIFIED || state == MERGING", "return state == INITIATED || state == UNVERIFIED || state == MERGING"),
    ("pending_merge_completed", U, " || state == MERGE_FAILED;", " || state == MERGE_FAILED || state == MERGE_COMPLETED;"),
    ("finished_none_only", U, "return state == NONE || state == MERGE_COMPLETED;", "return state == NONE;"),
    ("finished_any", U, "return state == NONE || state == MERGE_COMPLETED;", "return state != UNKNOWN;"),
    ("pending_ignores_busy", N, " || !busy.isEmpty() ||", " ||"),
    ("busy_no_snapshot_file", N, "if (d.exists(SNAPSHOTS + base)) u.busy.add(SNAPSHOTS + base);", ""),
    ("busy_no_dm_device", N, "if (d.exists(d.mapper(base + dm))) u.busy.add(d.mapper(base + dm));", "if (false) u.busy.add(d.mapper(base + dm));"),
] + [("dm_no" + x.strip('"'), U, DM, ", ".join(y for y in DM.split(", ") if y != x)) for x in DM.split(", ")] + [
    ("cow_of_none", N, 'if (p.name.endsWith(COW)) r.add(p);', 'if (false) r.add(p);'),
    # ---- the boot HAL's merge status: libboot_control's Virtual A/B message at misc+32 KiB (review M2, re-review R1)
    ("hal_merge_ignored", N, " || Misc.mergeInUse(hal); }", "; }"),
    ("hal_merge_merging_only", MI, "return m == MERGE_SNAPSHOTTED || m == MERGE_MERGING; }", "return m == MERGE_MERGING; }"),
    ("hal_merge_cancelled_too", MI, "return m == MERGE_SNAPSHOTTED || m == MERGE_MERGING; }", "return m == MERGE_SNAPSHOTTED || m == MERGE_MERGING || m == MERGE_CANCELLED; }"),
    ("hal_merge_unknown_too", MI, "return m == MERGE_SNAPSHOTTED || m == MERGE_MERGING; }", "return m == MERGE_SNAPSHOTTED || m == MERGE_MERGING || m == MERGE_UNKNOWN; }"),
    ("hal_merge_not_read", E, "p.update = Snapshots.read(d, p.vab.status(p.si));", "p.update = Snapshots.read(d, Misc.MERGE_NONE);"),
    ("hal_merge_raw_byte", E, "p.update = Snapshots.read(d, p.vab.status(p.si));", "p.update = Snapshots.read(d, p.vab.mergeStatus);"),
    ("hal_status_of_target", E, "p.update = Snapshots.read(d, p.vab.status(p.si));", "p.update = Snapshots.read(d, p.vab.status(p.ti));"),
    ("hal_merge_not_shown", E, ' + "; boot HAL merge status " + p.vab.describe(p.si));', ");"),
    ("hal_vab_unreadable_warn", E, 'add(p, "misc", FAIL, "cannot read the boot HAL\'s merge status', 'add(p, "misc", WARN, "cannot read the boot HAL\'s merge status'),
    ("hal_vab_at_bcab", MI, "VAB_OFFSET = 32 * 1024,", "VAB_OFFSET = 2048,"),
    ("hal_vab_offset_off", MI, "VAB_OFFSET = 32 * 1024,", "VAB_OFFSET = 32 * 1024 + 1,"),
    ("hal_vab_magic_ignored", MI, "if (v.version != VAB_VERSION || v.magic != VAB_MAGIC)", "if (v.version != VAB_VERSION)"),
    ("hal_vab_version_ignored", MI, "if (v.version != VAB_VERSION || v.magic != VAB_MAGIC)", "if (v.magic != VAB_MAGIC)"),
    ("hal_vab_unchecked", MI, "if (v.version != VAB_VERSION || v.magic != VAB_MAGIC)", "if (false)"),
    ("hal_vab_magic_byte0", MI, "v.magic = Bin.u32le(r, 1);", "v.magic = Bin.u32le(r, 0);"),
    ("hal_vab_status_any", MI, "if (v.mergeStatus >= MERGE_NAMES.length) throw", "if (false) throw"),
    ("hal_vab_status_byte", MI, "v.mergeStatus = r[5] & 0xff;", "v.mergeStatus = r[6] & 0xff;"),
    ("hal_vab_source_byte", MI, "v.sourceSlot = r[6] & 0xff;", "v.sourceSlot = r[7] & 0xff;"),
    ("hal_source_rule_dropped", MI, "return mergeStatus == MERGE_SNAPSHOTTED && sourceSlot == current ? MERGE_NONE : mergeStatus;", "return mergeStatus;"),
    ("hal_source_rule_inverted", MI, "&& sourceSlot == current ? MERGE_NONE", "&& sourceSlot != current ? MERGE_NONE"),
    ("hal_source_rule_any_status", MI, "return mergeStatus == MERGE_SNAPSHOTTED && sourceSlot == current ? MERGE_NONE : mergeStatus;", "return sourceSlot == current ? MERGE_NONE : mergeStatus;"),
    ("hal_source_rule_merging_too", MI, "return mergeStatus == MERGE_SNAPSHOTTED && sourceSlot == current ? MERGE_NONE : mergeStatus;",
     "return (mergeStatus == MERGE_SNAPSHOTTED || mergeStatus == MERGE_MERGING) && sourceSlot == current ? MERGE_NONE : mergeStatus;"),
    # ---- seen by exists() or by the listing of /metadata/ota (re-review L7 / R3 / R4)
    ("rv2_bootind_listing_only", N, "u.bootIndicator = d.exists(BOOT_INDICATOR) || u.files.contains(UpdateState.BOOT_INDICATOR);", "u.bootIndicator = u.files.contains(UpdateState.BOOT_INDICATOR);"),
    ("rv2_bootind_exists_only", N, "u.bootIndicator = d.exists(BOOT_INDICATOR) || u.files.contains(UpdateState.BOOT_INDICATOR);", "u.bootIndicator = d.exists(BOOT_INDICATOR);"),
    ("rv2_markers_exists_only", N, "if ((d.exists(f) || ota.contains(f.substring(DIR.length() + 1))) &&", "if (d.exists(f) &&"),
    ("rv2_markers_listing_only", N, "if ((d.exists(f) || ota.contains(f.substring(DIR.length() + 1))) &&", "if (ota.contains(f.substring(DIR.length() + 1)) &&"),
    ("rv4_state_exists_only", N, 'if (d.exists(STATE) || u.files.contains("state")) {', "if (d.exists(STATE)) {"),
    # ---- the state file
    ("state_empty_unknown", U, "if (b.length == 0) return NONE;", "if (b.length == 0) return UNKNOWN;"),
    ("state_no_words", U, "for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(w)) return i;", ""),
    ("state_word_trimmed", U, "String w = new String(b, 0, n, StandardCharsets.US_ASCII);", "String w = new String(b, 0, n, StandardCharsets.US_ASCII).trim();"),
    ("state_word_newline_kept", U, "int n = b[b.length - 1] == '\\n' ? b.length - 1 : b.length;", "int n = b.length;"),
    ("state_word_first", U, ("        int p = protobuf(b);\n        if (p != NOT_PROTOBUF) return p;\n", "        return UNKNOWN;\n    }\n\n    private static final int NOT_PROTOBUF"),
     ("", "        int p = protobuf(b);\n        return p != NOT_PROTOBUF ? p : UNKNOWN;\n    }\n\n    private static final int NOT_PROTOBUF")),
    ("state_no_word_fallback", U, "        if (p != NOT_PROTOBUF) return p;\n", "        if (true) return p == NOT_PROTOBUF ? UNKNOWN : p;\n"),
    ("state_other_field", U, "if (field == 1) state =", "if (field == 2) state ="),
    ("state_no_range", U, "v[0] >= 0 && v[0] < NAMES.length ? (int) v[0] : UNKNOWN", "(int) v[0]"),
    ("state_any_wire_type", U, "if (field == 1 && type != 0) state = UNKNOWN;", ""),
    ("state_no_length_check", U, ("if (n[0] < 0 || n[0] > b.length) return NOT_PROTOBUF;", "if (i > b.length) return NOT_PROTOBUF;"), ("", "")),
    ("state_field0_ok", U, "if (field == 0) return NOT_PROTOBUF;", ""),
    ("state_group_skipped", U, "} else return NOT_PROTOBUF;\n                if (i > b.length)", "} else { }\n                if (i > b.length)"),
    # ---- the engine: one refusal, the right one
    ("eng_pending_warns", E, 'if (p.update.pending()) add(p, "ota", FAIL,', 'if (p.update.pending()) add(p, "ota", WARN,'),
    ("eng_initiated_ok", E, 'add(p, "ota", WARN, "no update pending, an XGIMI update for slot', 'add(p, "ota", OK, "no update pending, an XGIMI update for slot'),
    ("eng_unknown_ok", E, "p.update.state == UpdateState.UNKNOWN ? WARN : OK", "OK"),
    ("eng_cow_pending_goes_on", E, "if (p.update.pending()) return;   // the ota line says it already", ""),
    ("eng_cow_busy_unchecked", E, "Snapshots.leftovers(d, p.update, cow);", ""),
    ("eng_busy_as_leftover", E, 'add(p, "ota", FAIL, "the stock table has "', 'add(p, "leftover", FAIL, "the stock table has "'),
    ("eng_leftover_warns", E, 'add(p, "leftover", FAIL, "an earlier', 'add(p, "leftover", WARN, "an earlier'),
    ("eng_leftover_goes_on", E, '". Waiting does not help");\n                return;', '". Waiting does not help");'),
    # ---- clearing stale COW partitions of a finished update (Snapshots.clearable, Lp staleCow / staleOld, the unmap
    # step, WriteGuard.allowUnmap / allowDm); the "ota: clear" cases with LF_COW_HEADS (real Z9X + RS30 heads)
    ("clr_state_any", N, "if (!u.begun() && !UpdateState.finished(u.state))\n", "if (false)\n"),
    ("clr_markers_ignored", N, "if ((d.exists(f) || ota.contains(f.substring(DIR.length() + 1))) &&", "if (false &&"),
] + [("clr_marker_no_" + f.replace("-", "_"), U, '"%s"' % f, '"nonexistent"') for f in (
    'rollback-indicator', 'allow-forward-merge', 'old-partition-metadata', 'snapshot-boot-without-slot-switch')] + [
    # ---- folders that cannot be read are no empty folders (review L7)
    ("unread_ota_ignored", E, '        if (p.update.unreadable != null) { add(p, "ota", FAIL,', '        if (false) { add(p, "ota", FAIL,'),
    ("unread_ota_dir_missing_ok", N, '        if (!d.exists(DIR)) return DIR + " is missing, although an update ran";\n', ""),
    ("unread_list_null_empty", S + "AndroidDevice.java", 'if (n == null) throw new IOException(dir + " cannot be read");', "if (n == null) return out;"),
    ("clr_snapshots_ignored", N, "if (!u.begun()) return snaps.isEmpty() ? null :", "if (!u.begun()) return true ? null :"),
    ("clr_copies_ignored", N, "if (runningBackup == null || !running.sha256.equals(runningBackup.sha256)) return", "if (runningBackup == null) return"),
    ("clr_group_limit_ignored", N, "if (cg == null || cg.maxSize != 0) return", "if (cg == null) return"),
    ("clr_name_group_ignored", N, "if (named != grouped) return", "if (false) return"),
    ("clr_name_group_one_way", N, "if (named != grouped) return", "if (named && !grouped) return"),
    ("clr_suffix_ignored", N, "if (!base.endsWith(suffix)) return", "if (false) return"),
    ("clr_base_missing_ok", N, "if (b == null || b.extents.isEmpty()) return", "if (b == null && false) return"),
    ("clr_base_empty_ok", N, "if (b == null || b.extents.isEmpty()) return", "if (b == null) return"),
    ("clr_linear_ignored", N, "if (e.targetType != 0 || e.targetSource != 0) return", "if (false) return"),
    ("clr_source_ignored", N, "if (e.targetType != 0 || e.targetSource != 0) return", "if (e.targetType != 0) return"),
    ("clr_overlap_ignored", N, 'return c.name + " overlaps " + q.name + " in the running table";', ";"),
    ("clr_overlap_skips_all", N, "                    if (q.name.endsWith(COW)) continue;\n", "                    if (true) continue;\n"),
    ("clr_unmapped_only", N, "if (d.exists(d.mapper(c.name))) {", "if (false) {"),
    ("clr_holders_ignored", N, "if (!h.isEmpty()) return", "if (false) return"),
    ("clr_mount_ignored", N, "if (mp != null) return", "if (false) return"),
    ("old_mapped_too", N, "&& !d.exists(d.mapper(p.name))) r.add(p.name);", ") r.add(p.name);"),
    ("old_any_group", N, "if (p.name.endsWith(COW) && COW_GROUP.equals(p.group) && !d.exists", "if (p.name.endsWith(COW) && !d.exists"),
    # ---- the engine
    ("eng_clear_never", E, "            if (why != null) {\n", "            if (true) {\n"),
    ("eng_clear_always", E, "            if (why != null) {\n", "            if (false) {\n"),
    ("eng_clear_info_ok", E, 'add(p, "leftover", INFO, "an earlier', 'add(p, "leftover", OK, "an earlier'),
    ("eng_stale_not_planned", E, "        spec.staleCow.addAll(staleCow);\n", ""),
    ("eng_old_not_planned", E, "        spec.staleOld.addAll(staleOld);\n", ""),
    ("eng_no_unmap", E, '                    if (!d.dmRemove(c)) throw new Failure("leftover",', '                    if (false) throw new Failure("leftover",'),
    ("eng_unmap_in_dry", E, '"; left by a finished XGIMI update, its space goes to slot " + p.t.substring(1) + ")");\n                        continue;',
     '"; left by a finished XGIMI update, its space goes to slot " + p.t.substring(1) + ")");'),
    ("eng_dry_no_probe", E, "String node = d.dmProbe(c);", 'String node = "";'),
    ("eng_dry_holders_ignored", E, '                        if (!h.isEmpty()) throw new Failure("leftover", d.mapper(c) + " is held by "',
     '                        if (false) throw new Failure("leftover", d.mapper(c) + " is held by "',
     "equivalent in the engine: check() refused held COW devices (Snapshots.clearable) before the dry run starts"),
    # ---- dmctl judged by sysfs (review M1, L6)
    ("dmctl_not_run_ok", DC, "if (r.rc == RC_TIMEOUT || r.rc == RC_NOT_RUN) throw", "if (false) throw"),
    ("dmctl_absent_any_answer", DC, 'if (r.rc == 0) throw new IOException("dmctl getpath " + name + " says "', 'if (false) throw new IOException("dmctl getpath " + name + " says "'),
    ("dmctl_out_unchecked", DC, 'if (r.rc != 0 || !out.equals("/dev/block/" + node))', "if (r.rc != 0)"),
    ("dmctl_rc_unchecked", DC, 'if (r.rc != 0 || !out.equals("/dev/block/" + node))', 'if (!out.equals("/dev/block/" + node))'),
    ("dmctl_sysfs_only", DC, "        String node = node(name);\n        Device.Result r", '        String node = node(name);\n        if (true) return node == null ? "" : node;\n        Device.Result r'),
    ("dmctl_trust_delete_rc", DC, "            if (!name.equals(dmName(node)) && node(name) == null) return true;", "            if (r.rc == 0) return true;"),
    ("dmctl_name_reuse_kept", DC, "if (!name.equals(dmName(node)) && node(name) == null)", "if (dmName(node) == null && node(name) == null)"),
    ("dmctl_no_retry", DC, "static final int TRIES = 5;", "static final int TRIES = 1;"),
    ("dmctl_no_pause", DC, "            if (i < TRIES) pause.ms(PAUSE_MS);\n", ""),
    ("rv2_dmctl_path_contains", DC, 'if (r.rc != 0 || !out.equals("/dev/block/" + node))', "if (r.rc != 0 || !out.contains(node))"),
    ("rv2_dmctl_gone_or", DC, "if (!name.equals(dmName(node)) && node(name) == null) return true;", "if (!name.equals(dmName(node)) || node(name) == null) return true;"),
    ("rv2_android_holders_null_none", DC, 'if (h == null) throw new IOException(hd + " cannot be read");', "if (h == null) return out;"),
    ("dmctl_holders_no_device_unread", DC, "        if (node == null) return out;\n        File hd", '        if (node == null) throw new IOException("none");\n        File hd'),
    ("dmctl_sysfs_unreadable_empty", DC, 'if (all == null) throw new IOException(sysBlock + " cannot be read");', 'if (all == null) return null;'),
    ("eng_unmap_after_writes", E, ("            for (String c : p.lp.cleared) {\n                w.g.allowUnmap(c);", "            l.step(\"vbmeta\", ++n, total);\n"),
     ("            for (String c : new java.util.ArrayList<String>()) {\n                w.g.allowUnmap(c);", "            for (String c : p.lp.cleared) if (w.real && !d.dmRemove(c)) throw new Failure(\"leftover\", c, true);\n            l.step(\"vbmeta\", ++n, total);\n")),
    ("eng_unmap_unguarded", E, "                w.g.allowUnmap(c);\n", "",
     "equivalent in the engine: p.lp.cleared comes from the confirmed plan only; the guard's own rules are mutated below"),
    # ---- the write guard
    ("grd_unmap_any_cleared", E, "if (p.lp == null || !p.lp.cleared.contains(name)) why", "if (p.lp == null) why"),
    ("grd_unmap_any_slot", E, "else if (!name.endsWith(p.s + Snapshots.COW)) why", "else if (!name.endsWith(Snapshots.COW)) why"),
    ("grd_unmap_any_group", E, "why = q != null && Snapshots.COW_GROUP.equals(q.group) ? null", "why = q != null ? null"),
    ("grd_dm_exempt_all", E, "if (p.lp.cleared.contains(q.name) && Snapshots.COW_GROUP.equals(q.group)) continue;", "if (true) continue;"),
    ("grd_dm_exempt_none", E, "if (p.lp.cleared.contains(q.name) && Snapshots.COW_GROUP.equals(q.group)) continue;", "if (false) continue;"),
    ("grd_dm_exempt_any_group", E, "if (p.lp.cleared.contains(q.name) && Snapshots.COW_GROUP.equals(q.group)) continue;", "if (p.lp.cleared.contains(q.name)) continue;"),
    # ---- the planner
    ("lp_cow_refused_always", L, "if (p.name.endsWith(Snapshots.COW) && !spec.staleCow.contains(p.name))", "if (p.name.endsWith(Snapshots.COW))"),
    ("lp_cow_never_refused", L, "if (p.name.endsWith(Snapshots.COW) && !spec.staleCow.contains(p.name))", "if (false)"),
    ("lp_stale_unchecked", L, "if (p == null || !c.endsWith(Snapshots.COW) || !Snapshots.COW_GROUP.equals(p.group))", "if (false)"),
    ("lp_stale_name_unchecked", L, "if (p == null || !c.endsWith(Snapshots.COW) || !Snapshots.COW_GROUP.equals(p.group))", "if (p == null || !Snapshots.COW_GROUP.equals(p.group))"),
    ("lp_stale_group_unchecked", L, "if (p == null || !c.endsWith(Snapshots.COW) || !Snapshots.COW_GROUP.equals(p.group))", "if (p == null || !c.endsWith(Snapshots.COW))"),
    # ---- an update that was only begun (BegunTests)
    ("begun_never", N, "return state == UpdateState.INITIATED && !pending();", "return false;"),
    ("begun_other_slot", N, "if (!n.endsWith(target)) return", "if (false) return"),
    ("begun_mapped", N, "if (d.exists(d.mapper(n + dm))) return d.mapper(n + dm) + \" of the update", "if (false) return d.mapper(n + dm) + \" of the update"),
    ("begun_state_first", N, "        r.add(STATE);\n        return r;", "        r.add(0, STATE);\n        return r;"),
    ("begun_not_ended", E, "            endBegunUpdate(w, p);\n", ""),
    ("begun_old_space_taken", E, "            else staleOld.addAll(old);\n", ""),
    ("begun_doubt_ignored", E, "if (doubt != null && p.update.begun()) {", "if (false) {"),
    ("begun_dry_ends", E, "if (w.real) d.endUpdateFile(f);", "d.endUpdateFile(f);"),
    ("begun_no_read_back", E, "if (doubt != null) throw new Failure(\"leftover\", what", "if (false) throw new Failure(\"leftover\", what"),
    ("lp_old_name_unchecked", L, "if (!c.endsWith(Snapshots.COW)) throw new LpException(\"old COW", "if (false) throw new LpException(\"old COW"),
    ("lp_busy_no_exempt", L, "((s == staleSlot && stale.contains(p.name)) || (s == oldSlot && old.contains(p.name)))", "(false)"),
    ("lp_busy_no_old", L, "((s == staleSlot && stale.contains(p.name)) || (s == oldSlot && old.contains(p.name)))", "((s == staleSlot && stale.contains(p.name)))"),
    ("lp_busy_stale_any_slot", L, "(s == staleSlot && stale.contains(p.name))", "(stale.contains(p.name))"),
    ("lp_busy_old_any_slot", L, "(s == oldSlot && old.contains(p.name))", "(old.contains(p.name))"),
    ("lp_busy_any_group", L, "if (cow && ((s == staleSlot", "if (((s == staleSlot"),
    ("lp_busy_wrong_slot", L, "final int staleSlot = src, oldSlot = dst;", "final int staleSlot = dst, oldSlot = src;"),
    # ---- a retry after an install into slot t that never started: slot t's old table counted as free, only when needed
    ("lp_old_table_off", L, "List<Range> own = busy(head, g, staleSlot, spec.staleCow, oldSlot, spec.staleOld, true);",
     "List<Range> own = busy(head, g, staleSlot, spec.staleCow, oldSlot, spec.staleOld, false);"),
    ("lp_old_table_any_slot", L, "if (oldTable && s == oldSlot && !cow", "if (oldTable && !cow"),
    ("lp_old_table_cow", L, "if (oldTable && s == oldSlot && !cow && !p.name.endsWith(Snapshots.COW)) continue;", "if (oldTable && s == oldSlot) continue;"),
    ("lp_old_table_first", L, "            place(plan, spec, busy, bd, g, align, end);\n        } catch",
     "            place(plan, spec, busy(head, g, staleSlot, spec.staleCow, oldSlot, spec.staleOld, true), bd, g, align, end);\n        } catch"),
    ("lp_old_table_no_gain_check", L, "if (freeBytes(own, bd, align) <= freeBytes(busy, bd, align)) throw first;", "if (false) throw first;"),
    ("lp_old_table_busy_kept", L, "            busy = own;\n", ""),
    ("lp_old_table_unreported", L, "r.who.lastIndexOf('@')))) plan.reusedOld.add(r.who);", "r.who.lastIndexOf('@'))) && false) plan.reusedOld.add(r.who);"),
    ("en_old_table_unreported", E, "(p.lp.reusedOld.isEmpty() ? \"\" :", "(true ? \"\" :"),
    ("lp_stale_parts_kept", L, "if (spec.staleCow.contains(p.name)) { plan.cleared.add(p.name); continue; }", "if (false) { plan.cleared.add(p.name); continue; }"),
    ("lp_cow_group_kept", L, "                    && s.parts.stream().allMatch(x -> !Snapshots.COW_GROUP.equals(x.group) || spec.staleCow.contains(x.name))) continue;",
     "                    && false) continue;"),
    ("lp_cow_group_dropped_always", L, "            if (!spec.staleCow.isEmpty() && Snapshots.COW_GROUP.equals(gr.name)", "            if (Snapshots.COW_GROUP.equals(gr.name)",
     "equivalent on every fixture: a table with a cow group and no COW partition plans the same with or without the empty group (no test pins that byte)"),
    ("lp_target_group_strict", L, "if (from == null || !p.group.endsWith(spec.sourceSuffix)) throw", "if (true) throw"),
    ("lp_target_group_no_limit", L, "c.name = q.group; c.flags = from.flags; c.maxSize = from.maxSize;", "c.name = q.group; c.flags = from.flags; c.maxSize = 0;"),
    ("lp_align_device_only", L, "long align = Math.max(bd.alignment, g.blockSize) / SECTOR;", "long align = Math.max(bd.alignment / SECTOR, 1);"),
    ("lp_updated_kept", L, "q.attributes = pl != null ? p.attributes & ~ATTR_UPDATED : p.attributes;", "q.attributes = p.attributes;"),
    ("lp_updated_cleared_shared", L, "q.attributes = pl != null ? p.attributes & ~ATTR_UPDATED : p.attributes;", "q.attributes = p.attributes & ~ATTR_UPDATED;"),
    ("lp_kept_free_wrong", L, "plan.freeBytesKept = spec.staleCow.isEmpty() && spec.staleOld.isEmpty() ? plan.freeBytesBefore : freeBytes(busy(head, g), bd, align);", "plan.freeBytesKept = plan.freeBytesBefore;"),
    # ---- the independent review's mutants (review_cow_mutate.py), ported to
    # where the code lives now; all seven that survived there (paths, unreadable state, backup copy, overlap edge, COW
    # by group) are killed by literal paths and the cases added for them
    ("rv_backup_parse_ignored", E, 'why = "the backup copy of the running table does not parse: " + e.getMessage();', "why = null;"),
    ("rv_staleold_from_running", E, "Snapshots.staleOld(d, slotOrNull(p.head, p.ti, false), slotOrNull(p.head, p.ti, true))",
     "Snapshots.staleOld(d, slotOrNull(p.head, p.si, false), slotOrNull(p.head, p.si, true))"),
    ("rv_clearable_target_suffix", E, "Lp.readSlot(p.head, p.si, true), p.s, p.t);", "Lp.readSlot(p.head, p.si, true), p.t, p.t);"),
    ("rv_grd_unmap_reads_target", E, "Lp.Partition q = Lp.readSlot(p.head, p.si, false).find(name);", "Lp.Partition q = Lp.readSlot(p.head, p.ti, false).find(name);"),
    ("rv_state_path", N, 'STATE = DIR + "/state"', 'STATE = DIR + "/statx"'),
    ("rv_snapshots_path", N, 'SNAPSHOTS = DIR + "/snapshots/"', 'SNAPSHOTS = DIR + "/snapshotx/"'),
    ("rv_boot_indicator_path", U, 'BOOT_INDICATOR = "snapshot-boot";', 'BOOT_INDICATOR = "snapshot-bootx";'),
    ("rv_dir_path", N, 'DIR = "/metadata/ota";', 'DIR = "/metadata/otx";'),
    ("rv_state_unreadable_none", N, 'u.state = UpdateState.UNKNOWN;\n                u.stateWhy = "unreadable: "', 'u.state = UpdateState.NONE;\n                u.stateWhy = "unreadable: "'),
    ("rv_clr_overlap_edge", N, "if (e.targetData < f.targetData + f.numSectors && f.targetData < e.targetData + e.numSectors)",
     "if (e.targetData + 1 < f.targetData + f.numSectors && f.targetData + 1 < e.targetData + e.numSectors)"),
    ("rv_busy_exempt_primary_only", L, "if (cow && ((s == staleSlot", "if (c == 0 && cow && ((s == staleSlot"),
    ("rv_cowof_group_only", N, "for (Lp.Partition p : m.parts) if (p.name.endsWith(COW)) r.add(p);", "for (Lp.Partition p : m.parts) if (COW_GROUP.equals(p.group)) r.add(p);"),
    ("rv_leftover_info_when_unsure", E, "            staleCow.addAll(names);\n", "            staleCow.addAll(names); if (names.size() > 1) staleCow.remove(names.get(1));\n"),
]


def heads_given():
    """both real heads named in LF_COW_HEADS and readable: without them the lp_busy_* mutants would survive unseen"""
    got = dict(h.split(":", 1) for h in os.environ.get("LF_COW_HEADS", "").split() if ":" in h)
    missing = [k for k in ("z9x", "rs30") if not os.path.isfile(got.get(k, ""))]
    if missing:
        print("REFUSED: LF_COW_HEADS lacks a readable %s super head (z9x:<Z9X G0082 head> rs30:<RS30 G0155 head>)" % " and ".join(missing))
    return not missing


if __name__ == "__main__":
    sys.exit(dsu_z9x_mutate.main(MUTANTS, "ota:") if heads_given() else 2)
