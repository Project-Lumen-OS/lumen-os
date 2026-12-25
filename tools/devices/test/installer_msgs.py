#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""The texts of the installer for a computer (installer/lib/messages.tsv) and the calls of their ids in its two scripts.

lumen-install.sh (m ID value...) and lumen-install.ps1 (M ID value...) show the user only texts of the catalog. A mistake here
is a text that the user sees as [id], one without its value, or one that only one of the two installers knows:
  - the catalog: the columns id, en, ru, ar, be, de, es, fr, it, ja, kk, ko, pl, pt, tr, uk, zh-CN, zh-TW; one row per
    id (lower case, digits, '_'), ID.win right after ID; every text with only the escapes \\n, \\t and \\\\; English in
    every row; each translation has exactly the values {1}, {2}, ... of its English; no dash, no semicolon and none of the
    internal words of BANNED (the house style of every public text), and no model, board, firmware or checksum: those are
    in lib/projector.conf alone;
  - the calls: every id a script calls is a row (the ps1 reads ID.win where there is one), each call gives exactly
    the values its text has ({1} to {n}, n values), every row is called by a script;
  - both scripts call the same ids, except those that each one words in its own way (SH_ONLY, PS_ONLY below). A new text
    called by one script only turns this red until it is called by the other or listed here;
  - both scripts take the same Platform-Tools of Google (version, sha256) and the same port for their adb server, and the ps1
    never calls adb or fastboot by name: PowerShell names ignore case, so 'adb' would be its own function Adb.
    python3 tools/devices/test/installer_msgs.py
