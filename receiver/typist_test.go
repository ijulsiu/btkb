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

	refuseTouch int
	picked      func(x, y float64)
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
func (r *recorder) add(format string, args ...any) {
	r.mu.Lock()
	defer r.mu.Unlock()
	r.events = append(r.events, fmt.Sprintf(format, args...))
}
func (r *recorder) Button(index int, down bool)       { r.add("button %d %t", index, down) }
func (r *recorder) Move(dx, dy int)                   { r.add("move %d %d", dx, dy) }
func (r *recorder) Wheel(amount int, horizontal bool) { r.add("wheel %d %t", amount, horizontal) }
func (r *recorder) Media(usage uint16)                { r.add("media %X", usage) }
func (r *recorder) Text(text string)                  { r.add("text %s", text) }
func (r *recorder) LEDs() byte                        { return 0 }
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
	r := make([]byte, 9)
	r[0] = msgKeys
	r[1] = mods
	copy(r[3:], keys)
	return r
}

func TestPressAndRelease(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(report(0, 0x04))
	expect(t, r, "+1E")
	ty.Handle(report(0))
	expect(t, r, "-1E")
}

func TestModifierGoesDownBeforeKeyAndUpAfter(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(report(2, 0x04))
	expect(t, r, "+2A", "+1E")
	ty.Handle(report(0))
	expect(t, r, "-1E", "-2A")
}

func TestUnchangedReportSendsNothing(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(report(0, 0x04))
	r.take()
	ty.Handle(report(0, 0x04))
	expect(t, r)
}

func TestReorderedKeysSendNothing(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(report(0, 0x04, 0x05))
	r.take()
	ty.Handle(report(0, 0x05))
	expect(t, r, "-1E")
}

func TestExtendedKeys(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(report(0x08, 0x50))
	expect(t, r, "+E05B", "+E04B")
}

func TestReleaseLetsGoOfEverything(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(report(1, 0x04))
	r.take()
	ty.Release()
	expect(t, r, "-1E", "-1D")
}

func TestMalformedReportIsIgnored(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	for _, msg := range [][]byte{nil, {}, {msgKeys}, {msgKeys, 1, 2}, {msgMouse, 1}, {msgMedia, 1}, {msgText}, {msgText, 0xFF}, {99, 1, 2}} {
		ty.Handle(msg)
		expect(t, r)
	}
}

func TestHeldKeyRepeatsUntilReleased(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.delay, ty.interval = 20*time.Millisecond, 10*time.Millisecond
	ty.Handle(report(0, 0x04))
	time.Sleep(100 * time.Millisecond)
	ty.Handle(report(0))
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

func mouse(buttons byte, dx, dy, wheel, hwheel int16) []byte {
	m := []byte{msgMouse, buttons}
	for _, v := range []int16{dx, dy, wheel, hwheel} {
		m = append(m, byte(uint16(v)>>8), byte(v))
	}
	return m
}

func TestMouseMovesAndScrolls(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(mouse(0, 5, -300, 0, 0))
	expect(t, r, "move 5 -300")
	ty.Handle(mouse(0, 0, 0, -120, 40))
	expect(t, r, "wheel -120 false", "wheel 40 true")
}

func TestMouseButtonsFollowTheirState(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(mouse(1, 0, 0, 0, 0))
	ty.Handle(mouse(1, 2, 2, 0, 0))
	ty.Handle(mouse(2, 0, 0, 0, 0))
	expect(t, r, "button 0 true", "move 2 2", "button 0 false", "button 1 true")
}

func TestReleaseLetsGoOfMouseButtons(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(mouse(1, 0, 0, 0, 0))
	r.take()
	ty.Release()
	expect(t, r, "button 0 false")
	ty.Release()
	expect(t, r)
}

func TestTextAndMediaPassThrough(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(append([]byte{msgText}, "héllo 😀"...))
	ty.Handle([]byte{msgMedia, 0x00, 0xE9})
	expect(t, r, "text héllo 😀", "media E9")
}
