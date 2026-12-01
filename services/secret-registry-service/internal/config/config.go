// Package config reads config.json + environment overrides with the rules of docs/configuration.md and
// ADR 0013, mirroring libs/config-java and libs/config-py: no defaults, env wins, and
// one clear message naming the key and the file when something is missing or invalid.
package config

import (
	"encoding/json"
	"fmt"
	"math"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
)

const FileVariable = "CONFIG_FILE"

// Error is a configuration problem; its message is meant for one red line on stderr.
type Error struct{ msg string }

func (e *Error) Error() string { return e.msg }

func errorf(format string, a ...any) error { return &Error{fmt.Sprintf(format, a...)} }

var (
	acronym  = regexp.MustCompile(`([A-Z]+)([A-Z][a-z])`)
	boundary = regexp.MustCompile(`([a-z0-9])([A-Z])`)
	intText  = regexp.MustCompile(`^[+-]?[0-9]+$`)
)

// EnvName maps a dotted camelCase key to its environment variable: secretRegistry.dataFile → SECRET_REGISTRY_DATA_FILE.
func EnvName(key string) string {
	parts := strings.Split(key, ".")
	for i, s := range parts {
		s = acronym.ReplaceAllString(s, "${1}_${2}")
		s = boundary.ReplaceAllString(s, "${1}_${2}")
		parts[i] = strings.ToUpper(s)
	}
	return strings.Join(parts, "_")
}

type Config struct {
	data map[string]any
	env  map[string]string
	file string
}

// FromEnvironment loads the file named by CONFIG_FILE; env is the process environment (os.Environ as a map).
func FromEnvironment(env map[string]string) (*Config, error) {
	path, ok := env[FileVariable]
	if !ok || strings.TrimSpace(path) == "" {
		return nil, errorf("Missing config: %s (set it in the environment: path to config.json)", FileVariable)
	}
	return Load(path, env)
}

func Load(path string, env map[string]string) (*Config, error) {
	name := filepath.Base(path)
	raw, err := os.ReadFile(path)
	if err != nil {
		if os.IsNotExist(err) {
			return nil, errorf("Missing config file: %s", path)
		}
		return nil, errorf("Invalid config file: %s (%v)", path, err)
	}
	var data any
	if err := json.Unmarshal(raw, &data); err != nil {
		return nil, errorf("Invalid config file: %s (%v)", path, err)
	}
	obj, ok := data.(map[string]any)
	if !ok {
		return nil, errorf("Invalid config file: %s (expected JSON object at root)", path)
	}
	if env == nil {
		env = map[string]string{}
	}
	return &Config{data: obj, env: env, file: name}, nil
}

// Environ returns the process environment as a map.
func Environ() map[string]string {
	m := map[string]string{}
	for _, kv := range os.Environ() {
		if k, v, ok := strings.Cut(kv, "="); ok {
			m[k] = v
		}
	}
	return m
}

func (c *Config) missing(key string) error {
	return errorf("Missing config: %s (set it in %s)", key, c.file)
}

func (c *Config) invalid(key, expected string, fromEnv bool) error {
	if fromEnv {
		return errorf("Invalid config: %s (expected %s, set it in env %s)", key, expected, EnvName(key))
	}
	return errorf("Invalid config: %s (expected %s, set it in %s)", key, expected, c.file)
}

func (c *Config) resolve(key string) (fromEnv bool, val any, err error) {
	if v, ok := c.env[EnvName(key)]; ok {
		if strings.TrimSpace(v) == "" {
			return false, nil, c.missing(key)
		}
		return true, v, nil
	}
	var cur any = c.data
	for _, part := range strings.Split(key, ".") {
		m, ok := cur.(map[string]any)
		if !ok {
			return false, nil, c.missing(key)
		}
		if cur, ok = m[part]; !ok {
			return false, nil, c.missing(key)
		}
	}
	if s, ok := cur.(string); cur == nil || (ok && strings.TrimSpace(s) == "") {
		return false, nil, c.missing(key)
	}
	return false, cur, nil
}

func (c *Config) Str(key string) (string, error) {
	fromEnv, v, err := c.resolve(key)
	if err != nil {
		return "", err
	}
	s, ok := v.(string)
	if !ok {
		return "", c.invalid(key, "string", fromEnv)
	}
	return s, nil
}

func (c *Config) Int(key string) (int, error) {
	fromEnv, v, err := c.resolve(key)
	if err != nil {
		return 0, err
	}
	var n int64
	if fromEnv {
		s := strings.TrimSpace(v.(string))
		if !intText.MatchString(s) {
			return 0, c.invalid(key, "int", true)
		}
		if n, err = strconv.ParseInt(s, 10, 64); err != nil {
			return 0, c.invalid(key, "int", true)
		}
	} else {
		f, ok := v.(float64)
		if !ok || f != math.Trunc(f) {
			return 0, c.invalid(key, "int", false)
		}
		n = int64(f)
	}
	if n < math.MinInt32 || n > math.MaxInt32 {
		return 0, c.invalid(key, "int", fromEnv)
	}
	return int(n), nil
}

func (c *Config) Float(key string) (float64, error) {
	fromEnv, v, err := c.resolve(key)
	if err != nil {
		return 0, err
	}
	var f float64
	if fromEnv {
		if f, err = strconv.ParseFloat(strings.TrimSpace(v.(string)), 64); err != nil {
			return 0, c.invalid(key, "float", true)
		}
	} else {
		var ok bool
		if f, ok = v.(float64); !ok {
			return 0, c.invalid(key, "float", false)
		}
	}
	if math.IsNaN(f) || math.IsInf(f, 0) {
		return 0, c.invalid(key, "float", fromEnv)
	}
	return f, nil
}

// Object returns a JSON object from the file (objects have no environment override).
func (c *Config) Object(key string) (map[string]any, error) {
	_, v, err := c.resolve(key)
	if err != nil {
		return nil, err
	}
	m, ok := v.(map[string]any)
	if !ok {
		return nil, c.invalid(key, "object", false)
	}
	return m, nil
}
