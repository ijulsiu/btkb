package main

import (
	"net"
	"testing"
	"time"
)

const testCode = "0123-4567-89AB-CDEF"

func startServer(t *testing.T, r *recorder) *server {
	t.Helper()
	return startServerWith(t, r, 300*time.Millisecond, 300*time.Millisecond)
}

func startServerWith(t *testing.T, r *recorder, timeout, stall time.Duration) *server {
	t.Helper()
	t.Parallel()
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	s := newServer(l, testCode, newTypist(r), r)
	s.timeout, s.stall = timeout, stall
	go s.serve()
	t.Cleanup(func() { l.Close() })
	return s
}

func clientHandshake(c net.Conn, code string) (tx, rx *frameCipher, err error) {
	client, server, err := exchangeHello(c)
	if err != nil {
		return nil, nil, err
	}
	key := codeKey(code)
	return newCipher(key, "c2s", client, server), newCipher(key, "s2c", client, server), nil
}

func dial(t *testing.T, s *server, code string) (net.Conn, *frameCipher, *frameCipher) {
	t.Helper()
	c, err := net.Dial("tcp", s.listener.Addr().String())
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { c.Close() })
	c.SetDeadline(time.Now().Add(5 * time.Second))
	tx, rx, err := clientHandshake(c, code)
	if err != nil {
		t.Fatal(err)
	}
	return c, tx, rx
}

func waitFor(t *testing.T, r *recorder, want ...string) {
	t.Helper()
	var got []string
	for end := time.Now().Add(3 * time.Second); time.Now().Before(end); time.Sleep(5 * time.Millisecond) {
		got = append(got, r.take()...)
		if len(got) >= len(want) {
			break
		}
	}
	if len(got) != len(want) {
		t.Fatalf("got %v want %v", got, want)
	}
	for i := range want {
		if got[i] != want[i] {
			t.Fatalf("got %v want %v", got, want)
		}
	}
}

func TestReportsReachTheTypist(t *testing.T) {
	r := &recorder{}
	c, tx, rx := dial(t, startServer(t, r), testCode)
	if led, err := rx.read(c); err != nil || len(led) != 1 {
		t.Fatalf("no LED greeting: %v %v", led, err)
	}
	tx.write(c, report(0, 0x04))
	tx.write(c, report(0))
	waitFor(t, r, "+1E", "-1E")
}

func TestDroppedConnectionReleasesKeys(t *testing.T) {
	r := &recorder{}
	c, tx, _ := dial(t, startServer(t, r), testCode)
	tx.write(c, report(0, 0x04))
	waitFor(t, r, "+1E")
	c.Close()
	waitFor(t, r, "-1E")
}

func TestSilentPhoneReleasesKeys(t *testing.T) {
	r := &recorder{}
	c, tx, _ := dial(t, startServer(t, r), testCode)
	tx.write(c, report(0, 0x04))
	waitFor(t, r, "+1E")
	waitFor(t, r, "-1E")
}

func TestWrongCodeCannotType(t *testing.T) {
	r := &recorder{}
	c, tx, rx := dial(t, startServer(t, r), "ZZZZ-ZZZZ-ZZZZ-ZZZZ")
	if _, err := rx.read(c); err == nil {
		t.Error("phone must notice the wrong code")
	}
	tx.write(c, report(0, 0x04))
	time.Sleep(100 * time.Millisecond)
	expect(t, r)
}

func TestUnauthenticatedConnectionDoesNotDropTheActivePhone(t *testing.T) {
	r := &recorder{}
	s := startServer(t, r)
	c, tx, _ := dial(t, s, testCode)
	tx.write(c, report(0))
	_, bad, _ := dial(t, s, "ZZZZ-ZZZZ-ZZZZ-ZZZZ")
	_ = bad
	tx.write(c, report(0, 0x04))
	waitFor(t, r, "+1E")
}

func TestNewPhoneReplacesTheOldOne(t *testing.T) {
	r := &recorder{}
	s := startServer(t, r)
	c1, tx1, _ := dial(t, s, testCode)
	tx1.write(c1, report(0, 0x04))
	waitFor(t, r, "+1E")
	c2, tx2, _ := dial(t, s, testCode)
	tx2.write(c2, report(0, 0x05))
	waitFor(t, r, "-1E", "+30")
}

func TestStalledPhoneReleasesKeysButStaysConnected(t *testing.T) {
	r := &recorder{}
	s := startServerWith(t, r, 3*time.Second, 100*time.Millisecond)
	c, tx, _ := dial(t, s, testCode)
	tx.write(c, report(0, 0x2A))
	waitFor(t, r, "+0E")
	waitFor(t, r, "-0E")
	tx.write(c, report(0, 0x04))
	waitFor(t, r, "+1E")
}

func TestPhoneLearnsTheProtocolVersionFromTheHello(t *testing.T) {
	r := &recorder{}
	s := startServer(t, r)
	c, err := net.Dial("tcp", s.listener.Addr().String())
	if err != nil {
		t.Fatal(err)
	}
	defer c.Close()
	c.SetDeadline(time.Now().Add(2 * time.Second))
	hello := make([]byte, 5)
	if _, err := c.Read(hello); err != nil || string(hello) != "BTKB3" {
		t.Errorf("got %q %v", hello, err)
	}
}

func TestStatusFollowsTheConnection(t *testing.T) {
	r := &recorder{}
	s := startServer(t, r)
	if s.connected() {
		t.Error("connected before any phone")
	}
	c, tx, _ := dial(t, s, testCode)
	tx.write(c, report(0, 0x04))
	waitFor(t, r, "+1E")
	if !s.connected() {
		t.Error("not connected after a report")
	}
	c.Close()
	waitFor(t, r, "-1E")
	for end := time.Now().Add(time.Second); s.connected(); time.Sleep(time.Millisecond) {
		if time.Now().After(end) {
			t.Fatal("still connected")
		}
	}
}

func TestNewCodeLocksOutTheOldOne(t *testing.T) {
	r := &recorder{}
	s := startServer(t, r)
	c, tx, _ := dial(t, s, testCode)
	tx.write(c, report(0, 0x04))
	waitFor(t, r, "+1E")
	s.setCode("ZZZZ-ZZZZ-ZZZZ-ZZZZ")
	waitFor(t, r, "-1E")
	c2, _, rx2 := dial(t, s, testCode)
	if _, err := rx2.read(c2); err == nil {
		t.Error("old code still accepted")
	}
}

// WifiClientTest.kt on the phone sends and expects the same bytes.
func TestPingIsAnswered(t *testing.T) {
	r := &recorder{}
	s := startServer(t, r)
	c, tx, rx := dial(t, s, testCode)
	for _, id := range []byte{7, 8} {
		sent := time.Now()
		if err := tx.write(c, []byte{msgPing, id}); err != nil {
			t.Fatal(err)
		}
		for {
			msg, err := rx.read(c)
			if err != nil {
				t.Fatal(err)
			}
			if len(msg) == 1 {
				continue // the LEDs
			}
			if string(msg) != string([]byte{10, id}) {
				t.Errorf("% x", msg)
			}
			break
		}
		if took := time.Since(sent); took > 100*time.Millisecond {
			t.Errorf("answered after %v", took)
		}
	}
}
