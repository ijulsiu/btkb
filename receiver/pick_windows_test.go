package main

import (
	"math"
	"os"
	"testing"
	"time"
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
				t.Error("took the focus from the game")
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

func TestWindowsShowsTheGameWhilePicking(t *testing.T) {
	if desktop := os.Getenv("BTKB_DESKTOP"); desktop == "" || desktop == "wine" {
		t.Skip("needs a Windows desktop with transparency")
	}
	out := &windowsInjector{}
	w, _, _ := procGetSystemMetrics.Call(screenWidth)
	h, _, _ := procGetSystemMetrics.Call(screenHeight)
	out.ShowRing(touchPoint{x: 0.5, y: 0.5}, 0.2)
	out.StartPick(func(x, y float64) {})
	time.Sleep(time.Second)
	dc, _, _ := procGetDC.Call(0)
	color, _, _ := gdi32.NewProc("GetPixel").Call(dc, w/2, h/2)
	procReleaseDC.Call(0, dc)
	out.StopPick()
	out.HideRing()
	if red := color & 0xFF; red < 130 || red > 200 {
		t.Errorf("white shines through as %06x", color)
	}
}