Exit status 0 only when every check passes.
"""
import hashlib
import os
import re
import sys
from pathlib import Path

G = Path(os.path.abspath(__file__)).parents[3]
INST = G / "installer"
LANGS = ["en", "ru", "ar", "be", "de", "es", "fr", "it", "ja", "kk", "ko", "pl", "pt", "tr", "uk", "zh-CN", "zh-TW"]
SPECIAL = {"answer_yes"}   # read by ask / Ask as a word list, not shown as a text
# words that never go into a public text, as the first 16 hex digits of the sha256 of the lower-case word
BANNED = {"67eb23d1aa53ac05", "33120debdf8cd9e4", "0a5021d58d1e5829"}

# ids one script calls and the other does not: each is a text the two scripts word in their own way (the ps1
# has its own lines for Windows, or one script has a step the other does not)
SH_ONLY = set("""
adb_push_zip_failed_run cannot_unpack_install_unzip googles_platform_tools_run_macos if_projector_not_come_back
lumen_os_runs_clean_data macos_helper_file_delete_copy openssl_needed_check_image projector_did_not_appear_cable
which_stick_bash_lumen_install
""".split())
PS_ONLY = set("""
adb_push_zip_failed cannot_unpack_nothing_done if_projector_not_come_back_2 lumen_os_runs_clean_data_2
macos_helper_file_delete n1_settings_network_internet_join n1_usb_port_only_fat32 n2_pull_power_adapter_wait
n2_settings_device_preferences n3_note_what_see_xgimi n3_settings_device_preferences n4_find_cause_we_need
n5_back_stock_erases_everything projector_did_not_appear_cable_5 usb_stick_card_external_network
when_projector_asks_allow_usb which_stick_lumen_install_cmd windows_sees_usb_device_without
""".split())


# ------------------------------------------------------------------ reading the values of a call
def sh_close(s, i, close):  # s[i] just after an opening $( or ${: index of the matching close char
    depth, n = 1, len(s)
    while i < n:
        c = s[i]
        if c == "\\":
            i += 2
            continue
        if c == "'" and close == ")":
            i = s.index("'", i + 1) + 1
            continue
        if c == '"':
            i = sh_dq_end(s, i + 1)
            continue
        if s.startswith("$(", i) or s.startswith("${", i):
            i = sh_close(s, i + 2, ")" if s[i + 1] == "(" else "}") + 1
            continue
        if c == ("(" if close == ")" else "{"):
            depth += 1
        elif c == close:
            depth -= 1
            if depth == 0:
                return i
        i += 1
    raise ValueError("unbalanced")


def sh_dq_end(s, i):  # s[i] just after '"': index after the closing '"'
    while True:
        c = s[i]
        if c == "\\":
            i += 2
        elif c == '"':
            return i + 1
        elif s.startswith("$(", i) or s.startswith("${", i):
            i = sh_close(s, i + 2, ")" if s[i + 1] == "(" else "}") + 1
        else:
            i += 1


def sh_values(s, i):  # the shell words after 'm ID' at s[i]: their number
    n = 0
    while True:
        while i < len(s) and s[i] in " \t":
            i += 1
        if i >= len(s) or s[i] in ";\n)|&>":
            return n
        while i < len(s) and s[i] not in " \t;\n)|&>":
            c = s[i]
            if c == "'":
                i = s.index("'", i + 1) + 1
            elif c == '"':
                i = sh_dq_end(s, i + 1)
            elif s.startswith("$(", i) or s.startswith("${", i):
                i = sh_close(s, i + 2, ")" if s[i + 1] == "(" else "}") + 1
            elif c == "\\":
                i += 2
            else:
                i += 1
        n += 1


def ps_close(s, i):  # s[i] just after '(': index of the matching ')'
    depth = 1
    while True:
        c = s[i]
        if c == "`":
            i += 2
            continue
        if c == "'":
            i += 1
            while not (s[i] == "'" and s[i + 1:i + 2] != "'"):
                i += 2 if s[i:i + 2] == "''" else 1
            i += 1
            continue
        if c == '"':
            i = ps_dq_end(s, i + 1)
            continue
        if c in "({":
            depth += 1
        elif c in ")}":
            depth -= 1
            if depth == 0:
                return i
        i += 1


def ps_dq_end(s, i):
    while True:
        c = s[i]
        if c == "`":
            i += 2
        elif c == '"':
            if s[i + 1:i + 2] == '"':
                i += 2
            else:
                return i + 1
        elif s.startswith("$(", i):
            i = ps_close(s, i + 2) + 1
        else:
            i += 1


def ps_values(s, i):
    n = 0
    while True:
        while i < len(s) and s[i] in " \t":
            i += 1
        if i >= len(s) or s[i] in ";\n)}|":
            return n
        c = s[i]
        if c == '"':
            i = ps_dq_end(s, i + 1)
        elif c == "'":
            i += 1
            while not (s[i] == "'" and s[i + 1:i + 2] != "'"):
                i += 2 if s[i:i + 2] == "''" else 1
            i += 1
        elif c == "$" and s.startswith("$(", i):
            i = ps_close(s, i + 2) + 1
        else:
            while i < len(s) and s[i] not in " \t;\n)}|":
                i += 1
        n += 1


SH_PRE = ("$(", "(", ";", "&&", "||", "{", "|", ")", " then", " else", " do")


def sh_calls(src):  # [(id, values, line)] of every 'm ID ...' in command position
    out = []
    for mm in re.finditer(r"(?<![\w$./=-])m ([a-z0-9_]+)\b", src):
        ls = src.rfind("\n", 0, mm.start()) + 1
        pre = src[ls:mm.start()].rstrip(" \t")
        if pre.lstrip().startswith("#") or not (pre == "" or pre.endswith(SH_PRE) or pre in ("then", "else", "do")):
            continue
        out.append((mm.group(1), sh_values(src, mm.end()), src.count("\n", 0, mm.start()) + 1))
    return out


def ps_calls(src):
    out = []
    for mm in re.finditer(r"(?<![\w$-])M ([a-z0-9_]+)\b", src):
        ls = src.rfind("\n", 0, mm.start()) + 1
        if src[ls:mm.start()].lstrip().startswith("#"):
            continue
        out.append((mm.group(1), ps_values(src, mm.end()), src.count("\n", 0, mm.start()) + 1))
    return out


# ------------------------------------------------------------------ the checks
def parse(tsv):  # -> (rows [(id, [cells])], problems)
    bad, rows, head = [], [], None
    for k, line in enumerate(tsv.split("\n"), 1):
        if line == "" or line.startswith("#"):
            continue
        f = line.split("\t")
        if head is None:
            head = f
            if f != ["id"] + LANGS:
                bad.append("header: %s, want %s" % (f, ["id"] + LANGS))
            continue
        if len(f) != len(LANGS) + 1:
            bad.append("line %d (%s): %d columns, want %d" % (k, f[0], len(f), len(LANGS) + 1))
            continue
        rows.append((f[0], f[1:]))
    return rows, bad


def phs(t):
    return set(re.findall(r"\{([1-9][0-9]?)\}", t))


def conf_values():  # the model, board, fastboot product, firmware and restore md5 of the projector
    out = set()
    for l in (INST / "lib" / "projector.conf").read_text(encoding="utf-8").splitlines():
        k, _, v = l.partition("=")
        if k in ("MODEL", "BOARD", "FB_PRODUCT", "VENDOR_OK", "RESTORE_MD5"):
            out.update(x for x in re.split(r"[ :]", v) if x and (k != "RESTORE_MD5" or re.fullmatch(r"[0-9a-f]{32}", x)))
    return sorted(out)


def pins(sh, ps):  # what both scripts say about Google's tools, and no call by name in the ps1
    bad = []
    for what, a, b in (("Platform-Tools version", r"^PT_VER=([0-9.]+)", r'^\$PtVer = "([0-9.]+)"'), ("adb port", r"^ADB_PORT=(\d+)", r'^\$AdbPort = "(\d+)"'),
                       ("sha256 for macOS", r"^PT_SHA_darwin=(\w+)", r'\bdarwin = "(\w+)"'), ("sha256 for Linux", r"^PT_SHA_linux=(\w+)", r'\blinux = "(\w+)"')):
        x, y = re.search(a, sh, re.M), re.search(b, ps, re.M)
        if not x or not y or x.group(1) != y.group(1):
            bad.append("the two scripts have another %s: %s and %s" % (what, x and x.group(1), y and y.group(1)))
    for x in re.finditer(r'^[^#\n]*&\s*"?(adb|fastboot)(\.exe)?"?(\s|$)', ps, re.M):
        bad.append("lumen-install.ps1:%d calls %s by name" % (ps.count("\n", 0, x.start()) + 1, x.group(1)))
    return bad


def check(tsv, sh, ps, shc=None, psc=None):
    rows, bad = parse(tsv)
    ids, base = {}, {}
    prev = None
    for i, cells in rows:
        if not re.fullmatch(r"[a-z0-9_]+(\.win)?", i):
            bad.append("id %r: lower case letters, digits and '_' only (and .win)" % i)
        if i in ids:
            bad.append("id %s twice" % i)
        ids[i] = cells
        if i.endswith(".win") and prev != i[:-4]:
            bad.append("%s does not follow its row %s" % (i, i[:-4]))
        prev = i
        if not cells[0]:
            bad.append("%s: no English" % i)
        en = phs(cells[0])
        if en and en != {str(k) for k in range(1, len(en) + 1)}:
            bad.append("%s: the values are not {1} to {%d}: %s" % (i, len(en), sorted(en)))
        for lang, c in zip(LANGS, cells):
            if "\\" in re.sub(r"\\[nt\\]", "", c) or "\r" in c:
                bad.append("%s/%s: an escape other than \\n, \\t, \\\\" % (i, lang))
            if c and phs(c) != en:
                bad.append("%s/%s: values %s, the English has %s" % (i, lang, sorted(phs(c)), sorted(en)))
            if re.search("[\u2014\u2013;\uff1b\u061b]| - ", c):
                bad.append("%s/%s: a dash or a semicolon (plain sentences: a full stop or a comma)" % (i, lang))
            for w in set(re.findall(r"[a-z_]+", c.lower())):
                if hashlib.sha256(w.encode()).hexdigest()[:16] in BANNED:
                    bad.append("%s/%s: the word '%s' never goes into a public text" % (i, lang, w))
    shc = sh_calls(sh) if shc is None else shc
    psc = ps_calls(ps) if psc is None else psc
    for who, calls, win in (("lumen-install.sh", shc, False), ("lumen-install.ps1", psc, True)):
        for i, n, line in calls:
            if i not in ids or i.endswith(".win"):
                bad.append("%s:%d calls %s, which the catalog does not have" % (who, line, i))
                continue
            row = ids.get(i + ".win", ids[i]) if win else ids[i]
            want = len(phs(row[0]))
            if i not in SPECIAL and n != want:
                bad.append("%s:%d: %s with %d values, its text has %d" % (who, line, i, n, want))
    used_sh = {i for i, _, _ in shc}
    used_ps = {i for i, _, _ in psc}
    for i in ids:
        b = i[:-4] if i.endswith(".win") else i
        if i.endswith(".win") and b not in used_ps:
            bad.append("%s: the ps1 does not call %s" % (i, b))
        elif not i.endswith(".win") and b not in used_sh | used_ps:
            bad.append("%s: called by neither script" % i)
    for i in sorted(used_sh - used_ps - SH_ONLY):
        bad.append("%s: called by lumen-install.sh only (call it in the ps1 too, or list it in SH_ONLY)" % i)
    for i in sorted(used_ps - used_sh - PS_ONLY):
        bad.append("%s: called by lumen-install.ps1 only (call it in lumen-install.sh too, or list it in PS_ONLY)" % i)
    for i in sorted((SH_ONLY - (used_sh - used_ps)) | (PS_ONLY - (used_ps - used_sh))):
        bad.append("%s: listed as called by one script only, but it is not (take it out of the list)" % i)
    helptext = sh.split("\nset -u\n", 1)[0].split("\n", 1)[-1]
    if re.search("[\u2014\u2013;]", helptext):
        bad.append("lumen-install.sh: its --help header has a dash or a semicolon")
    for who, src, pat in (("lumen-install.sh", sh, r"; \$\(m "), ("lumen-install.ps1", ps, r";\s*\"\s*\+\s*\(M ")):
        for x in re.finditer(pat, src):
            bad.append("%s:%d joins two texts with a semicolon" % (who, src.count("\n", 0, x.start()) + 1))
    for v in conf_values():
        if v.lower() in tsv.lower():
            bad.append("messages.tsv names '%s': take it from lib/projector.conf" % v)
    return bad, len(rows), len(shc), len(psc)


# gawk (the awk of Fedora, Arch and of Debian or Ubuntu once gawk is installed) stops with a fatal error on a
# variable named like one of its built-in functions, so the joined lists of a message come out empty there
GAWK_BUILTINS = set("and or xor compl lshift rshift length index split sub gsub gensub substr match sprintf tolower toupper "
                    "int log exp sin cos sqrt atan2 rand srand system close fflush systime strftime mktime asort asorti "
                    "patsplit isarray typeof strtonum".split())


def awk_names(sh):  # every -v NAME= of an awk call, up to its program's opening quote
    return ["lumen-install.sh:%d: awk -v %s= is a gawk built-in name" % (sh.count("\n", 0, m.start()) + 1, v)
            for m in re.finditer(r"\bawk\b[^'\n]*", sh) for v in re.findall(r"-v ([A-Za-z_]\w*)=", m.group(0))
            if v in GAWK_BUILTINS]


def main():
    tsv = (INST / "lib" / "messages.tsv").read_text(encoding="utf-8")
    sh = (INST / "lumen-install.sh").read_text(encoding="utf-8")
    ps = (INST / "lumen-install.ps1").read_text(encoding="utf-8-sig")
    shc, psc = sh_calls(sh), ps_calls(ps)
    bad, nrows, nsh, nps = check(tsv, sh, ps, shc, psc)
    bad += awk_names(sh) + pins(sh, ps)
    for b in bad:
        print("FAIL " + b)
    rows, _ = parse(tsv)
    filled = {l: sum(1 for _, c in rows if c[k]) for k, l in enumerate(LANGS)}
    if not bad:
        print("ok   messages.tsv: %d rows, %d calls in lumen-install.sh and %d in lumen-install.ps1 agree; translated rows: %s"
              % (nrows, nsh, nps, ", ".join("%s %d" % (l, n) for l, n in filled.items())))
    print("installer messages: %s" % ("OK" if not bad else "%d failed" % len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
