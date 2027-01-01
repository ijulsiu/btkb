package main

import (
	"os"
	"runtime"
	"sync"
	"syscall"
	"testing"
	"time"
	"unsafe"
)

const (
	wmPointerUpdate   = 0x0245
	wmPointerDown     = 0x0246
	wmPointerUp       = 0x0247
	wmRightButtonDown = 0x0204
	wmRightButtonUp   = 0x0205
	wmMouseMove       = 0x0200

	topmostNoActivate = 0x08000008
	visiblePopup      = 0x90000000
)

type seen struct {
	message uint32
	x, y    int32
}

// target is a window over the whole screen that notes the input Windows delivers to it.
type target struct {
	mu   sync.Mutex
	seen []seen
}

func (w *target) take() []seen {
	w.mu.Lock()
	defer w.mu.Unlock()
	s := w.seen
	w.seen = nil
	return s
}

func openTarget(t *testing.T) *target {
	t.Helper()
	w := &target{}
	ready := make(chan uintptr)
	go func() {
		runtime.LockOSThread()
		instance, _, _ := procGetModuleHandle.Call(0)
		name, _ := syscall.UTF16PtrFromString("btkb-test")
		class := windowClass{instance: instance, className: name}
		class.wndProc = syscall.NewCallback(func(hwnd, msg, wparam, lparam uintptr) uintptr {
			switch uint32(msg) {
			case wmPointerDown, wmPointerUpdate, wmPointerUp, wmRightButtonDown, wmRightButtonUp, wmMouseMove:
				w.mu.Lock()
				w.seen = append(w.seen, seen{uint32(msg), int32(int16(lparam)), int32(int16(lparam >> 16))})
				w.mu.Unlock()
				return 0
			}
			r, _, _ := procDefWindowProc.Call(hwnd, msg, wparam, lparam)
			return r
		})
		class.size = uint32(unsafe.Sizeof(class))
		procRegisterClass.Call(uintptr(unsafe.Pointer(&class)))
		width, _, _ := procGetSystemMetrics.Call(0)
		height, _, _ := procGetSystemMetrics.Call(1)
		hwnd, _, _ := procCreateWindow.Call(topmostNoActivate, uintptr(unsafe.Pointer(name)), 0, visiblePopup,
			0, 0, width, height, 0, 0, instance, 0)
		ready <- hwnd
		var m message
		for {
			if r, _, _ := procGetMessage.Call(uintptr(unsafe.Pointer(&m)), 0, 0, 0); int32(r) <= 0 {
				return
			}
			procDispatchMessage.Call(uintptr(unsafe.Pointer(&m)))
		}
	}()
	if <-ready == 0 {
		t.Fatal("no window")
	}
	time.Sleep(500 * time.Millisecond)
	w.take()
	return w
}

// This needs a desktop and real Windows, so it runs only where BTKB_DESKTOP is set.
func TestWindowsDeliversTheTouch(t *testing.T) {
	if os.Getenv("BTKB_DESKTOP") == "" {
		t.Skip("BTKB_DESKTOP is not set")
	}
	w := openTarget(t)
	out := &windowsInjector{}
	ty := newTypist(out)
	width, _, _ := procGetSystemMetrics.Call(0)
	height, _, _ := procGetSystemMetrics.Call(1)
	startX, startY := touchPoint{x: 0.25, y: 0.5}.pixel(int32(width), int32(height))
	endX, endY := touchPoint{x: 0.25, y: 0.5, dx: 0.125}.pixel(int32(width), int32(height))

	for _, during := range []string{"nothing else", "camera", "button"} {
		t.Run(during, func(t *testing.T) {
			camera, tap := during == "camera", during == "button"
			w.take()
			ty.Handle(touchMessage(1, 32767, 0))
			if camera {
				time.Sleep(100 * time.Millisecond)
				ty.Handle([]byte{msgMouse, 2, 0, 0, 0, 0, 0, 0, 0, 0})
				for range 50 {
					ty.Handle([]byte{msgMouse, 2, 0, 5, 0, 0, 0, 0, 0, 0})
					time.Sleep(16 * time.Millisecond)
				}
				ty.Handle([]byte{msgMouse, 0, 0, 0, 0, 0, 0, 0, 0, 0})
			} else if tap {
				time.Sleep(300 * time.Millisecond)
				ty.Handle(tapMessage(3, 1))
				time.Sleep(100 * time.Millisecond)
				ty.Handle(tapMessage(3, 0))
				time.Sleep(300 * time.Millisecond)
			} else {
				time.Sleep(time.Second)
			}
			ty.Handle(touchMessage(0, 0, 0))
			time.Sleep(200 * time.Millisecond)

			count := map[uint32]int{}
			var first, last seen
			for _, s := range w.take() {
				count[s.message]++
				if s.message == wmPointerDown && count[wmPointerDown] == 1 {
					first = s
				}
				if s.message == wmPointerUpdate {
					last = s
				}
			}
			t.Logf("down %d, update %d, up %d, right down %d, right up %d, mouse moves %d; first %+v last %+v",
				count[wmPointerDown], count[wmPointerUpdate], count[wmPointerUp],
				count[wmRightButtonDown], count[wmRightButtonUp], count[wmMouseMove], first, last)
			if !tap && (count[wmPointerDown] != 1 || count[wmPointerUp] != 1) {
				t.Errorf("the touch was interrupted: %d downs, %d ups", count[wmPointerDown], count[wmPointerUp])
			}
			if tap {
				if count[wmPointerDown] != 2 || count[wmPointerUp] != 2 {
					t.Errorf("want two touches, got %d downs, %d ups", count[wmPointerDown], count[wmPointerUp])
				}
				return
			}
			near := func(a, b int32) bool { return a-b <= 1 && b-a <= 1 }
			if !near(first.x, startX) || !near(first.y, startY) {
				t.Errorf("started at %d,%d, want %d,%d", first.x, first.y, startX, startY)
			}
			if !near(last.x, endX) || !near(last.y, endY) {
				t.Errorf("dragged to %d,%d, want %d,%d", last.x, last.y, endX, endY)
			}
			if camera && (count[wmRightButtonDown] != 1 || count[wmRightButtonUp] != 1 || count[wmMouseMove] == 0) {
				t.Error("right-click did not work during the touch")
			}
		})
	}
}
