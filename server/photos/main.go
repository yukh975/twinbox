// A one-way, short-lived mailbox. The encryption key exists only on the two devices.
package main

import (
	"crypto/rand"
	"embed"
	"encoding/base64"
	"encoding/json"
	"io"
	"log"
	"net/http"
	"net/netip"
	"strings"
	"sync"
	"time"
)

//go:embed web/*
var files embed.FS

type slot struct {
	read, write string
	until       time.Time
	body        []byte
}
type limit struct {
	until time.Time
	count int
}
type hub struct {
	sync.Mutex
	byRead, byWrite map[string]*slot
	limits          map[string]limit
}

func newHub() *hub {
	return &hub{byRead: make(map[string]*slot), byWrite: make(map[string]*slot), limits: make(map[string]limit)}
}
func key() string {
	var b [24]byte
	if _, err := rand.Read(b[:]); err != nil {
		panic(err)
	}
	return base64.RawURLEncoding.EncodeToString(b[:])
}
func (h *hub) drop(s *slot) {
	delete(h.byRead, s.read)
	delete(h.byWrite, s.write)
	clear(s.body)
}
func (h *hub) prune(now time.Time) {
	h.Lock()
	defer h.Unlock()
	for _, s := range h.byRead {
		if !now.Before(s.until) {
			h.drop(s)
		}
	}
	for ip, l := range h.limits {
		if !now.Before(l.until) {
			delete(h.limits, ip)
		}
	}
}
func (h *hub) create(ip string, now time.Time) *slot {
	h.Lock()
	defer h.Unlock()
	if len(h.byRead) >= 1024 || len(h.limits) >= 4096 {
		return nil
	}
	if a, err := netip.ParseAddr(ip); err == nil && a.Is6() {
		ip = netip.PrefixFrom(a, 64).Masked().String()
	}
	l := h.limits[ip]
	if !now.Before(l.until) {
		l = limit{now.Add(time.Minute), 0}
	}
	if l.count >= 12 {
		return nil
	}
	l.count++
	h.limits[ip] = l
	s := &slot{read: key(), write: key(), until: now.Add(5 * time.Minute)}
	h.byRead[s.read] = s
	h.byWrite[s.write] = s
	return s
}
func (h *hub) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	headers := w.Header()
	headers.Set("Cache-Control", "no-store")
	headers.Set("X-Robots-Tag", "noindex, nofollow")
	headers.Set("Referrer-Policy", "no-referrer")
	headers.Set("X-Content-Type-Options", "nosniff")
	headers.Set("Cross-Origin-Opener-Policy", "same-origin-allow-popups")
	headers.Set("Content-Security-Policy", "default-src 'none'; script-src 'self' https://accounts.google.com/gsi/client; style-src 'self' https://accounts.google.com/gsi/style 'sha256-88QphsXJQwxKP9xXR175ZSMzpaq6Swzj9u3QQ+G2Wig='; frame-src https://accounts.google.com/gsi/; connect-src 'self' https://accounts.google.com/gsi/ https://photospicker.googleapis.com; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
	path := strings.TrimPrefix(r.URL.Path, "/photos/")
	if r.URL.RawQuery != "" || path == r.URL.Path {
		w.WriteHeader(404)
		return
	}
	if path == "" || path == "pair.js" || path == "style.css" {
		if r.Method != "GET" && r.Method != "HEAD" {
			w.WriteHeader(405)
			return
		}
		if path == "" {
			path = "index.html"
		}
		headers.Set("Content-Type", map[string]string{"index.html": "text/html; charset=utf-8", "pair.js": "text/javascript; charset=utf-8", "style.css": "text/css; charset=utf-8"}[path])
		b, _ := files.ReadFile("web/" + path)
		w.Write(b)
		return
	}
	if origin := r.Header.Get("Origin"); origin != "" && origin != "https://twinbox.yukh.net" {
		w.WriteHeader(403)
		return
	}
	headers.Set("Content-Type", "application/json")
	if path == "pair" && r.Method == "POST" {
		s := h.create(r.Header.Get("X-Real-IP"), time.Now())
		if s == nil {
			w.WriteHeader(429)
			return
		}
		json.NewEncoder(w).Encode(map[string]string{"read": s.read, "write": s.write})
		return
	}
	token, ok := strings.CutPrefix(r.Header.Get("Authorization"), "Bearer ")
	if !ok || len(token) != 32 {
		w.WriteHeader(401)
		return
	}
	var body []byte
	if path == "send" && r.Method == "POST" {
		var err error
		body, err = io.ReadAll(http.MaxBytesReader(w, r.Body, 16384))
		if err != nil || len(body) < 29 {
			w.WriteHeader(400)
			return
		}
	}
	h.Lock()
	s := h.byRead[token]
	if path == "send" {
		s = h.byWrite[token]
	}
	if s == nil || !time.Now().Before(s.until) {
		h.Unlock()
		w.WriteHeader(410)
		return
	}
	switch {
	case path == "send" && r.Method == "GET" && s.body == nil:
		h.Unlock()
		w.WriteHeader(204)
	case path == "send" && body != nil && s.body == nil:
		s.body = body
		h.Unlock()
		w.WriteHeader(204)
	case path == "take" && r.Method == "DELETE":
		h.drop(s)
		h.Unlock()
		w.WriteHeader(204)
	case path == "take" && r.Method == "GET":
		b := s.body
		if b != nil {
			s.body = nil
			h.drop(s)
		}
		h.Unlock()
		if b == nil {
			w.WriteHeader(204)
			return
		}
		headers.Set("Content-Type", "application/octet-stream")
		w.Write(b)
		clear(b)
	default:
		h.Unlock()
		w.WriteHeader(409)
	}
}
func main() {
	h := newHub()
	go func() {
		for now := range time.Tick(10 * time.Second) {
			h.prune(now)
		}
	}()
	srv := &http.Server{Addr: "127.0.0.1:18765", Handler: h, ReadTimeout: 8 * time.Second, WriteTimeout: 10 * time.Second, IdleTimeout: 25 * time.Second, MaxHeaderBytes: 8192}
	log.Fatal(srv.ListenAndServe())
}
