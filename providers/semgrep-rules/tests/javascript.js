const fs = require('fs');
const path = require('path');

const cache = new Map();
const bounded = new Map();
const list = [];

// ---- sql
function sqlTemplate(db, name) {
  // ruleid: rb.js.sql-string-building
  return db.query(`SELECT * FROM users WHERE name = '${name}'`);
}

function sqlConcat(db, name) {
  // ruleid: rb.js.sql-string-building
  return db.query("SELECT * FROM users WHERE name = '" + name + "'");
}

function sqlParam(db, name) {
  // ok: rb.js.sql-string-building
  return db.query('SELECT * FROM users WHERE name = $1', [name]);
}

// ---- deserialization / eval
function evalIt(input) {
  // ruleid: rb.js.insecure-deserialization
  return eval(input);
}

function parseIt(input) {
  // ok: rb.js.insecure-deserialization
  return JSON.parse(input);
}

// ---- path traversal
function download(req, res) {
  // ruleid: rb.js.path-from-input-unchecked
  fs.readFile(path.join('/data', req.params.name), (err, data) => res.send(data));
}

function downloadChecked(req, res) {
  const full = path.resolve('/data', req.params.name);
  if (!full.startsWith('/data')) {
    return res.sendStatus(400);
  }
  // ok: rb.js.path-from-input-unchecked
  return fs.readFile(path.join('/data', req.params.name), (err, data) => res.send(data));
}

// ---- exception handling
function swallow() {
  // ruleid: rb.js.empty-catch
  try {
    risky();
  } catch (e) {}
}

function handled() {
  // ok: rb.js.empty-catch
  try {
    risky();
  } catch (e) {
    console.error('failed', e.message);
    throw e;
  }
}

function risky() {}

// ---- sensitive logging
function logSecret(password, email) {
  // ruleid: rb.js.logging-sensitive-value
  console.log('login', password);
  // ok: rb.js.logging-sensitive-value
  console.log('login', mask(password));
  // ok: rb.js.logging-sensitive-value
  console.log('email', email);
}

function mask() {
  return '***';
}

// ---- memory leak
function remember(key, value) {
  // ruleid: rb.js.module-level-collection-grows
  cache.set(key, value);
}

function rememberBounded(key, value) {
  // ok: rb.js.module-level-collection-grows
  bounded.set(key, value);
}

function evict(key) {
  bounded.delete(key);
}

// ---- performance
async function sequentialFetch(db, ids) {
  for (const id of ids) {
    // ruleid: rb.js.await-inside-loop-for-independent-calls
    await db.findById(id);
  }
  // ok: rb.js.await-inside-loop-for-independent-calls
  await db.findById(1);
}

// ---- race condition
async function stale(store, delta) {
  // ruleid: rb.js.read-await-write-on-shared-state
  const current = store.balance;
  await audit(delta);
  store.balance = current + delta;
}

async function noAwaitBetween(store, delta) {
  // ok: rb.js.read-await-write-on-shared-state
  const current = store.balance;
  store.balance = current + delta;
  await audit(delta);
}

function audit() {
  return Promise.resolve();
}

// ---- null pointer
function firstName(users, id) {
  // ruleid: rb.js.property-access-on-find-result
  return users.find((u) => u.id === id).name;
}

function firstNameSafe(users, id) {
  // ok: rb.js.property-access-on-find-result
  return users.find((u) => u.id === id)?.name;
}
