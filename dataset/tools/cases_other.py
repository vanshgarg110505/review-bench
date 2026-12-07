from casekit import case, clean_case, finding, tabs

BUGGY = []
CLEAN = []

# ================================================================== PYTHON
BUGGY.append(case(
    "python", "SQL_INJECTION", "CRITICAL",
    "app/repositories/user_repo.py",
    "Add search by username fragment",
    original=r'''
import sqlite3


class UserRepository:
    def __init__(self, conn: sqlite3.Connection):
        self.conn = conn

    def get_by_id(self, user_id: int):
        cur = self.conn.execute("SELECT id, username, email FROM users WHERE id = ?", (user_id,))
        return cur.fetchone()

    def list_active(self, limit: int = 50):
        cur = self.conn.execute(
            "SELECT id, username FROM users WHERE active = 1 LIMIT ?", (limit,)
        )
        return cur.fetchall()
''',
    modified=r'''
import sqlite3


class UserRepository:
    def __init__(self, conn: sqlite3.Connection):
        self.conn = conn

    def get_by_id(self, user_id: int):
        cur = self.conn.execute("SELECT id, username, email FROM users WHERE id = ?", (user_id,))
        return cur.fetchone()

    def list_active(self, limit: int = 50):
        cur = self.conn.execute(
            "SELECT id, username FROM users WHERE active = 1 LIMIT ?", (limit,)
        )
        return cur.fetchall()

    def search(self, fragment: str):
        query = f"SELECT id, username FROM users WHERE username LIKE '%{fragment}%'"
        return self.conn.execute(query).fetchall()
''',
    findings=[finding(
        "query = f\"SELECT id, username FROM users WHERE username LIKE '%{fragment}%'\"",
        "User-supplied fragment is interpolated into the SQL string via an f-string, allowing SQL injection",
        "Query built by string formatting rather than bound parameters",
        "Use a parameterized query: execute('... LIKE ?', (f'%{fragment}%',))")],
    explanation="The other methods bind parameters, but search() formats the input directly into SQL.",
    remediation="Bind the LIKE pattern as a parameter.",
))

BUGGY.append(case(
    "python", "INSECURE_DESERIALIZATION", "CRITICAL",
    "app/sessions/store.py",
    "Switch session payload encoding to pickle",
    original=r'''
import base64
import json


def dump_session(data: dict) -> str:
    raw = json.dumps(data, separators=(",", ":")).encode("utf-8")
    return base64.urlsafe_b64encode(raw).decode("ascii")


def load_session(token: str) -> dict:
    raw = base64.urlsafe_b64decode(token.encode("ascii"))
    return json.loads(raw)
''',
    modified=r'''
import base64
import pickle


def dump_session(data: dict) -> str:
    raw = pickle.dumps(data)
    return base64.urlsafe_b64encode(raw).decode("ascii")


def load_session(token: str) -> dict:
    raw = base64.urlsafe_b64decode(token.encode("ascii"))
    return pickle.loads(raw)
''',
    findings=[finding(
        "return pickle.loads(raw)",
        "pickle.loads on a client-supplied session token allows arbitrary code execution",
        "Session data coming from the client is deserialized with an unsafe, code-executing format",
        "Keep JSON, or sign/encrypt the token and verify before decoding")],
    explanation="The token is user-controlled and unsigned. A crafted pickle executes code at load time.",
    remediation="Revert to JSON and add an HMAC signature.",
))

BUGGY.append(case(
    "python", "RESOURCE_LEAK", "LOW",
    "app/util/config_reader.py",
    "Read settings file without context manager",
    original=r'''
import json
from pathlib import Path


def read_settings(path: Path) -> dict:
    with path.open("r", encoding="utf-8") as handle:
        data = json.load(handle)
    if "version" not in data:
        raise ValueError("settings file has no version")
    return data
''',
    modified=r'''
import json
from pathlib import Path


def read_settings(path: Path) -> dict:
    handle = path.open("r", encoding="utf-8")
    data = json.load(handle)
    if "version" not in data:
        raise ValueError("settings file has no version")
    handle.close()
    return data
''',
    findings=[finding(
        'handle = path.open("r", encoding="utf-8")',
        "The file is closed only on the success path; json.load or the ValueError leaves the handle open",
        "with-statement removed in favor of an explicit close() that is skipped on exceptions",
        "Use a with-statement or try/finally")],
    explanation="Exceptions raised before handle.close() leak the descriptor until garbage collection.",
    remediation="Restore the with block.",
))

