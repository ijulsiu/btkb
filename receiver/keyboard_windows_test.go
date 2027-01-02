package main

import (
	"os"
	"runtime"
	"sync/atomic"
	"testing"
	"time"
	"unsafe"
)

// This needs Windows 11, which opens its keyboard for touches even where a keyboard is attached.
func TestWindowsKeyboardStaysAwayWhileConnected(t *testing.T) {
	if os.Getenv("BTKB_TOUCH_KEYBOARD") == "" {
		t.Skip("BTKB_TOUCH_KEYBOARD is not set")
	}
	const topmost, visibleWindow = 0x8, 0x90000000
	const notepad = 0x90CF0004 // a framed window with several lines
	ready := make(chan uintptr)
	go func() {
		runtime.LockOSThread()
		procCreateWindow.Call(topmost, utf16Ptr("BUTTON"), utf16Ptr("elsewhere"), visibleWindow, 700, 50, 300, 300, 0, 0, 0, 0)
		field, _, _ := procCreateWindow.Call(topmost, utf16Ptr("EDIT"), utf16Ptr("text"), notepad, 50, 50, 600, 300, 0, 0, 0, 0)
		ready <- field
		var m message
		for {
			if r, _, _ := procGetMessage.Call(uintptr(unsafe.Pointer(&m)), 0, 0, 0); int32(r) <= 0 {
				return
			}
			procTranslateMessage.Call(uintptr(unsafe.Pointer(&m)))
			procDispatchMessage.Call(uintptr(unsafe.Pointer(&m)))
		}
	}()
	field := <-ready
	if field == 0 {
		t.Fatal("no window")
	}
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	procCoInitializeEx.Call(0, apartmentThreaded)
	pane := createObject(&clsidInputPane, &iidInputPane, inProcessServer)
	if pane == nil {
		t.Fatal("no input pane")
	}
	width, _, _ := procGetSystemMetrics.Call(0)
	height, _, _ := procGetSystemMetrics.Call(1)
	ty := newTypist(&windowsInjector{})
	// tap touches the text field and returns how long the keyboard was shown in the next seconds.
	tap := func() (shown time.Duration, atEnd bool) {
		touch := func(x, y float64) {
			ty.hand.press(1, touchPoint{x: x / float64(width), y: y / float64(height)})
			time.Sleep(macroPress)
			ty.hand.lift(1)
		}
		touch(850, 200)
		time.Sleep(1500 * time.Millisecond)
		touch(200, 200)
		last := time.Now()
		if focused() != field {
			t.Errorf("the touch left the focus with %s", className(focused()))
		}
		lost := false
		for end := last.Add(4 * time.Second); time.Now().Before(end); time.Sleep(10 * time.Millisecond) {
			now := time.Now()
			if atEnd = keyboardShown(pane); atEnd {
				shown += now.Sub(last)
			}
			last = now
			// A game without the focus gets no controller either.
			if at := focused(); at != field && !lost {
				lost = true
				t.Errorf("the focus went to %s", className(at))
			}
		}
		return shown, atEnd
	}
	var connected atomic.Bool
	go keepKeyboardAway(connected.Load)
	if _, atEnd := tap(); !atEnd {
		t.Fatal("Windows did not open its keyboard, so this shows nothing")
	}
	connected.Store(true)
	time.Sleep(2 * time.Second)
	if keyboardShown(pane) {
		t.Error("connecting left the open keyboard on the screen")
	}
	for range 5 {
		shown, atEnd := tap()
		t.Logf("shown for %v", shown)
		if atEnd || shown > time.Second {
			t.Errorf("stayed for %v, still there: %v", shown, atEnd)
		}
	}
	connected.Store(false)
	if _, atEnd := tap(); !atEnd {
		t.Error("stayed away after disconnecting")
	}
}
