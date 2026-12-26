#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of sign_order.py and key_files.py: each one must turn sign_order_test.py red. Those of the modules are asked by sign_order_module_test.py, if its three
variables are set (LUMEN_APEX_TOOLS, LUMEN_MODULE_KEYS, LUMEN_MODULE), and are left out without them.
  python3 tools/sign/test/sign_order_mutate.py"""
import concurrent.futures
import os
import shutil
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
FILE, KEYS = "tools/sign/sign_order.py", "tools/sign/key_files.py"
COPY = ("tools/sign", "apps/sdk/testkeys")
MUTANTS = {
    # the order
    "any_form": ('need(first == ["lumen-sign-order", "1"], ', "need(True, "),
    "cut_off_taken": ('need(text.endswith("\\n") and "\\r" not in text, ', "need(True, "),
    "facts_may_lack": ("need(set(self.facts) == set(FACTS), ", "need(True, "),
    "fact_twice": (" and cells[0] not in self.facts, ", ", "),
    "other_model": ('need(self.facts["model"] == model, ', "need(True, "),
    "not_sorted": ("need(self.rows and paths == sorted(set(paths)), ", "need(self.rows and len(paths) == len(set(paths)), "),
    "file_twice": ("paths == sorted(set(paths))", "paths == sorted(paths)"),
    "no_rows": ("need(self.rows and paths", "need(paths"),
    "path_up": (' and ".." not in self.path.split("/")', ""),
    "path_from_root": ('PATH = re.compile(r"', 'PATH = re.compile(r"/?'),
    "inner_in_package": ('need(self.kind != "apk" and PATH', "need(PATH"),
    "inner_twice": ("need(path not in self.inner, ", "need(True, "),
    "empty_module": ('need(r.kind == "apk" or self.full or r.inner, ', "need(True, "),
    "certificate_may_lack": ("need(self.roles <= set(self.certificates), ", "need(True, "),
    "certificate_too_many": ("need(set(self.certificates) <= self.roles | modules, ", "need(True, "),
    "any_role_for_any_model": ("need(self.roles <= self.may, ", "need(True, "),
    "model_without_row": ("need(model in rules, ", "need(rules.setdefault(model, (model, {PLATFORM}, MODULE)), "),
    "release_module_for_any_model": ('need(r.kind == "apk" or r.role == (MODULE if own == MODULE else RELEASE), ', "need(True, "),
    "file_beside_order": (' and os.listdir(os.path.join(folder, model)) == ["order.tsv"], ', ", "),
    "stray_object": ('    need(not strays, "%s: no order names', '    need(True, "%s: no order names'),
    "unknown_model": ('need(not unknown, "no order for', 'need(True, "no order for'),
    "object_not_read": ("need(os.path.getsize(file) == size and apexlib.sha256_file(file) == sha, ", "need(os.path.getsize(file) == size, "),
    "size_not_asked": ("need(os.path.getsize(file) == size and apexlib", "need(apexlib"),
    # the keys
    "certificate_of_order_ignored": ("need(self.of[role].sha == order.certificates[role], ", "need(True, "),
    "public_key_taken": ("need(self.of[role].sha not in tools.aosp, ", "need(True, "),
    "open_folder_taken": ("        check_folder(folder)\n        if any", "        if any"),
    "folder_of_modules_not_asked": ('            check_folder(os.path.join(folder, "apex"))\n', "            pass\n"),
    "folder_of_the_table_ignored": ("os.path.join(a.keys, order.keys)", "os.path.join(a.keys, order.model)"),
    "changed_modules_keep_keys": ("(MODULE if own == MODULE else RELEASE), ", "(RELEASE if own == RELEASE else MODULE), "),
    # a package
    "foreign_package_signed": ("need(self.role_after(digest, name, inside) == role, ", "need(True, "),
    "broken_package_signed": ('        need(said, what + " has a signature that does not hold")\n        need(len(', '        if not said:\n            return None\n        need(len('),
    "v1_lost": ('schemes.get("v1", False), ', "False, "),
    "v3_for_all": ('schemes.get("v3", False) or schemes.get("v3.1", False))', "True)"),
    "own_package_without_v3": ("(False, True) if schemes is None", "(False, False) if schemes is None"),
    "not_aligned": ('if subprocess.run([self.t.zipalign, "-c", "4", file], capture_output=True).returncode:', "if False:"),
    "aligned_anew": ('"--alignment-preserved", "true"', '"--alignment-preserved", "false", "--lib-page-alignment", "4096"'),
    # the finished files
    "key_not_in_finished": ('["apk", sha, key.sha, self.t.sha]', '["apk", sha, self.t.sha]'),
    "file_not_in_finished": ('["apk", sha, key.sha, self.t.sha]', '["apk", key.sha, self.t.sha]'),
    "nothing_kept": ("        if not file:\n            w = ", "        if True:\n            w = "),
    "damaged_finished_taken": ("if apexlib.sha256_file(file) == name:", "if True:"),
    # the way back
    "older_answer_taken": ('["order", order.sha], ["path", "unsigned", "signed", "size"]] and lines', '["order", lines[1][-1]], ["path", "unsigned", "signed", "size"]] and lines'),
    "stray_answer_taken": ('need(not strays, "%s has something else', 'need(True, "%s has something else'),
    "old_objects_stay": ("- named:       # of an order", "- named - set(os.listdir(os.path.join(a.signed, \"objects\"))):       # of an order"),
    "others_thrown_away": ("return {signed for o in others if o.model in models for", "return {signed for o in others if o.model is None for"),
    "check_no_certificate": ("need(V2 in found and all(v == [certificate] for v in found.values()), ", "need(V2 in found, "),
    "check_no_content": ("need(was == now, ", "need(True, "),
    # the key of the film database
    "film_key_for_all": ("    if os.path.basename(path) != HOME:\n        return False\n", ""),
    "film_key_not_in_finished": ('self.t.sha] + film, make)', 'self.t.sha], make)'),
    "release_without_film_key": ('need(all(o.facts["version"] == "0.0.0" for o in wants), ', "need(True, "),
    "open_film_key": ('need(not os.stat(file).st_mode & 0o077, "%s must have the mode 600" % file)', "pass"),
    "any_film_key": ("need(FILM_KEY.fullmatch(key), ", "need(True, "),
    "film_key_anywhere_in_check": ("if os.path.basename(row.path) == HOME and now", "if now"),
    "check_unsigned_taken": ("need(signed != row.sha, ", "need(True, "),
    "check_mode_signs": ("    if a.check:\n        return\n", ""),
    # two file systems
    "compare_no_nodes": ("            need(a == b, ", "            need(True, "),
    "compare_no_content": ("need(files_before.get(path) == files_after.get(path), ", "need(True, "),
    "compare_no_package": ("need(files_after[path] == signed[path], ", "need(True, "),
    "compare_no_paths": ("need(set(before) == set(after) and set(files_before) == set(files_after), ", "need(True, "),
    "compare_no_sizes": ('            if path in signed:\n                a, b = [[re.sub(r"Size: \\d+$", "", line) for line in v] for v in (a, b)]\n',
                         '            a, b = [[re.sub(r"Size: \\d+$", "", line) for line in v] for v in (a, b)]\n            if path in signed:\n'),
}
OF_KEYS = {
    "open_key_taken": ("need(not secret or not os.stat(self.pk8).st_mode & 0o077, ", "need(True, "),
    "pair_not_asked": ("need(self.der and of_key and of_key == of_certificate, ", "need(self.der, "),
    "open_folder_taken": ("need(not mode & 0o077, ", "need(True, "),
}
OF_MODULES = {
    "tools_not_proven": ("need(read(again) == system, ", "need(True, "),
    "left_behind_not_seen": ("need(not roles & keys.may, ", "need(True, "),
    "all_has_to_go": ("need(not roles & keys.may, ", "need(not roles & set(ROLES), "),
    "missing_package": ('need(not gone, "%s has no', 'need(True, "%s has no'),
    "module_keys_not_asked": ("need([d for d, _ in said[1]] == [k.sha] and z.read(apexlib.PUBKEY) == k.public, ", "need(True, "),
    "name_not_asked": ("need(name == row.name, ", "need(True, "),
    "kind_not_asked": ('need(box["kind"] == row.kind, ', "need(True, "),
    "packages_not_put_in": ("            shutil.copyfile(file, os.path.join(tree, path))\n", "            pass\n"),
    "old_public_key": ("apexlib.PUBKEY: k.public}, k, signed)", "apexlib.PUBKEY: z.read(apexlib.PUBKEY)}, k, signed)"),
    "old_public_key_outside": ("apexlib.PUBKEY: k.public, apexlib.MANIFEST: manifest}", "apexlib.PUBKEY: was.read(apexlib.PUBKEY), apexlib.MANIFEST: manifest}"),
    "old_digest_outside": ('        manifest = manifest.replace(old.encode(), apexlib.avb_info(img)["root_digest"].encode())\n', ""),
    "capex_as_apex": ('        if row.kind == "capex":\n            signed = self.compress', '        if False:\n            signed = self.compress'),
}


def killed(name, change, test, file=FILE):
    with tempfile.TemporaryDirectory() as t:
        for d in COPY:
            shutil.copytree(os.path.join(ROOT, d), os.path.join(t, d), ignore=shutil.ignore_patterns("__pycache__"))
        path = os.path.join(t, file)
        with open(path, encoding="utf-8") as f:
            text = f.read()
        old, new = change
        if text.count(old) != 1:
            return name, "STALE, its text is there %d times" % text.count(old)
        with open(path, "w", encoding="utf-8") as f:
            f.write(text.replace(old, new))
        r = subprocess.run([sys.executable, "-B", os.path.join(t, "tools/sign/test", test)], capture_output=True, text=True)
        return name, "killed" if r.returncode else "SURVIVED"


jobs = [(n, c, "sign_order_test.py") for n, c in MUTANTS.items()] + [(n, c, "sign_order_test.py", KEYS) for n, c in OF_KEYS.items()]
if all(v in os.environ for v in ("LUMEN_APEX_TOOLS", "LUMEN_MODULE_KEYS", "LUMEN_MODULE")):
    jobs += [(n, c, "sign_order_module_test.py") for n, c in OF_MODULES.items()]
else:
    print("sign_order_mutate: %d mutants of the modules are left out, no LUMEN_MODULE" % len(OF_MODULES))
for test in sorted({j[2] for j in jobs}):
    if subprocess.run([sys.executable, "-B", os.path.join(ROOT, "tools/sign/test", test)], capture_output=True).returncode:
        sys.exit("sign_order_mutate: %s is red without a mutant" % test)
with concurrent.futures.ThreadPoolExecutor(max(1, (os.cpu_count() or 2) // 3)) as pool:
    results = list(pool.map(lambda j: killed(*j), jobs))
bad = [r for r in results if r[1] != "killed"]
for name, what in bad:
    print("%s: %s" % (name, what))
print("sign_order_mutate: %d of %d mutants killed" % (len(results) - len(bad), len(results)))
sys.exit(1 if bad else 0)