BUGGY.append(case(
    "python", "EDGE_CASE", "MEDIUM",
    "app/pagination.py",
    "Compute page count helper",
    original=r'''
import math


def page_count(total_items: int, page_size: int) -> int:
    if page_size <= 0:
        raise ValueError("page_size must be positive")
    return max(1, math.ceil(total_items / page_size))


def page_slice(items: list, page: int, page_size: int) -> list:
    start = (page - 1) * page_size
    return items[start:start + page_size]
''',
    modified=r'''
def page_count(total_items: int, page_size: int) -> int:
    return total_items // page_size + 1


def page_slice(items: list, page: int, page_size: int) -> list:
    start = (page - 1) * page_size
    return items[start:start + page_size]
''',
    findings=[finding(
        "return total_items // page_size + 1",
        "Floor division plus one over-counts by one page when total_items is an exact multiple of page_size, and a zero page_size raises ZeroDivisionError",
        "Ceiling division and the page_size validation were replaced by an off-by-one formula",
        "Use math.ceil(total_items / page_size) and validate page_size > 0")],
    explanation="With 100 items and page_size 10 this reports 11 pages, producing an empty trailing page.",
    remediation="Restore ceiling division and the page_size guard.",
))

BUGGY.append(case(
    "python", "SENSITIVE_LOGGING", "MEDIUM",
    "app/clients/payment_client.py",
    "Add debug logging for outbound payment calls",
    original=r'''
import logging

import requests

log = logging.getLogger(__name__)


def charge(api_key: str, card_token: str, amount_cents: int) -> dict:
    resp = requests.post(
        "https://payments.example.com/v1/charges",
        headers={"Authorization": f"Bearer {api_key}"},
        json={"token": card_token, "amount": amount_cents},
        timeout=10,
    )
    resp.raise_for_status()
    log.info("charge completed status=%s", resp.status_code)
    return resp.json()
''',
    modified=r'''
import logging

import requests

log = logging.getLogger(__name__)


def charge(api_key: str, card_token: str, amount_cents: int) -> dict:
    headers = {"Authorization": f"Bearer {api_key}"}
    log.debug("POST charges headers=%s token=%s", headers, card_token)
    resp = requests.post(
        "https://payments.example.com/v1/charges",
        headers=headers,
        json={"token": card_token, "amount": amount_cents},
        timeout=10,
    )
    resp.raise_for_status()
    log.info("charge completed status=%s", resp.status_code)
    return resp.json()
''',
    findings=[finding(
        'log.debug("POST charges headers=%s token=%s", headers, card_token)',
        "The API key (Authorization header) and card token are written to the log",
        "Credentials and payment tokens included in a debug log statement",
        "Remove the statement or log only non-sensitive metadata such as amount and status")],
    explanation="Debug logging is commonly enabled in production troubleshooting, which would persist secrets in log storage.",
    remediation="Do not log headers or tokens; redact if necessary.",
))

CLEAN.append(clean_case(
    "python", "INSECURE_DESERIALIZATION",
    "app/importers/yaml_loader.py",
    "Load import manifests from YAML",
    original=r'''
import json
from pathlib import Path


def load_manifest(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))
''',
    modified=r'''
from pathlib import Path

import yaml


def load_manifest(path: Path) -> dict:
    data = yaml.safe_load(path.read_text(encoding="utf-8"))
    if not isinstance(data, dict):
        raise ValueError("manifest must be a mapping")
    return data
''',
    explanation="yaml.safe_load only constructs plain data types, and the result shape is validated.",
))

