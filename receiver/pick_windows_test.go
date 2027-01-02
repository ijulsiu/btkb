package main

import (
	"fmt"
	"math"
	"os"
	"syscall"
	"testing"
	"time"
	"unsafe"
)

func TestWindowsPicksATappedPlace(t *testing.T) {
	desktop := os.Getenv("BTKB_DESKTOP")
	if desktop == "" {
		t.Skip("needs a Windows desktop")
	}
	out := &windowsInjector{}
	foreground := user32.NewProc("GetForegroundWindow")
	visible := func() bool {
		v, _, _ := user32.NewProc("IsWindowVisible").Call(pickHandle())
		return v != 0
	}
	w, _, _ := procGetSystemMetrics.Call(screenWidth)
	h, _, _ := procGetSystemMetrics.Call(screenHeight)
	want := touchPoint{x: 0.3, y: 0.6}
	taps := map[string]func(){
		"mouse": func() {
			x, y := want.pixel(int32(w), int32(h))
			user32.NewProc("SetCursorPos").Call(uintptr(x), uintptr(y))
			out.Button(0, true)
			time.Sleep(50 * time.Millisecond)
			out.Button(0, false)
		},
		"touch": func() {
			hand := hand{out: out}
			hand.press(1, want)
			time.Sleep(100 * time.Millisecond)
			hand.lift(1)
		},
	}
	if desktop == "wine" {
		delete(taps, "touch") // not in Wine
	}
	for name, tap := range taps {
		t.Run(name, func(t *testing.T) {
			before, _, _ := foreground.Call()
			got := make(chan touchPoint, 2)
			out.StartPick(func(x, y float64) { got <- touchPoint{x: x, y: y} })
			time.Sleep(500 * time.Millisecond)
			if !visible() {
				t.Fatal("nothing to tap on")
			}
			tap()
			select {
			case p := <-got:
				if math.Abs(p.x-want.x) > 0.003 || math.Abs(p.y-want.y) > 0.003 {
					t.Errorf("got %+v", p)
				}
			case <-time.After(2 * time.Second):
				t.Error("no place")
			}
			time.Sleep(300 * time.Millisecond)
			if visible() {
				t.Error("still covers the game")
			}
			if len(got) > 0 {
				t.Error("one tap counted twice")
			}
			if after, _, _ := foreground.Call(); after != before {
				t.Errorf("the focus went from %s to %s", className(before), className(after))
			}
		})
	}
	out.StartPick(func(x, y float64) { t.Error("picked after the stop") })
	out.StopPick()
	time.Sleep(300 * time.Millisecond)
	if visible() {
		t.Error("stays after the stop")
	}
}

// className also tells when the window belongs to this program.
func className(hwnd uintptr) string {
	var name [100]uint16
	user32.NewProc("GetClassNameW").Call(hwnd, uintptr(unsafe.Pointer(&name[0])), uintptr(len(name)))
	var process uint32
	user32.NewProc("GetWindowThreadProcessId").Call(hwnd, uintptr(unsafe.Pointer(&process)))
	return fmt.Sprintf("%q of process %d (this is %d)", syscall.UTF16ToString(name[:]), process, os.Getpid())
}

func TestWindowsShowsTheGameWhilePicking(t *testing.T) {
	if desktop := os.Getenv("BTKB_DESKTOP"); desktop == "" || desktop == "wine" {
		t.Skip("needs a Windows desktop with transparency")
	}
	out := &windowsInjector{}
	w, _, _ := procGetSystemMetrics.Call(screenWidth)
	h, _, _ := procGetSystemMetrics.Call(screenHeight)
	look := func() (middle, aside uint32) {
		dc, _, _ := procGetDC.Call(0)
		defer procReleaseDC.Call(0, dc)
		getPixel := gdi32.NewProc("GetPixel")
		m, _, _ := getPixel.Call(dc, w/2, h/2)
		a, _, _ := getPixel.Call(dc, w/2+h/10, h/2)
		return uint32(m), uint32(a)
	}
	out.ShowRing(touchPoint{x: 0.5, y: 0.5}, 0.2)
	time.Sleep(700 * time.Millisecond)
	before, asideBefore := look()
	out.StartPick(func(x, y float64) {})
	time.Sleep(700 * time.Millisecond)
	during, asideDuring := look()
	out.StopPick()
	out.HideRing()
	t.Logf("ring %06x, then %06x; next to it %06x, then %06x", before, during, asideBefore, asideDuring)
	if red := during & 0xFF; before != 0xFFFFFF || red < 130 || red > 200 {
		t.Error("the game does not shine through")
	}
}
