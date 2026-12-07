import json
from pathlib import Path


def read_settings(path: Path) -> dict:
    with path.open("r", encoding="utf-8") as handle:
        data = json.load(handle)
    if "version" not in data:
        raise ValueError("settings file has no version")
    return data