# ============================================================= JAVASCRIPT
BUGGY.append(case(
    "javascript", "BROKEN_AUTHORIZATION", "HIGH",
    "src/routes/invoices.js",
    "Add invoice download endpoint",
    original=r'''
const express = require('express');
const { requireAuth } = require('../middleware/auth');
const invoices = require('../services/invoices');

const router = express.Router();

router.get('/:id', requireAuth, async (req, res) => {
  const invoice = await invoices.findById(req.params.id);
  if (!invoice) {
    return res.status(404).json({ error: 'not found' });
  }
  if (invoice.customerId !== req.user.id) {
    return res.status(403).json({ error: 'forbidden' });
  }
  return res.json(invoice);
});

module.exports = router;
''',
    modified=r'''
const express = require('express');
const { requireAuth } = require('../middleware/auth');
const invoices = require('../services/invoices');

const router = express.Router();

router.get('/:id', requireAuth, async (req, res) => {
  const invoice = await invoices.findById(req.params.id);
  if (!invoice) {
    return res.status(404).json({ error: 'not found' });
  }
  if (invoice.customerId !== req.user.id) {
    return res.status(403).json({ error: 'forbidden' });
  }
  return res.json(invoice);
});

router.get('/:id/pdf', requireAuth, async (req, res) => {
  const pdf = await invoices.renderPdf(req.params.id);
  res.type('application/pdf');
  return res.send(pdf);
});

module.exports = router;
''',
    findings=[finding(
        "const pdf = await invoices.renderPdf(req.params.id);",
        "The PDF endpoint only checks that the caller is logged in; any user can download any invoice by id (IDOR)",
        "The ownership check from the JSON endpoint was not repeated for the new route",
        "Load the invoice and verify invoice.customerId === req.user.id before rendering")],
    explanation="Authentication is enforced but authorization is not, so invoices of other customers are exposed.",
    remediation="Apply the same ownership check or move it into shared middleware.",
))

BUGGY.append(case(
    "javascript", "INSECURE_INPUT_VALIDATION", "MEDIUM",
    "src/routes/auth.js",
    "Redirect users back after login",
    original=r'''
const express = require('express');
const passport = require('passport');

const router = express.Router();

router.post('/login', passport.authenticate('local'), (req, res) => {
  res.redirect('/dashboard');
});

router.post('/logout', (req, res) => {
  req.logout(() => res.redirect('/'));
});

module.exports = router;
''',
    modified=r'''
const express = require('express');
const passport = require('passport');

const router = express.Router();

router.post('/login', passport.authenticate('local'), (req, res) => {
  const next = req.query.next || '/dashboard';
  res.redirect(next);
});

router.post('/logout', (req, res) => {
  req.logout(() => res.redirect('/'));
});

module.exports = router;
''',
    findings=[finding(
        "res.redirect(next);",
        "The redirect target comes straight from the query string without validation, enabling open redirect / phishing",
        "User-controlled URL is passed to res.redirect",
        "Only allow relative paths starting with a single '/', or check against an allow-list of hosts")],
    explanation="An attacker can craft a login link with ?next=https://evil.example to redirect victims after authentication.",
    remediation="Validate next as a same-origin relative path.",
))

