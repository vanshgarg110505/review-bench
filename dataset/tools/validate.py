#!/usr/bin/env python3
"""Validate dataset/ integrity. Exit code 1 on any error.  Usage: python dataset/tools/validate.py"""
import collections
import json
import re
import sys
from pathlib import Path

DATASET = Path(__file__).resolve().parent.parent
CATEGORIES = {
    "NULL_POINTER", "SQL_INJECTION", "BROKEN_AUTHORIZATION", "INSECURE_INPUT_VALIDATION", "RESOURCE_LEAK",
    "RACE_CONDITION", "EXCEPTION_HANDLING", "PERFORMANCE", "MEMORY_LEAK", "BUSINESS_LOGIC", "EDGE_CASE",
    "SENSITIVE_LOGGING", "INSECURE_DESERIALIZATION", "OTHER",
}
SEVERITIES = {"LOW", "MEDIUM", "HIGH", "CRITICAL"}
LANGUAGES = {"java", "python", "javascript", "typescript", "go"}
ID_RE = re.compile(r"^[A-Za-z0-9_-]{1,64}$")
TOP_FIELDS = {"id", "language", "category", "severity", "clean", "description", "filePath", "explanation",
              "remediation", "expectedFindings", "verifiedBy", "verifiedAt"}
FINDING_FIELDS = {"lineStart", "lineEnd", "category", "severity", "message", "rootCause", "remediation"}

errors = []


def err(msg):
    errors.append(msg)


def parse_case_yaml(text):
    """Parse the restricted YAML subset emitted by build_cases.py (JSON-quoted scalars)."""
    data, findings, current = {}, [], None
    for raw in text.splitlines():
        if not raw.strip():
            continue
        if raw.startswith("  - "):
            current = {}
            findings.append(current)
            raw = "    " + raw[4:]
        if raw.startswith("    "):
            key, _, val = raw.strip().partition(": ")
            current[key] = json.loads(val)
        else:
            if raw.strip() == "expectedFindings:":
                raw = "expectedFindings: +"
            key, _, val = raw.partition(": ")
            if key == "expectedFindings":
                data[key] = findings if val != "[]" else []
            else:
                data[key] = json.loads(val)
    return data


def check_case(d):
    cid = d.name
    if not ID_RE.match(cid):
        err(f"{cid}: invalid directory name")
    try:
        c = parse_case_yaml((d / "case.yaml").read_text(encoding="utf-8"))
    except Exception as e:  # noqa: BLE001
        err(f"{cid}: cannot parse case.yaml: {e}")
        return None
    unknown = set(c) - TOP_FIELDS
    missing = TOP_FIELDS - set(c)
    if unknown or missing:
        err(f"{cid}: unknown fields {sorted(unknown)} / missing fields {sorted(missing)}")
        return None
    if c["id"] != cid:
        err(f"{cid}: id {c['id']} does not match directory")
    if c["language"] not in LANGUAGES:
        err(f"{cid}: bad language {c['language']}")
    if c["category"] not in CATEGORIES:
        err(f"{cid}: bad category {c['category']}")
    if c["severity"] not in SEVERITIES:
        err(f"{cid}: bad severity {c['severity']}")
    fp = c["filePath"]
    if fp.startswith("/") or ".." in fp or "\\" in fp:
        err(f"{cid}: unsafe filePath {fp}")
    base = Path(fp).name
    mod_file = d / "modified" / base
    for p in (mod_file, d / "original" / base, d / "change.diff"):
        if not p.is_file():
            err(f"{cid}: missing file {p.relative_to(DATASET)}")
    if not mod_file.is_file():
        return c
    n_lines = len(mod_file.read_text(encoding="utf-8").splitlines())
    if (d / "original" / base).read_text(encoding="utf-8") == mod_file.read_text(encoding="utf-8"):
        err(f"{cid}: original and modified are identical")
    diff = (d / "change.diff").read_text(encoding="utf-8")
    if f"+++ b/{fp}" not in diff or f"--- a/{fp}" not in diff:
        err(f"{cid}: change.diff does not reference {fp}")

    findings = c["expectedFindings"]
    if c["clean"] and findings:
        err(f"{cid}: clean case has expected findings")
    if not c["clean"] and not findings:
        err(f"{cid}: buggy case has no expected findings")
    for i, f in enumerate(findings):
        if set(f) != FINDING_FIELDS:
            err(f"{cid}[{i}]: finding fields {sorted(set(f) ^ FINDING_FIELDS)} differ from schema")
            continue
        if not (1 <= f["lineStart"] <= f["lineEnd"] <= n_lines):
            err(f"{cid}[{i}]: lines {f['lineStart']}-{f['lineEnd']} outside 1..{n_lines}")
        if f["category"] not in CATEGORIES:
            err(f"{cid}[{i}]: bad category {f['category']}")
        if f["severity"] not in SEVERITIES:
            err(f"{cid}[{i}]: bad severity {f['severity']}")
    return c


def main():
    meta = (DATASET / "dataset.yaml")
    if not meta.is_file():
        err("dataset.yaml missing")
    dirs = sorted(p for p in (DATASET / "cases").iterdir() if p.is_dir())
    cases = [c for c in (check_case(d) for d in dirs) if c]
    ids = [c["id"] for c in cases]
    if len(ids) != len(set(ids)):
        err("duplicate case ids")

    buggy = [c for c in cases if not c["clean"]]
    clean = [c for c in cases if c["clean"]]
    if len(cases) < 30:
        err(f"only {len(cases)} cases (need >= 30)")
    if len(clean) < 8:
        err(f"only {len(clean)} clean cases (need >= 8)")
    covered = {c["category"] for c in buggy}
    missing_cat = (CATEGORIES - {"OTHER"}) - covered
    if missing_cat:
        err(f"categories without a buggy case: {sorted(missing_cat)}")

    print(f"cases: {len(cases)} (buggy {len(buggy)}, clean {len(clean)}), "
          f"expected findings: {sum(len(c['expectedFindings']) for c in buggy)}")
    for title, key in (("language", "language"), ("severity", "severity")):
        print(f"{title}: {dict(sorted(collections.Counter(c[key] for c in buggy).items()))}  (buggy only)")
    print("category (buggy):", dict(sorted(collections.Counter(c["category"] for c in buggy).items())))
    print("language (clean):", dict(sorted(collections.Counter(c["language"] for c in clean).items())))

    if errors:
        print(f"\n{len(errors)} ERROR(S):")
        for e in errors:
            print(" -", e)
        sys.exit(1)
    print("OK")


if __name__ == "__main__":
    main()
