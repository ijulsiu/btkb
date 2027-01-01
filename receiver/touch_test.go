package main

import (
	"strings"
	"testing"
	"time"
)

// touchMessage holds one finger at the middle of the left half, pushed by dx, dy.
func touchMessage(down byte, dx, dy int16) []byte {
	return []byte{msgTouch, down, 0x40, 0, 0x80, 0, 0x20, 0, byte(uint16(dx) >> 8), byte(dx), byte(uint16(dy) >> 8), byte(dy)}
}

func (r *recorder) Touch(phase touchPhase, at touchPoint) bool {
	event := map[touchPhase]string{touchDown: "down", touchMove: "move", touchUp: "up"}[phase]
	r.mu.Lock()
	refused := r.refuseTouch > 0
	if refused {
		r.refuseTouch--
		event = "refused " + event
	}
	r.mu.Unlock()
	r.add("touch %s %.2f %.2f %.3f %.3f", event, at.x, at.y, at.dx, at.dy)
	return !refused
}

// distinct drops the repeats that keep a touch alive.
func distinct(events []string) (out []string) {
	for _, e := range events {
		if len(out) == 0 || out[len(out)-1] != e {
			out = append(out, e)
		}
	}
	return out
}

func expectTouches(t *testing.T, r *recorder, want ...string) {
	t.Helper()
	if got := distinct(r.take()); strings.Join(got, ", ") != strings.Join(want, ", ") {
		t.Errorf("got  %q\nwant %q", got, want)
	}
}

func TestTouchStartsInTheMiddleAndIsDragged(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(touchMessage(1, 32767, 0))
	time.Sleep(50 * time.Millisecond)
	ty.Handle(touchMessage(1, 0, -32767))
	time.Sleep(50 * time.Millisecond)
	ty.Handle(touchMessage(0, 0, 0))
	expectTouches(t, r,
		"touch down 0.25 0.50 0.000 0.000",
		"touch move 0.25 0.50 0.125 0.000",
		"touch move 0.25 0.50 0.000 -0.125",
		"touch up 0.25 0.50 0.000 -0.125",
	)
}

func TestHeldTouchIsRefreshedBeforeWindowsDropsIt(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(touchMessage(1, 32767, 0))
	time.Sleep(300 * time.Millisecond)
	if n := len(r.take()); n < 6 {
		t.Errorf("only %d frames in 300 ms", n)
	}
	ty.Release()
	r.take()
	time.Sleep(50 * time.Millisecond)
	expect(t, r)
}

func TestReleaseLiftsTheTouchOnce(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(touchMessage(1, 0, 0))
	ty.Release()
	ty.Release()
	expectTouches(t, r, "touch down 0.25 0.50 0.000 0.000", "touch up 0.25 0.50 0.000 0.000")
}

func TestTouchRefusedByWindowsStartsAgain(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(touchMessage(1, 0, 32767))
	r.mu.Lock()
	r.refuseTouch = 1
	r.mu.Unlock()
	time.Sleep(60 * time.Millisecond)
	ty.Handle(touchMessage(0, 0, 0))
	expectTouches(t, r,
		"touch down 0.25 0.50 0.000 0.000",
		"touch refused move 0.25 0.50 0.000 0.125",
		"touch down 0.25 0.50 0.000 0.000",
		"touch move 0.25 0.50 0.000 0.125",
		"touch up 0.25 0.50 0.000 0.125",
	)
}

func TestTouchPixelsStayOnTheScreen(t *testing.T) {
	for _, c := range []struct {
		at   touchPoint
		x, y int32
	}{
		{touchPoint{x: 0.5, y: 0.5}, 960, 540},
		{touchPoint{x: 0.5, y: 0.5, dx: 0.1, dy: -0.1}, 1068, 432},
		{touchPoint{x: 0, y: 1, dx: -0.3, dy: 0.3}, 0, 1079},
		{touchPoint{x: 1, y: 0, dx: 0.3, dy: -0.3}, 1919, 0},
	} {
		if x, y := c.at.pixel(1920, 1080); x != c.x || y != c.y {
			t.Errorf("%+v: got %d,%d want %d,%d", c.at, x, y, c.x, c.y)
		}
	}
}
