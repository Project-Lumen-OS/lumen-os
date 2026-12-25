#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""key_files.py: a key pair <folder>/<name>.{pk8,x509.pem}, and what is asked of it before anything is signed with it. sign_order.py uses it for the
keys of packages and modules, the tools of release/ota for those of the updates.

The folder lies outside of the tree and has the mode 700, the private file has the mode 600 and belongs to its certificate. Only openssl reads a
private key here. Nothing of one is printed or copied."""
import binascii
import hashlib
import os
import re
import subprocess

TREE = os.path.realpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


class Refused(Exception):
    pass


def need(good, why):
    if not good:
        raise Refused(why)


def read(path):
    with open(path, "rb") as f:
        return f.read()


def pem_to_der(data):
    m = re.search(rb"-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", data, re.S)
    return binascii.a2b_base64(b"".join(m.group(1).split())) if m else b""


def check_folder(folder):
    real = os.path.realpath(folder)
    need(not (real + os.sep).startswith(TREE + os.sep), "the folder of keys %s is inside of the project tree. Keys lie outside of it, LUMEN_KEYS names the place" % real)
    need(os.path.isdir(real), "no folder of keys %s" % real)
    mode = os.stat(real).st_mode & 0o777
    need(not mode & 0o077, "%s has the mode %o, it must be 700" % (real, mode))


class Key:
    """name, pk8 and pem are the files, der and sha the certificate. A public key of AOSP may be open to others, a secret one may not."""

    def __init__(self, folder, name, openssl="openssl", secret=True):
        self.name, self.pk8, self.pem = name, os.path.join(folder, name + ".pk8"), os.path.join(folder, name + ".x509.pem")
        for f in (self.pk8, self.pem):
            need(os.path.isfile(f), "no key file %s" % f)
        need(not secret or not os.stat(self.pk8).st_mode & 0o077, "%s must have the mode 600" % self.pk8)
        self.der = pem_to_der(read(self.pem))
        of_key = subprocess.run([openssl, "pkey", "-inform", "DER", "-in", self.pk8, "-pubout"], capture_output=True).stdout
        of_certificate = subprocess.run([openssl, "x509", "-in", self.pem, "-noout", "-pubkey"], capture_output=True).stdout
        need(self.der and of_key and of_key == of_certificate, "%s does not belong to %s" % (self.pk8, self.pem))
        self.sha = hashlib.sha256(self.der).hexdigest()
