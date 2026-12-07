"""Compact helpers for declaring benchmark cases. See build_cases.py."""


def tabs(code):
    """Convert leading groups of 4 spaces to tabs (Go sources are written with 4-space indents here)."""
    out = []
    for line in code.split("\n"):
        stripped = line.lstrip(" ")
        n = (len(line) - len(stripped)) // 4
        out.append("\t" * n + stripped)
    return "\n".join(out)


def finding(anchor, message, root_cause, remediation, category=None, severity=None):
    """An expected finding located by `anchor`, a snippet that must occur exactly once in the modified file."""
    return {
        "anchor": anchor,
        "message": message,
        "rootCause": root_cause,
        "remediation": remediation,
        "category": category,
        "severity": severity,
    }


def case(language, category, severity, path, description, original, modified, findings,
         explanation, remediation, clean=False):
    return {
        "language": language,
        "category": category,
        "severity": severity,
        "clean": clean,
        "filePath": path,
        "description": description,
        "original": original.lstrip("\n"),
        "modified": modified.lstrip("\n"),
        "findings": findings,
        "explanation": explanation,
        "remediation": remediation,
    }


def clean_case(language, category, path, description, original, modified, explanation):
    """A change with no known defect. Category names the risk area the change superficially touches."""
    return case(language, category, "LOW", path, description, original, modified, [],
                explanation, "No remediation required.", clean=True)
