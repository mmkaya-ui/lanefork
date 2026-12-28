#!/usr/bin/env python3
# Copyright 2026 mmkaya-ui
# Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
# see LICENSE-ADDITIONS.md.
"""Tells whether two APKs hold the same app. Only the signature may differ, as nobody else has the key."""
import hashlib
import re
import sys
import zipfile

SIGNATURE = re.compile(r"META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)$")


def files(path):
    with zipfile.ZipFile(path) as apk:
        names = [i.filename for i in apk.infolist()]
        if len(names) != len(set(names)):
            sys.exit(f"{path}: holds two files of the same name")
        return {n: hashlib.sha256(apk.read(n)).hexdigest() for n in names if not SIGNATURE.match(n)}


def main():
    if len(sys.argv) != 3:
        sys.exit("usage: same_app.py one.apk other.apk")
    one, other = files(sys.argv[1]), files(sys.argv[2])
    different = sorted(n for n in one.keys() | other.keys() if one.get(n) != other.get(n))
    for n in different:
        print("differs:" if n in one and n in other else "only in the first:" if n in one else "only in the second:", n)
    print(f"{len(one)} files compared,", "not the same app" if different else "the same app")
    sys.exit(1 if different else 0)


if __name__ == "__main__":
    main()
