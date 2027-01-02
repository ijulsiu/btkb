package main

import (
	"encoding/binary"
	"math"
)

// pick starts or stops asking for a place on this PC's screen. The caller holds the lock.
func (t *typist) pick(on bool) {
	if on == t.picking {
		return
	}
	t.picking = on
	if on {
		t.stopMacro() // it would tap the place instead of the user
		t.out.StartPick(t.picked)
	} else {
		t.out.StopPick()
	}
}

// picked tells the phone which place was tapped.
func (t *typist) picked(x, y float64) {
	t.mu.Lock()
	defer t.mu.Unlock()
	if !t.picking {
		return
	}
	t.picking = false
	if t.answer != nil {
		msg := binary.BigEndian.AppendUint16(nil, uint16(math.Round(x*65535)))
		t.answer(binary.BigEndian.AppendUint16(msg, uint16(math.Round(y*65535))))
	}
}

// answerTo sends answers to a newly connected phone from now on.
func (t *typist) answerTo(answer func(msg []byte)) {
	t.mu.Lock()
	defer t.mu.Unlock()
	t.answer = answer
}
