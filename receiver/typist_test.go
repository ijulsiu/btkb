package main

import (
	"fmt"
	"reflect"
	"sync"
	"testing"
	"time"
)

type recorder struct {
	mu     sync.Mutex
	events []string
}

func (r *recorder) Key(scan uint16, extended, down bool) {
	r.mu.Lock()
	defer r.mu.Unlock()
	s := fmt.Sprintf("%02X", scan)
	if extended {
		s = "E0" + s
	}
	if down {
		s = "+" + s
	} else {
		s = "-" + s
	}
	r.events = append(r.events, s)
}
func (r *recorder) LEDs() byte { return 0 }
func (r *recorder) take() []string {
	r.mu.Lock()
	defer r.mu.Unlock()
	e := r.events
	r.events = nil
	return e
}

func expect(t *testing.T, r *recorder, want ...string) {
	t.Helper()
	if got := r.take(); !reflect.DeepEqual(got, want) {
		t.Errorf("got %v want %v", got, want)
	}
}

func report(mods byte, keys ...byte) []byte {
	r := make([]byte, 8)
	r[0] = mods
	copy(r[2:], keys)
	return r
}

func TestPressAndRelease(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Apply(report(0, 0x04))
	expect(t, r, "+1E")
	ty.Apply(report(0))
	expect(t, r, "-1E")
}

func TestModifierGoesDownBeforeKeyAndUpAfter(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Apply(report(2, 0x04))
	expect(t, r, "+2A", "+1E")
	ty.Apply(report(0))
	expect(t, r, "-1E", "-2A")
}

func TestUnchangedReportSendsNothing(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Apply(report(0, 0x04))
	r.take()
	ty.Apply(report(0, 0x04))
	expect(t, r)
}

func TestReorderedKeysSendNothing(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Apply(report(0, 0x04, 0x05))
	r.take()
	ty.Apply(report(0, 0x05))
	expect(t, r, "-1E")
}

func TestExtendedKeys(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Apply(report(0x08, 0x50))
	expect(t, r, "+E05B", "+E04B")
}

func TestReleaseLetsGoOfEverything(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Apply(report(1, 0x04))
	r.take()
	ty.Release()
	expect(t, r, "-1E", "-1D")
}

func TestMalformedReportIsIgnored(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Apply([]byte{1, 2})
	expect(t, r)
}

func TestHeldKeyRepeatsUntilReleased(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.delay, ty.interval = 20*time.Millisecond, 10*time.Millisecond
	ty.Apply(report(0, 0x04))
	time.Sleep(100 * time.Millisecond)
	ty.Apply(report(0))
	got := r.take()
	if len(got) < 4 || got[len(got)-1] != "-1E" || got[len(got)-2] != "+1E" {
		t.Errorf("no repeat: %v", got)
	}
	time.Sleep(50 * time.Millisecond)
	expect(t, r)
}

func TestEveryKeyOnThePhoneHasAScanCode(t *testing.T) {
	usages := []byte{0x65}
	for u := byte(0x04); u <= 0x46; u++ {
		if u != 0x32 { // non-US key, not on the phone layout
			usages = append(usages, u)
		}
	}
	for u := byte(0x49); u <= 0x52; u++ {
		usages = append(usages, u)
	}
	for u := byte(0xE0); u <= 0xE7; u++ {
		usages = append(usages, u)
	}
	seen := map[scanCode]byte{}
	for _, u := range usages {
		sc, ok := scanCodes[u]
		if !ok {
			t.Errorf("usage %02X missing", u)
		}
		if other, dup := seen[sc]; dup {
			t.Errorf("usages %02X and %02X share a scan code", u, other)
		}
		seen[sc] = u
	}
}
