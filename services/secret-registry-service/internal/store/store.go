// Package store keeps registry values in one AES-256-GCM encrypted file.
//
// Layout: "CTER" | version (1 byte) | nonce (12 bytes) | ciphertext. The 5-byte header is the additional
// authenticated data; the plaintext is JSON {name: {value, updatedAt}}. Writes are atomic (temp file in the
// same directory, fsync, rename) with mode 0600.
package store

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

type Entry struct {
	Value     string `json:"value"`
	UpdatedAt string `json:"updatedAt"`
}

var header = []byte{'C', 'T', 'E', 'R', 1}

const nonceSize = 12

// ParseKey decodes a master key: 64 hex characters (32 bytes).
func ParseKey(s string) ([]byte, error) {
	k, err := hex.DecodeString(s)
	if err != nil || len(k) != 32 {
		return nil, errors.New("master key must be 64 hex characters (32 bytes)")
	}
	return k, nil
}

// ReadKey reads the master key file written by EnsureKey.
func ReadKey(path string) ([]byte, error) {
	raw, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		return nil, fmt.Errorf("master key %s not found (secret-registry-init creates it on `docker compose up`)", path)
	}
	if err != nil {
		return nil, err
	}
	k, err := ParseKey(strings.TrimSpace(string(raw)))
	if err != nil {
		return nil, fmt.Errorf("master key %s is damaged: %v", path, err)
	}
	return k, nil
}

// EnsureKey creates the master key file (0600) when it does not exist and returns the key; an existing file is
// never replaced, even when it is damaged (replacing it would make the data file unreadable for good).
func EnsureKey(path string) (key []byte, created bool, err error) {
	if _, err := os.Stat(path); err == nil {
		k, err := ReadKey(path)
		return k, false, err
	} else if !errors.Is(err, os.ErrNotExist) {
		return nil, false, err
	}
	k := make([]byte, 32)
	if _, err := rand.Read(k); err != nil {
		return nil, false, err
	}
	if err := writeAtomic(path, []byte(hex.EncodeToString(k)+"\n")); err != nil {
		return nil, false, err
	}
	return k, true, nil
}

func aead(key []byte) (cipher.AEAD, error) {
	block, err := aes.NewCipher(key)
	if err != nil {
		return nil, err
	}
	return cipher.NewGCM(block)
}

func Seal(key []byte, entries map[string]Entry) ([]byte, error) {
	g, err := aead(key)
	if err != nil {
		return nil, err
	}
	plain, err := json.Marshal(entries)
	if err != nil {
		return nil, err
	}
	nonce := make([]byte, nonceSize)
	if _, err := rand.Read(nonce); err != nil {
		return nil, err
	}
	out := append(append([]byte(nil), header...), nonce...)
	return g.Seal(out, nonce, plain, header), nil
}

var ErrUnreadable = errors.New("registry file cannot be decrypted (wrong REGISTRY_ENCRYPTION_KEY or damaged file)")

func Open(key []byte, data []byte) (map[string]Entry, error) {
	g, err := aead(key)
	if err != nil {
		return nil, err
	}
	if len(data) < len(header)+nonceSize+g.Overhead() || string(data[:len(header)]) != string(header) {
		return nil, ErrUnreadable
	}
	nonce := data[len(header) : len(header)+nonceSize]
	plain, err := g.Open(nil, nonce, data[len(header)+nonceSize:], header)
	if err != nil {
		return nil, ErrUnreadable
	}
	entries := map[string]Entry{}
	if err := json.Unmarshal(plain, &entries); err != nil {
		return nil, ErrUnreadable
	}
	return entries, nil
}

// Load returns the stored entries; a missing file means nothing is set yet.
func Load(path string, key []byte) (map[string]Entry, error) {
	data, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		return map[string]Entry{}, nil
	}
	if err != nil {
		return nil, err
	}
	return Open(key, data)
}

func Save(path string, key []byte, entries map[string]Entry) error {
	sealed, err := Seal(key, entries)
	if err != nil {
		return err
	}
	return writeAtomic(path, sealed)
}

// writeAtomic writes a 0600 file via a temp file in the same directory, fsync and rename.
func writeAtomic(path string, data []byte) error {
	tmp, err := os.CreateTemp(filepath.Dir(path), ".registry-*")
	if err != nil {
		return err
	}
	defer os.Remove(tmp.Name()) // no-op after a successful rename
	if err := tmp.Chmod(0o600); err != nil {
		tmp.Close()
		return err
	}
	if _, err := tmp.Write(data); err != nil {
		tmp.Close()
		return err
	}
	if err := tmp.Sync(); err != nil {
		tmp.Close()
		return err
	}
	if err := tmp.Close(); err != nil {
		return err
	}
	if err := os.Rename(tmp.Name(), path); err != nil {
		return fmt.Errorf("cannot replace %s: %w", path, err)
	}
	return nil
}

// Reader serves entries from the file, re-reading it whenever it was replaced or changed (no restart).
type Reader struct {
	path string
	key  []byte

	mu      sync.Mutex
	info    os.FileInfo // nil while the file is missing
	modTime time.Time
	entries map[string]Entry
	err     error
}

func NewReader(path string, key []byte) *Reader { return &Reader{path: path, key: key} }

func (r *Reader) Get(name string) (Entry, bool, error) {
	r.mu.Lock()
	defer r.mu.Unlock()
	info, err := os.Stat(r.path)
	switch {
	case errors.Is(err, os.ErrNotExist):
		r.info, r.entries, r.err = nil, map[string]Entry{}, nil
	case err != nil:
		return Entry{}, false, err
	case r.info == nil || !os.SameFile(r.info, info) || !info.ModTime().Equal(r.modTime) || info.Size() != r.info.Size():
		r.info, r.modTime = info, info.ModTime()
		r.entries, r.err = Load(r.path, r.key)
	}
	if r.err != nil {
		return Entry{}, false, r.err
	}
	e, ok := r.entries[name]
	return e, ok, nil
}
