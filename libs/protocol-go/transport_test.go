package cte

import (
	"errors"
	"io"
	"net"
	"sync"
	"testing"
	"time"
)

const testMax = 1 << 16

func startServer(t *testing.T, h Handler) string {
	t.Helper()
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { ln.Close() })
	go Serve(ln, testMax, h, t.Logf)
	return ln.Addr().String()
}

func echo(f Frame, remote net.Addr) Frame {
	if f.Type != SearchReq {
		return ErrorFrame(f.RequestID, "bad_request", "unsupported")
	}
	return Frame{Type: SearchRes, RequestID: f.RequestID, Payload: map[string]any{"text": f.Payload["query"], "sources": []any{}}}
}

func TestPingIsAnsweredByTheTransport(t *testing.T) {
	addr := startServer(t, echo)
	id := NewRequestID()
	reply, err := Call(addr, 2*time.Second, testMax, Frame{Type: Ping, RequestID: id})
	if err != nil || reply.Type != Pong || reply.RequestID != id {
		t.Fatalf("reply %+v err %v", reply, err)
	}
}

func TestHandlerReplyKeepsTheRequestID(t *testing.T) {
	addr := startServer(t, echo)
	id := NewRequestID()
	reply, err := Call(addr, 2*time.Second, testMax, Frame{Type: SearchReq, RequestID: id, Payload: map[string]any{"query": "Lê Lợi"}})
	if err != nil || reply.Type != SearchRes || reply.RequestID != id || reply.Payload["text"] != "Lê Lợi" {
		t.Fatalf("reply %+v err %v", reply, err)
	}
}

func TestBadRequestKeepsTheConnectionOpenOtherErrorsClose(t *testing.T) {
	addr := startServer(t, echo)
	conn, err := net.Dial("tcp", addr)
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()
	conn.SetDeadline(time.Now().Add(2 * time.Second))
	send := func(f Frame) Frame {
		b, _ := Encode(f, testMax)
		if _, err := conn.Write(b); err != nil {
			t.Fatal(err)
		}
		r, err := ReadFrame(conn, testMax)
		if err != nil {
			t.Fatal(err)
		}
		return r
	}
	if r := send(Frame{Type: EmbedReq, RequestID: NewRequestID()}); r.Type != Error || r.Payload["code"] != "bad_request" {
		t.Fatalf("want bad_request, got %+v", r)
	}
	if r := send(Frame{Type: Ping, RequestID: NewRequestID()}); r.Type != Pong {
		t.Fatalf("connection should stay open after bad_request, got %+v", r)
	}
	conn.Write([]byte("XXXX" + string(make([]byte, 23))))
	r, err := ReadFrame(conn, testMax)
	if err != nil || r.Payload["code"] != "bad_magic" {
		t.Fatalf("want bad_magic, got %+v %v", r, err)
	}
	if _, err := ReadFrame(conn, testMax); !errors.Is(err, io.EOF) {
		t.Fatalf("connection should be closed after bad_magic, got %v", err)
	}
}

func TestPanickingHandlerAnswersInternalAndServerKeepsRunning(t *testing.T) {
	addr := startServer(t, func(Frame, net.Addr) Frame { panic("boom") })
	r, err := Call(addr, 2*time.Second, testMax, Frame{Type: SearchReq, RequestID: NewRequestID(), Payload: map[string]any{"query": "x"}})
	if err != nil || r.Payload["code"] != "internal" {
		t.Fatalf("want internal, got %+v %v", r, err)
	}
	if r, err := Call(addr, 2*time.Second, testMax, Frame{Type: Ping}); err != nil || r.Type != Pong {
		t.Fatalf("server stopped after a panic: %+v %v", r, err)
	}
}

func TestHandlerSeesThePeerAddress(t *testing.T) {
	seen := make(chan string, 1)
	addr := startServer(t, func(f Frame, remote net.Addr) Frame {
		seen <- remote.(*net.TCPAddr).IP.String()
		return Frame{Type: SearchRes, RequestID: f.RequestID, Payload: map[string]any{"text": "", "sources": []any{}}}
	})
	if _, err := Call(addr, 2*time.Second, testMax, Frame{Type: SearchReq, Payload: map[string]any{"query": "q"}}); err != nil {
		t.Fatal(err)
	}
	if ip := <-seen; ip != "127.0.0.1" {
		t.Fatalf("peer %s", ip)
	}
}

func TestConcurrentClients(t *testing.T) {
	addr := startServer(t, echo)
	var wg sync.WaitGroup
	errs := make(chan error, 50)
	for i := 0; i < 50; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			r, err := Call(addr, 5*time.Second, testMax, Frame{Type: SearchReq, RequestID: NewRequestID(), Payload: map[string]any{"query": "q"}})
			if err == nil && r.Type != SearchRes {
				err = errors.New("wrong reply")
			}
			errs <- err
		}()
	}
	wg.Wait()
	close(errs)
	for err := range errs {
		if err != nil {
			t.Fatal(err)
		}
	}
}

func TestCallTimesOutWithCodeTimeout(t *testing.T) {
	ln, _ := net.Listen("tcp", "127.0.0.1:0")
	defer ln.Close()
	go func() { c, _ := ln.Accept(); time.Sleep(2 * time.Second); c.Close() }() // accepts, never answers
	_, err := Call(ln.Addr().String(), 200*time.Millisecond, testMax, Frame{Type: Ping})
	var pe *ProtocolError
	if !errors.As(err, &pe) || pe.Code != "timeout" {
		t.Fatalf("want timeout, got %v", err)
	}
}

func TestCallToAClosedPortIsUnavailable(t *testing.T) {
	ln, _ := net.Listen("tcp", "127.0.0.1:0")
	addr := ln.Addr().String()
	ln.Close()
	_, err := Call(addr, time.Second, testMax, Frame{Type: Ping})
	var pe *ProtocolError
	if !errors.As(err, &pe) || pe.Code != "unavailable" {
		t.Fatalf("want unavailable, got %v", err)
	}
}
