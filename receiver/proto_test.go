package main

import (
	"bytes"
	"encoding/hex"
	"testing"
)

func seq(start byte) []byte {
	b := make([]byte, nonceSize)
	for i := range b {
		b[i] = start + byte(i)
	}
	return b
}

func TestCodeIsReadLeniently(t *testing.T) {
	want := codeKey("0123-4567-89AB-CDEF")
	for _, typed := range []string{"0123456789abcdef", " o123 4567 89ab cdef ", "0I23-4567-89AB-CDEF", "0l23-4567-89AB-CDEF"} {
		if codeKey(typed) != want {
			t.Errorf("%q gave a different key", typed)
		}
	}
	if codeKey("0123-4567-89AB-CDEG") == want {
		t.Error("a different code gave the same key")
	}
}

func TestNewCodeHasEightyRandomBits(t *testing.T) {
	a, b := newCode(), newCode()
	if a == b {
		t.Error("codes repeat")
	}
	if len(a) != 19 || len(normalizeCode(a)) != 16 {
		t.Errorf("unexpected shape %q", a)
	}
}

func TestFramesRoundTrip(t *testing.T) {
	key := codeKey("0123-4567-89AB-CDEF")
	tx := newCipher(key, "c2s", seq(0), seq(100))
	rx := newCipher(key, "c2s", seq(0), seq(100))
	var wire bytes.Buffer
	for i := byte(0); i < 3; i++ {
		if err := tx.write(&wire, []byte{i, 0, 4}); err != nil {
			t.Fatal(err)
		}
	}
	for i := byte(0); i < 3; i++ {
		got, err := rx.read(&wire)
		if err != nil || !bytes.Equal(got, []byte{i, 0, 4}) {
			t.Fatalf("frame %d: %v %v", i, got, err)
		}
	}
}

func TestReplayedFrameIsRejected(t *testing.T) {
	key := codeKey("0123-4567-89AB-CDEF")
	var wire bytes.Buffer
	newCipher(key, "c2s", seq(0), seq(100)).write(&wire, []byte{1})
	twice := bytes.NewReader(append(append([]byte{}, wire.Bytes()...), wire.Bytes()...))
	rx := newCipher(key, "c2s", seq(0), seq(100))
	if _, err := rx.read(twice); err != nil {
		t.Fatal(err)
	}
	if _, err := rx.read(twice); err == nil {
		t.Error("replay accepted")
	}
}

func TestWrongKeyDirectionOrSessionIsRejected(t *testing.T) {
	key := codeKey("0123-4567-89AB-CDEF")
	for name, rx := range map[string]*frameCipher{
		"code":      newCipher(codeKey("ZZZZ-4567-89AB-CDEF"), "c2s", seq(0), seq(100)),
		"direction": newCipher(key, "s2c", seq(0), seq(100)),
		"session":   newCipher(key, "c2s", seq(0), seq(101)),
	} {
		var wire bytes.Buffer
		newCipher(key, "c2s", seq(0), seq(100)).write(&wire, []byte{1})
		if _, err := rx.read(&wire); err == nil {
			t.Errorf("wrong %s accepted", name)
		}
	}
}

// The Android test WifiProtocolTest checks the same bytes.
func TestWireFormatMatchesAndroid(t *testing.T) {
	c := newCipher(codeKey("0123-4567-89AB-CDEF"), "c2s", seq(0), seq(100))
	var wire bytes.Buffer
	c.write(&wire, []byte{msgKeys, 2, 0, 4, 0, 0, 0, 0, 0})
	c.write(&wire, []byte{msgText, 0xC3, 0xA9})
	if got := hex.EncodeToString(wire.Bytes()); got != wireVector {
		t.Errorf("got %s", got)
	}
}

const wireVector = "19cb96812ed331e5dcb716894d77564912cf593cf38108bc2798" +
	"13f7eb338fc7208ca36918e0b9fd860eb3849bbc"