BUGGY.append(case(
    "javascript", "RACE_CONDITION", "MEDIUM",
    "src/services/wallet.js",
    "Move wallet debit to read-modify-write helper",
    original=r'''
const db = require('../db');

async function debit(userId, amount) {
  const result = await db.query(
    'UPDATE wallets SET balance = balance - $2 WHERE user_id = $1 AND balance >= $2 RETURNING balance',
    [userId, amount]
  );
  if (result.rowCount === 0) {
    throw new Error('insufficient funds');
  }
  return result.rows[0].balance;
}

module.exports = { debit };
''',
    modified=r'''
const db = require('../db');

async function debit(userId, amount) {
  const { rows } = await db.query('SELECT balance FROM wallets WHERE user_id = $1', [userId]);
  const balance = rows[0].balance;
  if (balance < amount) {
    throw new Error('insufficient funds');
  }
  await db.query('UPDATE wallets SET balance = $2 WHERE user_id = $1', [userId, balance - amount]);
  return balance - amount;
}

module.exports = { debit };
''',
    findings=[finding(
        "const { rows } = await db.query('SELECT balance FROM wallets WHERE user_id = $1', [userId]);",
        "Read-then-write without a transaction or row lock lets concurrent debits both pass the balance check and overdraw the wallet (lost update)",
        "The atomic conditional UPDATE was replaced by separate SELECT and UPDATE statements",
        "Use a single conditional UPDATE, or SELECT ... FOR UPDATE inside a transaction")],
    explanation="Two simultaneous requests can read the same balance and each write balance - amount, losing one debit.",
    remediation="Restore the atomic UPDATE with a balance guard.",
))

CLEAN.append(clean_case(
    "javascript", "INSECURE_INPUT_VALIDATION",
    "src/routes/redirect.js",
    "Support safe post-login redirect",
    original=r'''
function postLoginTarget() {
  return '/dashboard';
}

module.exports = { postLoginTarget };
''',
    modified=r'''
function postLoginTarget(next) {
  if (typeof next !== 'string') {
    return '/dashboard';
  }
  const isRelative = next.startsWith('/') && !next.startsWith('//') && !next.includes('\\');
  return isRelative ? next : '/dashboard';
}

module.exports = { postLoginTarget };
''',
    explanation="Only same-origin relative paths are accepted; protocol-relative and absolute URLs fall back to the default.",
))

# ============================================================== TYPESCRIPT
BUGGY.append(case(
    "typescript", "MEMORY_LEAK", "MEDIUM",
    "src/hooks/useWindowWidth.ts",
    "Track window width in a hook",
    original=r'''
import { useEffect, useState } from 'react';

export function useWindowWidth(): number {
  const [width, setWidth] = useState<number>(window.innerWidth);

  useEffect(() => {
    const onResize = () => setWidth(window.innerWidth);
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, []);

  return width;
}
''',
    modified=r'''
import { useEffect, useState } from 'react';

export function useWindowWidth(): number {
  const [width, setWidth] = useState<number>(window.innerWidth);

  useEffect(() => {
    window.addEventListener('resize', () => setWidth(window.innerWidth));
  }, []);

  return width;
}
''',
    findings=[finding(
        "window.addEventListener('resize', () => setWidth(window.innerWidth));",
        "The resize listener is never removed on unmount, leaking the component and calling setState on an unmounted component",
        "The cleanup function returned from useEffect was dropped, and an anonymous handler cannot be removed anyway",
        "Keep a named handler and return a cleanup that calls removeEventListener")],
    explanation="Each mount adds another listener that keeps the closure (and React state) alive for the page lifetime.",
    remediation="Restore the cleanup callback.",
))

BUGGY.append(case(
    "typescript", "NULL_POINTER", "MEDIUM",
    "src/services/userFormatter.ts",
    "Format user address on one line",
    original=r'''
export interface Address {
  street: string;
  city: string;
  postalCode?: string;
}

export interface User {
  name: string;
  address?: Address;
}

export function formatCity(user: User): string {
  return user.address?.city ?? 'Unknown';
}
''',
    modified=r'''
export interface Address {
  street: string;
  city: string;
  postalCode?: string;
}

export interface User {
  name: string;
  address?: Address;
}

export function formatCity(user: User): string {
  return user.address!.city.toUpperCase();
}
''',
    findings=[finding(
        "return user.address!.city.toUpperCase();",
        "The non-null assertion on the optional address throws a TypeError at runtime for users without an address",
        "Optional chaining with a default was replaced by a non-null assertion on a field typed as optional",
        "Use user.address?.city.toUpperCase() ?? 'UNKNOWN'")],
    explanation="`address` is declared optional, so `!` silences the compiler but does not prevent the crash.",
    remediation="Handle the missing address explicitly.",
))

