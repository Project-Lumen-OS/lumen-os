#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""handover.py: what a build computer asks of the computer with the keys, and what comes back, as folders of plain files.

    HANDOVER/<kind>-<model>-<16 signs>/job.tsv       what is asked for. The folder gets its name when all of it is there
                                       ask/          the files of the question
                                       answer/       one file for each of them, under the same name
                                       answer.tsv    written last: the answer is there

    job.tsv      lumen-sign-job  1
                 kind         files, digests, sums, stable or catalogue
                 model        its name in the registry, "live" for a catalogue
                 version      the version of the release, the serial of a catalogue
                 certificate  SHA-256 of the DER certificate whose key has to sign, "-" for files, whose order names all of them
                 file         path  sha256  size, one line for each file, sorted
                 END          the number of files
    answer.tsv   lumen-sign-answer  1
                 job          sha256 of job.tsv
                 file, END    as above

What each kind is, and what its answer has under the name of a file:

    files        the order of signOrder. objects/<sha256> becomes the signed file, <model>/order.tsv the table signed.tsv
    digests      payload.hash and metadata.hash of an update package: the signature of each digest
    sums         SHA256SUMS and the channel files of a release: the signature of each file
    stable       the file of a stable channel: its signature
    catalogue    the lists of Lumen OS Live: the signature of each

