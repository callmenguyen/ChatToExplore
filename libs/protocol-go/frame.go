// Package cte is the Go codec for CTE1, the framed binary TCP protocol between ChatToExplore services
// (docs/protocol.md). It matches libs/protocol-java and libs/protocol-py byte for byte (shared vectors).
package cte

import (
	"bytes"
	"crypto/rand"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
)

type MessageType byte

const (
	Ping          MessageType = 0x01
	Pong          MessageType = 0x02
	Error         MessageType = 0x0F
	ChatSubmit    MessageType = 0x10
	ChatEvent     MessageType = 0x11
	ChatDone      MessageType = 0x12
	SearchReq     MessageType = 0x20
	SearchRes     MessageType = 0x21
	EmbedReq      MessageType = 0x30
	EmbedRes      MessageType = 0x31
	RegistryGet   MessageType = 0x40
	RegistryValue MessageType = 0x41
)

var typeNames = map[MessageType]string{
	Ping: "PING", Pong: "PONG", Error: "ERROR", ChatSubmit: "CHAT_SUBMIT", ChatEvent: "CHAT_EVENT",
	ChatDone: "CHAT_DONE", SearchReq: "SEARCH_REQ", SearchRes: "SEARCH_RES", EmbedReq: "EMBED_REQ",
	EmbedRes: "EMBED_RES", RegistryGet: "REGISTRY_GET", RegistryValue: "REGISTRY_VALUE",
}

func (t MessageType) Known() bool { _, ok := typeNames[t]; return ok }

func (t MessageType) String() string {
	if n, ok := typeNames[t]; ok {
		return n
	}
	return fmt.Sprintf("0x%02X", byte(t))
}

const (
	HeaderSize = 27
	version    = 1
)

var magic = []byte("CTE1")

type Frame struct {
	Type      MessageType
	RequestID [16]byte
	Payload   map[string]any
}

// ProtocolError carries an ERROR.code from docs/protocol.md §4.
type ProtocolError struct {
	Code      string
	Message   string
	RequestID [16]byte
}

func (e *ProtocolError) Error() string { return e.Code + ": " + e.Message }

// NewRequestID returns a random RFC 4122 version-4 UUID.
func NewRequestID() [16]byte {
	var id [16]byte
	if _, err := rand.Read(id[:]); err != nil {
		panic(err) // crypto/rand does not fail on supported platforms
	}
	id[6] = id[6]&0x0f | 0x40
	id[8] = id[8]&0x3f | 0x80
	return id
}

// Encode serializes a frame; the payload must fit maxPayload.
func Encode(f Frame, maxPayload int) ([]byte, error) {
	if !f.Type.Known() {
		return nil, fmt.Errorf("unknown message type %s", f.Type)
	}
	payload := f.Payload
	if payload == nil {
		payload = map[string]any{}
	}
	body, err := appendMap(nil, payload, 0)
	if err != nil {
		return nil, err
	}
	if len(body) > maxPayload {
		return nil, fmt.Errorf("payload of %d bytes exceeds maxPayload %d", len(body), maxPayload)
	}
	out := make([]byte, 0, HeaderSize+len(body))
	out = append(out, magic...)
	out = append(out, version, byte(f.Type), 0)
	out = append(out, f.RequestID[:]...)
	out = binary.BigEndian.AppendUint32(out, uint32(len(body)))
	return append(out, body...), nil
}

// ReadFrame reads one frame. A clean end of stream before any byte returns io.EOF; an I/O error (timeout,
// reset) is returned as is; every frame problem is a *ProtocolError with the code a server must answer with.
func ReadFrame(r io.Reader, maxPayload int) (Frame, error) {
	var zero [16]byte
	header := make([]byte, HeaderSize)
	if _, err := io.ReadFull(r, header); err != nil {
		if errors.Is(err, io.ErrUnexpectedEOF) {
			return Frame{}, &ProtocolError{"truncated", "stream ended inside a frame header", zero}
		}
		return Frame{}, err
	}
	var id [16]byte
	copy(id[:], header[7:23])
	switch {
	case !bytes.Equal(header[:4], magic):
		return Frame{}, &ProtocolError{"bad_magic", "not a CTE1 frame", zero}
	case header[4] != version:
		return Frame{}, &ProtocolError{"bad_version", fmt.Sprintf("unsupported version %d", header[4]), id}
	case header[6] != 0:
		return Frame{}, &ProtocolError{"bad_flags", "flags must be 0", id}
	}
	t := MessageType(header[5])
	if !t.Known() {
		return Frame{}, &ProtocolError{"unknown_type", "unknown message type " + t.String(), id}
	}
	n := binary.BigEndian.Uint32(header[23:27])
	if uint64(n) > uint64(maxPayload) {
		return Frame{}, &ProtocolError{"too_large", fmt.Sprintf("payload of %d bytes exceeds %d", n, maxPayload), id}
	}
	if n == 0 {
		return Frame{}, &ProtocolError{"bad_payload", "empty payload (length 0)", id}
	}
	body := make([]byte, n)
	if _, err := io.ReadFull(r, body); err != nil {
		if errors.Is(err, io.ErrUnexpectedEOF) || errors.Is(err, io.EOF) {
			return Frame{}, &ProtocolError{"truncated", "stream ended inside a payload", id}
		}
		return Frame{}, err
	}
	payload, err := decodePayload(body)
	if err != nil {
		return Frame{}, &ProtocolError{"bad_payload", "payload is not a MessagePack map with string keys", id}
	}
	return Frame{Type: t, RequestID: id, Payload: payload}, nil
}

// ErrorFrame builds an ERROR reply.
func ErrorFrame(id [16]byte, code, message string) Frame {
	return Frame{Type: Error, RequestID: id, Payload: map[string]any{"code": code, "message": message}}
}
