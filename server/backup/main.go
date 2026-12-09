// Twinbox stores authenticated ciphertext only. The capability is sent in the
// POST body, never in the URL. A hash of it identifies the file on disk.
package main

import (
	"bytes"
	"crypto/sha256"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"sync"
	"time"
)

const (
	endpoint = "/twinbox/v1/backup"
	lifetime = 14 * 24 * time.Hour
	maxFile  = 4 << 20
	maxTotal = 512 << 20
	maxCount = 4096
)

type quota struct {
	minute   int64
	requests int
	uploads  []time.Time
}
type store struct {
	sync.Mutex
	dir      string
	counters map[string]quota
	slots    chan struct{}
}

// A blocked request never extends the upload window or prevents a restore.
func (s *store) retryAfter(ip string, upload bool, now time.Time) time.Duration {
	s.Lock()
	defer s.Unlock()
	minute := now.Unix() / 60
	cutoff := now.Add(-time.Hour)
	q, known := s.counters[ip]
	if !known && len(s.counters) >= 10000 {
		for k, v := range s.counters {
			if v.minute != minute && (len(v.uploads) == 0 || !v.uploads[len(v.uploads)-1].After(cutoff)) {
				delete(s.counters, k)
			}
		}
		if len(s.counters) >= 10000 {
			return time.Minute
		}
	}
	if q.minute != minute {
		q.minute = minute
		q.requests = 0
	}
	for len(q.uploads) > 0 && !q.uploads[0].After(cutoff) {
		q.uploads = q.uploads[1:]
	}
	if q.requests >= 30 {
		return time.Unix((minute+1)*60, 0).Sub(now)
	}
	q.requests++
	var wait time.Duration
	if upload {
		if len(q.uploads) >= 5 {
			wait = q.uploads[0].Add(time.Hour).Sub(now)
		} else {
			q.uploads = append(q.uploads, now)
		}
	}
	s.counters[ip] = q
	return wait
}

// Called with the store locked. Only files owned by this service are removed.
func (s *store) sweep() (int, int64, error) {
	files, err := os.ReadDir(s.dir)
	if err != nil {
		return 0, 0, err
	}
	var total int64
	count := 0
	for _, f := range files {
		if f.IsDir() || filepath.Ext(f.Name()) != ".tbox" {
			continue
		}
		info, err := f.Info()
		if err != nil {
			return 0, 0, err
		}
		if time.Since(info.ModTime()) >= lifetime {
			if err := os.Remove(filepath.Join(s.dir, f.Name())); err != nil {
				return 0, 0, err
			}
			continue
		}
		count++
		total += info.Size()
	}
	return count, total, nil
}

func (s *store) action(op byte, token, data []byte) (int, []byte) {
	name := filepath.Join(s.dir, fmt.Sprintf("%x.tbox", sha256.Sum256(token)))
	s.Lock()
	defer s.Unlock()
	info, err := os.Stat(name)
	if err != nil && !os.IsNotExist(err) {
		return 500, nil
	}
	exists := err == nil
	if exists && time.Since(info.ModTime()) >= lifetime {
		if os.Remove(name) != nil {
			return 500, nil
		}
		exists = false
	}
	switch op {
	case 1:
		if !bytes.HasPrefix(data, []byte("TWINBOX1")) || len(data) < 53 {
			return 400, nil
		}
		if exists {
			return 409, nil
		}
		count, total, err := s.sweep()
		if err != nil {
			return 500, nil
		}
		if count >= maxCount || total+int64(len(data)) > maxTotal {
			return 507, nil
		}
		tmp, err := os.CreateTemp(s.dir, ".upload-")
		if err != nil {
			return 500, nil
		}
		defer os.Remove(tmp.Name())
		_, err = tmp.Write(data)
		if err == nil {
			err = tmp.Sync()
		}
		if e := tmp.Close(); err != nil || e != nil {
			return 500, nil
		}
		if os.Link(tmp.Name(), name) != nil {
			return 500, nil
		}
		return 201, nil
	case 2, 3:
		if len(data) != 0 {
			return 400, nil
		}
		if !exists {
			return 404, nil
		}
		if op == 3 {
			if os.Remove(name) != nil {
				return 500, nil
			}
			return 204, nil
		}
		content, err := os.ReadFile(name)
		if err != nil {
			return 500, nil
		}
		return 200, content
	}
	return 400, nil
}

func (s *store) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("Content-Type", "application/octet-stream")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	if r.URL.Path != endpoint || r.URL.RawQuery != "" || r.Method != "POST" {
		w.WriteHeader(404)
		return
	}
	if r.Header.Get("Content-Type") != "application/octet-stream" {
		w.WriteHeader(415)
		return
	}
	if r.ContentLength < 33 || r.ContentLength > maxFile+33 {
		w.WriteHeader(413)
		return
	}
	select {
	case s.slots <- struct{}{}:
		defer func() { <-s.slots }()
	default:
		w.WriteHeader(503)
		return
	}
	var header [33]byte
	if _, err := io.ReadFull(r.Body, header[:]); err != nil {
		w.WriteHeader(400)
		return
	}
	ip := net.ParseIP(r.Header.Get("X-Twinbox-IP"))
	if v6 := ip.To16(); v6 != nil && ip.To4() == nil {
		ip = ip.Mask(net.CIDRMask(64, 128))
	}
	if wait := s.retryAfter(ip.String(), header[0] == 1, time.Now()); wait > 0 {
		w.Header().Set("Retry-After", strconv.Itoa(int((wait+time.Second-1)/time.Second)))
		w.WriteHeader(429)
		return
	}
	if header[0] != 1 && r.ContentLength != 33 {
		w.WriteHeader(400)
		return
	}
	data, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxFile))
	if err != nil || int64(len(data))+33 != r.ContentLength {
		w.WriteHeader(400)
		return
	}
	status, body := s.action(header[0], header[1:], data)
	w.WriteHeader(status)
	if len(body) > 0 {
		_, _ = w.Write(body)
	}
}
func main() {
	s := &store{dir: "/var/lib/twinbox-backup", counters: make(map[string]quota), slots: make(chan struct{}, 8)}
	files, err := filepath.Glob(filepath.Join(s.dir, ".upload-*"))
	if err != nil {
		log.Fatal(err)
	}
	for _, f := range files {
		if os.Remove(f) != nil {
			log.Fatal("unfinished upload cleanup failed")
		}
	}
	go func() {
		for {
			s.Lock()
			_, _, err := s.sweep()
			s.Unlock()
			if err != nil {
				log.Print("cleanup failed")
			}
			time.Sleep(time.Hour)
		}
	}()
	server := http.Server{Addr: "127.0.0.1:18764", Handler: s, ReadHeaderTimeout: 5 * time.Second, ReadTimeout: 30 * time.Second, WriteTimeout: 40 * time.Second, IdleTimeout: 30 * time.Second, MaxHeaderBytes: 16384}
	log.Fatal(server.ListenAndServe())
}
