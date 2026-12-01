package cte

import (
	"errors"
	"fmt"
	"io"
	"net"
	"time"
)

// Handler answers one request frame with one reply frame (PING is answered by the transport). remote is the
// peer address, for servers that authorize by network identity.
type Handler func(f Frame, remote net.Addr) Frame

// Serve accepts connections until ln is closed. Each connection carries sequential requests; a protocol error
// is answered with ERROR and closes the connection, except bad_request and forbidden (docs/protocol.md §4). A panicking
// handler answers `internal`; the server keeps accepting.
func Serve(ln net.Listener, maxPayload int, h Handler, logf func(format string, args ...any)) error {
	for {
		conn, err := ln.Accept()
		if err != nil {
			if errors.Is(err, net.ErrClosed) {
				return nil
			}
			return err
		}
		go serveConn(conn, maxPayload, h, logf)
	}
}

func serveConn(conn net.Conn, maxPayload int, h Handler, logf func(string, ...any)) {
	defer conn.Close()
	for {
		f, err := ReadFrame(conn, maxPayload)
		if err != nil {
			var pe *ProtocolError
			if errors.As(err, &pe) && pe.Code != "truncated" {
				writeFrame(conn, ErrorFrame(pe.RequestID, pe.Code, pe.Message), maxPayload, logf)
			}
			return
		}
		var reply Frame
		if f.Type == Ping {
			reply = Frame{Type: Pong, RequestID: f.RequestID}
		} else {
			reply = call(h, f, conn.RemoteAddr(), logf)
		}
		if !writeFrame(conn, reply, maxPayload, logf) {
			return
		}
		if code := reply.Payload["code"]; reply.Type == Error && code != "bad_request" && code != "forbidden" {
			return
		}
	}
}

func call(h Handler, f Frame, remote net.Addr, logf func(string, ...any)) (reply Frame) {
	defer func() {
		if r := recover(); r != nil {
			logf("handler panic for %s %x: %v", f.Type, f.RequestID, r)
			reply = ErrorFrame(f.RequestID, "internal", "unexpected server error")
		}
	}()
	return h(f, remote)
}

func writeFrame(conn net.Conn, f Frame, maxPayload int, logf func(string, ...any)) bool {
	b, err := Encode(f, maxPayload)
	if err != nil {
		logf("cannot encode %s reply: %v", f.Type, err)
		b, _ = Encode(ErrorFrame(f.RequestID, "internal", "reply could not be encoded"), maxPayload)
	}
	_, err = conn.Write(b)
	return err == nil
}

// Call sends one request and reads one reply. Connection failures are `unavailable`, an expired deadline is
// `timeout` (never an empty result).
func Call(addr string, timeout time.Duration, maxPayload int, f Frame) (Frame, error) {
	conn, err := net.DialTimeout("tcp", addr, timeout)
	if err != nil {
		return Frame{}, classify(err, f.RequestID, "cannot connect to "+addr)
	}
	defer conn.Close()
	if err := conn.SetDeadline(time.Now().Add(timeout)); err != nil {
		return Frame{}, classify(err, f.RequestID, "cannot set deadline")
	}
	b, err := Encode(f, maxPayload)
	if err != nil {
		return Frame{}, err
	}
	if _, err := conn.Write(b); err != nil {
		return Frame{}, classify(err, f.RequestID, "cannot send to "+addr)
	}
	reply, err := ReadFrame(conn, maxPayload)
	if err != nil {
		var pe *ProtocolError
		if errors.As(err, &pe) {
			return Frame{}, err
		}
		return Frame{}, classify(err, f.RequestID, "no reply from "+addr)
	}
	return reply, nil
}

func classify(err error, id [16]byte, what string) error {
	var ne net.Error
	if errors.As(err, &ne) && ne.Timeout() {
		return &ProtocolError{"timeout", what + ": timed out", id}
	}
	if errors.Is(err, io.EOF) {
		return &ProtocolError{"unavailable", what + ": connection closed", id}
	}
	return &ProtocolError{"unavailable", fmt.Sprintf("%s: %v", what, err), id}
}
