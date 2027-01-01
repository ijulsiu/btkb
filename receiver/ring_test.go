package main

import "testing"

func (r *recorder) ShowRing(at touchPoint, size float64) {
	r.add("ring %.2f %.2f %.3f", at.x, at.y, size)
}
func (r *recorder) HideRing() { r.add("no ring") }

// WifiProtocolTest.kt on the phone has the same layout.
func ringMessage(shown byte) []byte { return []byte{msgRing, shown, 0x40, 0, 0x80, 0, 0x20, 0} }

func TestRingFollowsThePhone(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(ringMessage(1))
	ty.Handle(ringMessage(0))
	expect(t, r, "ring 0.25 0.50 0.125", "no ring")
}

func TestRingGoesAwayWithThePhone(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Release()
	expect(t, r)
	ty.Handle(ringMessage(1))
	ty.Release()
	ty.Release()
	expect(t, r, "ring 0.25 0.50 0.125", "no ring")
}
