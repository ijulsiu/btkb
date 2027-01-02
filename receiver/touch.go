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

// shortestTouch keeps a quick tap on the screen for two pictures of a slow game.
const shortestTouch = 50 * time.Millisecond

// The fingers: the move pad, the phone's touch buttons 1 to 11, the camera pad, and the
// buttons 12 and 13, which came later (see buttonFinger), and the macro.
const (
	moveFinger   = 0
	cameraFinger = 12
	lastButton   = 13
	macroFinger  = 15
	fingers      = 16
)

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

// part reads a share of the screen, from 0 to 1.
func part(body []byte) float64 { return float64(binary.BigEndian.Uint16(body)) / math.MaxUint16 }

func parseTouch(body []byte) touchPoint {
	signed := func(i int) float64 { return float64(int16(binary.BigEndian.Uint16(body[i:]))) / math.MaxInt16 }
	size := part(body[4:])
	return touchPoint{x: part(body), y: part(body[2:]), dx: signed(6) * size, dy: signed(8) * size}
}

// fingerFrame is what one finger does in a frame.
type fingerFrame struct {
	id    int
	phase touchPhase
	at    touchPoint
}

// finger lands in the middle of its place and is then dragged, because games read a
// joystick's direction from that movement.
type finger struct {
	held         bool // the phone wants a touch
	down         bool // Windows has one
	landed       time.Time
	target, last touchPoint
}

func buttonFinger(button byte) int {
	if button >= cameraFinger {
		return int(button) + 1
	}
	return int(button)
}

// hand plays all fingers together: Windows wants each one that is down in every frame.
type hand struct {
	out injector

	mu      sync.Mutex
	fingers [fingers]finger
	timer   *time.Timer
}

func (h *hand) press(id int, at touchPoint) {
	h.mu.Lock()
	defer h.mu.Unlock()
	f := &h.fingers[id]
	if !f.held && f.down {
		h.step(true) // the last touch is still finishing
	}
	f.target = at
	if !f.held {
		f.held = true
		h.step(false)
	}
}

func (h *hand) lift(id int) {
	h.mu.Lock()
	defer h.mu.Unlock()
	if f := &h.fingers[id]; f.held {
		f.held = false
		h.step(false)
	}
}

// release lifts every finger of the phone at once. The macro goes on.
func (h *hand) release() {
	h.mu.Lock()
	defer h.mu.Unlock()
	for i := range h.fingers {
		if i != macroFinger {
			h.fingers[i].held = false
		}
	}
	h.step(true)
}

// step sends one frame and plans the next. With now, even a short touch ends.
// The caller holds the lock.
func (h *hand) step(now bool) {
	if h.timer != nil {
		h.timer.Stop()
		h.timer = nil
	}
	var frame []fingerFrame
	for id := range h.fingers {
		f := &h.fingers[id]
		switch {
		case f.held && !f.down:
			frame = append(frame, fingerFrame{id, touchDown, touchPoint{x: f.target.x, y: f.target.y}})
			f.landed = time.Now()
		case f.held:
			frame = append(frame, fingerFrame{id, touchMove, f.target})
		case f.down && !now && time.Since(f.landed) < shortestTouch:
			frame = append(frame, fingerFrame{id, touchMove, f.last})
		case f.down:
			frame = append(frame, fingerFrame{id, touchUp, f.last})
		}
	}
	if len(frame) == 0 {
		return
	}
	// After a refusal, Windows has dropped every touch, so the next step starts new ones.
	accepted := h.out.Touch(frame)
	busy := false
	for _, played := range frame {
		f := &h.fingers[played.id]
		f.down = accepted && played.phase != touchUp
		f.last = played.at
		busy = busy || f.held || f.down
	}
	if !busy {
		return
	}
	var timer *time.Timer
	timer = time.AfterFunc(touchRefresh, func() {
		h.mu.Lock()
		defer h.mu.Unlock()
		if h.timer == timer {
			h.step(false)
		}
	})
	h.timer = timer
}
