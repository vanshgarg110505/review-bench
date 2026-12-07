package orders

import (
	"database/sql"
)

func ArchiveOld(db *sql.DB, cutoff string) (int64, error) {
	res, _ := db.Exec("UPDATE orders SET archived = true WHERE created_at < $1", cutoff)
	n, _ := res.RowsAffected()
	return n, nil
}
