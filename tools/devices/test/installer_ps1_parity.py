#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Static parity of the FLOW=ab-fastbootd way in the two installers.

installer/lumen-install.sh (the abf_* section) and installer/lumen-install.ps1 (the Abf-* section) must do the
same, read straight from their source, nothing run:
  - the profile keys: P_KEYS (sh) and $PKeys (ps1), in the same order, and the keys a FLOW profile must have;
  - the fastboot actions the ab-fastbootd branch of fb_allowed / Fb-Allowed lets through, the format there only
    while the last 'getvar all' read snapshot-update-status none, and the format of fb_do / Fb-Do there (the
    profile's WIPE_FS: 'format:ext4', or with WIPE_FS=f2fs '--fs-options=casefold,projid format:f2fs userdata' and
    'format:f2fs metadata', the Z9X way; WIPE_FS checked the same way, ext4 when it is not given);
  - the 'getvar all' keys the fastbootd check reads (abf_fbd_check / Abf-Fbd-Check), the *-cow test and the KEEP
    loop;
  - the *-cow leftovers: the STOP of the fastbootd check (cow_odd / Cow-Odd), their delete before the first write
    (abf_cow_clear / Abf-Cow-Clear, also before the add-on's room check), each through cow_leftover / Cow-Leftover;
    the rule itself runs on both in installer_cow_rules.sh / .ps1;
  - the fastboot calls of the write, in source order (abf_write / Abf-Write, abf_fbd_check, abf_fb_stop, abf_room,
    and the Google services add-on: abf_gapps_write, abf_gapps_install, abf_gapps_remove, abf_gapps_wipe);
    lumen_gapps_addon of the running slot (create, resize, flash, delete) let through only with GAPPS_ALLOW, the only delete
    an Abf-Gapps-* function may send;
  - no 'rescue' command in either installer (it was removed): no rescue function, no 'rescue' in a command list,
    no rescue mode of the fastbootd check (it always tests the saved slot, slot-successful and the update state);
  - the commands: the ones that are not there yet, gapps and gsf gated on GAPPS_ALLOW, the ones that set up adb and
    fastboot first;
  - MODELS_CHECK_ONLY: the live gate (abf_live_gate / Abf-Live-Gate) right after the device check of every write
    ('flash', 'all' after its check, 'gapps --zip', 'gapps --remove'), and a check of such a model never kept as a step
    done; and the table itself, where the tree has the installers that run on the projector (dsu_revisions.py, the
    source tree): for every FLOW profile with MODELS_OK, its (model, firmware) pairs are the live and dry-run rows of
    their table, its MODELS_CHECK_ONLY the models with dry-run rows only, and the Lumen Installer's list (the models it
    starts with the install open, installer_index.py) the other ones: the
    one live switch of a model in testing moves all the installers together or turns this red;
  - a profile that is not finished (values that start with TODO, lib/devices.conf header): the same keys may say
    TODO, each check of such a key is skipped only for TODO, every command but 'check' stops before adb and fastboot,
    'check' stops at its end (never 'check passed'), and another projector's installer names it as not supported yet;
  - ABI: the image's ro.system.product.cpu.abilist against the profile's ABI, right after its LUMEN_PROP;
  - every text the user reads: the two sections call the same message ids (m ID / M ID, installer/lib/messages.tsv),
    plus the mke2fs check and the image owner; where the ps1 reads a Windows wording (the row ID.win), its English
    and Russian equal the row ID once the values are <v>, the white space is one space, '\\' is '/', the option names
    are the ps1 ones (--ip -> -Ip, ...), 'bash lumen-install.sh' is 'lumen-install.cmd' and the final '.' or ':' is
    dropped. Allowed differences are listed below (WINDOWS_TEXT, SH_ONLY), each with its reason; the catalog itself
    (every id there, the values of each call, all languages) is checked by installer_msgs.py;
  - neither installer, nor this test or installer_ps1_hb.sh, names a value of a FLOW projector (its model,
    board, fastbootd product, firmware, Lumen OS device value, the allow-list hashes); no em dash.
    python3 tools/devices/test/installer_ps1_parity.py
