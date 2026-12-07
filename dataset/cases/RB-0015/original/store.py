import base64
import json


def dump_session(data: dict) -> str:
    raw = json.dumps(data, separators=(",", ":")).encode("utf-8")
    return base64.urlsafe_b64encode(raw).decode("ascii")


def load_session(token: str) -> dict:
    raw = base64.urlsafe_b64decode(token.encode("ascii"))
    return json.loads(raw)
