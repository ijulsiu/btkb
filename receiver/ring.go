package main

import (
	"encoding/binary"
	"math"
)

// ring moves or hides the circle that shows where the phone's move pad will touch.
// The caller holds the lock.
func (t *typist) ring(body []byte) {
	if body[0] == 0 {
		t.hideRing()
		return
	}
	part := func(i int) float64 { return float64(binary.BigEndian.Uint16(body[i:])) / math.MaxUint16 }
	t.ringShown = true
	t.out.ShowRing(touchPoint{x: part(1), y: part(3)}, part(5))
}

func (t *typist) hideRing() {
	if t.ringShown {
		t.ringShown = false
		t.out.HideRing()
	}
}