Exit status 0 only when every check passes.
"""
import os
import re
import sys
from pathlib import Path

G = Path(os.path.abspath(__file__)).parents[3]
SH = G / "installer" / "lumen-install.sh"
PS = G / "installer" / "lumen-install.ps1"
CMD = G / "installer" / "lumen-install.cmd"
CONF = G / "installer" / "lib" / "devices.conf"
MSGS = G / "installer" / "lib" / "messages.tsv"
TESTS = [Path(os.path.abspath(__file__)), Path(os.path.abspath(__file__)).parent / "installer_ps1_hb.sh"]
RULE = "# ------------------------------------------------------------------ "

# The same text, worded for Windows: (sh text, ps1 text), applied to the normalized sh text before the compare.
WINDOWS_TEXT = [
    # fastboot mode on the cable: Linux needs udev rules, Windows a USB driver (as in the Play 6 part of the ps1)
    ("On Linux: udev permissions ('no permissions' in 'fastboot devices')", "On Windows the Google USB Driver is needed"),
    ("На Linux права udev ('no permissions' в 'fastboot devices')", "На Windows нужен Google USB Driver"),
    ("on Linux the udev permissions", "on Windows the Google USB Driver"),
    ("на Linux права udev", "на Windows Google USB Driver"),
]
# sh message ids the ps1 has no use for: the reason
SH_ONLY = {
    "openssl_needed_check_image": "the ps1 checks the signature with .NET (Verify-Sig)",
}
OPTS = [("bash lumen-install.sh", "lumen-install.cmd"), ("--ip", "-Ip"), ("--no-blobs", "-NoBlobs"),
        ("--blobs=embedded", "-Blobs embedded"), ("--unsigned-image", "-UnsignedImage"), ("--device", "-Device"),
        ("--serial", "-Serial"), ("--keep-data", "-KeepData"), ("--gapps-zip", "-GappsZip"), ("--zip", "-Zip"),
        ("--remove", "-Remove")]

FAILS = []


def fail(msg):
    FAILS.append(msg)
    print("FAIL " + msg)


def ok(msg):
    print("ok   " + msg)


def section(text, start, end):
    i = text.find(start)
    j = text.find(end, i + 1)
    if i < 0 or j < 0:
        fail("section not found: %r .. %r" % (start, end))
        return ""
    return text[i:j]


def one_line(line):
    return bool(re.search(r"\}\s*(#[^\"']*)?$", line.rstrip()))


def sh_fn(text, name):
    lines = text.split("\n")
    for k, l in enumerate(lines):
        if l.startswith(name + "() {"):
            if one_line(l):
                return l
            out = [l]
            for m in lines[k + 1:]:
                out.append(m)
                if m.startswith("}"):
                    break
            return "\n".join(out)
    fail("sh function %s not found" % name)
    return ""


def ps_fn(text, name):
    lines = text.split("\n")
    for k, l in enumerate(lines):
        if re.match(r"function %s(\(.*?\))?\s*\{" % re.escape(name), l):
            if one_line(l):
                return l
            out = [l]
            for m in lines[k + 1:]:
                out.append(m)
                if m.startswith("}"):
                    break
            return "\n".join(out)
    fail("ps1 function %s not found" % name)
    return ""


def code(body):  # without whole-line comments
    return "\n".join(l for l in body.split("\n") if not l.lstrip().startswith("#"))


# ---------------------------------------------------------------- string parsers (bash and PowerShell)
def sh_dq(s, i):  # s[i] == '"': the raw content (escapes kept as written, $(...) kept), index after the quote
    i += 1
    out = []
    while i < len(s) and s[i] != '"':
        if s[i] == "\\":
            out.append(s[i:i + 2])
            i += 2
        elif s.startswith("$(", i):
            j = sh_sub(s, i + 2)
            out.append(s[i:j])
            i = j
        else:
            out.append(s[i])
            i += 1
    return "".join(out), i + 1


def sh_sub(s, i):  # after '$(': the index after its ')'
    depth = 1
    while i < len(s):
        c = s[i]
        if c == '"':
            _, i = sh_dq(s, i)
            continue
        if c == "'":
            i = s.index("'", i + 1) + 1
            continue
        if c == "\\":
            i += 2
            continue
        if s.startswith("$(", i):
            i = sh_sub(s, i + 2)
            continue
        if c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0:
                return i + 1
        i += 1
    return i


def sh_arg(s, i):
    if s[i] == '"':
        raw, j = sh_dq(s, i)
        return raw.replace('\\"', '"').replace("\\\\", "\\").replace("\\$", "$"), j
    if s[i] == "'":
        j = s.index("'", i + 1)
        return s[i + 1:j], j + 1
    return None, i


def ps_dq(s, i):  # s[i] == '"'
    i += 1
    out = []
    while i < len(s):
        c = s[i]
        if c == "`":
            out.append(s[i + 1])
            i += 2
        elif c == '"':
            if s.startswith('""', i):
                out.append('"')
                i += 2
                continue
            break
        elif s.startswith("$(", i):
            j = ps_sub(s, i + 2)
            out.append(s[i:j])
            i = j
        else:
            out.append(c)
            i += 1
    return "".join(out), i + 1


def ps_sq(s, i):
    i += 1
    out = []
    while i < len(s):
        if s[i] == "'":
            if s.startswith("''", i):
                out.append("'")
                i += 2
                continue
            break
        out.append(s[i])
        i += 1
    return "".join(out), i + 1


def ps_here(s, i):  # s[i:i+2] == '@"'
    j = s.index('\n"@', i)
    return s[s.index("\n", i) + 1:j], j + 3


def ps_sub(s, i):  # after '$(': the index after its ')'
    depth = 1
    while i < len(s):
        c = s[i]
        if s.startswith('@"\n', i):
            _, i = ps_here(s, i)
            continue
        if c == '"':
            _, i = ps_dq(s, i)
            continue
        if c == "'":
            _, i = ps_sq(s, i)
            continue
        if s.startswith("$(", i):
            i = ps_sub(s, i + 2)
            continue
        if c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0:
                return i + 1
        i += 1
    return i


def ps_arg(s, i):
    if s.startswith('@"', i):
        return ps_here(s, i)
    if s[i] == '"':
        return ps_dq(s, i)
    if s[i] == "'":
        return ps_sq(s, i)
    return None, i


def pairs(text, word, arg):  # every 'word "en" "ru"' call: [(en, ru)]
    out = []
    i = 0
    while True:
        i = text.find(word + " ", i)
        if i < 0:
            return out
        start = i
        i += len(word) + 1
        if start > 0 and text[start - 1] not in "( \t\n=":
            continue
        if i >= len(text) or text[i] not in "\"'@":
            continue
        try:
            en, j = arg(text, i)
            while j < len(text) and text[j] in " \t":
                j += 1
            ru, j = arg(text, j)
        except (ValueError, IndexError):
            continue
        if en is not None and ru is not None:
            out.append((en, ru))


def unvar(s, sub_end):
    out = []
    i = 0
    while i < len(s):
        if s.startswith("$(", i):
            i = sub_end(s, i + 2)
            out.append("<v>")
        elif s.startswith("${", i):
            i = s.index("}", i) + 1
            out.append("<v>")
        elif s[i] == "$" and i + 1 < len(s) and re.match(r"[A-Za-z_0-9]", s[i + 1]):
            m = re.match(r"\$([0-9]|[A-Za-z_][A-Za-z0-9_]*(:[A-Za-z_][A-Za-z0-9_]*)?)", s[i:])
            i += len(m.group(0))
            out.append("<v>")
        else:
            out.append(s[i])
            i += 1
    return "".join(out)


def norm(s, sub_end):
    s = unvar(s, sub_end)
    s = re.sub(r"\s+", " ", s).strip().replace("\\", "/")
    for a, b in OPTS:
        s = s.replace(a, b)
    return s.rstrip(".: ")


def catalog():  # lib/messages.tsv: {id: (en, ru)}, the .win rows under their own id
    rows = {}
    head = None
    for line in MSGS.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        f = line.split("\t")
        if head is None:
            head = f
            continue
        un = [re.sub(r"\\(.)", lambda x: {"n": "\n", "t": "\t"}.get(x.group(1), x.group(1)), c) for c in f]
        rows[f[0]] = (un[head.index("en")], un[head.index("ru")])
    return rows


MSG = catalog()


def cnorm(s):  # a catalog text as norm() leaves a script text: the values {1}, {2}, ... are <v>
    s = re.sub(r"\{[0-9]+\}", "<v>", s)
    s = re.sub(r"\s+", " ", s).strip().replace("\\", "/")
    for a, b in OPTS:
        s = s.replace(a, b)
    return s.rstrip(".: ")


def sh_ids(body):  # the message ids the shell code calls (m ID ...)
    return set(re.findall(r"(?<![\w$./=-])m ([a-z0-9_]+)\b", code(body)))


def ps_ids(body):  # the message ids the ps1 code calls (M ID ...)
    return set(re.findall(r"(?<![\w$-])M ([a-z0-9_]+)\b", code(body)))


def sh_text(i):  # (en, ru) the shell installer shows for id i, normalized
    en, ru = MSG.get(i, ("<missing %s>" % i, ""))
    return (cnorm(en), cnorm(ru))


def ps_text(i):  # the same for the ps1: its Windows wording where the catalog has one
    en, ru = MSG.get(i + ".win", MSG.get(i, ("<missing %s>" % i, "")))
    return (cnorm(en), cnorm(ru))


def windows(p):
    a, b = p
    for x, y in WINDOWS_TEXT:
        a = a.replace(x, y)
        b = b.replace(x, y)
    return (a, b)


# ---------------------------------------------------------------- the checks
sh = SH.read_text(encoding="utf-8")
ps = PS.read_text(encoding="utf-8-sig")
shs = section(sh, RULE + "projectors with FLOW=ab-fastbootd", RULE + "main")
pss = section(ps, RULE + "projectors with FLOW=ab-fastbootd", "\nfunction Cmd-All {")
# the ps1 section ends with Abf-Main, as the sh one does (abf_main, then the 'main' rule): the Z9X functions that
# stand between Abf-Main and Cmd-All (Z9x-New-Install-If-Stock) are in the sh after that rule, so not compared here
_k = pss.find("\nfunction Abf-Main")
_e = pss.find("\n}\n", _k) if _k >= 0 else -1
if _e >= 0:
    pss = pss[:_e + 3]
else:
    fail("function Abf-Main not found at the end of the ps1 ab-fastbootd section")

# profile keys
m = re.search(r'^P_KEYS="([^"]*)"', sh, re.M)
shk = m.group(1).split() if m else []
m = re.search(r"^\$PKeys = @\(([^)]*)\)", ps, re.M)
psk = re.findall(r'"([A-Z_0-9]+)"', m.group(1)) if m else []
if shk and shk == psk:
    ok("P_KEYS = $PKeys (%d keys)" % len(shk))
else:
    fail("P_KEYS %s, $PKeys %s" % (shk, psk))
m = re.search(r"for k in ((?:[A-Z_]+:P_[A-Z_]+ ?)+); do", sh_fn(sh, "load_profile"))
shf = [k.split(":")[0] for k in m.group(1).split()] if m else []
m = re.search(r'foreach \(\$k in @\(((?:"[A-Z_]+",? ?)+)\)\)', ps_fn(ps, "Load-Profile").split('if (-not $abf) { return }')[-1])
psf = re.findall(r'"([A-Z_]+)"', m.group(1)) if m else []
if shf and shf == psf:
    ok("keys a FLOW profile must have: " + " ".join(shf))
else:
    fail("FLOW keys: sh %s, ps1 %s" % (shf, psf))
for k in ("SYSTEM_MAX", "SLOTS", "WIPE_PARTS", "BLOBS_ALLOW", "IMAGE_FS"):
    if ("$id.%s" % k) not in ps_fn(ps, "Load-Profile"):
        fail("Load-Profile does not check %s" % k)

# fb_allowed: the ab-fastbootd branch
m = re.search(r'if \[ "\$P_FLOW" = ab-fastbootd \]; then\n(.*?)\n  fi\n', sh_fn(sh, "fb_allowed"), re.S)
shb = m.group(1) if m else ""
m = re.search(r'if \(\$script:Prof\["FLOW"\] -ceq "ab-fastbootd"\) \{\n(.*?)\n  \}\n', ps_fn(ps, "Fb-Allowed"), re.S)
psb = m.group(1) if m else ""
sha = {a + ":" + p + ("<S>" if v else "") for a, p, v in re.findall(r'\b(flash|create|resize|format|delete|erase|wipe):"?([a-z0-9_]+)(\$ABF_S)?', shb)}
psa = {a + ":" + p + ("<S>" if v else "") for a, p, v in re.findall(r'"(flash|create|resize|format|delete|erase|wipe):([a-z0-9_]+)(\$sx)?"', psb)}
want = {"flash:system<S>", "create:lumen_blobs<S>", "resize:lumen_blobs<S>", "flash:lumen_blobs<S>", "format:userdata", "format:metadata",
        "create:lumen_gapps_addon<S>", "resize:lumen_gapps_addon<S>", "flash:lumen_gapps_addon<S>", "delete:lumen_gapps_addon<S>"}
if sha == psa == want:
    ok("allowed fastboot actions: " + " ".join(sorted(sha)))
else:
    fail("allowed fastboot actions: sh %s, ps1 %s, want %s" % (sorted(sha), sorted(psa), sorted(want)))
if not ("P_SLOTS" in shb and "P_WIPE" in shb and "'SLOTS'" in psb and "'WIPE_PARTS'" in psb and "return $false" in psb):
    fail("the ab-fastbootd branch does not check SLOTS and WIPE_PARTS in both")
else:
    ok("the branch checks the running slot against SLOTS and the format against WIPE_PARTS in both")
# lumen_gapps_addon (the only delete) only for a profile with GAPPS_ALLOW
if re.search(r'create:"lumen_gapps_addon\$ABF_S"\|resize:"lumen_gapps_addon\$ABF_S"\|flash:"lumen_gapps_addon\$ABF_S"\|delete:"lumen_gapps_addon\$ABF_S"\)\n\s+\[ -n "\$P_GAPPS_ALLOW" \] && return 0 ;;', shb) and \
   'if ($script:Prof["GAPPS_ALLOW"] -and (@("create:lumen_gapps_addon$sx", "resize:lumen_gapps_addon$sx", "flash:lumen_gapps_addon$sx", "delete:lumen_gapps_addon$sx") -ccontains "${act}:$part")) { return $true }' in psb:
    ok("lumen_gapps_addon of the running slot (create, resize, flash, delete) only with GAPPS_ALLOW in both")
else:
    fail("fb_allowed / Fb-Allowed: lumen_gapps_addon is not tied to GAPPS_ALLOW the same way")
if 'delete:*-cow) cow_leftover "$2" "$ABF_S" && return 0 ;;' in shb and \
   'if ($act -ceq "delete" -and "$part".EndsWith("-cow", [StringComparison]::Ordinal) -and (Cow-Leftover $script:AbfGv $part $sx)) { return $true }' in psb:
    ok("the delete of a *-cow only as a leftover of a finished update of the running slot (cow_leftover / Cow-Leftover) in both")
else:
    fail("fb_allowed / Fb-Allowed: the *-cow delete is not gated by cow_leftover / Cow-Leftover in both")
if '[ "$(abf_gv snapshot-update-status)" = none ] || return 1' in shb and \
   '(Gv-Val $script:AbfGv "snapshot-update-status") -ceq "none"' in psb:
    ok("the format only while snapshot-update-status is none (the last getvar all) in both")
else:
    fail("fb_allowed / Fb-Allowed: the format is not tied to snapshot-update-status none")
shd, psd = sh_fn(sh, "fb_do"), ps_fn(ps, "Fb-Do")
if re.search(r'if \[ "\$P_FLOW" = ab-fastbootd \] && \[ "\$P_WIPE_FS" = f2fs \]; then\n'
             r'\s+if \[ "\$part" = userdata \]; then fb --fs-options=casefold,projid format:f2fs userdata\n'
             r'\s+else fb format:f2fs "\$part"; fi[^\n]*\n'
             r'\s+elif \[ "\$P_FLOW" = ab-fastbootd \]; then fb format:ext4 "\$part"\n', shd) and \
   re.search(r'if \(\$script:Prof\["FLOW"\] -ceq "ab-fastbootd" -and \$script:Prof\["WIPE_FS"\] -ceq "f2fs"\) \{\n'
             r'\s+if \(\$part -eq "userdata"\) \{ Fb "--fs-options=casefold,projid" format:f2fs userdata \| Out-Host \}\n'
             r'\s+else \{ Fb format:f2fs \$part \| Out-Host \}[^\n]*\n\s+\}\n'
             r'\s+elseif \(\$script:Prof\["FLOW"\] -ceq "ab-fastbootd"\) \{ Fb format:ext4 \$part \| Out-Host \}\n', psd):
    ok("fb_do / Fb-Do format for ab-fastbootd: WIPE_FS f2fs (userdata casefold,projid; metadata) first, else format:ext4")
else:
    fail("fb_do / Fb-Do: the ab-fastbootd format is not 'WIPE_FS f2fs, else ext4' in both")
shl = sh_fn(sh, "load_profile")
if '[ "$P_WIPE_FS" = ext4 ] || [ "$P_WIPE_FS" = f2fs ]' in shl and '[ -n "$P_WIPE_FS" ] || P_WIPE_FS=ext4' in shl and \
   '@("ext4", "f2fs") -cnotcontains $script:Prof["WIPE_FS"]' in ps_fn(ps, "Load-Profile") and \
   'if (-not $script:Prof["WIPE_FS"]) { $script:Prof["WIPE_FS"] = "ext4" }' in ps_fn(ps, "Load-Profile"):
    ok("WIPE_FS: only ext4 or f2fs, only with FLOW, ext4 when not given, in both")
else:
    fail("load_profile / Load-Profile: WIPE_FS is not checked the same way")

# the fastbootd check
shg = {k.replace("$cs", "<cs>") for k in re.findall(r'abf_gv "?([a-z0-9:_$-]+)', sh_fn(sh, "abf_fbd_check"))}
pfc = ps_fn(ps, "Abf-Fbd-Check")
psg = {k.replace("$cs", "<cs>") for k in re.findall(r'Gv-Val \$gv ["\']([a-z0-9:_$-]+)', pfc)}
if shg and shg == psg:
    ok("getvar keys of the fastbootd check: " + " ".join(sorted(shg)))
else:
    fail("getvar keys: sh %s, ps1 %s" % (sorted(shg), sorted(psg)))
if 'cow_load\n  if [ -n "$COW_ADB" ] && [ -n "$(cow_parts)" ]; then' in sh_fn(sh, "abf_fbd_check") and \
   '  fi\n  c=$(cow_odd "_$cs")' in sh_fn(sh, "abf_fbd_check") and \
   'Cow-Load\n  if ($script:CowAdb -and @(Cow-Parts $gv).Count) {' in pfc and '  }\n  $c = Cow-Odd $gv "_$cs"' in pfc and \
   "for k in $P_KEEP" in sh_fn(sh, "abf_fbd_check") and "Abf-List KEEP" in pfc and \
   "(Abf-List SLOTS) -cnotcontains $cs" in pfc and '"_$cs" -cne (State-Get slot)' in pfc:
    ok("fastbootd check: *-cow (and what adb showed before), KEEP sizes, SLOTS and the saved slot in both")
else:
    fail("fastbootd check: *-cow / KEEP / SLOTS / saved slot test missing in one of them")


def fb_calls(body, do, fb):  # the fastboot calls in source order: ['do:flash system<v>', 'fb:reboot', ...]
    out = []
    for l in code(body).split("\n"):
        for mm in re.finditer(r"(?<![\w-])(%s|%s)\s+([^\n]*)" % (re.escape(do), re.escape(fb)), l):
            rest = re.split(r"[;|)}>&]| 2>", mm.group(2))[0]
            words = [norm(w.strip("\"'"), sh_sub) for w in rest.split()]
            if not words:
                continue
            out.append(("do:" if mm.group(1) == do else "fb:") + " ".join(words[:2] if mm.group(1) == do else words[:2]))
    return out


for a, b in (("abf_write", "Abf-Write"), ("abf_fbd_check", "Abf-Fbd-Check"), ("abf_fb_stop", "Abf-Fb-Stop"), ("abf_room", "Abf-Room"),
             ("abf_cow_clear", "Abf-Cow-Clear"),
             ("abf_slot_check", "Abf-Slot-Check"), ("abf_slot_note", "Abf-Slot-Note"),
             ("abf_gapps_write", "Abf-Gapps-Write"), ("abf_gapps_install", "Abf-Gapps-Install"),
             ("abf_gapps_remove", "Abf-Gapps-Remove"), ("abf_gapps_wipe", "Abf-Gapps-Wipe")):
    x = fb_calls(sh_fn(sh, a), "fb_do", "fb")
    y = fb_calls(ps_fn(ps, b), "Fb-Do", "Fb")
    if x == y:
        ok("fastboot calls of %s / %s: %s" % (a, b, "; ".join(x) or "none"))
    else:
        fail("fastboot calls of %s %s, %s %s" % (a, x, b, y))
# SLOT_CHECK: the slot check only for a profile with SLOT_CHECK=yes, 'before' ahead of the first write of the visit
# (before abf_room), 'after' right after system is written and checked (before the add-on and the wipe), in both;
# it reads only (getvar all, and the one slot-successful getvar of a fastbootd that leaves it out)
shw_ = sh_fn(sh, "abf_write")
psw_ = ps_fn(ps, "Abf-Write")
order_sh = [shw_.find(s) for s in ('[ "$P_SLOT_CHECK" != yes ] || abf_slot_check before\n    abf_cow_clear\n    abf_room "$blobs"',
                                   'state_set step_system done\n  ok "system$ABF_S ($((sz / 1048576)) MB)"\n  [ "$P_SLOT_CHECK" != yes ] || abf_slot_check after\n',
                                   'say "$(m wiping_data_format')]
order_ps = [psw_.find(s) for s in ('if ($script:Prof["SLOT_CHECK"] -ceq "yes") { Abf-Slot-Check before }\n    Abf-Cow-Clear\n    Abf-Room $bf',
                                   'State-Set step_system done\n  Ok "system$sx ($([math]::Truncate($len / 1MB)) MB)"\n  if ($script:Prof["SLOT_CHECK"] -ceq "yes") { Abf-Slot-Check after }\n',
                                   'Say (M wiping_data_format')]
reads_sh = fb_calls(sh_fn(sh, "abf_slot_check"), "fb_do", "fb")
reads_ps = fb_calls(ps_fn(ps, "Abf-Slot-Check"), "Fb-Do", "Fb")
if all(i >= 0 for i in order_sh + order_ps) and order_sh == sorted(order_sh) and order_ps == sorted(order_ps) \
   and shw_.count("abf_slot_note") == 2 and psw_.count("Abf-Slot-Note") == 2 \
   and reads_sh == reads_ps == ["fb:getvar all", "fb:getvar slot-successful:<v>"] \
   and "do:" not in " ".join(reads_sh + reads_ps):
    ok("SLOT_CHECK: before ahead of the first write, after once system is checked, the note after the restart, reads only, in both")
else:
    fail("SLOT_CHECK calls differ: sh %s ps1 %s, reads sh %s ps1 %s" % (order_sh, order_ps, reads_sh, reads_ps))
for fn in re.findall(r"^function (Abf-[A-Za-z-]+)", pss, re.M):
    body = code(ps_fn(ps, fn))
    # the add-on functions delete their own lumen_gapps_addon of the running slot, and nothing else
    if fn.startswith("Abf-Gapps-") and '$p = "lumen_gapps_addon$($script:AbfS)"' in body:
        body = body.replace("Fb-Do delete $p", "Fb-Do lumen_gapps_addon")
    # Abf-Cow-Clear deletes the *-cow leftovers Cow-Parts names, each through Fb-Allowed's Cow-Leftover, and nothing else
    if fn == "Abf-Cow-Clear" and "foreach ($p in (Cow-Parts $script:AbfGv)) {" in body:
        body = body.replace("Fb-Do delete $p", "Fb-Do cow_leftover").replace('Abf-Fb-Stop "delete $p"', 'Abf-Fb-Stop "p"')
    if re.search(r"(?<![\w-])(Fb|Fb-Do|Pt-Fastboot)\s+[^\n]*(\s-w\b|erase|--slot|set_active|delete|snapshot-update|vbmeta|flashall|wipe-super)", body):
        fail("%s sends a forbidden fastboot command" % fn)

# no 'rescue' command any more, in either installer: no rescue function, no 'rescue' as a command (case label,
# command list, -contains list), no rescue mode of the fastbootd check (it always tests the saved slot,
# slot-successful and the update state). Comments are not read.
fsh = sh_fn(sh, "abf_fbd_check")
RESCUE_LEFT = (
    ("lumen-install.sh", sh, r"^[a-z0-9_]*rescue[a-z0-9_]*\(\) \{",
     r"(^|[|(\s\"])rescue(\||\)|\"|\s*;;)|=\s*rescue\b|step_rescue|ABF_RESCUE|ABF_RSYS"),
    ("lumen-install.ps1", ps, r"^function [A-Za-z0-9-]*Rescue\b",
     r"[\"']rescue[\"']|\$Rescue\b|\s-Rescue\b|AbfRescue|AbfRSys|step_rescue"),
)
left = []
for n, t, fnpat, cmdpat in RESCUE_LEFT:
    c = code(t)
    if re.search(fnpat, c, re.M | re.I):
        left.append(n + ": a rescue function")
    if re.search(cmdpat, c, re.M):
        left.append(n + ": 'rescue' as a command or mode")
if '= rescue' in fsh or "Rescue" in pfc:
    left.append("the fastbootd check still has a rescue mode")
if left:
    fail("the removed 'rescue' command is still there: " + "; ".join(left))
else:
    ok("no 'rescue' command in either installer: no rescue function, command or rescue mode of the fastbootd check")

# the commands: both scripts run them from lib/flows.conf (flow_run / Flow-Run) with the same keys and the same strict
# reading of that file; neither keeps a command table of its own
frs, frp = sh_fn(sh, "flow_run"), ps_fn(ps, "Flow-Run")
FKEYS = ("START", "NOT_NEEDED", "NOT_YET", "NEEDS", "CMD_", "TOOLS")
if frs and frp and all(k in frs and k in frp for k in FKEYS) and sh.rstrip().endswith("\nflow_run") and \
   "\nFlow-Run\nPt-Cleanup" in ps:
    ok("commands: both run the step lib/flows.conf names (%s)" % " ".join(FKEYS))
else:
    fail("flow_run / Flow-Run: the commands do not come from lib/flows.conf the same way")
LINE = "(KEYS|STATE|START|TOOLS|NOT_NEEDED|NOT_YET|NEEDS|CMD_[A-Z]+)"
STEP = "=(cmd|stick|play6|abf)_[a-z0-9_]+( [0-9]+)?$"
if LINE in sh_fn(sh, "flowconf_check") and LINE in ps_fn(ps, "Flowconf-Check") and \
   STEP in sh_fn(sh, "flowconf_check") and STEP in ps_fn(ps, "Flowconf-Check"):
    ok("lib/flows.conf: the same keys and the same step names in both")
else:
    fail("flowconf_check / Flowconf-Check: lib/flows.conf is not read the same way")
if re.search(r'^\s*switch \(\$Command\)', ps, re.M) or re.search(r'case "\$\{CMD:-all\}" in\n\s+all\)', sh):
    fail("a command table is left in a script (lib/flows.conf has them)")
else:
    ok("no command table in either script")

# MODELS_CHECK_ONLY: the live gate right after the device check of every write, in both
GATES = (("abf_write", "Abf-Write", "    abf_device\n    abf_live_gate\n    abf_vbmeta_check flash\n",
          "    Abf-Device\n    Abf-Live-Gate\n    Abf-Vbmeta-Check flash\n"),
         ("abf_gapps_install", "Abf-Gapps-Install", "    abf_device\n    abf_live_gate\n    abf_gapps_lumen\n",
          "    Abf-Device\n    Abf-Live-Gate\n    Abf-Gapps-Lumen\n"),
         ("abf_gapps_remove", "Abf-Gapps-Remove", "    abf_device\n    abf_live_gate\n    abf_gapps_lumen\n",
          "    Abf-Device\n    Abf-Live-Gate\n    Abf-Gapps-Lumen\n"),
         ("abf_all", "Abf-All", '    [ "$(state_get step_check)" = done ] || abf_check\n    abf_live_gate\n',
          '    if ((State-Get step_check) -ne "done") { Abf-Check }\n    Abf-Live-Gate\n'),
         ("abf_check", "Abf-Check", "  abf_check_only || state_set step_check done\n",
          "  if (-not (Abf-Check-Only)) { State-Set step_check done }\n"))
gbad = [a for a, b, x, y in GATES if x not in sh_fn(sh, a) or y not in ps_fn(ps, b)]
if 'case " $P_MODELS_CHECK_ONLY " in *" $ABF_MODEL "*) true' not in sh_fn(sh, "abf_check_only") or \
   "-split ' ') -ccontains $script:AbfModel" not in ps_fn(ps, "Abf-Check-Only") or \
   "abf_check_only || return 0" not in sh_fn(sh, "abf_live_gate") or \
   "if (-not (Abf-Check-Only)) { return }" not in ps_fn(ps, "Abf-Live-Gate"):
    gbad.append("abf_check_only / abf_live_gate")
if gbad:
    fail("MODELS_CHECK_ONLY: the live gate is not in the same place of both: " + ", ".join(gbad))
else:
    ok("MODELS_CHECK_ONLY: the live gate after the device check of flash, all, gapps --zip and --remove, and the check"
       " never kept as done, in both")
# MODELS_CHECK_ONLY = the on-projector installers' dry-run-only models = MODELS_OK without their START_MODELS (only
# where the tree has them: dsu_revisions.py is in the source tree only)
sys.path.insert(0, str(Path(os.path.abspath(__file__)).parent))
try:
    import dsu_revisions  # noqa: E402
except ImportError:
    dsu_revisions = None
_conf = CONF.read_text(encoding="utf-8").splitlines()
_tabled = 0
for _id in ([] if dsu_revisions is None else [l.split(".", 1)[0] for l in _conf if re.match(r"^[a-z0-9]+\.FLOW=ab-fastbootd$", l)]):
    _p = {mm.group(1): mm.group(2) for mm in (re.match(r"^%s\.([A-Z_0-9]+)=(.*)$" % _id, l) for l in _conf) if mm}
    if "MODELS_OK" not in _p:
        if "MODELS_CHECK_ONLY" in _p:
            fail("%s: MODELS_CHECK_ONLY without MODELS_OK" % _id)
        continue
    _tabled += 1
    try:
        _rows = dsu_revisions.rows(_id)
    except SystemExit as e:
        fail("%s: the on-projector installers have no table for it (%s)" % (_id, e))
        continue
    pairs_conf = {(e.split(":", 1)[0], f) for e in _p["MODELS_OK"].split() for f in e.split(":", 1)[1].split(",")}
    pairs_dsu = {(m, v) for verdict, m, v in _rows if v and verdict in ("live", "dry")}
    models = [e.split(":", 1)[0] for e in _p["MODELS_OK"].split()]
    co_conf = _p.get("MODELS_CHECK_ONLY", "").split()
    co_dsu, mixed = [], []
    for m in dict.fromkeys(m for _, m, _ in _rows):
        vs = {verdict for verdict, mm, _ in _rows if mm == m and verdict != "refuse"}
        if vs == {"live", "dry"}:
            mixed.append(m)
        elif vs == {"dry"}:
            co_dsu.append(m)
    # the Lumen Installer's list of projectors (tools/devices/installer_index.py, built from the registry): the models
    # whose trial it starts with the install open (start), and those whose trial starts with the install closed
    # (trial_only). Only a check-only model of the table may be trial only, never a started one (the switch of a
    # model moves in one commit)
    try:
        start = dsu_revisions.start_models(_id)
        trial_only = dsu_revisions.trial_only(_id)
    except SystemExit as e:
        fail("%s: the Lumen Installer's list of projectors cannot be built (%s)" % (_id, e))
        continue
    prod_conf = dict(e.split(":", 1) for e in _p.get("PRODUCT_NAMES", "").split())
    prod_dsu = dsu_revisions.products(_id)
    if pairs_conf != pairs_dsu:
        fail("%s: MODELS_OK %s, the on-projector table's live and dry-run rows %s" % (_id, sorted(pairs_conf), sorted(pairs_dsu)))
    elif prod_conf and prod_conf != prod_dsu:
        fail("%s: PRODUCT_NAMES %s, the on-projector table's stock products %s" % (_id, prod_conf, prod_dsu))
    elif mixed:
        fail("%s: the on-projector table has live and dry-run rows for %s; MODELS_CHECK_ONLY is per model" % (_id, mixed))
    elif sorted(co_conf) != sorted(co_dsu):
        fail("%s: MODELS_CHECK_ONLY %s, the on-projector table's dry-run-only models %s (its live switch)" % (_id, co_conf, co_dsu))
    elif start is None or sorted(m for m in models if m in start) != sorted(m for m in models if m not in co_conf):
        fail("%s: the on-projector START_MODELS %s, but the models written here are %s"
             % (_id, start, [m for m in models if m not in co_conf]))
    elif any(m in dict.fromkeys(mm for _, mm, _ in _rows) and not any(v == "live" and mm == m for v, mm, _ in _rows)
             for m in start):
        fail("%s: the on-projector START_MODELS %s name a model of the table with no live row (written nowhere: %s)"
             % (_id, start, [m for m in start if m in dict.fromkeys(mm for _, mm, _ in _rows)
                             and not any(v == "live" and mm == m for v, mm, _ in _rows)]))
    elif any(m in start for m in trial_only) or any(m not in co_dsu for m in trial_only
                                                       if m in dict.fromkeys(mm for _, mm, _ in _rows)):
        fail("%s: the Lumen Installer's TRIAL_ONLY_MODELS %s must be check-only models of the on-projector table (%s)"
             " and not in START_MODELS %s" % (_id, trial_only, co_dsu, start))
    else:
        ok("%s: MODELS_OK and PRODUCT_NAMES = the on-projector table's live and dry-run rows, MODELS_CHECK_ONLY %s = its dry-run-only"
           " models, the rest = its START_MODELS, TRIAL_ONLY_MODELS %s check-only" % (_id, co_conf or "(none)", trial_only or "(none)"))
if dsu_revisions is None:
    ok("this tree has no table of the installers that run on the projector: MODELS_CHECK_ONLY is checked by the installer tests")
elif not _tabled:
    ok("no FLOW profile with MODELS_OK: no table to compare")

# the texts: the same message ids, and a Windows wording only where it says the same
shi = sh_ids(shs) | sh_ids(sh_fn(sh, "p6_bound_text"))
psi = ps_ids(pss)
if not shi or not psi:
    fail("no message ids found in the ab-fastbootd sections (sh %d, ps1 %d)" % (len(shi), len(psi)))
missing = sorted(i for i in shi - psi if i not in SH_ONLY)
extra = sorted(psi - shi)
for i in missing:
    fail("message %s of lumen-install.sh is not called in the ps1: %r" % (i, MSG.get(i, ("?",))[0][:80]))
for i in extra:
    fail("message %s of the ps1 is not called in lumen-install.sh: %r" % (i, MSG.get(i, ("?",))[0][:80]))
worded = 0
for i in sorted(shi & psi):
    if windows(sh_text(i)) != ps_text(i):
        fail("message %s: its Windows wording says something else: %r / %r" % (i, ps_text(i), windows(sh_text(i))))
    elif i + ".win" in MSG:
        worded += 1
if not missing and not extra:
    ok("texts of the two sections: the same %d message ids (%d worded for Windows, %d sh only)"
       % (len(psi), worded, len(SH_ONLY)))
for a, b, key in (("check_tools", "Check-Tools", "mke2fs missing next to fastboot"),
                  ("check_tools", "Check-Tools", "make_f2fs missing next to fastboot ("),
                  ("image_owner", "Image-Owner", "this image is for the")):
    x = {i for i in sh_ids(sh_fn(sh, a)) if MSG.get(i, ("",))[0].startswith(key)}
    y = {i for i in ps_ids(ps_fn(ps, b)) if MSG.get(i, ("",))[0].startswith(key)}
    if x and x == y and all(windows(sh_text(i)) == ps_text(i) for i in x):
        ok("texts of %s / %s (%s): %d" % (a, b, key, len(x)))
    else:
        fail("texts of %s / %s: sh %s, ps1 %s" % (a, b, sorted(x), sorted(y)))

# TODO (a profile that is not finished): the same keys, the same skips, the same stops in both
m = re.search(r'^TODO_KEYS="([^"]*)"', sh, re.M)
tk_sh = m.group(1).split() if m else []
m = re.search(r"^\$TodoKeys = @\(([^)]*)\)", ps, re.M)
tk_ps = re.findall(r'"([A-Z_0-9]+)"', m.group(1)) if m else []
if tk_sh and tk_sh == tk_ps and set(tk_sh) <= set(shk) and not {"NAME", "MODEL", "BOARD", "CERT", "IMAGE_TOKEN", "LUMEN_PROP",
                                                                  "VERSION_PROP", "FLOW", "FAMILY", "ABI"} & set(tk_sh):
    ok("TODO keys: " + " ".join(tk_sh) + " (no identity key) in both")
else:
    fail("TODO keys: sh %s, ps1 %s" % (tk_sh, tk_ps))
lps, lpp = sh_fn(sh, "load_profile"), ps_fn(ps, "Load-Profile")
skips_sh = ['case "$P_SYSMAX" in TODO*) ;;', 'if ! is_todo "$P_BLOBS_ALLOW"; then',
            'if [ -n "$P_BLOBS_SIZE" ] && ! is_todo "$P_BLOBS_SIZE"; then', '! is_todo "$P_RESTORE_BIN"',
            'P_TODO=$(devconf_todo "$1")', '[ "$P_FLOW" = ab-fastbootd ] || die "internal: lib/devices.conf: $1.$k=TODO"']
skips_ps = ['-not (Is-Todo $script:Prof["SYSTEM_MAX"]) -and', 'if (-not (Is-Todo $script:Prof["BLOBS_ALLOW"])) {',
            'if ($script:Prof["BLOBS_SIZE"] -and -not (Is-Todo $script:Prof["BLOBS_SIZE"])) {', '(Is-Todo $script:Prof["RESTORE_BIN"])',
            '$script:Todo = Devconf-Todo $id', 'if ($TodoKeys -cnotcontains $k -or -not $abf) { Die "internal: lib\\devices.conf: $id.$k=TODO" }']
miss = [x for x in skips_sh if x not in lps] + [x for x in skips_ps if x not in lpp]
if not miss:
    ok("TODO in the profile: only TODO_KEYS, only with FLOW=ab-fastbootd; SYSTEM_MAX, BLOBS_ALLOW, BLOBS_SIZE skipped and SLOT_CHECK refused for TODO, in both")
else:
    fail("TODO in load_profile / Load-Profile: missing %s" % miss)
shm, psm = code(sh_fn(sh, "abf_main")), code(ps_fn(ps, "Abf-Main"))
g_sh = '[ -z "$P_TODO" ] || [ "${CMD:-all}" = check ] || abf_todo_stop'
g_ps = 'if ($script:Todo -and $c -cne "check") { Abf-Todo-Stop }'
c_sh, c_ps = code(sh_fn(sh, "abf_check")), code(ps_fn(ps, "Abf-Check"))
cg_sh = '[ -z "$P_TODO" ] || abf_todo_stop\n  ok "$(m check_passed_nothing_written)"'
cg_ps = 'if ($script:Todo) { Abf-Todo-Stop }\n  Ok (M check_passed_nothing_written)'
ts_sh, ts_ps = sh_fn(sh, "abf_todo_stop"), ps_fn(ps, "Abf-Todo-Stop")
if g_sh in shm and g_ps in psm and shm.index(g_sh) < shm.index("abf_eye") and psm.index(g_ps) < psm.index("Abf-Eye") \
   and cg_sh in c_sh and cg_ps in c_ps and c_sh.index("abf_check_image") < c_sh.index(cg_sh) \
   and c_ps.index("Abf-Check-Image") < c_ps.index(cg_ps) \
   and 'm lumen_os_cannot_installed_computer "$P_NAME")' in ts_sh \
   and 'M lumen_os_cannot_installed_computer "$(P6-Name)")' in ts_ps:
    ok("TODO: every command but 'check' stops first (before adb and fastboot), 'check' stops after the image instead of passing, in both")
else:
    fail("TODO gates of abf_main / Abf-Main and abf_check / Abf-Check differ or are misplaced")
dv_sh, dv_ps = sh_fn(sh, "abf_device"), ps_fn(ps, "Abf-Device")
ci_sh, ci_ps = sh_fn(sh, "abf_check_image"), ps_fn(ps, "Abf-Check-Image")
oh_sh, oh_ps = sh_fn(sh, "abf_other_hint"), ps_fn(ps, "Abf-Other-Hint")
need = [('" TODO"*) ;;' in dv_sh, '-not (Is-Todo $script:Prof["VENDOR_OK"]) -and' in dv_ps),
        ('if ! is_todo "$P_SYSMAX"; then' in ci_sh, "if ($sysmax) {" in ci_ps and '$sysmax = -not (Is-Todo $script:Prof["SYSTEM_MAX"])' in ci_ps),
        ('is_todo "$P_BLOBS_ALLOW" || while read' in ci_sh, 'if (Is-Todo $script:Prof["BLOBS_ALLOW"]) { @() }' in ci_ps),
        ('is_todo() { case "$1" in TODO*) return 0 ;; esac; return 1; }' in sh,
         'function Is-Todo($v) { return "$v".StartsWith("TODO", [StringComparison]::Ordinal) }' in ps),
        ('if [ -n "$(devconf_todo "$id")" ]; then' in oh_sh and "m lumen_os_not_support_yet" in oh_sh,
         "if (Devconf-Todo $id) {" in oh_ps and "M lumen_os_not_support_yet" in oh_ps)]
if all(a and b for a, b in need):
    ok("TODO in the checks: firmware, size and the allow-list skipped only for TODO; another projector's hint says not supported yet, in both")
else:
    fail("TODO skips in abf_device / abf_check_image / abf_other_hint differ: %s" % need)
# ABI: right after the LUMEN_PROP check, the same reading of ro.system.product.cpu.abilist
abi_sh = 'case ",$v," in *,arm64-v8a,*) a=arm64 ;; *,armeabi-v7a,*) a=arm32 ;; *) a="" ;; esac'
abi_ps = '$a = if (",$v," -like "*,arm64-v8a,*") { "arm64" } elseif (",$v," -like "*,armeabi-v7a,*") { "arm32" } else { "" }'
if abi_sh in ci_sh and abi_ps in ci_ps and "ro\\.system\\.product\\.cpu\\.abilist=" in ci_sh \
   and '"ro.system.product.cpu.abilist"' in ci_ps \
   and ci_sh.index("m not_lumen_os") < ci_sh.index(abi_sh) < ci_sh.index("$P_VERSION_PROP=") \
   and ci_ps.index("M not_lumen_os") < ci_ps.index(abi_ps) < ci_ps.index('$pv $script:Prof["VERSION_PROP"]') \
   and "m not_built_needs_system_image" in ci_sh and "M not_built_needs_system_image" in ci_ps \
   and 'case "$P_ABI" in' in lps and '@("arm32", "arm64") -cnotcontains $script:Prof["ABI"]' in lpp:
    ok("ABI: arm32 / arm64 only, the image's ro.system.product.cpu.abilist checked after its LUMEN_PROP, in both")
else:
    fail("ABI check differs or is misplaced")

# the -Device check at the top of the ps1 reads the same ids as Profile-Ids, and as profile_ids of the sh
NAMEPAT = "'^([a-z0-9]+)\\.NAME='"
if NAMEPAT in ps.split("\nfunction T(")[0] and NAMEPAT in ps_fn(ps, "Profile-Ids") and \
   "/^[a-z0-9]+\\.NAME=/" in sh_fn(sh, "profile_ids"):
    ok("-Device / --device accept the projectors of lib/devices.conf (the same NAME lines in both)")
else:
    fail("-Device check, Profile-Ids and profile_ids do not read the same ids")

# no value of a FLOW projector in the scripts, no em dash
conf = CONF.read_text(encoding="utf-8").splitlines()
ids = [l.split(".", 1)[0] for l in conf if re.match(r"^[a-z0-9]+\.FLOW=ab-fastbootd$", l)]
vals = set()
for i in ids:
    for l in conf:
        mm = re.match(r"^%s\.(MODEL|BOARD|FB_PRODUCT|VENDOR_OK|LUMEN_PROP|BLOBS_ALLOW)=(.*)$" % i, l)
        if not mm or mm.group(2).startswith("TODO"):   # the marker of a profile that is not finished, no value
            continue
        if mm.group(1) == "LUMEN_PROP":
            vals.add(mm.group(2).split(" ", 1)[1])
        elif mm.group(1) == "BLOBS_ALLOW":
            allow = (G / "installer" / mm.group(2)).read_text(encoding="utf-8")
            vals.update(h[:8] for h in re.findall(r"\b[0-9a-f]{64}\b", allow))
        else:
            vals.update(mm.group(2).split())
if not ids:
    fail("lib/devices.conf has no FLOW=ab-fastbootd projector")
for f in [SH, PS, CMD, MSGS] + TESTS:
    t = f.read_text(encoding="utf-8-sig", errors="replace")
    low = t.lower()
    hit = sorted(v for v in vals if v.lower() in low)
    if hit:
        fail("%s names %s: take it from lib/devices.conf" % (f.name, ", ".join(hit)))
    if chr(0x2014) in t:
        fail("an em dash in " + f.name)
if vals:
    ok("no value of %s (%d values) and no em dash in the installers and these tests" % (", ".join(ids), len(vals)))

print("installer ps1 parity: %s" % ("OK" if not FAILS else "%d failed" % len(FAILS)))
sys.exit(1 if FAILS else 0)
