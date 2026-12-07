import base64
import pickle


def dump_session(data: dict) -> str:
    raw = pickle.dumps(data)
    return base64.urlsafe_b64encode(raw).decode("ascii")


def load_session(token: str) -> dict:
    raw = base64.urlsafe_b64decode(token.encode("ascii"))
    return pickle.loads(raw)
