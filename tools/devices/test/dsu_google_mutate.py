#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""dsu_google_mutate.py: mutants of the "Google services: yes or no" logic of the in-trial installer
(apps/live-installer: Google.java, Erofs.java, the engine's google step, RootMain's published props). Each mutant
breaks one rule in a scratch copy of the app; the Google cases of DsuTests (GoogleTests.java, -Donly=google) must
turn red for every one of them. Never touches the tree it reads.

    python3 tools/devices/test/dsu_google_mutate.py            every mutant
    MUT_ONLY=chan_ python3 tools/devices/test/dsu_google_mutate.py   only mutants whose name starts so
"""
import os
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import dsu_z9x_mutate  # noqa: E402  (copy_app, sources: the app with its lumen-snapshot module)

HERE = os.path.dirname(os.path.abspath(__file__))
GSI = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
S = "src/org/lumen/dsuinstall/"

# name, file, old, new
MUTANTS = [
    ("default_ignores_trial", S + "Google.java", 'o.defaultOn = "ok".equals(gapps);', "o.defaultOn = false;"),
    ("default_always_yes", S + "Google.java", 'o.defaultOn = "ok".equals(gapps);', "o.defaultOn = true;"),
    ("builtin_no_allowed", S + "Google.java",
     'if (!on && o.kind == GoogleKind.BUILT_IN) return new Decision(false, "Google services cannot be left out: " + o.why);', ""),
    ("none_yes_allowed", S + "Google.java",
     'if (on && o.kind == GoogleKind.NONE) return new Decision(true, "Google services were chosen, but " + o.why);', ""),
    ("unknown_word_default", S + "Google.java",
     "else return new Decision(false, \"unknown Google services choice '\" + requested + \"'\");", "else on = o.defaultOn;"),
    ("chan_any_edition", S + "Google.java",
     'f.startsWith("update-") && (f.endsWith("-nogms.json") || f.endsWith("-test.json")) ? u : null', "u"),
    ("chan_builtin_no", S + "Google.java", "if (o.kind == GoogleKind.BUILT_IN) return on ? u : null;", "if (o.kind == GoogleKind.BUILT_IN) return u;"),
    ("chan_none_yes", S + "Google.java", "if (on && o.kind != GoogleKind.ADDON) return null;", ""),
    ("store_off_is_on", S + "Google.java", 'if (s.equals("off")) return Boolean.FALSE;', 'if (s.equals("off")) return Boolean.TRUE;'),
    ("shown_ignores_saved", S + "Google.java", "return saved != null ? saved : o.defaultOn;", "return o.defaultOn;"),
    ("zip_size_unchecked", S + "Google.java",
     'if (f.length() != z.size) return "the Google services package has " + f.length() + " bytes, expected " + z.size + " (download it again)";', ""),
    ("zip_sha_unchecked", S + "Google.java", "if (!h.equals(z.sha256)) return", "if (false) return"),
    ("allow_any_path", S + "Google.java", "if (!Erofs.safePath(p) || !(p.startsWith(\"product/\")", "if (!Erofs.safePath(p) && !(p.startsWith(\"product/\")"),
    ("erofs_sha_unchecked", S + "Erofs.java", "if (!h.equals(f.item.sha256)) throw", "if (false) throw"),
    ("erofs_size_unchecked", S + "Erofs.java",
     'if (n != f.item.size) throw new IOException(f.item.path + ": " + n + " bytes, the allow-list says " + f.item.size);', "",
     "equivalent: a file of another size never has the allow-listed sha256 (checked next)"),
    ("erofs_keeps_bad_image", S + "Erofs.java", "if (!ok) out.delete();", ""),
    ("engine_zip_unchecked", S + "Engine.java", 'if (bad != null) { add(p, "google", FAIL, bad); return; }', ""),
    ("engine_no_write", S + "Engine.java", "w.viaDmFile(\"lumen_dsu_gapps\", gp, p.gappsFile, p.gappsLayout.bytes(), p.gappsSha);", ""),
    ("engine_plan_without_choice", S + "Engine.java", 'b.append("\\ngoogle=").append(p.google == null ? "-" : p.google.word())',
     'b.append("\\ngoogle=").append("-")',
     "equivalent today: yes / no also changes the planned table (lumen_gapps_addon_t), which the plan id holds; kept as a second guard"),
    # the download (Fetch over the shared apps/core/lumen-download; the download itself: its own test/mutate.py)
    ("fetch_no_sha", S + "Fetch.java", "if (!Bin.hex(md.digest()).equals(z.sha256)) { ParallelDownload.discard(f); return BAD; }", ""),
    ("fetch_keeps_bad_file", S + "Fetch.java", "if (!Bin.hex(md.digest()).equals(z.sha256)) { ParallelDownload.discard(f); return BAD; }",
     "if (!Bin.hex(md.digest()).equals(z.sha256)) { return BAD; }"),
    ("fetch_other_size_retried", S + "Fetch.java", 'if (String.valueOf(e.getMessage()).startsWith("server has ")) {', "if (false) {"),
    ("fetch_any_http", S + "Fetch.java", 'return "1".equals(System.getProperty("lumen.test.http")) && u.startsWith("http://127.0.0.1:");', "return true;"),
    ("fetch_redirect_anywhere", S + "Fetch.java", "@Override public boolean allowed(URL u) { return allowedUrl(u.toString()) && !cut(u.toString()); }",
     "@Override public boolean allowed(URL u) { return true; }"),
    ("fetch_hop_ignores_switch", S + "Fetch.java", "@Override public boolean allowed(URL u) { return allowedUrl(u.toString()) && !cut(u.toString()); }",
     "@Override public boolean allowed(URL u) { return allowedUrl(u.toString()); }"),
    ("fetch_open_anywhere", S + "Fetch.java", 'if (!allowedUrl(url)) throw new IOException("not an https address");', "",
     "equivalent: open() only gets the allow-listed URL (checked in get) and CDN links allowed() accepted after the redirect"),
    ("fetch_one_connection", S + "Fetch.java", "new ParallelDownload.Tuning(4, 8, 2L << 20, 4000, 2000, 30000)",
     "new ParallelDownload.Tuning(1, 1, 2L << 20, 4000, 2000, 30000)"),
    ("fetch_no_read_limit", S + "Fetch.java", "c.setReadTimeout(net.readMs);", ""),
    ("fetch_default_read_off", S + "Fetch.java", "30000), 20000, 20000, 5, 2000);", "30000), 20000, 0, 5, 2000);"),
    ("fetch_default_one_round", S + "Fetch.java", "30000), 20000, 20000, 5, 2000);", "30000), 20000, 20000, 1, 2000);"),
    ("fetch_no_rounds", S + "Fetch.java", "if (idle >= net.rounds) return NET + \": \" + last;", "if (idle >= 1) return NET + \": \" + last;"),
    ("fetch_rounds_for_ever", S + "Fetch.java", "if (idle >= net.rounds) return NET + \": \" + last;", ""),
    ("fetch_progress_not_counted", S + "Fetch.java", "idle = ParallelDownload.have(f, z.size) > before ? 0 : idle + 1;", "idle = idle + 1;"),
    ("fetch_404_retried", S + "Fetch.java", "if (e.code / 100 == 4 && e.code != 408 && e.code != 429) return", "if (false) return"),
    ("fetch_503_final", S + "Fetch.java", "if (e.code / 100 == 4 && e.code != 408 && e.code != 429) return", "if (e.code >= 400) return"),
    ("fetch_ignores_cancel", S + "Fetch.java", "return p == null || !p.cancelled();\n                });", "return true;\n                });"),
    ("fetch_pause_ignores_cancel", S + "Fetch.java", "            if (p != null && p.cancelled()) return false;\n", ""),
    ("fetch_old_part_dropped", S + "Fetch.java", "!(part.length() < z.size && part.renameTo(f))", "true"),
    ("engine_keeps_drop", S + "Engine.java", "spec.drop.remove(Google.PART);", ""),
    ("engine_no_channel_check", S + "Engine.java",
     'if (Google.channel(chan, p.googleOffer, p.google.on) == null', 'if (false'),
    ("engine_refusal_ignored", S + "Engine.java", 'if (p.google.refusal != null) { add(p, "google", FAIL, p.google.refusal); return; }', ""),
    ("engine_no_table_check", S + "Engine.java",
     "if (p.gappsFile != null) w.checkThroughTable(nm, Google.PART + p.t, p.gappsLayout.bytes(), p.gappsSha);",
     "if (false) w.checkThroughTable(nm, Google.PART + p.t, p.gappsLayout.bytes(), p.gappsSha);"),
    ("rootmain_default_off", S + "RootMain.java", 'o.defaultOn ? "on" : "off"', '"off"'),
]


def run(cmd, cwd, env=None):
    return subprocess.run(cmd, cwd=cwd, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)


def tests(tree, jh):
    cls = os.path.join(tree, "cls")
    shutil.rmtree(cls, ignore_errors=True)
    r = run([os.path.join(jh, "bin", "javac"), "-nowarn", "-d", cls] + dsu_z9x_mutate.sources(tree), tree)
    if r.returncode != 0:
        return "compile", r.stdout
    r = run([os.path.join(jh, "bin", "java"), "-Davbtool=" + os.path.join(GSI, "tools/sign/third_party/avbtool.py"),
             "-Dgsi=" + GSI, "-Donly=google", "-cp", cls, "org.lumen.dsuinstall.DsuTests"], tree)
    return ("green" if r.returncode == 0 else "red"), r.stdout


def main():
    jh = dsu_z9x_mutate.jdk()
    only = os.environ.get("MUT_ONLY", "").split()
    w = tempfile.mkdtemp(prefix="dsu_google_mut.")
    try:
        tree = dsu_z9x_mutate.copy_app(w)
        st, out = tests(tree, jh)
        if st != "green":
            print("BASELINE not green (%s):\n%s" % (st, dsu_z9x_mutate.red_report(out)))
            return 2
        print("baseline green")
        killed = alive = 0
        equiv = 0
        for m in MUTANTS:
            name, rel, old, new = m[:4]
            why = m[4] if len(m) > 4 else None
            if only and not any(name.startswith(o) for o in only):
                continue
            path = os.path.join(tree, rel)
            orig = open(path, encoding="utf-8").read()
            if orig.count(old) != 1:
                print("BROKEN mutant %s: anchor found %d times" % (name, orig.count(old)))
                return 2
            open(path, "w", encoding="utf-8").write(orig.replace(old, new))
            st, out = tests(tree, jh)
            open(path, "w", encoding="utf-8").write(orig)
            if st == "red":
                killed += 1
                first = next((l for l in out.splitlines() if l.startswith("FAIL ")), "")
                print("killed %-28s %s" % (name, first[:110]))
            elif st == "compile":
                killed += 1
                print("killed %-28s (does not compile)" % name)
            elif why:
                equiv += 1
                print("equiv  %-28s %s" % (name, why))
            else:
                alive += 1
                print("ALIVE  %s" % name)
        print("mutants: %d killed, %d alive, %d equivalent (documented)" % (killed, alive, equiv))
        return 0 if alive == 0 else 1
    finally:
        shutil.rmtree(w, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
