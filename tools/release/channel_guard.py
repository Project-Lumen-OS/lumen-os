#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""channel_guard.py: a channel manifest is never replaced by one with a lower version_code or another trial_only, and
a channel file that is not live yet is uploaded create-only.

The updater offers the highest verified version_code of the channels it reads and keeps a newer offer when a
channel answers with an older manifest (apps/core/lumen-updater Newest). A channel file that goes back to a lower
version_code would leave every unit on its old offer and is no way to withdraw a build: a withdrawn build is
replaced by a newer one (docs: never re-publish a withdrawn build under the same version). So a publish that would
lower a channel stops here, before any upload.

  channel_guard.py NEW.json [NEW.json ...] --live-dir DIR    the live copies saved in DIR under the same file names
  channel_guard.py NEW.json [NEW.json ...] --live-base URL   the live copies at URL/<file name> (fetched fresh)
      --save-live DIR   (with --live-base) also save the live bytes of every file given, .sig included, in DIR (the
                        rollback copies of publish.sh); a file that is not there is not saved
      --pairs           the set must be complete pairs: every .json has its .json.sig and nothing else is in it
                        (the publish workflow and the kit; without it the .json files alone are fine, a staging check)
      --put REPO TAG    (with --live-base) after the check passed, upload every file given (.json and .sig, in the
                        order given) to the release TAG of REPO with gh

The live state alone decides, whatever made the kit file (no marker of the kit is read):
  - ABSENT is one answer only: an exact HTTP 404 of the exact URL, no redirect. GitHub answers a release file that
    exists with a redirect, so a redirect that ends in a 404, any other HTTP error, a timeout, a live file that is not
    a JSON object or has no version_code all STOP the publish (fail closed). --live-dir: no copy in DIR is absent (the
    caller saved DIR from the live URL with --save-live).
  - absent: a first publish (the new version_code must still be a number). With --put the upload is create-only (no
    --clobber): a file that appeared since the check makes the upload fail, it is never replaced (the kit must be
    rebuilt against it).
  - live: version_code strictly higher than the live one, AND trial_only equal to the live one (the key on one side
    only is a difference). With --put the upload replaces the live file (--clobber).
  - the very same bytes as the live file: nothing to do (a rerun of a publish whose upload went through): with --put
    nothing is uploaded for it. The same version_code with other bytes is refused.
  - trial_only, where a file has it, must be a JSON boolean (1 is not true, 0 is not false): another type refuses.
An empty set (no .json) and a .sig without its .json beside it (an orphan) are refused in every mode, before any live
read: such a set checks no manifest.
Files not ending in .json (.sig) are not judged; with --put a .sig follows its .json: created when not live, replaced
when it differs, nothing when it is the same.

