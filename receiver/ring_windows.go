package main

import (
	"math"
	"runtime"
	"sync"
	"syscall"
	"unsafe"
)

const (
	wmRing = 0x8002 // WM_APP + 2

	stylePopup = 0x80000000
	// Topmost, transparent to clicks and touches, no taskbar button, layered, never active.
	styleOverlay = 0x8 | 0x20 | 0x80 | 0x80000 | 0x8000000

	onTop            = ^uintptr(0) // HWND_TOPMOST
	showInactive     = 0x10 | 0x40 // SWP_NOACTIVATE, SWP_SHOWWINDOW
	hideInactive     = 0x1 | 0x2 | 0x10 | 0x80
	regionDifference = 4
	regionUnion      = 2
	opaque           = 2 // LWA_ALPHA
)

// overlay is a white ring with black edges, in a window of its own above the game.
type overlay struct {
	mu     sync.Mutex
	shown  bool
	at     point
	radius int32
}

var ringOverlay overlay

// ringHandle opens the window, still hidden, on a thread of its own: it must answer
// while the tray shows a message.
var ringHandle = sync.OnceValue(func() uintptr {
	opened := make(chan uintptr)
	go func() {
		runtime.LockOSThread()
		instance, _, _ := procGetModuleHandle.Call(0)
		name, _ := syscall.UTF16PtrFromString("btkb-ring")
		class := windowClass{wndProc: syscall.NewCallback(ringOverlay.proc), instance: instance, className: name}
		class.size = uint32(unsafe.Sizeof(class))
		procRegisterClass.Call(uintptr(unsafe.Pointer(&class)))
		hwnd, _, _ := procCreateWindow.Call(styleOverlay, uintptr(unsafe.Pointer(name)), 0, stylePopup, 0, 0, 0, 0, 0, 0, instance, 0)
		procSetLayered.Call(hwnd, 0, 255, opaque)
		opened <- hwnd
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

func (*windowsInjector) ShowRing(at touchPoint, size float64) {
	width, _, _ := procGetSystemMetrics.Call(screenWidth)
	height, _, _ := procGetSystemMetrics.Call(screenHeight)
	x, y := at.pixel(int32(width), int32(height))
	ringOverlay.set(true, point{x, y}, int32(math.Round(size*float64(int32(height)))))
}

func (*windowsInjector) HideRing() { ringOverlay.set(false, point{}, 0) }

func (o *overlay) set(shown bool, at point, radius int32) {
	o.mu.Lock()
	o.shown, o.at, o.radius = shown, at, radius
	o.mu.Unlock()
	procPostMessage.Call(ringHandle(), wmRing, 0, 0)
}

func (o *overlay) proc(hwnd uintptr, msg uint32, wparam, lparam uintptr) uintptr {
	o.mu.Lock()
	shown, at, radius := o.shown, o.at, o.radius
	o.mu.Unlock()
	line := max(radius/30, 2) // half the width of the white line
	outside := radius + 2*line
	switch msg {
	case wmRing:
		if !shown {
			procSetWindowPos.Call(hwnd, 0, 0, 0, 0, 0, hideInactive)
			return 0
		}
		// Windows owns the region from here on.
		procSetWindowRgn.Call(hwnd, ringShape(outside, radius, 2*line), 0)
		procSetWindowPos.Call(hwnd, onTop, uintptr(at.x-outside), uintptr(at.y-outside), uintptr(2*outside+1), uintptr(2*outside+1), showInactive)
		procInvalidateRect.Call(hwnd, 0, 0)
	case wmPaint:
		var p paintInfo
		dc, _, _ := procBeginPaint.Call(hwnd, uintptr(unsafe.Pointer(&p)))
		black, _, _ := procGetStockObject.Call(brushBlack)
		white, _, _ := procGetStockObject.Call(brushWhite)
		procFillRect.Call(dc, uintptr(unsafe.Pointer(&rect{0, 0, 2*outside + 1, 2*outside + 1})), black)
		shape := ringShape(outside, radius, line)
		procFillRgn.Call(dc, shape, white)
		procDeleteObject.Call(shape)
		procEndPaint.Call(hwnd, uintptr(unsafe.Pointer(&p)))
	default:
		r, _, _ := procDefWindowProc.Call(hwnd, uintptr(msg), wparam, lparam)
		return r
	}
	return 0
}

// ringShape is a circle line around the middle, which is at center, center, plus a dot there.
func ringShape(center, radius, halfLine int32) uintptr {
	disc := func(r int32) uintptr {
		region, _, _ := procEllipticRgn.Call(uintptr(center-r), uintptr(center-r), uintptr(center+r+1), uintptr(center+r+1))
		return region
	}
	shape, hole, dot := disc(radius+halfLine), disc(radius-halfLine), disc(2*halfLine)
	procCombineRgn.Call(shape, shape, hole, regionDifference)
	procCombineRgn.Call(shape, shape, dot, regionUnion)
	procDeleteObject.Call(hole)
	procDeleteObject.Call(dot)
	return shape
}
