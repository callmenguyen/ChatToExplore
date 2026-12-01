package store

import (
	"bytes"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

var key = bytes.Repeat([]byte{7}, 32)

func TestSealedFileHoldsNoPlaintextAndOpensWithTheKey(t *testing.T) {
	entries := map[string]Entry{"LLM_BASE_URL": {Value: "https://llm.example.org/v1", UpdatedAt: "2026-12-02T10:00:00Z"}}
	sealed, err := Seal(key, entries)
	if err != nil {
		t.Fatal(err)
	}
	if bytes.Contains(sealed, []byte("llm.example.org")) || bytes.Contains(sealed, []byte("LLM_BASE_URL")) {
		t.Fatal("plaintext visible in the sealed file")
	}
	got, err := Open(key, sealed)
	if err != nil || got["LLM_BASE_URL"] != entries["LLM_BASE_URL"] {
		t.Fatalf("got %v %v", got, err)
	}
	again, _ := Seal(key, entries)
	if bytes.Equal(sealed, again) {
		t.Fatal("nonce reused: two seals are identical")
	}
}

func TestWrongKeyTamperingAndTruncationAreRefused(t *testing.T) {
	sealed, _ := Seal(key, map[string]Entry{"A": {Value: "x"}})
	if _, err := Open(bytes.Repeat([]byte{8}, 32), sealed); err == nil {
		t.Fatal("opened with the wrong key")
	}
	for i := range sealed {
		bad := append([]byte(nil), sealed...)
		bad[i] ^= 1
		if _, err := Open(key, bad); err == nil {
			t.Fatalf("tampered byte %d accepted", i)
		}
	}
	if _, err := Open(key, sealed[:len(sealed)-1]); err == nil {
		t.Fatal("truncated file accepted")
	}
	if _, err := Open(key, sealed[:5]); err == nil {
		t.Fatal("header-only file accepted")
	}
}

func TestParseKey(t *testing.T) {
	if k, err := ParseKey(strings.Repeat("ab", 32)); err != nil || len(k) != 32 {
		t.Fatalf("got %v %v", k, err)
	}
	for _, bad := range []string{"", strings.Repeat("ab", 16), strings.Repeat("zz", 32), strings.Repeat("ab", 33)} {
		if _, err := ParseKey(bad); err == nil {
			t.Errorf("accepted %q", bad)
		}
	}
}

func TestSaveIsAtomicPrivateAndLoadOfMissingFileIsEmpty(t *testing.T) {
	path := filepath.Join(t.TempDir(), "registry.enc")
	if got, err := Load(path, key); err != nil || len(got) != 0 {
		t.Fatalf("missing file: %v %v", got, err)
	}
	if err := Save(path, key, map[string]Entry{"A": {Value: "1"}}); err != nil {
		t.Fatal(err)
	}
	info, _ := os.Stat(path)
	if info.Mode().Perm() != 0o600 {
		t.Fatalf("mode %v", info.Mode().Perm())
	}
	leftovers, _ := filepath.Glob(filepath.Join(filepath.Dir(path), ".registry-*"))
	if len(leftovers) != 0 {
		t.Fatalf("temp files left: %v", leftovers)
	}
	got, err := Load(path, key)
	if err != nil || got["A"].Value != "1" {
		t.Fatalf("got %v %v", got, err)
	}
}

func TestReaderPicksUpANewFileWithoutRestart(t *testing.T) {
	path := filepath.Join(t.TempDir(), "registry.enc")
	r := NewReader(path, key)
	if _, ok, err := r.Get("A"); ok || err != nil {
		t.Fatalf("missing file should mean unset: ok=%v err=%v", ok, err)
	}
	Save(path, key, map[string]Entry{"A": {Value: "first", UpdatedAt: "t1"}})
	if e, ok, err := r.Get("A"); !ok || err != nil || e.Value != "first" {
		t.Fatalf("got %v %v %v", e, ok, err)
	}
	time.Sleep(10 * time.Millisecond)
	Save(path, key, map[string]Entry{"A": {Value: "second", UpdatedAt: "t2"}})
	if e, _, _ := r.Get("A"); e.Value != "second" {
		t.Fatalf("reader did not reload: %v", e)
	}
	os.WriteFile(path, []byte("garbage"), 0o600)
	if _, _, err := r.Get("A"); err == nil {
		t.Fatal("corrupt file should be an error, not an old or empty value")
	}
	os.Remove(path)
	if _, ok, err := r.Get("A"); ok || err != nil {
		t.Fatalf("removed file should mean unset: %v %v", ok, err)
	}
}

func TestMasterKeyIsCreatedOnceAndThenOnlyRead(t *testing.T) {
	path := filepath.Join(t.TempDir(), "master.key")
	if _, err := ReadKey(path); err == nil || !strings.Contains(err.Error(), "secret-registry-init") {
		t.Fatalf("missing key file: %v", err)
	}
	k1, created, err := EnsureKey(path)
	if err != nil || !created || len(k1) != 32 {
		t.Fatalf("create: %v %v %v", k1, created, err)
	}
	info, _ := os.Stat(path)
	if info.Mode().Perm() != 0o600 {
		t.Fatalf("mode %v", info.Mode().Perm())
	}
	k2, created, err := EnsureKey(path)
	if err != nil || created || !bytes.Equal(k1, k2) {
		t.Fatal("second EnsureKey must keep the existing key")
	}
	if k3, err := ReadKey(path); err != nil || !bytes.Equal(k1, k3) {
		t.Fatalf("read: %v", err)
	}
	os.WriteFile(path, []byte("short\n"), 0o600)
	if _, err := ReadKey(path); err == nil {
		t.Fatal("damaged key file accepted")
	}
	if _, _, err := EnsureKey(path); err == nil {
		t.Fatal("EnsureKey must not replace a damaged key file")
	}
}
