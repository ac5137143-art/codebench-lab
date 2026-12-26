#!/usr/bin/env python3
"""Builds catalog.json (schema v1) from the declarative catalog sources.

Sources in scripts/catalog_data/:
  catalog_*.tsv     — technologies (languages, formats, VMs, toolchains), 15 columns
      separated by "§" (U+00A7; never appears in catalog text):
      id, name, category, kind, runtime, typing, memory, paradigms, sites,
      short, description, features, advantages, limitations, versions
        runtime letters: c=compiled j=jit v=vm g=gc m=managed
        lists: " ; " separated
        versions: " ~ " separated entries, 7 fields separated by U+00A6 (BROKEN BAR):
          version, year, verified(0/1), notes, removed, toolchains, compat
  samples_*.json    — optional code samples per technology id: [{title, lang, code}]
  graphics.json     — graphics APIs (list of objects)
  kernels.json      — benchmark kernel descriptions

Outputs (byte-identical):
  crates/cb-catalog/catalog/catalog.json   (embedded into the Rust core via include_str!)
  app/src/main/assets/catalog.json         (shipped in the Android APK)

Usage: python3 scripts/gen_catalog.py [--check]
  --check  also compares sha256 with crates/cb-catalog/catalog/catalog.sha256
"""
from __future__ import annotations

import glob
import hashlib
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
DATA = os.path.join(HERE, "catalog_data")
sys.path.insert(0, HERE)


OUT_PATHS = [
    os.path.join(ROOT, "crates", "cb-catalog", "catalog", "catalog.json"),
    os.path.join(ROOT, "app", "src", "main", "assets", "catalog.json"),
]
SHA_PATH = os.path.join(ROOT, "crates", "cb-catalog", "catalog", "catalog.sha256")
GENERATED_DATE = "2026-12-26"
VERSION_SEP = "\u00a6"  # U+00A6 BROKEN BAR — never appears in catalog text
DELIM = "\u00a7"        # U+00A7 SECTION SIGN — column separator in catalog_*.tsv

RT_LETTERS = [("c", "compiled"), ("j", "jit"), ("v", "vm"), ("g", "gc"), ("m", "managed")]
CAT_ORDER = ["system", "compiled", "jvm", "dotnet", "scripting", "functional",
             "embedded", "gpu", "shader", "format", "vm", "toolchain"]


def split_list(s: str) -> list[str]:
    s = s.strip()
    if not s:
        return []
    return [p.strip() for p in s.split(" ; ") if p.strip()]


def parse_version(s: str) -> dict:
    f = s.split(VERSION_SEP)
    if len(f) != 7:
        raise ValueError(f"version entry must have 7 fields, got {len(f)}: {s[:100]!r}")
    return {
        "version": f[0].strip(),
        "year": f[1].strip(),
        "verified": f[2].strip() == "1",
        "notes": split_list(f[3]),
        "removed": split_list(f[4]),
        "toolchains": split_list(f[5]),
        "compat": f[6].strip() or None,
    }


def parse_row(line: str) -> dict:
    cols = line.rstrip("\n").split(DELIM)
    if len(cols) != 15:
        raise ValueError(f"expected 15 columns, got {len(cols)}: {line[:80]!r}")
    (idv, name, category, kind, rt, typing, memory, paradigms,
     sites, short, description, features, advantages, limitations, versions) = cols
    return {
        "id": idv.strip(),
        "name": name.strip(),
        "short": short.strip(),
        "description": description.strip(),
        "kind": kind.strip(),
        "category": category.strip(),
        "sites": split_list(sites),
        "runtime": {name_: ch in rt for ch, name_ in RT_LETTERS},
        "paradigms": split_list(paradigms),
        "typing": typing.strip(),
        "memory": memory.strip(),
        "features": split_list(features),
        "advantages": split_list(advantages),
        "limitations": split_list(limitations),
        "versions": [parse_version(v) for v in versions.split(" ~ ") if v.strip()],
    }


def load_technologies() -> list[dict]:
    out: list[dict] = []
    for path in sorted(glob.glob(os.path.join(DATA, "catalog_*.tsv"))):
        with open(path, encoding="utf-8") as f:
            for lineno, line in enumerate(f, 1):
                if not line.strip() or line.startswith("#"):
                    continue
                try:
                    out.append(parse_row(line))
                except ValueError as e:
                    raise SystemExit(f"{os.path.basename(path)}:{lineno}: {e}")
    return out


def load_samples() -> dict[str, list[dict]]:
    out: dict[str, list[dict]] = {}
    for path in sorted(glob.glob(os.path.join(DATA, "samples_*.json"))):
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
        for k, v in data.items():
            if k in out:
                raise SystemExit(f"samples: duplicate technology id {k} in {os.path.basename(path)}")
            out[k] = v
    return out


def load_json(name: str):
    with open(os.path.join(DATA, name), encoding="utf-8") as f:
        return json.load(f)


def build_catalog() -> dict:
    techs = load_technologies()
    samples = load_samples()
    seen = set()
    for t in techs:
        if t["id"] in seen:
            raise SystemExit(f"catalog: duplicate technology id {t['id']}")
        seen.add(t["id"])
        if t["id"] in samples:
            t["code_samples"] = samples[t["id"]]
    unknown = sorted(set(samples) - seen)
    if unknown:
        raise SystemExit(f"samples reference unknown technologies: {unknown}")
    techs.sort(key=lambda t: (CAT_ORDER.index(t["category"]), t["id"]))
    return {
        "schema": 1,
        "generated": GENERATED_DATE,
        "technologies": techs,
        "graphics_apis": load_json("graphics.json"),
        "kernels": load_json("kernels.json"),
    }


def main() -> int:
    catalog = build_catalog()
    payload = (json.dumps(catalog, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
    for path in OUT_PATHS:
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as f:
            f.write(payload)
    digest = hashlib.sha256(payload).hexdigest()
    langs = [t for t in catalog["technologies"] if t["kind"] == "language"]
    others = [t for t in catalog["technologies"] if t["kind"] != "language"]
    versions = sum(len(t["versions"]) for t in catalog["technologies"])
    print(f"catalog: {len(langs)} languages, {len(others)} platforms, "
          f"{len(catalog['graphics_apis'])} graphics APIs, {len(catalog['kernels'])} kernels, "
          f"{versions} versions, {len(payload)} bytes")
    print(f"sha256: {digest}")
    if "--check" in sys.argv:
        want = open(SHA_PATH, encoding="utf-8").read().strip()
        if want != digest:
            print(f"ERROR: sha256 mismatch: expected {want}, got {digest}")
            return 1
        print("sha256 matches catalog.sha256")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
