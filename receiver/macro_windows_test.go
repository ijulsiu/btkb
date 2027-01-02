package main

import (
	"os"
	"testing"
	"time"
)

// This needs a desktop and real Windows, like TestWindowsDeliversTheTouch.
func TestWindowsDeliversTheMacroWithoutThePhone(t *testing.T) {
	if os.Getenv("BTKB_DESKTOP") == "" {
		t.Skip("BTKB_DESKTOP is not set")
	}
	w := openTarget(t)
	ty := newTypist(&windowsInjector{})
	ty.Handle(macroMessage(0, [4]uint16{0, 16384, 32768, 20}))
	ty.Release()
	time.Sleep(2 * time.Second)
	ty.StopMacro()
	time.Sleep(200 * time.Millisecond)
	downs, ups := 0, 0
	for _, s := range w.take() {
		switch s.message {
		case wmPointerDown:
			downs++
		case wmPointerUp:
			ups++
		}
	}
	if downs < 3 || downs != ups {
		t.Errorf("%d downs, %d ups", downs, ups)
	}
	time.Sleep(time.Second)
	for _, s := range w.take() {
		// Windows may still report the mouse, which no macro moves.
		if s.message != wmMouseMove {
			t.Errorf("went on after the stop: %v", s)
		}
	}
}
