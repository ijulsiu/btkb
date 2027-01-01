package main

import (
	"runtime"
	"sync"
	"syscall"
	"unsafe"
)

const (
	wmPick        = 0x8003 // WM_APP + 3
	wmLeftDown    = 0x0201
	wmActivate    = 0x0021 // WM_MOUSEACTIVATE
	wmPointerDown = 0x0246
	wmPointerUp   = 0x0247

	// Topmost, no taskbar button, layered, never active. Unlike the ring it catches touches.
	styleCatcher = 0x8 | 0x80 | 0x80000 | 0x8000000
	stayInactive = 3                // MA_NOACTIVATE
	dimmed       = 90               // of 255: the game must stay recognizable
	centered     = 0x1 | 0x4 | 0x20 // DT_CENTER, DT_VCENTER, DT_SINGLELINE
	colorWhite   = 0xFFFFFF

	pickText = "Tap where your phone should touch"
)

// catcher dims the screen and takes one tap on it, so that the game does not get it.
type catcher struct {
	mu     sync.Mutex
	picked func(x, y float64) // nil while hidden

	// For the window's thread only.
	label uintptr
	font  uintptr
	down  bool
}

var pickCatcher catcher

// pickHandle opens the windows, still hidden, on a thread of their own, like ringHandle.
var pickHandle = sync.OnceValue(func() uintptr {
	opened := make(chan uintptr)
	go func() {
		runtime.LockOSThread()
		instance, _, _ := procGetModuleHandle.Call(0)
		black, _, _ := procGetStockObject.Call(brushBlack)
		cursor, _, _ := procLoadCursor.Call(0, arrowCursor)
		open := func(className string, proc any, style, alpha uintptr) uintptr {
			name, _ := syscall.UTF16PtrFromString(className)
			class := windowClass{wndProc: syscall.NewCallback(proc), instance: instance, className: name, background: black, cursor: cursor}
			class.size = uint32(unsafe.Sizeof(class))
			procRegisterClass.Call(uintptr(unsafe.Pointer(&class)))
			hwnd, _, _ := procCreateWindow.Call(style, uintptr(unsafe.Pointer(name)), 0, stylePopup, 0, 0, 0, 0, 0, 0, instance, 0)
			procSetLayered.Call(hwnd, 0, alpha, opaque)
			return hwnd
		}
		pickCatcher.label = open("btkb-pick-label", pickCatcher.labelProc, styleOverlay, 255)
		opened <- open("btkb-pick", pickCatcher.proc, styleCatcher, dimmed)
		var m message
		for {
			if r, _, _ := procGetMessage.Call(uintptr(unsafe.Pointer(&m)), 0, 0, 0); int32(r) <= 0 {
				return
			}
			procDispatchMessage.Call(uintptr(unsafe.Pointer(&m)))
		}
	}()
	return <-opened
})

func (*windowsInjector) StartPick(picked func(x, y float64)) { pickCatcher.set(picked) }
func (*windowsInjector) StopPick()                           { pickCatcher.set(nil) }

func (c *catcher) set(picked func(x, y float64)) {
	c.mu.Lock()
	c.picked = picked
	c.mu.Unlock()
	procPostMessage.Call(pickHandle(), wmPick, 0, 0)
}

func (c *catcher) proc(hwnd uintptr, msg uint32, wparam, lparam uintptr) uintptr {
	switch msg {
	case wmPick:
		c.mu.Lock()
		shown := c.picked != nil
		c.mu.Unlock()
		c.show(hwnd, shown)
	case wmActivate:
		return stayInactive
	case wmLeftDown, wmPointerDown:
		c.down = true
	case wmLeftUp, wmPointerUp:
		// The window starts at the corner of the screen, so both kinds of position are the same.
		if c.down {
			c.finish(hwnd, int16(lparam), int16(lparam>>16))
		}
	default:
		r, _, _ := procDefWindowProc.Call(hwnd, uintptr(msg), wparam, lparam)
		return r
	}
	return 0
}

func (c *catcher) finish(hwnd uintptr, x, y int16) {
	c.mu.Lock()
	picked := c.picked
	c.picked = nil
	c.mu.Unlock()
	share := func(at int16, metric uintptr) float64 {
		size, _, _ := procGetSystemMetrics.Call(metric)
		return min(max(float64(at)/float64(int32(size)), 0), 1)
	}
	if picked != nil {
		picked(share(x, screenWidth), share(y, screenHeight))
	}
	c.show(hwnd, false)
}

func (c *catcher) show(hwnd uintptr, shown bool) {
	c.down = false
	if !shown {
		procSetWindowPos.Call(c.label, 0, 0, 0, 0, 0, hideInactive)
		procSetWindowPos.Call(hwnd, 0, 0, 0, 0, 0, hideInactive)
		return
	}
	width, _, _ := procGetSystemMetrics.Call(screenWidth)
	height, _, _ := procGetSystemMetrics.Call(screenHeight)
	procSetWindowPos.Call(hwnd, onTop, 0, 0, width, height, showInactive)
	// At the top and in proportion, so that it covers little on any screen.
	line := height / 18
	procDeleteObject.Call(c.font)
	face, _ := syscall.UTF16PtrFromString("Segoe UI")
	c.font, _, _ = procCreateFont.Call(negative(int32(line/2)), 0, 0, 0, 400, 0, 0, 0, 1, 0, 0, clearType, 0, uintptr(unsafe.Pointer(face)))
	procSetWindowPos.Call(c.label, onTop, width/2-5*line, 0, 10*line, line, showInactive)
	procInvalidateRect.Call(c.label, 0, 1)
}

func (c *catcher) labelProc(hwnd uintptr, msg uint32, wparam, lparam uintptr) uintptr {
	if msg != wmPaint {
		r, _, _ := procDefWindowProc.Call(hwnd, uintptr(msg), wparam, lparam)
		return r
	}
	var p paintInfo
	dc, _, _ := procBeginPaint.Call(hwnd, uintptr(unsafe.Pointer(&p)))
	var area rect
	procGetClientRect.Call(hwnd, uintptr(unsafe.Pointer(&area)))
	procSetBkColor.Call(dc, 0)
	procSetTextColor.Call(dc, colorWhite)
	old, _, _ := procSelectObject.Call(dc, c.font)
	text, _ := syscall.UTF16PtrFromString(pickText)
	procDrawText.Call(dc, uintptr(unsafe.Pointer(text)), negative(1), uintptr(unsafe.Pointer(&area)), centered)
	procSelectObject.Call(dc, old)
	procEndPaint.Call(hwnd, uintptr(unsafe.Pointer(&p)))
	return 0
}
