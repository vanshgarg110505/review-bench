import logging
import os
import pickle
import sqlite3
import threading

import yaml

log = logging.getLogger(__name__)
CACHE = {}
BOUNDED = {}
LOCK = threading.Lock()


# ---- sql
def sql_fstring(conn, name):
    # ruleid: rb.python.sql-string-building
    conn.execute(f"SELECT * FROM users WHERE name = '{name}'")


def sql_format(conn, name):
    # ruleid: rb.python.sql-string-building
    conn.execute("SELECT * FROM users WHERE name = '{}'".format(name))


def sql_param(conn, name):
    # ok: rb.python.sql-string-building
    conn.execute("SELECT * FROM users WHERE name = ?", (name,))


# ---- deserialization
def load_pickle(data):
    # ruleid: rb.python.insecure-deserialization
    return pickle.loads(data)


def load_yaml_unsafe(text):
    # ruleid: rb.python.insecure-deserialization
    return yaml.load(text)


def load_yaml_safe(text):
    # ok: rb.python.insecure-deserialization
    return yaml.safe_load(text)


# ---- resource leak
def leak(path):
    # ruleid: rb.python.file-opened-without-context-manager
    f = open(path)
    return f.read()


def closed(path):
    # ok: rb.python.file-opened-without-context-manager
    f = open(path)
    data = f.read()
    f.close()
    return data


def with_block(path):
    # ok: rb.python.file-opened-without-context-manager
    with open(path) as f:
        return f.read()


# ---- exception handling
def swallow():
    # ruleid: rb.python.bare-except-swallowed
    try:
        risky()
    except Exception:
        pass


def handled():
    # ok: rb.python.bare-except-swallowed
    try:
        risky()
    except Exception as e:
        log.error("failed: %s", e)
        raise


def risky():
    pass


# ---- sensitive logging
def log_secret(password, email):
    # ruleid: rb.python.logging-sensitive-value
    log.info("login %s", password)
    # ok: rb.python.logging-sensitive-value
    log.info("login %s", mask(password))
    # ok: rb.python.logging-sensitive-value
    log.info("email %s", email)


def mask(s):
    return "***"


# ---- path traversal
def read_user_file(base, name):
    # ruleid: rb.python.path-from-input-unchecked
    return open(os.path.join(base, name)).read()


def read_user_file_checked(base, name):
    full = os.path.realpath(os.path.join(base, name))
    if not full.startswith(base):
        raise ValueError("bad path")
    # ok: rb.python.path-from-input-unchecked
    return open(os.path.join(base, name)).read()


# ---- memory leak
def remember(key, value):
    # ruleid: rb.python.module-level-collection-grows
    CACHE[key] = value


def remember_bounded(key, value):
    # ok: rb.python.module-level-collection-grows
    BOUNDED[key] = value
    if len(BOUNDED) > 100:
        BOUNDED.pop(next(iter(BOUNDED)))


# ---- performance
def n_plus_one(conn, ids):
    for i in ids:
        # ruleid: rb.python.query-inside-loop
        conn.execute("SELECT * FROM t WHERE id = ?", (i,))
    # ok: rb.python.query-inside-loop
    conn.execute("SELECT * FROM t")


# ---- race condition
def check_then_set(d, k):
    # ruleid: rb.python.shared-state-check-then-act
    if k not in d:
        d[k] = 1


def check_then_set_locked(d, k):
    with LOCK:
        # ok: rb.python.shared-state-check-then-act
        if k not in d:
            d[k] = 1


# ---- null pointer
def lookup(d, k):
    # ruleid: rb.python.subscript-or-attr-on-optional-get
    return d.get(k).strip()


def lookup_safe(d, k):
    # ok: rb.python.subscript-or-attr-on-optional-get
    return (d.get(k) or "").strip()
