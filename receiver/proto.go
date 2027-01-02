package main

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"encoding/binary"
	"errors"
	"io"
	"net"
	"strings"
)

// Wire format, all over one TCP connection:
//
//	hello:  magic + 16 random bytes, sent by both sides
//	frames: 1 length byte + AES-256-GCM ciphertext, nonce = frame counter
//
// Inside a frame from the phone, the first byte is the message type. Integers are
// big endian:
//
//	msgKeys:  modifier bits, reserved byte, 6 HID usages
//	msgMouse: button bits, then int16 dx, dy, wheel, horizontal wheel (1/120 notch)
//	msgMedia: uint16 usage from the HID consumer page
//	msgText:  UTF-8 text
//	msgTouch: 1 to hold or 0 to lift, then uint16 x, y (65535 = the far edge of the screen)
//	          and size (65535 = the screen's height), then int16 dx, dy (32767 = size)
//	msgRing:  1 to show or 0 to hide, then x, y and size as in msgTouch. Shows where
//	          the phone will touch while that place is being chosen
//	msgTap:   number of a touch button from 1, 1 to hold or 0 to lift, then x and y as in
//	          msgTouch
//	msgCamera: like msgTouch, with a second finger
//	msgPick:  1 to ask for a tap on the PC's screen, 0 to stop asking. The PC answers with
//	          the place, as uint16 x and y
//	msgPing:  a byte that the PC sends back at once, with the same type in front
//	msgMacro: uint16 how often to repeat (0 = until stopped), then up to 33 steps: a HID usage,
//	          or 0 for a touch, uint16 x and y as in msgTouch, and uint16 the wait after it
//	          in 10 ms. No steps stop the macro. The PC plays it without the phone. A single
//	          byte asks for the state. The PC answers with the type and 1 while one runs,
//	          and again whenever that changes. Instead of a usage, 0xF0 to 0xF7 move up and then
//	          clockwise in eighths of a turn. Such a step has the time to hold, in 10 ms, for x.
//	          0xF8 is no step: it begins a group, which repeats x times before the next one
//	msgMacroPlace: x, y and size as in msgTouch of the joystick that later macros move, or a
//	          size of 0 for the keys W, A, S and D. A single byte asks what macros can do.
//	          The PC answers with the type and 2. Before 1.11 that was 1: no groups
//
// Frames to the phone hold one byte, the HID keyboard LEDs.
//
// Keys come from the pairing code and both random values, so frames cannot be
// replayed in another connection. The code carries 80 random bits, which is too
// many to guess offline from captured traffic.
const (
	port         = 47800
	nonceSize    = 16
	codeAlphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
)

const (
	msgKeys   = 1
	msgMouse  = 2
	msgMedia  = 3
	msgText   = 4
	msgTouch  = 5
	msgRing   = 6
	msgTap    = 7
	msgCamera = 8
	msgPick   = 9
	msgPing   = 10
	msgMacro  = 11

	msgMacroPlace = 12
)

var magic = []byte("BTKB3")

// normalizeCode accepts lower case, any separators, and O, I, L typed for 0, 1, 1.
func normalizeCode(code string) string {
	code = strings.NewReplacer("O", "0", "I", "1", "L", "1").Replace(strings.ToUpper(code))
	return strings.Map(func(r rune) rune {
		if strings.ContainsRune(codeAlphabet, r) {
			return r
		}
		return -1
	}, code)
}

func codeKey(code string) [32]byte {
	return sha256.Sum256([]byte("btkb-v1" + normalizeCode(code)))
}

func newCode() string {
	raw := make([]byte, 16)
	rand.Read(raw)
	var b strings.Builder
	for i, v := range raw {
		if i > 0 && i%4 == 0 {
			b.WriteByte('-')
		}
		b.WriteByte(codeAlphabet[v%32])
	}
	return b.String()
}

// frameCipher protects one direction of one connection. Not safe for concurrent use.
type frameCipher struct {
	aead    cipher.AEAD
	counter uint64
}

func newCipher(key [32]byte, direction string, clientNonce, serverNonce []byte) *frameCipher {
	mac := hmac.New(sha256.New, key[:])
	mac.Write([]byte(direction))
	mac.Write(clientNonce)
	mac.Write(serverNonce)
	block, err := aes.NewCipher(mac.Sum(nil))
	if err != nil {
		panic(err)
	}
	aead, err := cipher.NewGCM(block)
	if err != nil {
		panic(err)
	}
	return &frameCipher{aead: aead}
}

func (c *frameCipher) nextNonce() []byte {
	n := make([]byte, 12)
	binary.BigEndian.PutUint64(n[4:], c.counter)
	c.counter++
	return n
}

func (c *frameCipher) write(w io.Writer, plain []byte) error {
	frame := []byte{byte(len(plain) + c.aead.Overhead())}
	_, err := w.Write(c.aead.Seal(frame, c.nextNonce(), plain, nil))
	return err
}

func (c *frameCipher) read(r io.Reader) ([]byte, error) {
	var size [1]byte
	if _, err := io.ReadFull(r, size[:]); err != nil {
		return nil, err
	}
	sealed := make([]byte, size[0])
	if _, err := io.ReadFull(r, sealed); err != nil {
		return nil, err
	}
	return c.aead.Open(nil, c.nextNonce(), sealed, nil)
}

// exchangeHello sends our random value and returns both.
func exchangeHello(c net.Conn) (ours, theirs []byte, err error) {
	ours = make([]byte, nonceSize)
	rand.Read(ours)
	if _, err = c.Write(append(append([]byte{}, magic...), ours...)); err != nil {
		return nil, nil, err
	}
	hello := make([]byte, len(magic)+nonceSize)
	if _, err = io.ReadFull(c, hello); err != nil {
		return nil, nil, err
	}
	if string(hello[:len(magic)]) != string(magic) {
		return nil, nil, errors.New("not a BTKB phone")
	}
	return ours, hello[len(magic):], nil
}

func serverHandshake(c net.Conn, key [32]byte) (tx, rx *frameCipher, err error) {
	server, client, err := exchangeHello(c)
	if err != nil {
		return nil, nil, err
	}
	return newCipher(key, "s2c", client, server), newCipher(key, "c2s", client, server), nil
}