The computer with the keys is never connected to a build. It opens the connection itself, takes the questions and brings the answers
(sign_job.py). Nobody waits for it: whoever asks looks whether the answer is there, and goes on later. The name of a folder has the first 16 signs
of the SHA-256 of its job.tsv. So the same question has the same folder whoever asks it again, and a file that has changed is another question.
Nothing here believes the folder: each file is compared with its digest, and whoever asked holds the answer to the public certificates.
A question that is older than 30 days is taken away when a new one comes, answered or not. Whoever still needs it asks again.
"""
import hashlib
import os
import re
import shutil
import sys
import tempfile
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from key_files import Refused, need  # noqa: E402

KINDS = ("files", "digests", "sums", "stable", "catalogue")
JOB, ANSWER = "job.tsv", "answer.tsv"
WORD = re.compile(r"[A-Za-z0-9][A-Za-z0-9.-]{0,40}")
SHA = re.compile(r"[0-9a-f]{64}")
PATH = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.-]*(/[A-Za-z0-9_][A-Za-z0-9_.-]*)*")
MAX_TABLE = 4 << 20
NAME = re.compile(r"(%s)-[A-Za-z0-9.-]+-[0-9a-f]{16}" % "|".join(KINDS))
KEEP = 30 * 86400     # seconds


def look(file):
    """(sha256, size) of a plain file"""
    need(os.path.isfile(file) and not os.path.islink(file), "%s is missing or no plain file" % file)
    digest, size = hashlib.sha256(), 0
    with open(file, "rb") as f:
        while True:
            part = f.read(1 << 20)
            if not part:
                return digest.hexdigest(), size
            digest.update(part)
            size += len(part)


def files_of(folder):
    """every file below a folder by its relative name"""
    return sorted(os.path.relpath(os.path.join(d, n), folder) for d, _, names in os.walk(folder) for n in names)


def rows(files):
    return [["file", path, sha, str(size)] for path, (sha, size) in sorted(files.items())] + [["END", str(len(files))]]


def text(lines):
    return "".join("\t".join(line) + "\n" for line in lines)


def table(file, head, words):
    """({word: value}, {path: (sha256, size)}, sha256 of the table). The words come in this order, each once"""
    need(os.path.isfile(file) and not os.path.islink(file) and os.path.getsize(file) < MAX_TABLE, "%s is missing or no table" % file)
    with open(file, "rb") as f:
        data = f.read()
    try:
        said = data.decode("ascii")
    except UnicodeDecodeError:
        raise Refused("%s has other signs than a table" % file)
    need(said.endswith("\n") and "\r" not in said, "%s is cut off" % file)
    lines = [line.split("\t") for line in said[:-1].split("\n")]
    need(lines[0] == [head, "1"] and lines[-1] == ["END", str(len(lines) - 2 - len(words))], "%s is not a whole %s" % (file, head))
    facts = lines[1:1 + len(words)]
    need([f[0] for f in facts] == list(words) and all(len(f) == 2 for f in facts), "%s says something else than %s" % (file, " ".join(words)))
    files = {}
    for cells in lines[1 + len(words):-1]:
        need(len(cells) == 4 and cells[0] == "file" and PATH.fullmatch(cells[1]) and SHA.fullmatch(cells[2]) and cells[3].isdigit() and cells[1] not in files,
             "%s has a damaged line: %s" % (file, " ".join(cells)[:120]))
        files[cells[1]] = (cells[2], int(cells[3]))
    need(files and list(files) == sorted(files), "%s names no file, or not in their order" % file)
    return dict((f[0], f[1]) for f in facts), files, hashlib.sha256(data).hexdigest()


def write(file, data):
    """in one move, so nobody reads a half of it"""
    with open(file + ".part", "w", encoding="ascii") as f:
        f.write(data)
    os.replace(file + ".part", file)


class Job:
    """One question. files is {path: (sha256, size)}"""

    def __init__(self, kind, model, version, certificate, files):
        need(kind in KINDS, "%s is no kind of a question" % kind)
        need(WORD.fullmatch(model) and WORD.fullmatch(version), "%s %s is no model with a version" % (model, version))
        need(certificate == "-" if kind == "files" else SHA.fullmatch(certificate), "a question of the kind %s names %s certificate" % (kind, "no" if kind == "files" else "its"))
        need(files and all(PATH.fullmatch(p) for p in files), "a question without a file, or with a name that no file has")
        self.kind, self.model, self.version, self.certificate, self.files = kind, model, version, certificate, files
        self.text = text([["lumen-sign-job", "1"], ["kind", kind], ["model", model], ["version", version], ["certificate", certificate]] + rows(files))
        self.sha = hashlib.sha256(self.text.encode()).hexdigest()
        self.name = "%s-%s-%s" % (kind, model, self.sha[:16])

    def __str__(self):
        return "%s %s %s, %d file%s" % (self.kind, self.model, self.version, len(self.files), "" if len(self.files) == 1 else "s")

    @classmethod
    def read(cls, folder):
        facts, files, sha = table(os.path.join(folder, JOB), "lumen-sign-job", ("kind", "model", "version", "certificate"))
        job = cls(facts["kind"], facts["model"], facts["version"], facts["certificate"], files)
        need(job.sha == sha and job.name == os.path.basename(os.path.abspath(folder)), "%s has another name than its question" % folder)
        return job


def tidy(place):
    """takes away what nobody came back for"""
    for n in os.listdir(place):
        job = os.path.join(place, n, JOB)
        if NAME.fullmatch(n) and os.path.isfile(job) and os.path.getmtime(job) < time.time() - KEEP:
            shutil.rmtree(os.path.join(place, n), ignore_errors=True)


def ask(place, kind, model, version, certificate, source, names):
    """Lays the files names of source down as a question -> (the job, its folder). One that is there already stays as it is"""
    need(os.path.isdir(place), "there is no folder %s for the questions to the signing computer" % place)
    job = Job(kind, model, version, certificate, {n: look(os.path.join(source, n)) for n in names})
    folder = os.path.join(place, job.name)
    if not os.path.isdir(folder):
        tidy(place)
        draft = tempfile.mkdtemp(prefix=".ask-", dir=place)
        try:
            for n in job.files:
                to = os.path.join(draft, "ask", n)
                os.makedirs(os.path.dirname(to), exist_ok=True)
                shutil.copyfile(os.path.join(source, n), to)
            whole(os.path.join(draft, "ask"), job.files)
            write(os.path.join(draft, JOB), job.text)
            os.chmod(draft, 0o775)     # the person who brings the answer has the group of the folder, and no runner has it
            try:
                os.rename(draft, folder)
            except OSError:     # two stocks of one model ask the same, and the other computer was faster
                need(os.path.isdir(folder), "%s cannot be written" % folder)
        finally:
            shutil.rmtree(draft, ignore_errors=True)
    need(Job.read(folder).sha == job.sha, "%s is about something else" % folder)
    return job, folder


def whole(folder, files):
    """exactly these files are below folder, each with its digest"""
    there, wanted = files_of(folder), sorted(files)
    need(there == wanted, "%s has other files than its table: %s" % (folder, " ".join(sorted(set(there) ^ set(wanted))[:5])))
    for n, fact in files.items():
        need(look(os.path.join(folder, n)) == fact, "%s is not the file of its table" % os.path.join(folder, n))


def answered(folder):
    """whether the answer is there. Whether it is right is asked by take"""
    return os.path.isfile(os.path.join(folder, ANSWER))


def answer(folder, job):
    """for the signing computer: closes the files in folder/answer as the whole answer to job"""
    place = os.path.join(folder, "answer")
    files = {n: look(os.path.join(place, n)) for n in job.files}
    whole(place, files)
    write(os.path.join(folder, ANSWER), text([["lumen-sign-answer", "1"], ["job", job.sha]] + rows(files)))


def take(folder, job, to):
    """Copies the answer to job into the new folder to and compares the copies, since others may write where the answer lies"""
    facts, files, _ = table(os.path.join(folder, ANSWER), "lumen-sign-answer", ("job",))
    need(facts["job"] == job.sha and sorted(files) == sorted(job.files), "%s answers another question" % os.path.join(folder, ANSWER))
    need(not os.path.exists(to), "%s is there already" % to)
    draft = tempfile.mkdtemp(prefix=".answer-", dir=os.path.dirname(os.path.abspath(to)))
    try:
        for n, fact in files.items():
            os.makedirs(os.path.dirname(os.path.join(draft, n)), exist_ok=True)
            shutil.copyfile(os.path.join(folder, "answer", n), os.path.join(draft, n))
            need(look(os.path.join(draft, n)) == fact, "%s is not the file of its table" % os.path.join(folder, "answer", n))
        os.rename(draft, to)
    finally:
        shutil.rmtree(draft, ignore_errors=True)