--put never writes blind. Before the FIRST write, the live state of every file given, the .sig files too, is read
and every .json is judged: any unreadable answer stops with nothing written. Before EVERY upload attempt, a retry
included, the whole live check is run again on fresh answers: a live file that changed to something that no longer
passes stops the publish. Absence is sticky for the whole run: a file (.json or .sig) that the first read found
absent, or that a failed --clobber (gh deletes the asset first) left absent, is only ever uploaded create-only, and
if another file is there afterwards (also one not written yet) the publish stops. A .sig is written only while the
live .json is the candidate .json (the one uploaded, or the identical one that was there): removed or changed, the
.sig is not written and the run fails. Stdlib only, so a release kit
outside the tree can run it as is.
"""
import http.client
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request


def pause(n):
    """sleep n steps between tries (LUMEN_GUARD_RETRY_SLEEP: seconds of a step, 3 by default; a test sets 0)"""
    time.sleep(float(os.environ.get("LUMEN_GUARD_RETRY_SLEEP", "3")) * n)


def policy(raw, what):
    """(has trial_only, its value) of a channel file; trial_only, when there, is a JSON boolean."""
    try:
        m = json.loads(raw.decode("utf-8"))
    except (ValueError, UnicodeDecodeError) as e:
        raise SystemExit("channel_guard: %s: not JSON (%s)" % (what, e))
    if not isinstance(m, dict):
        raise SystemExit("channel_guard: %s: not a JSON object" % what)
    if "trial_only" in m and not isinstance(m["trial_only"], bool):
        raise SystemExit("channel_guard: %s: trial_only is not a JSON boolean: %r" % (what, m["trial_only"]))
    return "trial_only" in m, m.get("trial_only")


def version_code(raw, what):
    try:
        m = json.loads(raw.decode("utf-8"))
        if not isinstance(m, dict):
            raise TypeError("not a JSON object")
        vc = m["version_code"]
    except (ValueError, KeyError, TypeError, UnicodeDecodeError) as e:
        raise SystemExit("channel_guard: %s: no readable version_code (%s)" % (what, e))
    if not isinstance(vc, int) or isinstance(vc, bool):
        raise SystemExit("channel_guard: %s: version_code is not a number: %r" % (what, vc))
    return vc


def live_dir(d, name):
    p = os.path.join(d, name)
    if not os.path.isfile(p):
        return None
    with open(p, "rb") as f:
        return f.read()


class Hops(urllib.request.HTTPRedirectHandler):
    """follows redirects (GitHub redirects a release file that exists to its storage) and remembers that it did"""

    def __init__(self):
        self.hops = []

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        self.hops.append(newurl)
        return urllib.request.HTTPRedirectHandler.redirect_request(self, req, fp, code, msg, headers, newurl)


def live_url(base, name, tries=4):
    """The live bytes of URL/NAME, or None for ABSENT: an exact 404 of this URL with no redirect on the way. Anything
    else that is not the file stops (SystemExit): a redirect that ends in a 404 at once, an HTTP error, a timeout or a
    broken answer after TRIES tries."""
    url = "%s/%s?guard=%d" % (base.rstrip("/"), name, time.time_ns())
    last = None
    for i in range(tries):
        hops = Hops()
        try:
            req = urllib.request.Request(url, headers={"Cache-Control": "no-cache", "Pragma": "no-cache"})
            with urllib.request.build_opener(hops).open(req, timeout=60) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            if e.code == 404:
                if not hops.hops:
                    return None
                raise SystemExit("channel_guard: live %s answered a redirect (to %s) and then 404: that is not the 404 of the "
                                 "file itself, so not absent: stopped, nothing may be published blind" % (url, hops.hops[-1]))
            last = e
        except (OSError, http.client.HTTPException) as e:
            last = e
        pause(i + 1)
    raise SystemExit("channel_guard: live %s unreadable (%s): stopped, nothing may be published blind" % (url, last))


def check(new_files, live, absent=None, same=None):
    """live(name) -> bytes, or None for absent (see live_url). Returns the report lines; appends the names of the absent
    files to ABSENT and of the files that are the very same as the live ones to SAME; raises SystemExit on a refusal."""
    out, bad = [], []
    for path in new_files:
        name = os.path.basename(path)
        if not name.endswith(".json"):
            continue
        with open(path, "rb") as f:
            data = f.read()
        new = version_code(data, path)
        have_new, trial_new = policy(data, path)
        raw = live(name)
        if raw is None:
            out.append("ok %s: not there (an exact 404), a first publish, version_code %d" % (name, new))
            if absent is not None:
                absent.append(name)
            continue
        old = version_code(raw, "live " + name)
        have_old, trial_old = policy(raw, "live " + name)
        if new < old:
            bad.append("%s: version_code %d is below the live %d" % (name, new, old))
        elif new == old and data != raw:
            bad.append("%s: the same version_code %d as the live file with other bytes (only the very same file is a no-op)"
                       % (name, new))
        elif (have_new, trial_new) != (have_old, trial_old):
            bad.append("%s: trial_only %s differs from the live %s (a channel file keeps the live trial_only: rebuild the "
                       "kit against the live file)" % (name, trial_new if have_new else "absent", trial_old if have_old else "absent"))
        elif data == raw:
            out.append("ok %s: the very same file as the live one (version_code %d): nothing to upload" % (name, new))
            if same is not None:
                same.append(name)
        else:
            out.append("ok %s: version_code %d > live %d, trial_only as live" % (name, new, old))
    if bad:
        raise SystemExit("channel_guard: REFUSED, a channel would go back to an older build or change the live trial_only:"
                         "\n  " + "\n  ".join(bad))
    return out


def gh_upload(repo, tag, path, create_only):
    cmd = ["gh", "release", "upload", tag, path, "--repo", repo] + ([] if create_only else ["--clobber"])
    try:
        r = subprocess.run(cmd, capture_output=True, text=True)
    except OSError as e:
        raise SystemExit("channel_guard: cannot run gh (%s)" % e)
    return r.returncode == 0, (r.stderr or r.stdout).strip()[-300:]


def put_all(base, repo, tag, files, initial):
    """Upload FILES to TAG, one at a time, each attempt (a retry too) after a fresh read of the live state of ALL files
    and the whole check again (nothing is written when any answer is unreadable or refused). INITIAL = the live bytes
    of every file the first check read (None = absent). Absence is sticky for the whole run: a file absent there, or
    that a failed --clobber (gh deletes the asset first) left absent, is only ever uploaded create-only; if it is there
    afterwards, ours = done, another = stop, never replaced (a file not yet written too). A live one is replaced, unless
    it is the very same bytes (nothing is uploaded). A .sig is written only while its .json is the candidate .json."""
    names = [os.path.basename(f) for f in files]
    ours_of = {}
    for f, n in zip(files, names):
        with open(f, "rb") as fh:
            ours_of[n] = fh.read()
    state = {n: "absent" if initial[n] is None else "live" for n in names}
    for f, n in zip(files, names):
        ours, err = ours_of[n], ""
        for i in range(4):
            try:
                st = {x: live_url(base, x) for x in names}
                for x in names:
                    if state[x] == "absent" and st[x] is not None and st[x] != ours_of[x]:
                        raise SystemExit("channel_guard: %s/%s appeared after the check and is not ours: NOT replaced" % (tag, x))
                check(files, lambda x: st[x])
                if n.endswith(".sig") and st[n[:-4]] != ours_of[n[:-4]]:
                    raise SystemExit("channel_guard: the live %s is not the candidate .json (removed or changed): its .sig is "
                                     "NOT written" % n[:-4])
            except SystemExit as e:
                if i == 0:
                    raise
                raise SystemExit("%s\nchannel_guard: the live state changed after a failed upload attempt (an asset appeared "
                                 "or changed): stopped, nothing more uploaded; rebuild the kit against the live file "
                                 "(gh said: %s)" % (e, err))
            cur = st[n]
            if cur == ours:
                print("unchanged %s/%s: the live file is the very same bytes, nothing uploaded" % (tag, n))
                break
            if cur is None:
                state[n] = "absent"   # (a failed --clobber leaves it absent: create-only from now on, never --clobber again)
            create = state[n] == "absent"
            ok, err = gh_upload(repo, tag, f, create)
            if ok:
                print("uploaded %s/%s (%s)" % (tag, n, "create-only, it was not there" if create else "replaces the live file"))
                break
            pause(5 * (i + 1))
        else:
            raise SystemExit("channel_guard: upload of %s/%s failed (%s)" % (tag, n, err))


def check_set(names, pairs):
    """Refuse a set that checks no manifest: no .json, an orphan .sig; with PAIRS a .json without its .sig and any other file."""
    jsons = [n for n in names if n.endswith(".json")]
    bad = ["%s: orphan .sig, no %s beside it" % (n, n[:-4]) for n in names if n.endswith(".sig") and n[:-4] not in jsons]
    if not jsons:
        bad.append("no channel .json in the set: nothing would be checked")
    if pairs:
        bad += ["%s: no %s.sig beside it" % (n, n) for n in jsons if n + ".sig" not in names]
        bad += ["%s: neither a channel .json nor its .sig" % n for n in names if not n.endswith((".json", ".sig"))]
    if bad:
        raise SystemExit("channel_guard: REFUSED, the set of channel files is not complete:\n  " + "\n  ".join(bad))


def main(argv):
    files, d, base, save, put_to, pairs = [], None, None, None, None, False
    i = 0
    while i < len(argv):
        a = argv[i]
        if a == "--live-dir" and i + 1 < len(argv):
            d = argv[i + 1]
            i += 2
        elif a == "--live-base" and i + 1 < len(argv):
            base = argv[i + 1]
            i += 2
        elif a == "--save-live" and i + 1 < len(argv):
            save = argv[i + 1]
            i += 2
        elif a == "--put" and i + 2 < len(argv):
            put_to = (argv[i + 1], argv[i + 2])
            i += 3
        elif a == "--pairs":
            pairs = True
            i += 1
        elif a.startswith("-"):
            raise SystemExit(__doc__)
        else:
            files.append(a)
            i += 1
    if not files or (d is None) == (base is None) or ((save or put_to) and base is None):
        raise SystemExit(__doc__)
    check_set([os.path.basename(f) for f in files], pairs)
    seen = {}
    if d is not None:
        def live(n):
            return live_dir(d, n)
    else:
        def live(n):   # once per name: the check and the saved copy read the same answer
            if n not in seen:
                seen[n] = live_url(base, n)
            return seen[n]
    names = [os.path.basename(f) for f in files]
    if put_to is not None:
        for n in names:
            if (n[:-4] if n.endswith(".sig") else n) not in [x for x in names if x.endswith(".json")]:
                raise SystemExit("channel_guard: %s is no channel file or has no .json of its own beside it: nothing uploaded" % n)
    if save is not None or put_to is not None:
        for n in names:   # every answer, .sig files included, is read before anything is saved or written
            live(n)
    if save is not None:
        os.makedirs(save, exist_ok=True)
        for n in names:
            raw = live(n)
            if raw is not None:
                with open(os.path.join(save, n), "wb") as fh:
                    fh.write(raw)
    for line in check(files, live):
        print(line)
    if put_to is not None:
        put_all(base, put_to[0], put_to[1], files, {n: live(n) for n in names})
    print("CHANNEL_GUARD_OK")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
