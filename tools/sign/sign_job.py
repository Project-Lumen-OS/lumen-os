#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""sign_job.py: answer the questions of a hand-over folder (handover.py). Only on the computer that has the keys, and only when a person starts it.

    sign_job.py HANDOVER --keys DIR [--check] [NAME ...]              a folder of this computer
    sign_job.py HOST:HANDOVER --work DIR --keys DIR [--check] [NAME ...]    one of a build computer, over ssh with rsync

It shows every question that has no answer yet, or those with a NAME, and signs them. With --check it stops before the first signature. No build computer
has a way to this one: this program opens the connection, takes the questions, and brings the answers. It needs no checkout and no table of the
models, pack_signer.sh packs it with its tools.

Which key signs is found by the certificate that the question names, and the kind of the question says where one may lie:

    digests, sums, stable    the key `ota` of a model: DIR/ota, DIR/<model>/ota or DIR/<model>/ota/ota
    catalogue                the key of the lists of Lumen OS Live: DIR/installer-index/<name>
    files                    sign_order.py, by the certificates of the order

So no question gets a signature of a package with the key of an update, nor the other way round. A question may only have the files of its kind. The channel files
and lists in it have to be of the version that it names, and each signature is held to the certificate. A wrong question stops itself and none of the others.

With HOST:HANDOVER only the files that were never taken go over the line, compressed, and of a signed package only what is different from the unsigned one.
DIR of --work keeps them, and it may be deleted at any time.
"""
import argparse
import glob
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import handover  # noqa: E402
import key_files  # noqa: E402
from key_files import Refused, need  # noqa: E402

OTA = ("ota", "*/ota", "*/ota/ota")
KEYS = {"digests": OTA, "sums": OTA, "stable": OTA, "catalogue": ("installer-index/*",)}
CHANNEL = r"channel/update-[a-z0-9-]+\.json"
FILES = {"digests": r"(payload|metadata)\.hash", "sums": r"SHA256SUMS|" + CHANNEL, "stable": CHANNEL, "catalogue": r"catalog(-v[0-9])?\.json",
         "files": r"objects/[0-9a-f]{64}|[a-z0-9]+/order\.tsv"}
SIGNATURE = 512     # bytes: every one of these keys is an RSA key of 4096 bits


def key_of(keys, job):
    """the key whose certificate the question names"""
    key_files.check_folder(keys)
    seen = []
    for pattern in KEYS[job.kind]:
        for pem in sorted(glob.glob(os.path.join(keys, pattern + ".x509.pem"))):
            seen.append(pem)
            if hashlib.sha256(key_files.pem_to_der(key_files.read(pem))).hexdigest() == job.certificate:
                key_files.check_folder(os.path.dirname(pem))
                return key_files.Key(os.path.dirname(pem), os.path.basename(pem)[:-len(".x509.pem")])
    raise Refused("none of the %d keys for %s has the certificate %s" % (len(seen), job.kind, job.certificate))


def looks_right(folder, job):
    """the files that belong to a question of this kind, of the version that it names"""
    handover.whole(os.path.join(folder, "ask"), job.files)
    strange = [n for n in job.files if not re.fullmatch(FILES[job.kind], n)]
    need(not strange, "%s does not belong to a question of the kind %s" % (strange[0] if strange else "", job.kind))
    if job.kind == "digests":
        need(set(job.files) == {"payload.hash", "metadata.hash"} and all(size == 32 for _, size in job.files.values()), "the digests are not two of 32 bytes")
    if job.kind == "files":
        need([n for n in job.files if n.endswith("order.tsv")] == [job.model + "/order.tsv"], "there is not the one order of %s" % job.model)
    for n in job.files:
        if n.endswith(".json"):
            try:
                said = json.loads(key_files.read(os.path.join(folder, "ask", n)))
                version = said["serial"] if job.kind == "catalogue" else said["version"]
            except (ValueError, KeyError, TypeError):
                raise Refused("%s says no version" % n)
            need(str(version) == job.version, "%s is of the version %s, not %s" % (n, version, job.version))


def openssl(*words):
    r = subprocess.run(["openssl", *words], capture_output=True, text=True)
    return r.returncode == 0, (r.stdout + r.stderr).strip()[-300:]


def signed(job, key, source, to, work):
    """the signature of one file, held to the certificate of the key"""
    public = os.path.join(work, "public.pem")
    good, said = openssl("x509", "-in", key.pem, "-noout", "-pubkey", "-out", public)
    need(good, said)
    if job.kind == "digests":
        sign, verify = ["pkeyutl", "-sign", "-keyform", "DER", "-inkey", key.pk8, "-in", source, "-out", to], ["pkeyutl", "-verify", "-pubin", "-inkey", public, "-in", source, "-sigfile", to]
        digest = ["-pkeyopt", "digest:sha256"]
    else:
        sign, verify = ["dgst", "-sha256", "-keyform", "DER", "-sign", key.pk8, "-out", to, source], ["dgst", "-sha256", "-verify", public, "-signature", to, source]
        digest = []
    for words in (sign, verify):
        good, said = openssl(*words, *digest)
        need(good, "%s: %s" % (os.path.basename(source), said))
    need(os.path.getsize(to) == SIGNATURE, "%s: the signature has %d bytes, not %d" % (os.path.basename(source), os.path.getsize(to), SIGNATURE))


def sign_files(folder, job, a, to, work):
    """sign_order.py answers with objects by the digest of the signed file. Here each one lies under the name of the file that was asked for"""
    import sign_order
    result, order = os.path.join(work, "signed"), os.path.join(folder, "ask")
    words = [order, result, "--keys", a.keys, "--models", job.model] + (["--check"] if a.check else [])
    need(sign_order.main(words) == 0, "sign_order.py has refused the order")
    if a.check:
        return
    table = os.path.join(result, job.model, "signed.tsv")
    os.makedirs(os.path.join(to, job.model))
    os.makedirs(os.path.join(to, "objects"))
    shutil.copyfile(table, os.path.join(to, job.model, "order.tsv"))
    for line in key_files.read(table).decode().splitlines()[3:]:
        _, before, after, _ = line.split("\t")
        lies = os.path.join(to, "objects", before)
        need(not os.path.exists(lies) or handover.look(lies)[0] == after, "%s was signed in two ways" % before)
        shutil.copyfile(os.path.join(result, "objects", after), lies)


def answer(folder, job, a):
    looks_right(folder, job)
    key = None if job.kind == "files" else key_of(a.keys, job)
    with tempfile.TemporaryDirectory(prefix=".sign-", dir=a.work) as work:
        to = os.path.join(work, "answer")
        os.makedirs(to)
        if job.kind == "files":
            sign_files(folder, job, a, to, work)
        elif not a.check:
            for n in job.files:
                os.makedirs(os.path.dirname(os.path.join(to, n)), exist_ok=True)
                signed(job, key, os.path.join(folder, "ask", n), os.path.join(to, n), work)
        if a.check:
            return
        shutil.rmtree(os.path.join(folder, "answer"), ignore_errors=True)
        shutil.move(to, os.path.join(folder, "answer"))
    handover.answer(folder, job)


# ------------------------------------------------------------------ over the line
def rsync(*words, given=None):
    r = subprocess.run(["rsync", *words], input=given, capture_output=True, text=True)
    need(r.returncode == 0, "rsync: %s" % r.stderr.strip()[-400:])
    return r.stdout


class Far:
    """The hand-over folder of another computer, and the part of it that was taken here"""

    def __init__(self, place, work):
        self.place, self.here, self.kept = place.rstrip("/") + "/", os.path.join(work, "taken"), os.path.join(work, "files")
        for d in (self.here, self.kept):
            os.makedirs(d, exist_ok=True)

    def questions(self):
        for old in glob.glob(os.path.join(self.here, "*", handover.ANSWER)):     # what is answered is said over there
            os.unlink(old)
        names = [line.split(None, 4)[4] for line in rsync("--list-only", self.place).splitlines() if line.startswith("d")]
        rsync("-rt", "--prune-empty-dirs", "--include=/*/", "--include=/*/" + handover.JOB, "--include=/*/" + handover.ANSWER, "--exclude=*", self.place, self.here)
        return [n for n in names if not n.startswith(".") and os.path.isfile(os.path.join(self.here, n, handover.JOB))]

    def fetch(self, jobs):
        """brings the files of all jobs. One that several of them have, or that was here before, comes once"""
        wanted = {}
        for folder, job in jobs:
            for n, (sha, _) in job.files.items():
                if not os.path.isfile(os.path.join(self.kept, sha)):
                    wanted.setdefault(sha, "%s/ask/%s" % (job.name, n))
        if wanted:
            with tempfile.TemporaryDirectory(prefix=".fetch-", dir=self.kept) as new:
                rsync("-tz", "--files-from=-", self.place, new, given="".join(p + "\n" for p in wanted.values()))
                for sha, path in wanted.items():
                    need(handover.look(os.path.join(new, path))[0] == sha, "%s is not the file of its table" % path)
                    os.replace(os.path.join(new, path), os.path.join(self.kept, sha))
        print("%d files taken" % len(wanted))
        for folder, job in jobs:
            shutil.rmtree(os.path.join(folder, "ask"), ignore_errors=True)
            for n, (sha, _) in job.files.items():
                os.makedirs(os.path.dirname(os.path.join(folder, "ask", n)), exist_ok=True)
                os.link(os.path.join(self.kept, sha), os.path.join(folder, "ask", n))

    def bring(self, folder, job):
        """the files, and then the table that closes the answer. An unsigned file that lies there already is what a signed one is made of"""
        rsync("-rz", "--copy-dest=../ask", os.path.join(folder, "answer") + "/", self.place + job.name + "/answer/")
        rsync("-t", os.path.join(folder, handover.ANSWER), self.place + job.name + "/" + handover.ANSWER)


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("place")
    ap.add_argument("names", nargs="*")
    ap.add_argument("--keys", required=True, type=lambda p: os.path.abspath(os.path.expanduser(p)))
    ap.add_argument("--work", type=lambda p: os.path.abspath(os.path.expanduser(p)))
    ap.add_argument("--check", action="store_true")
    a = ap.parse_args(argv)
    far, count, red = None, 0, 0
    try:
        if ":" in a.place:
            need(a.work, "--work names the folder for what is taken from %s" % a.place)
            os.makedirs(a.work, mode=0o700, exist_ok=True)
            far = Far(a.place, a.work)
            root, names = far.here, far.questions()
        else:
            root = os.path.abspath(a.place)
            need(os.path.isdir(root), "there is no folder %s" % root)
            names = [n for n in sorted(os.listdir(root)) if not n.startswith(".") and os.path.isfile(os.path.join(root, n, handover.JOB))]
        unknown = [n for n in a.names if n not in names]
        need(not unknown, "there is no question %s" % " ".join(unknown))
        jobs = []
        for n in a.names or names:
            folder = os.path.join(root, n)
            if handover.answered(folder):
                continue
            try:
                jobs.append((folder, handover.Job.read(folder)))
                print("ASKED    %s: %s" % (n, jobs[-1][1]), flush=True)
            except Refused as e:
                print("REFUSED  %s: %s" % (n, e), flush=True)
                red += 1
        if far and jobs:
            far.fetch(jobs)
        for folder, job in jobs:
            try:
                answer(folder, job, a)
                if far and not a.check:
                    far.bring(folder, job)
                print("%s %s" % ("CHECKED " if a.check else "SIGNED  ", job.name), flush=True)
                count += 1
            except (Refused, OSError) as e:
                print("REFUSED  %s: %s" % (job.name, e), flush=True)
                red += 1
    except (Refused, OSError) as e:
        print("sign_job: %s" % e, file=sys.stderr)
        return 1
    print("SIGN_JOBS_%s %s=%d refused=%d" % ("RED" if red else "OK", "checked" if a.check else "signed", count, red))
    return 1 if red else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
