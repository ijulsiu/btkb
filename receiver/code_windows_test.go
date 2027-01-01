package main

import (
	"os"
	"runtime"
	"testing"
	"time"
)

// Opens the real window and compares every module on the screen with the code.
func TestWindowShowsTheQRCode(t *testing.T) {
	if os.Getenv("BTKB_DESKTOP") == "" {
		t.Skip("needs a Windows desktop")
	}
	u := &ui{app: &app{code: "10JZ-BQRZ-FS67-6J62", name: "ALLY"}}
	opened, closed := make(chan struct{}), make(chan struct{})
	go func() {
		runtime.LockOSThread()
		defer close(closed)
		u.openCodeWindow([]string{"192.168.100.200", "172.20.0.1"}, "BTKB keeps running in the tray, next to the clock. Click its icon for options.")
		close(opened)
		u.runCodeWindow()
	}()
	<-opened
	hwnd, w := u.codes.hwnd, u.codes
	time.Sleep(time.Second)

	getPixel := gdi32.NewProc("GetPixel")
	dc, _, _ := procGetDC.Call(hwnd)
	wrong := 0
	for y := -quietZone; y < w.code.Size+quietZone; y++ {
		for x := -quietZone; x < w.code.Size+quietZone; x++ {
			color, _, _ := getPixel.Call(dc, uintptr(w.left+int32(x)*w.module+w.module/2), uintptr(w.top+int32(y)*w.module+w.module/2))
			if (uint32(color) == 0) != w.code.Black(x, y) {
				wrong++
			}
		}
	}
	procReleaseDC.Call(hwnd, dc)
	if wrong > 0 {
		t.Errorf("%d modules differ, size %d, module %d px", wrong, w.code.Size, w.module)
	}

	if pause, err := time.ParseDuration(os.Getenv("BTKB_PAUSE")); err == nil {
		time.Sleep(pause) // to look at it
	}

	const keyDown, escape = 0x0100, 0x1B
	procPostMessage.Call(hwnd, keyDown, escape, 0)
	select {
	case <-closed:
	case <-time.After(5 * time.Second):
		t.Error("Escape did not close the window")
	}
}
