// Package server answers REGISTRY_GET (docs/protocol.md): a reader listed for the key gets its current value, or
// nil when it was never set. The server never writes; values come from the encrypted file.
//
// Readers are compose service names (or literal IPs). On each request the names are resolved through the
// network's DNS and compared with the peer address, so chat-service cannot read MYSQL_ROOT_PASSWORD.
package server

import (
	"net"

	cte "github.com/callmenguyen/ChatToExplore/libs/protocol-go"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/keys"
	"github.com/callmenguyen/ChatToExplore/services/secret-registry-service/internal/store"
)

func Handler(allow keys.Allowlist, reader *store.Reader, logf func(string, ...any)) cte.Handler {
	return func(f cte.Frame, remote net.Addr) cte.Frame {
		if f.Type != cte.RegistryGet {
			return cte.ErrorFrame(f.RequestID, "bad_request", "unsupported message type: "+f.Type.String())
		}
		name, ok := f.Payload["key"].(string)
		if !ok {
			return cte.ErrorFrame(f.RequestID, "bad_request", "missing required field: key (string)")
		}
		spec, ok := allow[name]
		if !ok {
			return cte.ErrorFrame(f.RequestID, "bad_request", "unknown registry key: "+name)
		}
		peer := peerIP(remote)
		if !mayRead(spec.Readers, peer) {
			logf("refused %s to %v (not one of its readers %v)", name, peer, spec.Readers)
			return cte.ErrorFrame(f.RequestID, "forbidden", "this service is not a reader of "+name)
		}
		entry, found, err := reader.Get(name)
		if err != nil {
			logf("registry read failed for %s: %v", name, err) // the error never contains values
			return cte.ErrorFrame(f.RequestID, "unavailable", "registry values cannot be read")
		}
		payload := map[string]any{"key": name, "value": nil, "updatedAt": nil}
		if found {
			payload["value"], payload["updatedAt"] = entry.Value, entry.UpdatedAt
		}
		return cte.Frame{Type: cte.RegistryValue, RequestID: f.RequestID, Payload: payload}
	}
}

func peerIP(remote net.Addr) net.IP {
	if tcp, ok := remote.(*net.TCPAddr); ok {
		return tcp.IP
	}
	return nil
}

// mayRead resolves each reader (a service that is not running simply does not match).
func mayRead(readers []string, peer net.IP) bool {
	if peer == nil {
		return false
	}
	for _, r := range readers {
		addrs, err := net.LookupHost(r)
		if err != nil {
			continue
		}
		for _, a := range addrs {
			if ip := net.ParseIP(a); ip != nil && ip.Equal(peer) {
				return true
			}
		}
	}
	return false
}
