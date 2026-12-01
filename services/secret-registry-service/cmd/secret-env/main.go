// Command secret-env starts a program with its secrets taken from secret-registry-service (ADR 0018):
//
//	secret-env [VAR=]KEY ... -- program [args...]
//
// Each KEY is read over CTE1 (REGISTRY_GET) and exported as VAR (default: the key name); then the program replaces
// this process. A key that is unset, refused or unreachable stops the start with one red line naming the key and
// the fix; values are never printed. Registry address: config.json secretRegistry.host/port (env overrides).
package main

import (
	"fmt"
	"io"
	"net"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"syscall"
	"time"

	cte "github.com/callmenguyen/ChatToExplore/libs/protocol-go"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/config"
)

const usage = "usage: secret-env [VAR=]KEY ... -- program [args...]"

var nameRe = regexp.MustCompile(`^[A-Z][A-Z0-9_]*$`)

type execFunc func(path string, argv, env []string) error

func main() {
	os.Exit(run(os.Args[1:], os.Stderr, config.Environ(), syscall.Exec))
}

type mapping struct{ variable, key string }

func parse(args []string) ([]mapping, []string, bool) {
	sep := -1
	for i, a := range args {
		if a == "--" {
			sep = i
			break
		}
	}
	if sep < 1 || sep == len(args)-1 {
		return nil, nil, false
	}
	var out []mapping
	for _, a := range args[:sep] {
		variable, key, found := strings.Cut(a, "=")
		if !found {
			key = variable
		}
		if !nameRe.MatchString(variable) || !nameRe.MatchString(key) {
			return nil, nil, false
		}
		out = append(out, mapping{variable, key})
	}
	return out, args[sep+1:], true
}

func run(args []string, stderr io.Writer, env map[string]string, exec execFunc) int {
	mappings, command, ok := parse(args)
	if !ok {
		fmt.Fprintln(stderr, usage)
		return 2
	}
	fail := func(format string, a ...any) int {
		fmt.Fprintf(stderr, "\x1b[31m"+format+"\x1b[0m\n", a...)
		return 1
	}
	c, err := config.FromEnvironment(env)
	if err != nil {
		return fail("%v", err)
	}
	host, err := c.Str("secretRegistry.host")
	if err != nil {
		return fail("%v", err)
	}
	port, err := c.Int("secretRegistry.port")
	if err != nil {
		return fail("%v", err)
	}
	timeout, err := c.Float("secretRegistry.timeoutSeconds")
	if err != nil {
		return fail("%v", err)
	}
	maxPayload, err := c.Int("protocol.maxPayloadBytes")
	if err != nil {
		return fail("%v", err)
	}
	addr := net.JoinHostPort(host, strconv.Itoa(port))

	child := map[string]string{}
	for k, v := range env {
		child[k] = v
	}
	for _, m := range mappings {
		reply, err := cte.Call(addr, time.Duration(timeout*float64(time.Second)), maxPayload,
			cte.Frame{Type: cte.RegistryGet, RequestID: cte.NewRequestID(), Payload: map[string]any{"key": m.key}})
		if err != nil {
			return fail("secret-registry-service unreachable at %s (%v)", addr, err)
		}
		if reply.Type == cte.Error {
			if reply.Payload["code"] == "forbidden" {
				return fail("secret-registry-service refused %s for this service (add it to readers in config.json secretRegistry.keys.%s)", m.key, m.key)
			}
			return fail("secret-registry-service: %v: %v", reply.Payload["code"], reply.Payload["message"])
		}
		value, isSet := reply.Payload["value"].(string)
		if reply.Type != cte.RegistryValue || reply.Payload["key"] != m.key {
			return fail("secret-registry-service: unexpected reply %s for %s", reply.Type, m.key)
		}
		if !isSet {
			return fail("Secret %s is not set in secret-registry-service (set it: scripts/registry.sh set %s)", m.key, m.key)
		}
		child[m.variable] = value
	}

	path, err := lookPath(command[0], env["PATH"])
	if err != nil {
		return fail("%v", err)
	}
	envv := make([]string, 0, len(child))
	for k, v := range child {
		envv = append(envv, k+"="+v)
	}
	sort.Strings(envv)
	if err := exec(path, command, envv); err != nil {
		return fail("cannot start %s: %v", command[0], err)
	}
	return 0
}

func lookPath(name, pathVar string) (string, error) {
	if strings.Contains(name, "/") {
		if executable(name) {
			return name, nil
		}
		return "", fmt.Errorf("cannot start %s: not an executable file", name)
	}
	for _, dir := range filepath.SplitList(pathVar) {
		if p := filepath.Join(dir, name); executable(p) {
			return p, nil
		}
	}
	return "", fmt.Errorf("cannot start %s: not found in PATH", name)
}

func executable(p string) bool {
	info, err := os.Stat(p)
	return err == nil && !info.IsDir() && info.Mode()&0o111 != 0
}
