package main

import (
	"encoding/binary"
	"math"
	"time"
)

// macroPress is how long a macro holds each button.
const macroPress = 80 * time.Millisecond

// macroMove is the first of eight directions: up, and then clockwise.
const macroMove = 0xF0

// macroGroup begins a group of steps, which repeats by itself.
const macroGroup = 0xF8

// stick is the game's joystick. Without a size, W, A, S and D move instead.
type stick struct{ x, y, size float64 }

const macroStepSize = 7

type macroStep struct {
	keys []byte // none for a touch
	at   touchPoint
	hold time.Duration
	wait time.Duration
}

// move returns the step for a direction in eighths of a turn.
func (s stick) move(direction byte) macroStep {
	sin, cos := math.Sincos(float64(direction) * math.Pi / 4)
	if s.size > 0 {
		return macroStep{at: touchPoint{x: s.x, y: s.y, dx: sin * s.size, dy: -cos * s.size}}
	}
	var keys []byte
	for _, k := range []struct {
		usage byte
		on    bool
	}{{0x1A, cos > 0.5}, {0x04, sin < -0.5}, {0x16, cos < -0.5}, {0x07, sin > 0.5}} { // W A S D
		if k.on {
			keys = append(keys, k.usage)
		}
	}
	return macroStep{keys: keys}
}

type stepGroup struct {
	repeats int
	steps   []macroStep
}

// macro plays its groups one after the other, until it is done or stopped.
type macro struct {
	repeats int // 0 for no end
	groups  []stepGroup
	stopped chan struct{}
	down    *macroStep // the one being held
}

// parseMacro returns nil when a step is cut off or unknown. Steps before any group play once.
func parseMacro(body []byte, stick stick) *macro {
	if len(body) < 2 || (len(body)-2)%macroStepSize != 0 {
		return nil
	}
	m := &macro{repeats: int(binary.BigEndian.Uint16(body)), stopped: make(chan struct{})}
	group := stepGroup{repeats: 1}
	endGroup := func() {
		if len(group.steps) > 0 {
			m.groups = append(m.groups, group)
		}
	}
	for s := body[2:]; len(s) > 0; s = s[macroStepSize:] {
		if s[0] == macroGroup {
			endGroup()
			group = stepGroup{repeats: int(binary.BigEndian.Uint16(s[1:]))}
			if group.repeats == 0 {
				return nil
			}
			continue
		}
		duration := func(at int) time.Duration {
			return time.Duration(binary.BigEndian.Uint16(s[at:])) * 10 * time.Millisecond
		}
		var step macroStep
		if s[0] >= macroMove && s[0] < macroMove+8 {
			step = stick.move(s[0] - macroMove)
			step.hold = duration(1)
		} else {
			step = macroStep{at: touchPoint{x: part(s[1:]), y: part(s[3:])}, hold: macroPress}
			if s[0] != 0 {
				if _, known := scanCodes[s[0]]; !known {
					return nil
				}
				step.keys = []byte{s[0]}
			}
		}
		step.wait = duration(5)
		group.steps = append(group.steps, step)
	}
	endGroup()
	return m
}

// startMacro replaces the running macro. One without steps only stops it. The caller holds the lock.
func (t *typist) startMacro(body []byte) {
	m := parseMacro(body, t.stick)
	if m == nil {
		return
	}
	if len(m.groups) == 0 || t.picking {
		t.stopMacro()
		return
	}
	t.endMacro()
	t.macro = m
	t.tellMacro()
	go t.playMacro(m)
}

func (t *typist) playMacro(m *macro) {
	for n := 0; m.repeats == 0 || n < m.repeats; n++ {
		for _, g := range m.groups {
			for range g.repeats {
				if !t.playSteps(m, g.steps) {
					return
				}
			}
		}
	}
	t.mu.Lock()
	defer t.mu.Unlock()
	if t.macro == m {
		t.stopMacro()
	}
}

// playSteps returns false when the macro was stopped meanwhile.
func (t *typist) playSteps(m *macro, steps []macroStep) bool {
	for i := range steps {
		step := &steps[i]
		if !t.holdStep(m, step) || !m.sleep(step.hold) || !t.holdStep(m, nil) || !m.sleep(step.wait) {
			return false
		}
	}
	return true
}

// sleep returns false when the macro was stopped meanwhile.
func (m *macro) sleep(d time.Duration) bool {
	timer := time.NewTimer(d)
	defer timer.Stop()
	select {
	case <-timer.C:
		return true
	case <-m.stopped:
		return false
	}
}

// holdStep presses step, or lets go of the last one when step is nil. It returns false when
// the macro was stopped.
func (t *typist) holdStep(m *macro, step *macroStep) bool {
	t.mu.Lock()
	defer t.mu.Unlock()
	if t.macro != m {
		return false
	}
	t.setStep(m, step)
	return true
}

// setStep does that for a caller who holds the lock.
func (t *typist) setStep(m *macro, step *macroStep) {
	was := m.down
	m.down = step
	pressed := step != nil
	if !pressed {
		step = was
	}
	switch {
	case step == nil:
	case len(step.keys) > 0:
		for _, k := range step.keys {
			t.send(k, pressed)
		}
	case pressed:
		t.hand.press(macroFinger, step.at)
	default:
		t.hand.lift(macroFinger)
	}
}

// endMacro stops the macro without telling the phone. The caller holds the lock.
func (t *typist) endMacro() {
	if t.macro == nil {
		return
	}
	t.setStep(t.macro, nil)
	close(t.macro.stopped)
	t.macro = nil
}

// stopMacro needs a caller who holds the lock.
func (t *typist) stopMacro() {
	if t.macro != nil {
		t.endMacro()
		t.tellMacro()
	}
}

func (t *typist) StopMacro() {
	t.mu.Lock()
	defer t.mu.Unlock()
	t.stopMacro()
}

func (t *typist) macroRunning() bool {
	t.mu.Lock()
	defer t.mu.Unlock()
	return t.macro != nil
}

// tellMacro tells the phone whether a macro runs. The caller holds the lock.
func (t *typist) tellMacro() {
	if t.answer == nil {
		return
	}
	running := byte(0)
	if t.macro != nil {
		running = 1
	}
	t.answer([]byte{msgMacro, running})
}
