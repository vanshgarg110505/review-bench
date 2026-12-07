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
