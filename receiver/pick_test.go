package main

import (
	"testing"
	"time"
)

func (r *recorder) StartPick(picked func(x, y float64)) {
	r.add("pick")
	r.mu.Lock()
	r.picked = picked
	r.mu.Unlock()
}
func (r *recorder) StopPick() { r.add("stop picking") }

// WifiClientTest.kt on the phone reads the same answer.
func TestPickedPlaceReachesThePhone(t *testing.T) {
	r := &recorder{}
	s := startServer(t, r)
	c, tx, rx := dial(t, s, testCode)
	if err := tx.write(c, []byte{msgPick, 1}); err != nil {
		t.Fatal(err)
	}
	waitFor(t, r, "pick")
	r.mu.Lock()
	picked := r.picked
	r.mu.Unlock()
	picked(1, 0.25)
	c.SetReadDeadline(time.Now().Add(2 * time.Second))
	for {
		msg, err := rx.read(c)
		if err != nil {
			t.Fatal(err)
		}
		if len(msg) == 1 {
			continue // the LEDs
		}
		if string(msg) != "\xff\xff\x40\x00" {
			t.Errorf("% x", msg)
		}
		break
	}
}

func TestPickingEndsWithThePhone(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle([]byte{msgPick, 1})
	ty.Handle([]byte{msgPick, 1})
	ty.Release()
	ty.Release()
	ty.Handle([]byte{msgPick, 0})
	expect(t, r, "pick", "stop picking")
}
