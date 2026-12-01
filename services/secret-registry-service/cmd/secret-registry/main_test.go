package main

import (
	"bytes"
	"fmt"
	"net"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"testing"
	"time"

	cte "github.com/callmenguyen/ChatToExplore/libs/protocol-go"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/store"
)

type env struct {
	vars          map[string]string
	data, keyFile string
}

func newEnv(t *testing.T, port int) env {
	t.Helper()
	dir := t.TempDir()
	data, keyFile := filepath.Join(dir, "registry.enc"), filepath.Join(dir, "master.key")
	cfg := fmt.Sprintf(`{"protocol":{"maxPayloadBytes":65536},"secretRegistry":{"host":"127.0.0.1","port":%d,"timeoutSeconds":2,
	  "dataFile":%q,"keyFile":%q,"keys":{
	    "DB_PASSWORD":{"kind":"password","secret":true,"generate":true,"readers":["127.0.0.1"]},
	    "LLM_BASE_URL":{"kind":"url","secret":false,"generate":false,"readers":["127.0.0.1"]},
	    "LLM_API_KEY":{"kind":"token","secret":true,"generate":false,"readers":["127.0.0.1"]}}}}`, port, data, keyFile)
	p := filepath.Join(dir, "config.json")
	os.WriteFile(p, []byte(cfg), 0o600)
	return env{vars: map[string]string{"CONFIG_FILE": p}, data: data, keyFile: keyFile}
}

func cli(e env, stdin string, args ...string) (code int, out, errOut string) {
	var o, eb bytes.Buffer
	code = run(args, strings.NewReader(stdin), &o, &eb, e.vars)
	return code, o.String(), eb.String()
}

func entries(t *testing.T, e env) map[string]store.Entry {
	t.Helper()
	k, err := store.ReadKey(e.keyFile)
	if err != nil {
		t.Fatal(err)
	}
	m, err := store.Load(e.data, k)
	if err != nil {
		t.Fatal(err)
	}
	return m
}

func TestInitCreatesTheKeyAndOnlyGeneratablePasswordsWithoutPrintingThem(t *testing.T) {
	e := newEnv(t, 1)
	code, out, errOut := cli(e, "", "init")
	if code != 0 || !strings.Contains(out, "Generated DB_PASSWORD") || errOut != "" {
		t.Fatalf("code %d out %q err %q", code, out, errOut)
	}
	m := entries(t, e)
	if len(m) != 1 || !regexp.MustCompile(`^[0-9a-f]{64}$`).MatchString(m["DB_PASSWORD"].Value) {
		t.Fatalf("entries %v", m)
	}
	if strings.Contains(out, m["DB_PASSWORD"].Value) {
		t.Fatal("init printed a password")
	}
	if _, ok := m["LLM_API_KEY"]; ok {
		t.Fatal("init invented a value for a key it cannot generate")
	}
}

func TestInitIsIdempotent(t *testing.T) {
	e := newEnv(t, 1)
	cli(e, "", "init")
	first := entries(t, e)
	key1, _ := os.ReadFile(e.keyFile)
	code, out, _ := cli(e, "", "init")
	if code != 0 || strings.Contains(out, "Generated") {
		t.Fatalf("second init: %d %q", code, out)
	}
	key2, _ := os.ReadFile(e.keyFile)
	if !bytes.Equal(key1, key2) || entries(t, e)["DB_PASSWORD"] != first["DB_PASSWORD"] {
		t.Fatal("second init changed the key or a password")
	}
}

func TestInitRefusesADataFileItCannotDecrypt(t *testing.T) {
	e := newEnv(t, 1)
	cli(e, "", "init")
	os.Remove(e.keyFile) // key lost, data kept
	before, _ := os.ReadFile(e.data)
	code, _, errOut := cli(e, "", "init")
	if code != 1 || !strings.Contains(errOut, "cannot be decrypted") {
		t.Fatalf("code %d err %q", code, errOut)
	}
	after, _ := os.ReadFile(e.data)
	if !bytes.Equal(before, after) {
		t.Fatal("init overwrote data it could not read")
	}
}

