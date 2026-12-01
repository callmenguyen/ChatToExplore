package keys

import (
	"regexp"
	"testing"
)

func spec(kind string, secret, generate bool, readers ...any) map[string]any {
	return map[string]any{"kind": kind, "secret": secret, "generate": generate, "readers": readers}
}

func allow(t *testing.T) Allowlist {
	t.Helper()
	a, err := Parse(map[string]any{
		"MYSQL_ROOT_PASSWORD": spec("password", true, true, "mysql", "migrate"),
		"LLM_BASE_URL":        spec("url", false, false, "chat-service"),
		"LLM_API_KEY":         spec("token", true, false, "chat-service", "127.0.0.1"),
	})
	if err != nil {
		t.Fatal(err)
	}
	return a
}

func TestParseReadsKindSecretGenerateAndReaders(t *testing.T) {
	a := allow(t)
	root := a["MYSQL_ROOT_PASSWORD"]
	if root.Kind != "password" || !root.Secret || !root.Generate || len(root.Readers) != 2 || root.Readers[1] != "migrate" {
		t.Fatalf("got %+v", root)
	}
	if got := a.Names(); len(got) != 3 || got[0] != "LLM_API_KEY" || got[2] != "MYSQL_ROOT_PASSWORD" {
		t.Fatalf("names %v", got)
	}
}

func TestURLValuesAreValidatedAndTrailingSlashesRemoved(t *testing.T) {
	a := allow(t)
	for in, want := range map[string]string{
		"https://llm.example.org/v1":   "https://llm.example.org/v1",
		"https://llm.example.org/v1//": "https://llm.example.org/v1",
		"http://10.0.0.5:8000/v1":      "http://10.0.0.5:8000/v1",
	} {
		if got, err := a.Normalize("LLM_BASE_URL", in); err != nil || got != want {
			t.Errorf("%q → %q, %v (want %q)", in, got, err, want)
		}
	}
	for _, bad := range []string{"", "ftp://x.org", "javascript:alert(1)", "https://a.org/v1 x", "https://a.org/\"x", "https://", "https://a.org?x=1"} {
		if _, err := a.Normalize("LLM_BASE_URL", bad); err == nil {
			t.Errorf("accepted %q", bad)
		}
	}
}

func TestTokenValues(t *testing.T) {
	a := allow(t)
	if got, err := a.Normalize("LLM_API_KEY", "sk-abc_123.XYZ+/="); err != nil || got != "sk-abc_123.XYZ+/=" {
		t.Fatalf("got %q %v", got, err)
	}
	for _, bad := range []string{"", "has space", "quote\"", "new\nline", string(make([]byte, 513))} {
		if _, err := a.Normalize("LLM_API_KEY", bad); err == nil {
			t.Errorf("accepted %q", bad)
		}
	}
}

func TestGeneratedPasswordsAreRandomHex(t *testing.T) {
	p1, p2 := NewPassword(), NewPassword()
	if !regexp.MustCompile(`^[0-9a-f]{64}$`).MatchString(p1) || p1 == p2 {
		t.Fatalf("passwords %q %q", p1, p2)
	}
}

func TestBadSpecsAreRejected(t *testing.T) {
	for name, s := range map[string]map[string]any{
		"lower-case name":       {"lower": spec("url", false, false, "web")},
		"unknown kind":          {"A": spec("number", false, false, "web")},
		"generate a url":        {"A": spec("url", false, true, "web")},
		"no readers":            {"A": spec("token", true, false)},
		"reader not a string":   {"A": spec("token", true, false, 5)},
		"reader with spaces":    {"A": spec("token", true, false, "web app")},
		"missing secret flag":   {"A": map[string]any{"kind": "url", "generate": false, "readers": []any{"web"}}},
		"missing generate flag": {"A": map[string]any{"kind": "url", "secret": false, "readers": []any{"web"}}},
		"not an object":         {"A": "url"},
		"empty":                 {},
	} {
		if _, err := Parse(s); err == nil {
			t.Errorf("%s: accepted", name)
		}
	}
}

func TestUnknownKeysAreRejected(t *testing.T) {
	if _, err := allow(t).Normalize("DB_PASSWORD", "x"); err == nil {
		t.Fatal("unknown key accepted")
	}
}
