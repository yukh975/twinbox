package main

import (
	"bytes"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func TestService(t *testing.T) {
	s := &store{dir: t.TempDir(), counters: make(map[string]quota), slots: make(chan struct{}, 8)}
	blob := append([]byte("TWINBOX1"), bytes.Repeat([]byte{8}, 100)...)
	call := func(op, key byte, body []byte, want int) {
		t.Helper()
		data := append(append([]byte{op}, bytes.Repeat([]byte{key}, 32)...), body...)
		r := httptest.NewRequest("POST", endpoint, bytes.NewReader(data))
		r.Header.Set("Content-Type", "application/octet-stream")
		w := httptest.NewRecorder()
		s.ServeHTTP(w, r)
		if w.Code != want || (want == 200 && !bytes.Equal(blob, w.Body.Bytes())) {
			t.Fatal(w.Code, want)
		}
	}
	call(1, 1, blob, 201)
	call(1, 1, blob, 409)
	call(2, 2, nil, 404)
	call(2, 1, nil, 200)
	call(3, 1, nil, 204)
	call(2, 1, nil, 404)
	call(1, 2, blob, 201)
	files, _ := filepath.Glob(s.dir + "/*.tbox")
	old := time.Now().Add(-lifetime - time.Minute)
	if err := os.Chtimes(files[0], old, old); err != nil {
		t.Fatal(err)
	}
	call(2, 2, nil, 404)
	call(1, 3, []byte("plaintext"), 400)
	call(1, 4, make([]byte, maxFile+1), 413)
	call(1, 4, blob, 201)
	call(1, 5, blob, 429)
}

func TestHourlyWindow(t *testing.T) {
	s := &store{counters: make(map[string]quota)}
	start := time.Date(2026, 12, 7, 10, 59, 59, 0, time.UTC)
	for i := 0; i < 5; i++ {
		if s.retryAfter("a", true, start.Add(time.Duration(i)*time.Minute)) != 0 {
			t.Fatal("early limit")
		}
	}
	for _, d := range []time.Duration{5 * time.Minute, time.Hour - time.Second} {
		if wait := s.retryAfter("a", true, start.Add(d)); wait != time.Hour-d {
			t.Fatal("wrong retry", wait)
		}
	}
	if s.retryAfter("a", false, start.Add(59*time.Minute)) != 0 || s.retryAfter("b", true, start.Add(59*time.Minute)) != 0 {
		t.Fatal("unrelated request blocked")
	}
	if s.retryAfter("a", true, start.Add(time.Hour)) != 0 || s.retryAfter("a", true, start.Add(time.Hour)) != time.Minute {
		t.Fatal("expected exactly one free slot")
	}
}

func TestSweepDeletesExpiredBackups(t *testing.T) {
	s := &store{dir: t.TempDir()}
	now := time.Now()
	files := map[string]time.Time{
		"expired.tbox": now.Add(-15 * 24 * time.Hour),
		"recent.tbox":  now.Add(-13 * 24 * time.Hour),
		"unrelated":    now.Add(-20 * 24 * time.Hour),
	}
	for name, timestamp := range files {
		path := filepath.Join(s.dir, name)
		if err := os.WriteFile(path, []byte{1}, 0600); err != nil {
			t.Fatal(err)
		}
		if err := os.Chtimes(path, timestamp, timestamp); err != nil {
			t.Fatal(err)
		}
	}

	count, size, err := s.sweep()
	if err != nil || count != 1 || size != 1 {
		t.Fatalf("sweep returned (%d, %d, %v), want one 1-byte backup", count, size, err)
	}
	if _, err := os.Stat(filepath.Join(s.dir, "expired.tbox")); !os.IsNotExist(err) {
		t.Fatalf("expired backup still present: %v", err)
	}
	for _, name := range []string{"recent.tbox", "unrelated"} {
		if _, err := os.Stat(filepath.Join(s.dir, name)); err != nil {
			t.Fatalf("sweep affected %s: %v", name, err)
		}
	}
}
