package config

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func write(t *testing.T, body string) string {
	t.Helper()
	p := filepath.Join(t.TempDir(), "config.json")
	if err := os.WriteFile(p, []byte(body), 0o600); err != nil {
		t.Fatal(err)
	}
	return p
}

func TestEnvNameMatchesTheJavaAndPythonLoaders(t *testing.T) {
	for key, want := range map[string]string{
		"secretRegistry.dataFile":  "SECRET_REGISTRY_DATA_FILE",
		"protocol.maxPayloadBytes": "PROTOCOL_MAX_PAYLOAD_BYTES",
		"web.chatService.port":     "WEB_CHAT_SERVICE_PORT",
		"llm.parseHTTPResponse":    "LLM_PARSE_HTTP_RESPONSE",
		"a.v2Value":                "A_V2_VALUE",
	} {
		if got := EnvName(key); got != want {
			t.Errorf("EnvName(%q) = %q, want %q", key, got, want)
		}
	}
}

func TestEnvironmentOverridesTheFile(t *testing.T) {
	c, err := Load(write(t, `{"registry":{"host":"127.0.0.1","port":7400}}`), map[string]string{"REGISTRY_HOST": "0.0.0.0", "REGISTRY_PORT": "7401"})
	if err != nil {
		t.Fatal(err)
	}
	if h, _ := c.Str("registry.host"); h != "0.0.0.0" {
		t.Fatalf("host %q", h)
	}
	if p, _ := c.Int("registry.port"); p != 7401 {
		t.Fatalf("port %d", p)
	}
}

func TestMissingAndInvalidValuesNameTheKeyAndTheFile(t *testing.T) {
	c, _ := Load(write(t, `{"registry":{"port":"x","host":"  "}}`), map[string]string{"REGISTRY_TIMEOUT_SECONDS": "abc"})
	cases := map[string]string{
		"missing":    "Missing config: registry.dataFile (set it in config.json)",
		"blank":      "Missing config: registry.host (set it in config.json)",
		"wrong type": "Invalid config: registry.port (expected int, set it in config.json)",
		"bad env":    "Invalid config: registry.timeoutSeconds (expected float, set it in env REGISTRY_TIMEOUT_SECONDS)",
	}
	_, e1 := c.Str("registry.dataFile")
	_, e2 := c.Str("registry.host")
	_, e3 := c.Int("registry.port")
	_, e4 := c.Float("registry.timeoutSeconds")
	for name, err := range map[string]error{"missing": e1, "blank": e2, "wrong type": e3, "bad env": e4} {
		if err == nil || err.Error() != cases[name] {
			t.Errorf("%s: got %v, want %q", name, err, cases[name])
		}
	}
}

func TestObjectAndConfigFileErrors(t *testing.T) {
	c, _ := Load(write(t, `{"registry":{"keys":{"A":{"kind":"url","secret":false}}}}`), nil)
	if obj, err := c.Object("registry.keys"); err != nil || len(obj) != 1 {
		t.Fatalf("got %v %v", obj, err)
	}
	if _, err := Load(filepath.Join(t.TempDir(), "nope.json"), nil); err == nil || !strings.HasPrefix(err.Error(), "Missing config file: ") {
		t.Fatalf("got %v", err)
	}
	if _, err := Load(write(t, `[1]`), nil); err == nil || !strings.Contains(err.Error(), "expected JSON object at root") {
		t.Fatalf("got %v", err)
	}
	if _, err := FromEnvironment(map[string]string{}); err == nil || err.Error() != "Missing config: CONFIG_FILE (set it in the environment: path to config.json)" {
		t.Fatalf("got %v", err)
	}
}
