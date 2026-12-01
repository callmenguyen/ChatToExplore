// Package keys is the registry allowlist (config.json secretRegistry.keys): which names exist, how their values are
// validated, which are secret (never printed), which the registry generates itself, and which services may read them.
package keys

import (
	"crypto/rand"
	"encoding/hex"
	"errors"
	"fmt"
	"regexp"
	"sort"
	"strings"
)

type Spec struct {
	Kind     string // "password" | "url" | "token"
	Secret   bool
	Generate bool     // created by `secret-registry init` when missing; only for kind password
	Readers  []string // compose service names (or literal IPs) allowed to read the value
}

type Allowlist map[string]Spec

var (
	nameRe     = regexp.MustCompile(`^[A-Z][A-Z0-9_]*$`)
	urlRe      = regexp.MustCompile(`^https?://[A-Za-z0-9.-]+(:[0-9]{1,5})?(/[A-Za-z0-9._~%/-]*)?$`)
	tokenRe    = regexp.MustCompile(`^[A-Za-z0-9._~+/=-]{1,512}$`)
	hostRe     = regexp.MustCompile(`^[A-Za-z0-9][A-Za-z0-9.-]*$`)
	passwordRe = regexp.MustCompile(`^[0-9a-f]{64}$`)
)

// NewPassword returns 32 random bytes as 64 hex characters.
func NewPassword() string {
	b := make([]byte, 32)
	if _, err := rand.Read(b); err != nil {
		panic(err) // crypto/rand never fails on supported platforms
	}
	return hex.EncodeToString(b)
}

// Parse reads {"NAME": {"kind": "password"|"url"|"token", "secret": bool, "generate": bool, "readers": [..]}, ...}.
func Parse(obj map[string]any) (Allowlist, error) {
	if len(obj) == 0 {
		return nil, errors.New("secretRegistry.keys must list at least one key")
	}
	out := Allowlist{}
	for name, raw := range obj {
		if !nameRe.MatchString(name) {
			return nil, fmt.Errorf("secretRegistry.keys: %q must be UPPER_SNAKE_CASE", name)
		}
		m, ok := raw.(map[string]any)
		if !ok {
			return nil, fmt.Errorf("secretRegistry.keys.%s must be an object {kind, secret, generate, readers}", name)
		}
		kind, _ := m["kind"].(string)
		if kind != "password" && kind != "url" && kind != "token" {
			return nil, fmt.Errorf("secretRegistry.keys.%s.kind must be \"password\", \"url\" or \"token\"", name)
		}
		secret, ok := m["secret"].(bool)
		if !ok {
			return nil, fmt.Errorf("secretRegistry.keys.%s.secret must be true or false", name)
		}
		generate, ok := m["generate"].(bool)
		if !ok {
			return nil, fmt.Errorf("secretRegistry.keys.%s.generate must be true or false", name)
		}
		if generate && kind != "password" {
			return nil, fmt.Errorf("secretRegistry.keys.%s: only kind \"password\" can be generated", name)
		}
		list, _ := m["readers"].([]any)
		if len(list) == 0 {
			return nil, fmt.Errorf("secretRegistry.keys.%s.readers must list at least one service", name)
		}
		readers := make([]string, 0, len(list))
		for _, r := range list {
			s, ok := r.(string)
			if !ok || !hostRe.MatchString(s) {
				return nil, fmt.Errorf("secretRegistry.keys.%s.readers: %v is not a service name", name, r)
			}
			readers = append(readers, s)
		}
		out[name] = Spec{Kind: kind, Secret: secret, Generate: generate, Readers: readers}
	}
	return out, nil
}

func (a Allowlist) Names() []string {
	names := make([]string, 0, len(a))
	for n := range a {
		names = append(names, n)
	}
	sort.Strings(names)
	return names
}

// Normalize validates a value for its key; URLs lose trailing slashes.
func (a Allowlist) Normalize(name, value string) (string, error) {
	spec, ok := a[name]
	if !ok {
		return "", fmt.Errorf("unknown key %s (allowed: %s)", name, strings.Join(a.Names(), ", "))
	}
	switch spec.Kind {
	case "password":
		if !passwordRe.MatchString(value) {
			return "", fmt.Errorf("%s must be 64 lowercase hex characters", name)
		}
		return value, nil
	case "url":
		v := strings.TrimRight(value, "/")
		if !urlRe.MatchString(v) {
			return "", fmt.Errorf("%s must be http(s)://host[:port][/path] without spaces, quotes or query", name)
		}
		return v, nil
	default:
		if !tokenRe.MatchString(value) {
			return "", fmt.Errorf("%s must be 1–512 characters from A-Z a-z 0-9 . _ ~ + / = -", name)
		}
		return value, nil
	}
}
