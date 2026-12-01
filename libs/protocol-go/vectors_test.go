package cte

import (
	"bytes"
	"encoding/hex"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
)

// Shared byte vectors (libs/protocol-test-vectors): the Go codec must produce exactly the bytes Java and Python do.
type vectors struct {
	MaxPayload int `json:"maxPayload"`
	Valid      []struct {
		Name      string          `json:"name"`
		Type      int             `json:"type"`
		RequestID string          `json:"requestId"`
		Payload   json.RawMessage `json:"payload"`
		Hex       string          `json:"hex"`
	} `json:"valid"`
	Invalid []struct {
		Name  string `json:"name"`
		Hex   string `json:"hex"`
		Error string `json:"error"`
	} `json:"invalid"`
}

func loadVectors(t *testing.T) vectors {
	t.Helper()
	raw, err := os.ReadFile(filepath.Join("..", "protocol-test-vectors", "vectors.json"))
	if err != nil {
		t.Fatal(err)
	}
	var v vectors
	if err := json.Unmarshal(raw, &v); err != nil {
		t.Fatal(err)
	}
	return v
}

// fromJSON turns the vector JSON into codec values: {"$bin": hex} → []byte, integers → int64.
func fromJSON(t *testing.T, raw json.RawMessage) map[string]any {
	t.Helper()
	dec := json.NewDecoder(bytes.NewReader(raw))
	dec.UseNumber()
	var v any
	if err := dec.Decode(&v); err != nil {
		t.Fatal(err)
	}
	return convert(t, v).(map[string]any)
}

func convert(t *testing.T, v any) any {
	switch x := v.(type) {
	case map[string]any:
		if h, ok := x["$bin"].(string); ok && len(x) == 1 {
			b, err := hex.DecodeString(h)
			if err != nil {
				t.Fatal(err)
			}
			return b
		}
		out := map[string]any{}
		for k, e := range x {
			out[k] = convert(t, e)
		}
		return out
	case []any:
		out := make([]any, len(x))
		for i, e := range x {
			out[i] = convert(t, e)
		}
		return out
	case json.Number:
		n, err := x.Int64()
		if err != nil {
			t.Fatalf("non-integer number %s", x)
		}
		return n
	default:
		return v
	}
}

func parseID(t *testing.T, s string) [16]byte {
	t.Helper()
	var id [16]byte
	b, err := hex.DecodeString(strings.ReplaceAll(s, "-", ""))
	if err != nil || len(b) != 16 {
		t.Fatalf("bad uuid %s", s)
	}
	copy(id[:], b)
	return id
}

func TestEncodeMatchesEveryValidVector(t *testing.T) {
	v := loadVectors(t)
	for _, c := range v.Valid {
		t.Run(c.Name, func(t *testing.T) {
			got, err := Encode(Frame{Type: MessageType(c.Type), RequestID: parseID(t, c.RequestID), Payload: fromJSON(t, c.Payload)}, v.MaxPayload)
			if err != nil {
				t.Fatal(err)
			}
			if hex.EncodeToString(got) != c.Hex {
				t.Fatalf("encode mismatch\n got %x\nwant %s", got, c.Hex)
			}
		})
	}
}

func TestDecodeEveryValidVector(t *testing.T) {
	v := loadVectors(t)
	for _, c := range v.Valid {
		t.Run(c.Name, func(t *testing.T) {
			b, _ := hex.DecodeString(c.Hex)
			f, err := ReadFrame(bytes.NewReader(b), v.MaxPayload)
			if err != nil {
				t.Fatal(err)
			}
			if f.Type != MessageType(c.Type) || f.RequestID != parseID(t, c.RequestID) {
				t.Fatalf("header mismatch: %+v", f)
			}
			if want := fromJSON(t, c.Payload); !reflect.DeepEqual(normalize(f.Payload), want) {
				t.Fatalf("payload mismatch\n got %#v\nwant %#v", f.Payload, want)
			}
		})
	}
}

// normalize maps every decoded integer width to int64 for comparison with the JSON vectors.
func normalize(v any) any {
	switch x := v.(type) {
	case map[string]any:
		out := map[string]any{}
		for k, e := range x {
			out[k] = normalize(e)
		}
		return out
	case []any:
		out := make([]any, len(x))
		for i, e := range x {
			out[i] = normalize(e)
		}
		return out
	case int64:
		return x
	case uint64:
		return int64(x)
	default:
		return v
	}
}

func TestEveryInvalidVectorGivesItsErrorCode(t *testing.T) {
	v := loadVectors(t)
	for _, c := range v.Invalid {
		t.Run(c.Name, func(t *testing.T) {
			b, _ := hex.DecodeString(c.Hex)
			_, err := ReadFrame(bytes.NewReader(b), v.MaxPayload)
			var pe *ProtocolError
			if !errors.As(err, &pe) {
				t.Fatalf("want ProtocolError %s, got %v", c.Error, err)
			}
			if pe.Code != c.Error {
				t.Fatalf("code = %s, want %s (%s)", pe.Code, c.Error, pe.Message)
			}
		})
	}
}

func TestEncodeRefusesUnknownTypeAndOversizedPayload(t *testing.T) {
	if _, err := Encode(Frame{Type: 0x7F, Payload: map[string]any{}}, 1024); err == nil {
		t.Fatal("unknown type encoded")
	}
	if _, err := Encode(Frame{Type: Ping, Payload: map[string]any{"x": strings.Repeat("a", 2000)}}, 1024); err == nil {
		t.Fatal("oversized payload encoded")
	}
}
