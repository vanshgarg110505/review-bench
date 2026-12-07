import json
from pathlib import Path


def read_settings(path: Path) -> dict:
    handle = path.open("r", encoding="utf-8")
    data = json.load(handle)
    if "version" not in data:
        raise ValueError("settings file has no version")
    handle.close()
    return data
