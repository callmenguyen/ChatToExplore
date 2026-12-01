// Command secret-registry is secret-registry-service (ADR 0018): every secret of the stack, generated where it can
// be, kept in one encrypted file and served to the services allowed to read it over CTE1.
//
//	secret-registry init          create the master key and generate missing passwords; never overwrites (init container)
//	secret-registry serve         CTE1 server (REGISTRY_GET → REGISTRY_VALUE); reads the files, never writes them
//	secret-registry set KEY       value on stdin → validated, encrypted, saved atomically (admin container only)
//	secret-registry show          every key with its update time; secret values shown only as "set"
//	secret-registry keys          the allowlist: KEY kind secret|plain generated|manual
//	secret-registry healthcheck   PING the running server
package main

import (
	"context"
	"errors"
	"fmt"
	"io"
	"log"
	"net"
	"os"
	"os/signal"
	"strconv"
	"strings"
	"syscall"
	"time"

	cte "github.com/callmenguyen/ChatToExplore/libs/protocol-go"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/config"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/keys"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/server"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/store"
)

const usage = "usage: secret-registry init | serve | set KEY | show | keys | healthcheck"

const maxValueBytes = 4096

func main() {
	os.Exit(run(os.Args[1:], os.Stdin, os.Stdout, os.Stderr, config.Environ()))
}

func run(args []string, stdin io.Reader, stdout, stderr io.Writer, env map[string]string) int {
	var err error
	switch {
	case len(args) == 1 && args[0] == "init":
		err = initialize(env, stdout)
	case len(args) == 1 && args[0] == "serve":
		err = serve(env, stderr)
	case len(args) == 2 && args[0] == "set":
		err = set(env, args[1], stdin, stdout)
	case len(args) == 1 && args[0] == "show":
		err = show(env, stdout)
	case len(args) == 1 && args[0] == "keys":
		err = listKeys(env, stdout)
	case len(args) == 1 && args[0] == "healthcheck":
		err = healthcheck(env)
	default:
		fmt.Fprintln(stderr, usage)
		return 2
	}
	if err != nil {
		fmt.Fprintf(stderr, "\x1b[31m%s\x1b[0m\n", err)
		return 1
	}
	return 0
}

type files struct {
	data, keyFile string
	allow         keys.Allowlist
}

func loadFiles(env map[string]string) (*config.Config, files, error) {
	c, err := config.FromEnvironment(env)
	if err != nil {
		return nil, files{}, err
	}
	var f files
	if f.data, err = c.Str("secretRegistry.dataFile"); err != nil {
		return nil, files{}, err
	}
	if f.keyFile, err = c.Str("secretRegistry.keyFile"); err != nil {
		return nil, files{}, err
	}
	obj, err := c.Object("secretRegistry.keys")
	if err != nil {
		return nil, files{}, err
	}
	if f.allow, err = keys.Parse(obj); err != nil {
		return nil, files{}, fmt.Errorf("Invalid config: %v (set it in config.json)", err)
	}
	return c, f, nil
}

type network struct {
	addr       string
	timeout    time.Duration
	maxPayload int
}

func loadNetwork(c *config.Config) (network, error) {
	host, err := c.Str("secretRegistry.host")
	if err != nil {
		return network{}, err
	}
	port, err := c.Int("secretRegistry.port")
	if err != nil {
		return network{}, err
	}
	timeout, err := c.Float("secretRegistry.timeoutSeconds")
	if err != nil {
		return network{}, err
	}
	max, err := c.Int("protocol.maxPayloadBytes")
	if err != nil {
		return network{}, err
	}
	return network{net.JoinHostPort(host, strconv.Itoa(port)), time.Duration(timeout * float64(time.Second)), max}, nil
}

func now() string { return time.Now().UTC().Format("2006-01-02T15:04:05Z") }

func initialize(env map[string]string, stdout io.Writer) error {
	_, f, err := loadFiles(env)
	if err != nil {
		return err
	}
	key, created, err := store.EnsureKey(f.keyFile)
	if err != nil {
		return err
	}
	if created {
		fmt.Fprintf(stdout, "Created master key %s\n", f.keyFile)
	}
	entries, err := store.Load(f.data, key)
	if err != nil {
		return fmt.Errorf("%s: %v; nothing changed", f.data, err)
	}
	var generated []string
	for _, name := range f.allow.Names() {
		if _, ok := entries[name]; ok || !f.allow[name].Generate {
			continue
		}
		entries[name] = store.Entry{Value: keys.NewPassword(), UpdatedAt: now()}
		generated = append(generated, name)
	}
	if len(generated) > 0 {
		if err := store.Save(f.data, key, entries); err != nil {
			return fmt.Errorf("cannot save %s: %v", f.data, err)
		}
		fmt.Fprintf(stdout, "Generated %s\n", strings.Join(generated, ", "))
	}
	var unset []string
	for _, name := range f.allow.Names() {
		if _, ok := entries[name]; !ok {
			unset = append(unset, name)
		}
	}
	if len(unset) > 0 {
		fmt.Fprintf(stdout, "Not set yet (services that need them stop with a clear error): %s — set with scripts/registry.sh set KEY\n", strings.Join(unset, ", "))
	}
	return nil
}