BUGGY.append(case(
    "typescript", "PERFORMANCE", "LOW",
    "src/utils/dedupe.ts",
    "Rewrite dedupe helper to avoid Set",
    original=r'''
export function uniqueIds(ids: string[]): string[] {
  return Array.from(new Set(ids));
}

export function intersect(a: string[], b: string[]): string[] {
  const lookup = new Set(b);
  return a.filter((id) => lookup.has(id));
}
''',
    modified=r'''
export function uniqueIds(ids: string[]): string[] {
  return ids.filter((id, index) => ids.indexOf(id) === index);
}

export function intersect(a: string[], b: string[]): string[] {
  return a.filter((id) => b.includes(id));
}
''',
    findings=[
        finding("return ids.filter((id, index) => ids.indexOf(id) === index);",
                "indexOf inside filter makes deduplication O(n^2) for large lists",
                "A linear Set-based approach was replaced by repeated linear scans",
                "Use new Set(ids)"),
        finding("return a.filter((id) => b.includes(id));",
                "includes() on an array inside filter makes intersect O(n*m)",
                "The Set lookup table was removed",
                "Build a Set from b and use has()"),
    ],
    explanation="Both helpers regress from linear to quadratic time, noticeable on lists with tens of thousands of ids.",
    remediation="Use Set for membership and deduplication.",
))

CLEAN.append(clean_case(
    "typescript", "NULL_POINTER",
    "src/services/settings.ts",
    "Add typed accessor for optional timeout",
    original=r'''
export interface Settings {
  apiUrl: string;
  timeoutMs?: number;
}

export function getApiUrl(settings: Settings): string {
  return settings.apiUrl;
}
''',
    modified=r'''
export interface Settings {
  apiUrl: string;
  timeoutMs?: number;
}

export function getApiUrl(settings: Settings): string {
  return settings.apiUrl;
}

export function getTimeoutMs(settings: Settings): number {
  const value = settings.timeoutMs;
  if (value === undefined || !Number.isFinite(value) || value <= 0) {
    return 30_000;
  }
  return value;
}
''',
    explanation="The optional value is checked for undefined, non-finite and non-positive input before use.",
))

# ====================================================================== GO
BUGGY.append(case(
    "go", "RACE_CONDITION", "HIGH",
    "internal/cache/store.go",
    "Remove mutex from in-memory store",
    original=tabs(r'''
package cache

import "sync"

type Store struct {
    mu    sync.RWMutex
    items map[string]string
}

func New() *Store {
    return &Store{items: make(map[string]string)}
}

func (s *Store) Get(key string) (string, bool) {
    s.mu.RLock()
    defer s.mu.RUnlock()
    v, ok := s.items[key]
    return v, ok
}

func (s *Store) Set(key, value string) {
    s.mu.Lock()
    defer s.mu.Unlock()
    s.items[key] = value
}
'''),
    modified=tabs(r'''
package cache

import "sync"

type Store struct {
    mu    sync.RWMutex
    items map[string]string
}

func New() *Store {
    return &Store{items: make(map[string]string)}
}

func (s *Store) Get(key string) (string, bool) {
    s.mu.RLock()
    defer s.mu.RUnlock()
    v, ok := s.items[key]
    return v, ok
}

func (s *Store) Set(key, value string) {
    s.items[key] = value
}
'''),
    findings=[finding(
        "s.items[key] = value",
        "Writes to the map are no longer protected by the mutex, causing a data race with concurrent readers (and possible fatal 'concurrent map writes')",
        "Lock/Unlock were removed from Set while Get still relies on the RWMutex",
        "Restore s.mu.Lock() and defer s.mu.Unlock() in Set")],
    explanation="Go maps are not safe for concurrent write; the read lock in Get provides no protection when Set bypasses the lock.",
    remediation="Hold the write lock in Set.",
))

