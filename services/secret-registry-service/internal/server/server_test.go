package server

import (
	"bytes"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	cte "github.com/callmenguyen/ChatToExplore/libs/protocol-go"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/keys"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/store"
)

var key = bytes.Repeat([]byte{9}, 32)

func spec(kind string, secret bool, readers ...any) map[string]any {
	return map[string]any{"kind": kind, "secret": secret, "generate": kind == "password", "readers": readers}
}

func setup(t *testing.T) (addr, path string, logs *strings.Builder) {
	t.Helper()
	allow, err := keys.Parse(map[string]any{
		"LLM_BASE_URL":        spec("url", false, "127.0.0.1"),
		"LLM_API_KEY":         spec("token", true, "localhost"),
		"MYSQL_ROOT_PASSWORD": spec("password", true, "10.255.255.1", "no-such-service.invalid"),
	})
	if err != nil {
		t.Fatal(err)
	}
	path = filepath.Join(t.TempDir(), "registry.enc")
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { ln.Close() })
	logs = &strings.Builder{}
	logf := func(f string, a ...any) { logs.WriteString(f + "\n") }
	go cte.Serve(ln, 1<<16, Handler(allow, store.NewReader(path, key), logf), logf)
	return ln.Addr().String(), path, logs
}

func get(t *testing.T, addr string, payload map[string]any) cte.Frame {
	t.Helper()
	r, err := cte.Call(addr, 2*time.Second, 1<<16, cte.Frame{Type: cte.RegistryGet, RequestID: cte.NewRequestID(), Payload: payload})
	if err != nil {
		t.Fatal(err)
	}
	return r
}

func TestUnsetKeyIsNil(t *testing.T) {
	addr, _, _ := setup(t)
	r := get(t, addr, map[string]any{"key": "LLM_BASE_URL"})
	if r.Type != cte.RegistryValue || r.Payload["key"] != "LLM_BASE_URL" || r.Payload["value"] != nil || r.Payload["updatedAt"] != nil {
		t.Fatalf("got %+v", r)
	}
}

func TestValueWrittenAfterStartIsServedWithoutRestart(t *testing.T) {
	addr, path, _ := setup(t)
	get(t, addr, map[string]any{"key": "LLM_BASE_URL"})
	store.Save(path, key, map[string]store.Entry{"LLM_BASE_URL": {Value: "https://llm.example.org/v1", UpdatedAt: "2026-12-02T10:00:00Z"}})
	r := get(t, addr, map[string]any{"key": "LLM_BASE_URL"})
	if r.Payload["value"] != "https://llm.example.org/v1" || r.Payload["updatedAt"] != "2026-12-02T10:00:00Z" {
		t.Fatalf("got %+v", r)
	}
}

func TestReaderResolvedByNameMayRead(t *testing.T) {
	addr, path, _ := setup(t)
	store.Save(path, key, map[string]store.Entry{"LLM_API_KEY": {Value: "sk-abc", UpdatedAt: "t"}})
	if r := get(t, addr, map[string]any{"key": "LLM_API_KEY"}); r.Payload["value"] != "sk-abc" {
		t.Fatalf("got %+v", r)
	}
}

func TestPeerNotInReadersIsForbiddenAndGetsNoValue(t *testing.T) {
	addr, path, logs := setup(t)
	store.Save(path, key, map[string]store.Entry{"MYSQL_ROOT_PASSWORD": {Value: strings.Repeat("a", 64), UpdatedAt: "t"}})
	r := get(t, addr, map[string]any{"key": "MYSQL_ROOT_PASSWORD"})
	if r.Type != cte.Error || r.Payload["code"] != "forbidden" || strings.Contains(r.Payload["message"].(string), "aaaa") {
		t.Fatalf("got %+v", r)
	}
	if !strings.Contains(logs.String(), "refused") {
		t.Fatalf("refusal not logged: %q", logs.String())
	}
	// the connection stays usable, like bad_request
	if r := get(t, addr, map[string]any{"key": "LLM_BASE_URL"}); r.Type != cte.RegistryValue {
		t.Fatalf("got %+v", r)
	}
}

func TestUnknownKeyOrBadPayloadIsBadRequest(t *testing.T) {
	addr, _, _ := setup(t)
	for _, p := range []map[string]any{{"key": "DB_APP_RW_PASSWORD"}, {}, {"key": 5}} {
		r := get(t, addr, p)
		if r.Type != cte.Error || r.Payload["code"] != "bad_request" {
			t.Fatalf("%v → %+v", p, r)
		}
	}
	r, _ := cte.Call(addr, 2*time.Second, 1<<16, cte.Frame{Type: cte.EmbedReq, Payload: map[string]any{"texts": []any{"x"}}})
	if r.Payload["code"] != "bad_request" {
		t.Fatalf("other frame types: %+v", r)
	}
}

func TestCorruptFileIsUnavailableAndNothingSecretIsLogged(t *testing.T) {
	addr, path, logs := setup(t)
	store.Save(path, bytes.Repeat([]byte{1}, 32), map[string]store.Entry{"LLM_API_KEY": {Value: "sk-secret-value"}}) // other key
	r := get(t, addr, map[string]any{"key": "LLM_API_KEY"})
	if r.Type != cte.Error || r.Payload["code"] != "unavailable" {
		t.Fatalf("got %+v", r)
	}
	os.WriteFile(path, []byte("garbage"), 0o600)
	if r := get(t, addr, map[string]any{"key": "LLM_API_KEY"}); r.Payload["code"] != "unavailable" {
		t.Fatalf("got %+v", r)
	}
	if strings.Contains(logs.String(), "sk-secret-value") {
		t.Fatal("secret in logs")
	}
}
