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
