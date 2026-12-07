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
