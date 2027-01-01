package main

import (
	"encoding/binary"
	"math"
	"sync"
	"time"
)

// touchRefresh is how often a held touch is sent. Windows drops one that is not renewed
// within about 100 ms.
const touchRefresh = 10 * time.Millisecond

type touchPhase int

const (
	touchDown touchPhase = iota
	touchMove
	touchUp
)

// touchPoint is a place on the main screen: x and y from 0 to 1, plus an offset in
// screen heights, so that a circle stays round on every screen.
type touchPoint struct{ x, y, dx, dy float64 }

func (p touchPoint) pixel(width, height int32) (x, y int32) {
	w, h := float64(width), float64(height)
	clamp := func(v, size float64) int32 { return int32(math.Round(min(max(v, 0), size-1))) }
	return clamp(p.x*w+p.dx*h, w), clamp(p.y*h+p.dy*h, h)
}

func parseTouch(body []byte) touchPoint {
	part := func(i int) float64 { return float64(binary.BigEndian.Uint16(body[i:])) / math.MaxUint16 }
	signed := func(i int) float64 { return float64(int16(binary.BigEndian.Uint16(body[i:]))) / math.MaxInt16 }
	size := part(4)
	return touchPoint{x: part(0), y: part(2), dx: signed(6) * size, dy: signed(8) * size}
}

// finger is one touch on the screen. It lands in the middle of a joystick and is then
// dragged, because games read the direction from that movement.
type finger struct {
	out injector

	mu           sync.Mutex
	held         bool // the phone wants a touch
	down         bool // Windows has one
	target, last touchPoint
	timer        *time.Timer
}

func (f *finger) press(at touchPoint) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.target = at
	if f.held {
		return
	}
	f.held = true
	f.step()
}

// step sends one frame and plans the next. The caller holds the lock.
func (f *finger) step() {
	phase, at := touchMove, f.target
	if !f.down {
		phase, at = touchDown, touchPoint{x: f.target.x, y: f.target.y}
	}
	// After a refusal, Windows has dropped the touch, so the next step starts a new one.
	f.down = f.out.Touch(phase, at)
	f.last = at
	var timer *time.Timer
	timer = time.AfterFunc(touchRefresh, func() {
		f.mu.Lock()
		defer f.mu.Unlock()
		if f.held && f.timer == timer {
			f.step()
		}
	})
	f.timer = timer
}

func (f *finger) lift() {
	f.mu.Lock()
	defer f.mu.Unlock()
	if !f.held {
		return
	}
	f.held = false
	f.timer.Stop()
	if f.down {
		f.out.Touch(touchUp, f.last)
	}
	f.down = false
}
