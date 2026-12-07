#!/usr/bin/env python3
"""Generate dataset/cases/* from the compact definitions in cases_java.py and cases_other.py.

Line numbers of expected findings are computed from anchor snippets in the modified file (1-based,
inclusive), and each anchor must occur exactly once, so the ground truth cannot drift from the code.
Run from anywhere:  python dataset/tools/build_cases.py
"""
import difflib
import json
import shutil
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))

import cases_java  # noqa: E402
import cases_other  # noqa: E402

DATASET = Path(__file__).resolve().parent.parent
CASES_DIR = DATASET / "cases"
VERIFIED_BY = "ReviewBench authors (pending independent review)"
VERIFIED_AT = "2026-12-02"


def q(value):
    """JSON string literal, which is also a valid YAML double-quoted scalar."""
    return json.dumps(value, ensure_ascii=False)


def locate(modified, anchor, case_id):
    count = modified.count(anchor)
    if count != 1:
        raise SystemExit(f"{case_id}: anchor {anchor!r} occurs {count} times in modified file (need exactly 1)")
    idx = modified.index(anchor)
    start = modified.count("\n", 0, idx) + 1
    end = start + anchor.count("\n")
    return start, end


def unified_diff(path, original, modified):
    lines = difflib.unified_diff(
        original.splitlines(keepends=True), modified.splitlines(keepends=True),
        fromfile=f"a/{path}", tofile=f"b/{path}", n=3)
    return "".join(lines)


def write_case(case_id, c):
    path = c["filePath"]
    base = Path(path).name
    d = CASES_DIR / case_id
    (d / "original").mkdir(parents=True)
    (d / "modified").mkdir(parents=True)
    (d / "original" / base).write_text(c["original"], encoding="utf-8", newline="\n")
    (d / "modified" / base).write_text(c["modified"], encoding="utf-8", newline="\n")
    diff = unified_diff(path, c["original"], c["modified"])
    if not diff:
        raise SystemExit(f"{case_id}: original and modified are identical")
    (d / "change.diff").write_text(diff, encoding="utf-8", newline="\n")

    out = [
        f"id: {q(case_id)}",
        f"language: {q(c['language'])}",
        f"category: {q(c['category'])}",
        f"severity: {q(c['severity'])}",
        f"clean: {'true' if c['clean'] else 'false'}",
        f"description: {q(c['description'])}",
        f"filePath: {q(path)}",
        f"explanation: {q(c['explanation'])}",
        f"remediation: {q(c['remediation'])}",
    ]
    if c["findings"]:
        out.append("expectedFindings:")
        for f in c["findings"]:
            start, end = locate(c["modified"], f["anchor"], case_id)
            out += [
                f"  - lineStart: {start}",
                f"    lineEnd: {end}",
                f"    category: {q(f['category'] or c['category'])}",
                f"    severity: {q(f['severity'] or c['severity'])}",
                f"    message: {q(f['message'])}",
                f"    rootCause: {q(f['rootCause'])}",
                f"    remediation: {q(f['remediation'])}",
            ]
    else:
        out.append("expectedFindings: []")
    out += [f"verifiedBy: {q(VERIFIED_BY)}", f"verifiedAt: {q(VERIFIED_AT)}"]
    (d / "case.yaml").write_text("\n".join(out) + "\n", encoding="utf-8", newline="\n")


def main():
    buggy = cases_java.BUGGY + cases_other.BUGGY
    clean = cases_java.CLEAN + cases_other.CLEAN
    for c in buggy:
        if c["clean"] or not c["findings"]:
            raise SystemExit(f"buggy case without findings: {c['filePath']}")
    for c in clean:
        if not c["clean"] or c["findings"]:
            raise SystemExit(f"clean case with findings: {c['filePath']}")

    if CASES_DIR.exists():
        shutil.rmtree(CASES_DIR)
    CASES_DIR.mkdir(parents=True)

    for i, c in enumerate(buggy + clean, start=1):
        write_case(f"RB-{i:04d}", c)

    (DATASET / "dataset.yaml").write_text(
        'name: "reviewbench-core"\n'
        'version: "1.0.0"\n'
        'description: "Core ReviewBench dataset: realistic code changes with hand-written ground truth, '
        'including clean changes for false-positive measurement."\n',
        encoding="utf-8", newline="\n")
    print(f"generated {len(buggy)} buggy + {len(clean)} clean cases")


if __name__ == "__main__":
    main()