func serve(env map[string]string, stderr io.Writer) error {
	c, f, err := loadFiles(env)
	if err != nil {
		return err
	}
	n, err := loadNetwork(c)
	if err != nil {
		return err
	}
	key, err := store.ReadKey(f.keyFile)
	if err != nil {
		return err
	}
	logger := log.New(stderr, "secret-registry-service ", log.LstdFlags|log.LUTC)
	ln, err := net.Listen("tcp", n.addr)
	if err != nil {
		return fmt.Errorf("cannot listen on %s: %v", n.addr, err)
	}
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	go func() { <-ctx.Done(); ln.Close() }()
	logger.Printf("listening on %s (%d keys)", n.addr, len(f.allow))
	return cte.Serve(ln, n.maxPayload, server.Handler(f.allow, store.NewReader(f.data, key), logger.Printf), logger.Printf)
}

func set(env map[string]string, name string, stdin io.Reader, stdout io.Writer) error {
	_, f, err := loadFiles(env)
	if err != nil {
		return err
	}
	if spec, ok := f.allow[name]; ok && spec.Generate {
		return fmt.Errorf("%s is generated by secret-registry-init and cannot be set (MySQL and Redis keep the value they first started with)", name)
	}
	raw, err := io.ReadAll(io.LimitReader(stdin, maxValueBytes+1))
	if err != nil {
		return err
	}
	if len(raw) > maxValueBytes {
		return fmt.Errorf("value longer than %d bytes", maxValueBytes)
	}
	value, err := f.allow.Normalize(name, strings.TrimSuffix(strings.TrimSuffix(string(raw), "\n"), "\r"))
	if err != nil {
		return err
	}
	key, err := store.ReadKey(f.keyFile)
	if err != nil {
		return err
	}
	entries, err := store.Load(f.data, key)
	if err != nil {
		return fmt.Errorf("%v; nothing changed", err)
	}
	at := now()
	entries[name] = store.Entry{Value: value, UpdatedAt: at}
	if err := store.Save(f.data, key, entries); err != nil {
		return fmt.Errorf("cannot save %s: %v", f.data, err)
	}
	fmt.Fprintf(stdout, "Saved %s (updated %s). Services read it on their next request.\n", name, at)
	return nil
}

func show(env map[string]string, stdout io.Writer) error {
	_, f, err := loadFiles(env)
	if err != nil {
		return err
	}
	key, err := store.ReadKey(f.keyFile)
	if err != nil {
		return err
	}
	entries, err := store.Load(f.data, key)
	if err != nil {
		return err
	}
	for _, name := range f.allow.Names() {
		e, ok := entries[name]
		switch {
		case !ok:
			fmt.Fprintf(stdout, "%-20s (not set)\n", name)
		case f.allow[name].Secret:
			fmt.Fprintf(stdout, "%-20s set   updated %s\n", name, e.UpdatedAt)
		default:
			fmt.Fprintf(stdout, "%-20s %s   updated %s\n", name, e.Value, e.UpdatedAt)
		}
	}
	return nil
}

func listKeys(env map[string]string, stdout io.Writer) error {
	_, f, err := loadFiles(env)
	if err != nil {
		return err
	}
	for _, name := range f.allow.Names() {
		s := f.allow[name]
		secret, origin := "plain", "manual"
		if s.Secret {
			secret = "secret"
		}
		if s.Generate {
			origin = "generated"
		}
		fmt.Fprintf(stdout, "%s %s %s %s\n", name, s.Kind, secret, origin)
	}
	return nil
}

func healthcheck(env map[string]string) error {
	c, err := config.FromEnvironment(env)
	if err != nil {
		return err
	}
	n, err := loadNetwork(c)
	if err != nil {
		return err
	}
	reply, err := cte.Call(n.addr, n.timeout, n.maxPayload, cte.Frame{Type: cte.Ping, RequestID: cte.NewRequestID()})
	if err != nil {
		return err
	}
	if reply.Type != cte.Pong {
		return errors.New("unexpected reply to PING: " + reply.Type.String())
	}
	return nil
}
