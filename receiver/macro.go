package main

import (
	"encoding/binary"
	"time"
)

// macroPress is how long a macro holds each button.
const macroPress = 80 * time.Millisecond

const macroStepSize = 7

type macroStep struct {
	usage byte // 0 for a touch
	at    touchPoint
	wait  time.Duration
}

// macro presses its steps one after the other, until it is done or stopped.
type macro struct {
	repeats int // 0 for no end
	steps   []macroStep
	stopped chan struct{}
	down    *macroStep // the one being held
}

// parseMacro returns nil when a step is cut off or unknown.
func parseMacro(body []byte) *macro {
	if len(body) < 2 || (len(body)-2)%macroStepSize != 0 {
		return nil
	}
	m := &macro{repeats: int(binary.BigEndian.Uint16(body)), stopped: make(chan struct{})}
	for s := body[2:]; len(s) > 0; s = s[macroStepSize:] {
		if _, known := scanCodes[s[0]]; s[0] != 0 && !known {
			return nil
		}
		m.steps = append(m.steps, macroStep{
			usage: s[0],
			at:    touchPoint{x: part(s[1:]), y: part(s[3:])},
			wait:  time.Duration(binary.BigEndian.Uint16(s[5:])) * 10 * time.Millisecond,
		})
	}
	return m
}

// startMacro replaces the running macro. One without steps only stops it. The caller holds the lock.
func (t *typist) startMacro(body []byte) {
	m := parseMacro(body)
	if m == nil {
		return
	}
	if len(m.steps) == 0 || t.picking {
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
		for i := range m.steps {
			step := &m.steps[i]
			if !t.holdStep(m, step) || !m.sleep(macroPress) || !t.holdStep(m, nil) || !m.sleep(step.wait) {
				return
			}
		}
	}
	t.mu.Lock()
	defer t.mu.Unlock()
	if t.macro == m {
		t.stopMacro()
	}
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
	case step.usage != 0:
		t.send(step.usage, pressed)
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
