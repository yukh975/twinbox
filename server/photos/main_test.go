package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

func call(h *hub, method, path, token, body string) *httptest.ResponseRecorder {
	r := httptest.NewRequest(method, "/photos/"+path, strings.NewReader(body))
	if token != "" {
		r.Header.Set("Authorization", "Bearer "+token)
	}
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}
func pair(t *testing.T, h *hub) map[string]string {
	var p map[string]string
	if json.Unmarshal(call(h, "POST", "pair", "", "").Body.Bytes(), &p) != nil || len(p["write"]) != 32 || len(p["read"]) != 32 || p["read"] == p["write"] {
		t.Fatal("invalid pair")
	}
	return p
}
func TestExchange(t *testing.T) {
	h := newHub()
	p := pair(t, h)
	q := pair(t, h)
	payload := strings.Repeat("x", 45)
	check := func(m, path, key, b string, status int) {
		t.Helper()
		if w := call(h, m, path, key, b); w.Code != status {
			t.Fatalf("%s %s %v !=%v", m, path, w.Code, status)
		}
	}
	check("GET", "take", p["read"], "", 204)
	check("GET", "send", p["write"], "", 204)
	check("GET", "take", p["write"], "", 410)
	check("POST", "send", p["read"], payload, 410)
	check("POST", "send", p["write"], strings.Repeat("x", 17000), 400)
	check("POST", "send", p["write"], payload, 204)
	check("POST", "send", p["write"], payload, 409)
	check("GET", "take", q["read"], "", 204)
	var ok atomic.Int32
	var wg sync.WaitGroup
	for i := 0; i < 20; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			if call(h, "GET", "take", p["read"], "").Body.String() == payload {
				ok.Add(1)
			}
		}()
	}
	wg.Wait()
	if ok.Load() != 1 {
		t.Fatal("not one-shot")
	}
	check("DELETE", "take", q["read"], "", 204)
	check("GET", "send", q["write"], "", 410)
}
func TestSecurity(t *testing.T) {
	h := newHub()
	p := pair(t, h)
	h.prune(time.Now().Add(time.Hour))
	if call(h, "GET", "take", p["read"], "").Code != 410 {
		t.Fatal("expired")
	}
	r := httptest.NewRequest(http.MethodPost, "/photos/pair", nil)
	r.Header.Set("Origin", "https://unrelated.invalid")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	if w.Code != 403 {
		t.Fatal("origin")
	}
	for i := 0; i < 12; i++ {
		pair(t, h)
	}
	if call(h, "POST", "pair", "", "").Code != 429 {
		t.Fatal("rate")
	}
	for _, path := range []string{"", "style.css", "pair.js"} {
		w = call(h, "GET", path, "", "")
		if w.Code != 200 || w.Header().Get("Cache-Control") != "no-store" || w.Header().Get("X-Robots-Tag") == "" {
			t.Fatal(path)
		}
	}
}
