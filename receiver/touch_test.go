package main

import (
	"fmt"
	"strings"
	"testing"
	"time"
)

// touchMessage holds one finger at the middle of the left half, pushed by dx, dy.
func touchMessage(down byte, dx, dy int16) []byte {
	return []byte{msgTouch, down, 0x40, 0, 0x80, 0, 0x20, 0, byte(uint16(dx) >> 8), byte(dx), byte(uint16(dy) >> 8), byte(dy)}
}

func (r *recorder) Touch(frame []fingerFrame) bool {
	r.mu.Lock()
	refused := r.refuseTouch > 0
	if refused {
		r.refuseTouch--
	}
	r.mu.Unlock()
	for _, f := range frame {
		name := "touch"
		if f.id > 0 {
			name = fmt.Sprintf("button %d", f.id)
		}
		event := map[touchPhase]string{touchDown: "down", touchMove: "move", touchUp: "up"}[f.phase]
		if refused {
			event = "refused " + event
		}
		r.add("%s %s %.2f %.2f %.3f %.3f", name, event, f.at.x, f.at.y, f.at.dx, f.at.dy)
	}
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
	time.Sleep(100 * time.Millisecond)
	ty.Handle(touchMessage(0, 0, 0))
	expectTouches(t, r,
		"touch down 0.25 0.50 0.000 0.000",
		"touch refused move 0.25 0.50 0.000 0.125",
		"touch down 0.25 0.50 0.000 0.000",
		"touch move 0.25 0.50 0.000 0.125",
		"touch up 0.25 0.50 0.000 0.125",
	)
}

// tapMessage holds or lifts button id at the middle of the right half.
// WifiProtocolTest.kt on the phone has the same layout.
func tapMessage(id, down byte) []byte { return []byte{msgTap, id, down, 0xC0, 0, 0x80, 0} }

// landings drops the moves, which only keep a touch alive.
func landings(events []string) (out []string) {
	for _, e := range events {
		if !strings.Contains(e, " move ") {
			out = append(out, e)
		}
	}
	return out
}

func TestButtonTouchesWhileWalking(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(touchMessage(1, 32767, 0))
	time.Sleep(50 * time.Millisecond)
	ty.Handle(tapMessage(3, 1))
	time.Sleep(60 * time.Millisecond)
	ty.Handle(tapMessage(3, 0))
	time.Sleep(60 * time.Millisecond)
	ty.Handle(touchMessage(0, 0, 0))
	got := strings.Join(landings(r.take()), ", ")
	if want := "touch down 0.25 0.50 0.000 0.000, button 3 down 0.75 0.50 0.000 0.000, " +
		"button 3 up 0.75 0.50 0.000 0.000, touch up 0.25 0.50 0.125 0.000"; got != want {
		t.Errorf("got  %s\nwant %s", got, want)
	}
}

// Games look at the screen once per picture and would miss a shorter tap.
func TestQuickTapStaysLongEnough(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	start := time.Now()
	ty.Handle(tapMessage(1, 1))
	ty.Handle(tapMessage(1, 0))
	if got := landings(r.take()); len(got) != 1 {
		t.Fatalf("right after the tap: %q", got)
	}
	for len(landings(r.take())) == 0 {
		if time.Since(start) > time.Second {
			t.Fatal("never lifted")
		}
		time.Sleep(time.Millisecond)
	}
	if held := time.Since(start); held < shortestTouch {
		t.Errorf("held for %v only", held)
	}
	time.Sleep(50 * time.Millisecond)
	expect(t, r)
}

func TestTwoQuickTapsStayTwo(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	for range 2 {
		ty.Handle(tapMessage(1, 1))
		ty.Handle(tapMessage(1, 0))
	}
	time.Sleep(100 * time.Millisecond)
	got := strings.Join(landings(r.take()), ", ")
	down, up := "button 1 down 0.75 0.50 0.000 0.000", "button 1 up 0.75 0.50 0.000 0.000"
	if want := strings.Join([]string{down, up, down, up}, ", "); got != want {
		t.Errorf("got  %s\nwant %s", got, want)
	}
}

func TestReleaseLiftsEveryFinger(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(touchMessage(1, 0, 0))
	ty.Handle(tapMessage(11, 1))
	r.take()
	ty.Release()
	if got := strings.Join(landings(r.take()), ", "); got != "touch up 0.25 0.50 0.000 0.000, button 11 up 0.75 0.50 0.000 0.000" {
		t.Error(got)
	}
}

func TestCameraPadIsAFingerOfItsOwn(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(touchMessage(1, 0, 0))
	camera := touchMessage(1, 0, 32767)
	camera[0], camera[2] = msgCamera, 0xC0
	ty.Handle(camera)
	time.Sleep(70 * time.Millisecond)
	camera[1] = 0
	ty.Handle(camera)
	got := strings.Join(landings(r.take()), ", ")
	if want := "touch down 0.25 0.50 0.000 0.000, button 12 down 0.75 0.50 0.000 0.000, button 12 up 0.75 0.50 0.000 0.125"; got != want {
		t.Errorf("got  %s\nwant %s", got, want)
	}
	ty.Release()
}

func TestUnknownButtonIsIgnored(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(tapMessage(0, 1))
	ty.Handle(tapMessage(14, 1))
	expect(t, r)
}

// The volume keys are buttons 12 and 13, and must not share a finger with the camera pad.
func TestVolumeKeysTouchWhileTheCameraTurns(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle([]byte{msgCamera, 1, 0x40, 0, 0x40, 0, 0x20, 0, 0, 0, 0, 0})
	ty.Handle(tapMessage(12, 1))
	ty.Handle(tapMessage(13, 1))
	ty.Handle(tapMessage(12, 0))
	ty.Handle(tapMessage(13, 0))
	time.Sleep(100 * time.Millisecond)
	downs, ups := 0, 0
	for _, e := range landings(r.take()) {
		if strings.Contains(e, " down ") {
			downs++
		} else if strings.Contains(e, " up ") {
			ups++
		}
	}
	if downs != 3 || ups != 2 {
		t.Errorf("%d down, %d up", downs, ups)
	}
	ty.Release()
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
