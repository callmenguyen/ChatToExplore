package main

import (
	"bytes"
	"fmt"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"

	cte "github.com/callmenguyen/ChatToExplore/libs/protocol-go"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/keys"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/server"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/store"
)

var key = bytes.Repeat([]byte{3}, 32)

const dbPass = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

// registry starts a real server; DB_PASSWORD and LLM_API_KEY are readable from 127.0.0.1, ROOT_PASSWORD is not.
func registry(t *testing.T) map[string]string {
	t.Helper()
	dir := t.TempDir()
	data := filepath.Join(dir, "registry.enc")
	store.Save(data, key, map[string]store.Entry{"DB_PASSWORD": {Value: dbPass, UpdatedAt: "t"}, "ROOT_PASSWORD": {Value: dbPass, UpdatedAt: "t"}})
	allow, _ := keys.Parse(map[string]any{
		"DB_PASSWORD":   map[string]any{"kind": "password", "secret": true, "generate": true, "readers": []any{"127.0.0.1"}},
		"ROOT_PASSWORD": map[string]any{"kind": "password", "secret": true, "generate": true, "readers": []any{"10.255.255.1"}},
		"LLM_API_KEY":   map[string]any{"kind": "token", "secret": true, "generate": false, "readers": []any{"127.0.0.1"}},
	})
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { ln.Close() })
	go cte.Serve(ln, 65536, server.Handler(allow, store.NewReader(data, key), func(string, ...any) {}), func(string, ...any) {})
	return configFor(t, ln.Addr().(*net.TCPAddr).Port)
}

func configFor(t *testing.T, port int) map[string]string {
	p := filepath.Join(t.TempDir(), "config.json")
	os.WriteFile(p, []byte(fmt.Sprintf(`{"protocol":{"maxPayloadBytes":65536},"secretRegistry":{"host":"127.0.0.1","port":%d,"timeoutSeconds":2}}`, port)), 0o600)
	return map[string]string{"CONFIG_FILE": p, "PATH": "/bin", "KEEP": "me"}
}

type execCall struct {
	path string
	argv []string
	env  []string
}

func runIt(env map[string]string, args ...string) (int, string, *execCall) {
	var stderr bytes.Buffer
	var got *execCall
	code := run(args, &stderr, env, func(path string, argv, envv []string) error {
		got = &execCall{path, argv, envv}
		return nil
	})
	return code, stderr.String(), got
}

func TestFetchesSecretsIntoTheChildEnvironmentAndExecs(t *testing.T) {
	env := registry(t)
	code, errOut, got := runIt(env, "FLYWAY_PASSWORD=DB_PASSWORD", "DB_PASSWORD", "--", "sh", "-c", "echo hi")
	if code != 0 || got == nil {
		t.Fatalf("code %d err %q", code, errOut)
	}
	if got.path != "/bin/sh" || strings.Join(got.argv, " ") != "sh -c echo hi" {
		t.Fatalf("exec %q %q", got.path, got.argv)
	}
	envs := strings.Join(got.env, "\n")
	for _, want := range []string{"FLYWAY_PASSWORD=" + dbPass, "DB_PASSWORD=" + dbPass, "KEEP=me"} {
		if !strings.Contains(envs, want) {
			t.Errorf("child env lacks %q", want)
		}
	}
	if strings.Contains(errOut, dbPass) {
		t.Fatal("value printed")
	}
}

func TestUnsetForbiddenAndUnknownKeysStopWithOneClearLine(t *testing.T) {
	env := registry(t)
	for arg, want := range map[string]string{
		"LLM_API_KEY":   "Secret LLM_API_KEY is not set in secret-registry-service (set it: scripts/registry.sh set LLM_API_KEY)",
		"ROOT_PASSWORD": "secret-registry-service refused ROOT_PASSWORD for this service (add it to readers in config.json secretRegistry.keys.ROOT_PASSWORD)",
		"NOPE":          "secret-registry-service: bad_request: unknown registry key: NOPE",
	} {
		code, errOut, got := runIt(env, arg, "--", "true")
		if code != 1 || got != nil || errOut != "\x1b[31m"+want+"\x1b[0m\n" {
			t.Errorf("%s: code %d exec %v err %q", arg, code, got != nil, errOut)
		}
		if strings.Contains(errOut, dbPass) {
			t.Fatal("value printed")
		}
	}
}

func TestUnreachableRegistryNamesTheAddress(t *testing.T) {
	ln, _ := net.Listen("tcp", "127.0.0.1:0")
	port := ln.Addr().(*net.TCPAddr).Port
	ln.Close()
	code, errOut, got := runIt(configFor(t, port), "DB_PASSWORD", "--", "true")
	if code != 1 || got != nil || !strings.Contains(errOut, fmt.Sprintf("secret-registry-service unreachable at 127.0.0.1:%d", port)) {
		t.Fatalf("code %d err %q", code, errOut)
	}
}

func TestUsageAndMissingCommand(t *testing.T) {
	env := registry(t)
	for _, args := range [][]string{{}, {"DB_PASSWORD"}, {"DB_PASSWORD", "--"}, {"--", "true"}, {"bad name", "--", "true"}, {"A=", "--", "true"}} {
		if code, errOut, got := runIt(env, args...); code != 2 || got != nil || !strings.Contains(errOut, "usage") {
			t.Errorf("%q: code %d err %q", args, code, errOut)
		}
	}
	if code, errOut, _ := runIt(env, "DB_PASSWORD", "--", "no-such-program-xyz"); code != 1 || !strings.Contains(errOut, "no-such-program-xyz") {
		t.Fatalf("missing program: %d %q", code, errOut)
	}
}
