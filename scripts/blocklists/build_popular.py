#!/usr/bin/env python3
# Copyright 2026 mmkaya-ui
# Rethink Multi additions, all rights reserved. Ask before you use this, and name the source:
# see LICENSE-ADDITIONS.md.
"""Builds app/src/main/assets/blocklists/popular.bin, which the "Optimized" blocklists are cut from.

A blocklist holds hundreds of thousands of names, most of which hardly anyone ever looks up. This
ranks the entries of all lists by how much real DNS traffic they catch, using the Cisco Umbrella
top 1 million (names ranked by DNS lookups, https://umbrella-static.s3-us-west-1.amazonaws.com) and
Chrome's top 1 million websites (CrUX, https://github.com/zakird/crux-top-lists).
The app keeps the best-ranked entries of a list, at most 20% of it.

  build_popular.py --lists DIR --rank top-1m-A.csv.zip [--rank 202611.csv.gz ...] --out popular.bin
  build_popular.py --lists DIR --rank ... --test top-1m-B.csv.zip      also measures what is caught

DIR holds the downloaded lists as <name>.txt. The file is a plain sequence of big-endian signed
64-bit hashes, best first; the hash is the one of DomainHash.kt.
"""
import argparse, gzip, os, struct, sys, zipfile

M = (1 << 64) - 1
EXACT = 0x9E3779B97F4A7C15
SHARE = 0.20


def mix(h, seed=0):
    z = (h + seed) & M
    z = ((z ^ (z >> 30)) * 0xBF58476D1CE4E5B9) & M
    z = ((z ^ (z >> 27)) * 0x94D049BB133111EB) & M
    return z ^ (z >> 31)


def raw(name):
    h = 0xCBF29CE484222325
    for c in reversed(name.encode()):
        h = ((h ^ c) * 0x100000001B3) & M
    return h


def parse(path):
    """Returns (names blocked with everything below them, names blocked alone, names allowed)."""
    wild, exact, allow = set(), set(), set()
    for line in open(path, encoding="utf-8", errors="replace"):
        line = line.strip().lower()
        if not line or line[0] in "#![":
            continue
        if line.startswith(("||", "@@||")):
            to = allow if line.startswith("@@") else wild
            body = line.split("||", 1)[1]
            name, _, rest = body.partition("^")
            if "$" in rest and rest.strip("|") != "$important":
                continue
            if "*" in name or "/" in name or "$" in name:
                continue
            to.add(name)
            continue
        before, hash_, _ = line.partition("#")
        if hash_ and not before[-1].isspace():
            continue  # hides a part of a page
        parts = before.split()
        if len(parts) > 1 and (parts[0] in ("0.0.0.0", "127.0.0.1", "::", "::1")):
            exact.update(p for p in parts[1:] if "." in p and p != "0.0.0.0")
        elif len(parts) == 1 and "." in parts[0] and "/" not in parts[0]:
            name = parts[0][2:] if parts[0].startswith("*.") else parts[0]
            if "*" not in name:
                wild.add(name)
    return {n for n in wild if "." in n}, exact, allow


def suffixes(name):
    out = [name]
    while "." in name:
        name = name.split(".", 1)[1]
        out.append(name)
    return out


def ranking(path):
    if path.endswith(".gz"):
        with gzip.open(path, "rt") as f:
            next(f)
            for line in f:
                origin, rank = line.strip().rsplit(",", 1)
                yield int(rank), origin.split("//", 1)[1].split(":")[0].lower()
        return
    with zipfile.ZipFile(path) as z, z.open(z.namelist()[0]) as f:
        for line in f:
            rank, name = line.decode().strip().split(",", 1)
            yield int(rank), name.strip().lower().rstrip(".")


def catcher(lst, name, sfx):
    """The widest entry of the list that blocks this name."""
    wild, exact, allow = lst
    if allow and any(s in allow for s in sfx):
        return None
    for s in reversed(sfx):
        if s in wild:
            return (s, False)
    return (name, True) if name in exact else None


def main():
    a = argparse.ArgumentParser()
    a.add_argument("--lists", required=True)
    a.add_argument("--rank", action="append", required=True)
    a.add_argument("--cloaked", help="trackers that hide behind a name of the website itself: no ranking shows them")
    a.add_argument("--test", action="append", default=[])
    a.add_argument("--out")
    a.add_argument("names", nargs="+", help="lists to include, without .txt")
    o = a.parse_args()
    lists = {n: parse(os.path.join(o.lists, n + ".txt")) for n in o.names}
    weight = {}
    for path in o.rank:
        for rank, name in ranking(path):
            sfx = suffixes(name)
            for e in {catcher(l, name, sfx) for l in lists.values()}:
                if e:
                    weight[e] = weight.get(e, 0.0) + 1.0 / rank
    if o.cloaked:  # AdGuard's list, https://github.com/AdguardTeam/cname-trackers
        for name in (l.strip().lower() for l in open(o.cloaked)):
            if name and name[0] != "#":
                for e in {catcher(l, name, suffixes(name)) for l in lists.values()} - {None}:
                    weight[e] = weight.get(e, 0.0) + 1e-3  # as if at rank 1,000
    order = sorted(weight, key=lambda e: -weight[e])
    print(len(order), "entries of all lists catch a popular name", file=sys.stderr)
    if o.out:
        with open(o.out, "wb") as f:
            for name, exact in order:
                h = mix(raw(name), EXACT if exact else 0)
                f.write(struct.pack(">q", h - (1 << 64) if h >> 63 else h))
    for path in o.test:
        test = [(1.0 / r, n, suffixes(n)) for r, n in ranking(path)]
        print(f"{os.path.basename(path)}\n{'list':14}{'entries':>9}{'kept':>8}{'share':>8}{'traffic caught':>16}{'names caught':>14}")
        for n, l in lists.items():
            size = len(l[0]) + len(l[1])
            kept, cap = set(), int(size * SHARE)
            for name, exact in order:
                if len(kept) >= cap:
                    break
                if name in (l[1] if exact else l[0]):
                    kept.add((name, exact))
            small = ({e for e, x in kept if not x}, {e for e, x in kept if x}, l[2])
            fw = fn = sw = sn = 0.0
            for w, name, sfx in test:
                if catcher(l, name, sfx):
                    fw, fn = fw + w, fn + 1
                    if catcher(small, name, sfx):
                        sw, sn = sw + w, sn + 1
            print(f"{n:14}{size:9}{len(kept):8}{len(kept)/size:8.1%}{sw/fw if fw else 0:16.1%}{sn/fn if fn else 0:14.1%}")


main()