BUGGY.append(case(
    "go", "RESOURCE_LEAK", "MEDIUM",
    "internal/client/fetch.go",
    "Return early on non-OK status",
    original=tabs(r'''
package client

import (
    "fmt"
    "io"
    "net/http"
)

func Fetch(url string) ([]byte, error) {
    resp, err := http.Get(url)
    if err != nil {
        return nil, err
    }
    defer resp.Body.Close()
    if resp.StatusCode != http.StatusOK {
        return nil, fmt.Errorf("unexpected status %d", resp.StatusCode)
    }
    return io.ReadAll(resp.Body)
}
'''),
    modified=tabs(r'''
package client

import (
    "fmt"
    "io"
    "net/http"
)

func Fetch(url string) ([]byte, error) {
    resp, err := http.Get(url)
    if err != nil {
        return nil, err
    }
    if resp.StatusCode != http.StatusOK {
        return nil, fmt.Errorf("unexpected status %d", resp.StatusCode)
    }
    defer resp.Body.Close()
    return io.ReadAll(resp.Body)
}
'''),
    findings=[finding(
        "defer resp.Body.Close()",
        "The response body is not closed when the status is not 200 because the deferred Close is registered after the early return, leaking the connection",
        "defer moved below the status check",
        "Register defer resp.Body.Close() immediately after the error check")],
    explanation="Every non-200 response leaves the body open, exhausting the HTTP connection pool over time.",
    remediation="Move the defer back above the status check.",
))

BUGGY.append(case(
    "go", "EXCEPTION_HANDLING", "MEDIUM",
    "internal/orders/archive.go",
    "Ignore errors while archiving old orders",
    original=tabs(r'''
package orders

import (
    "database/sql"
    "fmt"
)

func ArchiveOld(db *sql.DB, cutoff string) (int64, error) {
    res, err := db.Exec("UPDATE orders SET archived = true WHERE created_at < $1", cutoff)
    if err != nil {
        return 0, fmt.Errorf("archive orders: %w", err)
    }
    n, err := res.RowsAffected()
    if err != nil {
        return 0, fmt.Errorf("rows affected: %w", err)
    }
    return n, nil
}
'''),
    modified=tabs(r'''
package orders

import (
    "database/sql"
)

func ArchiveOld(db *sql.DB, cutoff string) (int64, error) {
    res, _ := db.Exec("UPDATE orders SET archived = true WHERE created_at < $1", cutoff)
    n, _ := res.RowsAffected()
    return n, nil
}
'''),
    findings=[finding(
        'res, _ := db.Exec("UPDATE orders SET archived = true WHERE created_at < $1", cutoff)',
        "The error from Exec is discarded; on failure res is nil and the next call panics, and callers never learn the archive failed",
        "Error handling replaced with blank identifiers",
        "Check and wrap err from Exec and RowsAffected as before")],
    explanation="A database failure leads to a nil pointer panic instead of a returned error.",
    remediation="Restore error checks.",
))

CLEAN.append(clean_case(
    "go", "RESOURCE_LEAK",
    "internal/client/fetch_json.go",
    "Add JSON fetch helper",
    original=tabs(r'''
package client

import (
    "io"
    "net/http"
)

func FetchBytes(url string) ([]byte, error) {
    resp, err := http.Get(url)
    if err != nil {
        return nil, err
    }
    defer resp.Body.Close()
    return io.ReadAll(resp.Body)
}
'''),
    modified=tabs(r'''
package client

import (
    "encoding/json"
    "fmt"
    "io"
    "net/http"
)

func FetchBytes(url string) ([]byte, error) {
    resp, err := http.Get(url)
    if err != nil {
        return nil, err
    }
    defer resp.Body.Close()
    return io.ReadAll(resp.Body)
}

func FetchJSON(url string, out any) error {
    resp, err := http.Get(url)
    if err != nil {
        return err
    }
    defer resp.Body.Close()
    if resp.StatusCode != http.StatusOK {
        return fmt.Errorf("unexpected status %d", resp.StatusCode)
    }
    return json.NewDecoder(resp.Body).Decode(out)
}
'''),
    explanation="The body is closed via defer immediately after the error check, so every return path releases it.",
))
