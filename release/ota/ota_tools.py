# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""ota_tools.py: the two programs of Android that make and read an update package, out of the input `ota-tools` of inputs.lock (docs/ENVIRONMENT.md).
The store of the build has it as one tar, which `./gradlew fetchInputs -Pinputs=ota-tools` brings and compares. It is unpacked once beside the store."""
import hashlib
import os
import shutil
import tarfile
import tempfile

NAME = "ota-tools"
PROGRAMS = ("delta_generator", "ota_extractor")
GET = ("./gradlew fetchInputs -Pinputs=ota-tools brings it, with -PlumenInputs=<directory> out of a directory that has the file. "
       "docs/RELEASE.md says where it is and how it is made")


class Lacking(Exception):
    """why this computer has no such program, in words for the person who has to do something about it"""


def row(root):
    """the row of the input in inputs.lock, by the names of its columns"""
    with open(os.path.join(root, "inputs.lock"), encoding="utf-8") as f:
        rows = [line.rstrip("\n").split("\t") for line in f if line.strip() and not line.startswith("#")]
    return next(dict(zip(rows[0], cells)) for cells in rows[1:] if cells[0] == NAME)


def cache():
    """what the build keeps on this computer, as InputStore.cache of build-logic has it"""
    return os.environ.get("LUMEN_CACHE") or os.path.expanduser("~/.cache/lumen")


def program(root, name):
    """the path of one of PROGRAMS. Its libraries lie beside it, where it looks for them by itself"""
    content = row(root)["content-sha256"]
    place = os.path.join(cache(), NAME, content)
    if not os.path.isdir(place):
        unpack(os.path.join(cache(), "inputs", content), content, place)
    path = os.path.join(place, "bin", name)
    if not os.access(path, os.X_OK):
        raise Lacking("%s has no %s any more. Delete this directory, it is made again" % (place, name))
    return path


def unpack(tar, content, place):
    """nobody ever sees half of it: the directory gets its name when it is complete"""
    if not os.path.isfile(tar):
        raise Lacking("the input %s of inputs.lock is not in %s. %s" % (NAME, os.path.dirname(tar), GET))
    with open(tar, "rb") as f:
        if hashlib.file_digest(f, "sha256").hexdigest() != content:
            raise Lacking("%s is not the input %s of inputs.lock. %s" % (tar, NAME, GET))
    os.makedirs(os.path.dirname(place), exist_ok=True)
    new = tempfile.mkdtemp(prefix=".new-", dir=os.path.dirname(place))
    try:
        with tarfile.open(tar) as t:
            t.extractall(new, filter="data")
        os.chmod(new, 0o755)
        os.rename(new, place)
    except OSError:
        if not os.path.isdir(place):   # another process was not faster either
            raise
    finally:
        shutil.rmtree(new, ignore_errors=True)
