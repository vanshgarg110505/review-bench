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
