package main

import (
	"os"
	"testing"
	"time"
	"unsafe"
)

func TestWindowsShowsTheRing(t *testing.T) {
	if os.Getenv("BTKB_DESKTOP") == "" {
		t.Skip("needs a Windows desktop")
	}
	getPixel := gdi32.NewProc("GetPixel")
	windowFromPoint := user32.NewProc("WindowFromPoint")
	foreground := user32.NewProc("GetForegroundWindow")
	w, _, _ := procGetSystemMetrics.Call(screenWidth)
	h, _, _ := procGetSystemMetrics.Call(screenHeight)
	white := func(x, y int32) bool {
		dc, _, _ := procGetDC.Call(0)
		defer procReleaseDC.Call(0, dc)
		color, _, _ := getPixel.Call(dc, uintptr(x), uintptr(y))
		return uint32(color) == 0xFFFFFF
	}
	before, _, _ := foreground.Call()
	out := &windowsInjector{}
	for _, at := range []touchPoint{{x: 0.25, y: 0.5}, {x: 0.7, y: 0.4}, {x: 0, y: 1}} {
		out.ShowRing(at, 0.2)
		time.Sleep(700 * time.Millisecond)
		x, y := at.pixel(int32(w), int32(h))
		radius := int32(float64(h) * 0.2)
		dx := radius
		if at.x > 0.5 {
			dx = -radius
		}
		if !white(x+dx, min(y, int32(h)-2)) {
			t.Errorf("no ring around %d,%d", x, y)
		}
		edge := point{x + dx, min(y, int32(h)-2)}
		under, _, _ := windowFromPoint.Call(*(*uintptr)(unsafe.Pointer(&edge)))
		if under == ringHandle() {
			t.Error("the ring catches clicks and touches")
		}
	}
	if after, _, _ := foreground.Call(); after != before {
		t.Errorf("the focus went from %s to %s", className(before), className(after))
	}
	out.HideRing()
	time.Sleep(300 * time.Millisecond)
	if visible, _, _ := user32.NewProc("IsWindowVisible").Call(ringHandle()); visible != 0 {
		t.Error("the ring stays")
	}
}
