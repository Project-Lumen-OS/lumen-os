#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""signature.py: ask the computer with the keys for a signature, and take it when it is there. Runs where no key is.

    signature.py digests CODENAME VERSION DIR HANDOVER     DIR/payload.hash and DIR/metadata.hash of an update package
    signature.py sums    CODENAME VERSION DIR HANDOVER     DIR/SHA256SUMS and the channel files of the model in DIR/channel
    signature.py files   CODENAME VERSION ORDER HANDOVER --to SIGNED     the files of ./gradlew signOrder, for image -PsignedFiles=SIGNED

HANDOVER is the folder that tools/sign/handover.py describes. A question that is there already is not asked twice. Without an answer it ends with
SIGNATURE_WAITS and the exit 3, and the same call again goes on. With one it holds each signature to the public certificate of the model, and to
those of all other models, which have to refuse it. Then the signatures lie beside their files and it ends with SIGNATURE_OK. The signed packages are
not judged here but by the build that puts them into an image. wave.py, stable.py and catalogue.py ask in the same way.
"""
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
H = os.path.dirname(os.path.abspath(__file__))
G = os.path.dirname(os.path.dirname(H))
sys.path[:0] = [H, os.path.join(G, "tools", "sign"), os.path.join(G, "tools", "devices")]
import devices  # noqa: E402
import handover  # noqa: E402
import key_files  # noqa: E402
import model  # noqa: E402
from key_files import Refused, need  # noqa: E402

LIST_CERT = os.path.join(G, "vendors", "xgimi", "modules", "lumen-about", "assets", "lumen_about", "index.x509.pem")


class Waits(Exception):
    """the answer is not there yet"""


def certificate(pem):
    return hashlib.sha256(key_files.pem_to_der(key_files.read(pem))).hexdigest()


def others(cert):
    """the certificates of the updates of all models but this one"""
    out = {certificate(p): p for c in sorted(devices.load(G)) for p in [os.path.join(G, "devices", c, "certs", "ota.x509.pem")] if os.path.isfile(p)}
    out[certificate(os.path.join(G, "keys", "public", "ota.x509.pem"))] = os.path.join(G, "keys", "public", "ota.x509.pem")
    out.pop(certificate(cert), None)
    return sorted(out.values())


def signature(name):
    """payload.hash -> payload.sig, every other file -> its name and .sig"""
    return name[:-len("hash")] + "sig" if name.endswith(".hash") else name + ".sig"


def verifies(file, sig, cert, digest=False):
    """whether sig is the signature of a file, or with digest of the digest in it, by the key of a certificate"""
    with tempfile.TemporaryDirectory() as t:
        public = os.path.join(t, "public.pem")
        subprocess.run(["openssl", "x509", "-in", cert, "-noout", "-pubkey", "-out", public], check=True, capture_output=True)
        words = ["pkeyutl", "-verify", "-pubin", "-inkey", public, "-pkeyopt", "digest:sha256", "-in", file, "-sigfile", sig] if digest else ["dgst", "-sha256", "-verify", public, "-signature", sig, file]
        return subprocess.run(["openssl"] + words, capture_output=True).returncode == 0


def answer(kind, name, version, cert, source, names, place, to):
    """Asks for names of source and lays the answer into the new folder to, or Waits"""
    job, folder = handover.ask(place, kind, name, version, certificate(cert) if cert else "-", source, names)
    if not handover.answered(folder):
        raise Waits(folder)
    handover.take(folder, job, to)


def sign(kind, name, version, cert, source, names, place, refuse=None):
    """Puts the signature of each of names beside it in source, or Waits. Nothing is written before all of them are right"""
    refuse = others(cert) if refuse is None else refuse
    with tempfile.TemporaryDirectory(prefix=".signatures-", dir=source) as t:
        back = os.path.join(t, "answer")
        answer(kind, name, version, cert, source, names, place, back)
        for n in names:
            file, sig = os.path.join(source, n), os.path.join(back, n)
            need(verifies(file, sig, cert, kind == "digests"), "the signature of %s does not verify with %s" % (n, os.path.relpath(cert, G)))
            wrong = [c for c in refuse if verifies(file, sig, c, kind == "digests")]
            need(not wrong, "the signature of %s also verifies with %s: a wrong key" % (n, os.path.relpath(wrong[0], G) if wrong else ""))
        for n in names:
            os.replace(os.path.join(back, n), os.path.join(source, signature(n)))


def digests(facts, version, folder, place):
    sign("digests", facts["CODENAME"], version, facts["CERT"], folder, ["payload.hash", "metadata.hash"], place)


def sums(facts, version, folder, place):
    """SHA256SUMS and every channel file. A file that is not of this release is not asked for"""
    channels = {"channel/update-%s.json" % c.split(":")[0]: c.split(":")[0] for c in facts.get("CHANNEL_LIST", "").split()}
    for n, channel in channels.items():
        said = json.loads(key_files.read(os.path.join(folder, n)))
        wanted = {"device": facts["WIRE"], "channel": channel, "version": version, "version_code": int(facts["VCODE"])}
        need(all(said.get(k) == v for k, v in wanted.items()), "%s is not of this release: %s" % (n, ", ".join("%s %s" % (k, said.get(k)) for k in wanted if said.get(k) != wanted[k])))
    sign("sums", facts["CODENAME"], version, facts["CERT"], folder, ["SHA256SUMS"] + list(channels), place)


def files(name, version, order, place, to):
    """The signed files for one model as the build wants them: to/<model>/signed.tsv and to/objects/<sha256 of the signed file>"""
    names = [name + "/order.tsv"] + ["objects/" + n for n in sorted(os.listdir(os.path.join(order, "objects")))]
    need(handover.files_of(order) == sorted(names), "%s is not the order of %s alone" % (order, name))
    need(not os.path.exists(to), "%s is there already" % to)
    with tempfile.TemporaryDirectory(prefix=".signed-", dir=os.path.dirname(os.path.abspath(to))) as t:
        back, new = os.path.join(t, "answer"), os.path.join(t, "signed")
        answer("files", name, version, None, order, names, place, back)
        os.makedirs(os.path.join(new, name))
        os.makedirs(os.path.join(new, "objects"))
        table = os.path.join(back, name, "order.tsv")
        for line in key_files.read(table).decode("utf-8").splitlines()[3:]:
            cells = line.split("\t")
            need(len(cells) == 4 and all(handover.SHA.fullmatch(c) for c in cells[1:3]), "the table of the signed files has a damaged line")
            lies = os.path.join(new, "objects", cells[2])
            if not os.path.exists(lies):
                shutil.copyfile(os.path.join(back, "objects", cells[1]), lies)
        os.replace(table, os.path.join(new, name, "signed.tsv"))
        os.rename(new, to)


def main(argv):
    if len(argv) not in (5, 7) or argv[0] not in ("digests", "sums", "files") or (argv[0] == "files") != (len(argv) == 7 and argv[5] == "--to"):
        print(__doc__, file=sys.stderr)
        return 2
    kind, codename, version, folder, place = argv[:5]
    try:
        if kind == "files":
            files(codename, version, folder, place, argv[6])
        else:
            {"digests": digests, "sums": sums}[kind](model.facts(codename, version), version, folder, place)
    except Waits as e:
        print("SIGNATURE_WAITS %s" % e)
        return 3
    except (Refused, OSError, ValueError, KeyError) as e:
        print("SIGNATURE_RED: %s" % e)
        return 1
    print("SIGNATURE_OK %s %s %s" % (kind, codename, version))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