func TestSetStoresNormalizedValuesAndNeverEchoesThem(t *testing.T) {
	e := newEnv(t, 1)
	cli(e, "", "init")
	if code, out, errOut := cli(e, "https://llm.example.org/v1/\n", "set", "LLM_BASE_URL"); code != 0 || !strings.Contains(out, "Saved LLM_BASE_URL") {
		t.Fatalf("code %d out %q err %q", code, out, errOut)
	}
	if code, out, _ := cli(e, "sk-secret_1\r\n", "set", "LLM_API_KEY"); code != 0 || strings.Contains(out, "sk-secret_1") {
		t.Fatalf("code %d out %q", code, out)
	}
	raw, _ := os.ReadFile(e.data)
	if bytes.Contains(raw, []byte("llm.example.org")) || bytes.Contains(raw, []byte("sk-secret_1")) {
		t.Fatal("plaintext on disk")
	}
	_, out, _ := cli(e, "", "show")
	if !strings.Contains(out, "https://llm.example.org/v1 ") || strings.Contains(out, "sk-secret_1") || strings.Contains(out, entries(t, e)["DB_PASSWORD"].Value) {
		t.Fatalf("show: %q", out)
	}
}

func TestSetRejectsBadInputGeneratedKeysAndAMissingKeyFile(t *testing.T) {
	e := newEnv(t, 1)
	if code, _, errOut := cli(e, "sk-x", "set", "LLM_API_KEY"); code != 1 || !strings.Contains(errOut, "secret-registry-init") {
		t.Fatalf("before init: %d %q", code, errOut)
	}
	cli(e, "", "init")
	before, _ := os.ReadFile(e.data)
	for _, c := range [][2]string{{"LLM_BASE_URL", "ftp://x"}, {"LLM_API_KEY", "has space"}, {"NOPE", "x"}, {"LLM_API_KEY", ""}, {"DB_PASSWORD", strings.Repeat("b", 64)}} {
		if code, _, errOut := cli(e, c[1], "set", c[0]); code == 0 || errOut == "" {
			t.Errorf("accepted %v", c)
		}
	}
	if _, _, errOut := cli(e, strings.Repeat("b", 64), "set", "DB_PASSWORD"); !strings.Contains(errOut, "generated") {
		t.Fatalf("generated key message: %q", errOut)
	}
	after, _ := os.ReadFile(e.data)
	if !bytes.Equal(before, after) {
		t.Fatal("rejected input changed the file")
	}
}

func TestKeysListsTheAllowlist(t *testing.T) {
	_, out, _ := cli(newEnv(t, 1), "", "keys")
	want := "DB_PASSWORD password secret generated\nLLM_API_KEY token secret manual\nLLM_BASE_URL url plain manual\n"
	if out != want {
		t.Fatalf("keys: %q", out)
	}
}

func TestServeAnswersAndHealthcheckPings(t *testing.T) {
	ln, _ := net.Listen("tcp", "127.0.0.1:0")
	port := ln.Addr().(*net.TCPAddr).Port
	ln.Close()
	e := newEnv(t, port)
	cli(e, "", "init")
	go cli(e, "", "serve")
	deadline := time.Now().Add(3 * time.Second)
	for {
		if code, _, _ := cli(e, "", "healthcheck"); code == 0 {
			break
		}
		if time.Now().After(deadline) {
			t.Fatal("server did not become healthy")
		}
		time.Sleep(20 * time.Millisecond)
	}
	r, err := cte.Call(fmt.Sprintf("127.0.0.1:%d", port), 2*time.Second, 65536, cte.Frame{Type: cte.RegistryGet, Payload: map[string]any{"key": "DB_PASSWORD"}})
	if err != nil || r.Payload["value"] != entries(t, e)["DB_PASSWORD"].Value {
		t.Fatalf("got %+v %v", r, err)
	}
}

func TestMissingConfigIsOneRedLine(t *testing.T) {
	code, _, errOut := cli(env{vars: map[string]string{}}, "", "init")
	if code != 1 || errOut != "\x1b[31mMissing config: CONFIG_FILE (set it in the environment: path to config.json)\x1b[0m\n" {
		t.Fatalf("code %d err %q", code, errOut)
	}
	if code, _, errOut := cli(newEnv(t, 1), "", "bogus"); code != 2 || !strings.Contains(errOut, "usage") {
		t.Fatalf("usage: %d %q", code, errOut)
	}
}
