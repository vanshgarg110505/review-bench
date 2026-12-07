package tests

import (
	"database/sql"
	"fmt"
	"log"
	"net/http"
	"os"
	"sync"
)

// ---- sql
func sqlSprintf(db *sql.DB, name string) {
	// ruleid: rb.go.sql-string-building
	db.Query(fmt.Sprintf("SELECT * FROM users WHERE name = '%s'", name))
}

func sqlParam(db *sql.DB, name string) {
	// ok: rb.go.sql-string-building
	db.Query("SELECT * FROM users WHERE name = $1", name)
}

// ---- resource leak
func leak(path string) error {
	// ruleid: rb.go.resource-not-closed
	f, err := os.Open(path)
	if err != nil {
		return err
	}
	_ = f.Name()
	return nil
}

func closed(path string) error {
	// ok: rb.go.resource-not-closed
	f, err := os.Open(path)
	if err != nil {
		return err
	}
	defer f.Close()
	return nil
}

func httpLeak(url string) error {
	// ruleid: rb.go.resource-not-closed
	resp, err := http.Get(url)
	if err != nil {
		return err
	}
	_ = resp.StatusCode
	return nil
}

// ---- ignored errors
func ignored(f *os.File, data []byte) {
	// ruleid: rb.go.error-ignored
	_, _ = f.Write(data)
	// ruleid: rb.go.error-ignored
	_ = f.Close()
}

func checked(f *os.File, data []byte) error {
	// ok: rb.go.error-ignored
	if _, err := f.Write(data); err != nil {
		return err
	}
	return f.Close()
}

// ---- race conditions
func mapWrite(m map[string]int) {
	var wg sync.WaitGroup
	for i := 0; i < 3; i++ {
		wg.Add(1)
		go func(i int) {
			defer wg.Done()
			// ruleid: rb.go.map-written-from-goroutine-without-lock
			m[fmt.Sprint(i)] = i
		}(i)
	}
	wg.Wait()
}

func mapWriteLocked(m map[string]int, mu *sync.Mutex) {
	var wg sync.WaitGroup
	for i := 0; i < 3; i++ {
		wg.Add(1)
		go func(i int) {
			defer wg.Done()
			mu.Lock()
			defer mu.Unlock()
			// ok: rb.go.map-written-from-goroutine-without-lock
			m[fmt.Sprint(i)] = i
		}(i)
	}
	wg.Wait()
}

func counter() int {
	total := 0
	var wg sync.WaitGroup
	for i := 0; i < 3; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			// ruleid: rb.go.shared-counter-in-goroutine
			total++
		}()
	}
	wg.Wait()
	return total
}

func counterLocked(mu *sync.Mutex) int {
	total := 0
	var wg sync.WaitGroup
	for i := 0; i < 3; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			mu.Lock()
			defer mu.Unlock()
			// ok: rb.go.shared-counter-in-goroutine
			total++
		}()
	}
	wg.Wait()
	return total
}

// ---- sensitive logging
func logSecret(password, email string) {
	// ruleid: rb.go.logging-sensitive-value
	log.Printf("login %s", password)
	// ok: rb.go.logging-sensitive-value
	log.Printf("login %s", mask(password))
	// ok: rb.go.logging-sensitive-value
	log.Printf("email %s", email)
}

func mask(s string) string { return "***" }

// ---- performance
func nPlusOne(db *sql.DB, ids []int) {
	for _, id := range ids {
		// ruleid: rb.go.query-inside-loop
		db.Query("SELECT * FROM t WHERE id = $1", id)
	}
	// ok: rb.go.query-inside-loop
	db.Query("SELECT * FROM t")
}
