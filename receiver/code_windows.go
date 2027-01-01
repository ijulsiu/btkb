package main

import (
	"syscall"
	"unsafe"

	"rsc.io/qr"
)

const (
	wmPaint       = 0x000F
	wmClose       = 0x0010
	wmSetFont     = 0x0030
	wmStaticColor = 0x0138 // WM_CTLCOLORSTATIC

	styleDialog    = 0x80C80000 // popup with a caption and a close button
	styleChild     = 0x50000000 // child, visible
	styleStatic    = styleChild | 0x80
	styleOKButton  = styleChild | 0x10001 // tab stop, default button
	frameDialog    = 0x1
	showWindow     = 5
	screenWidth    = 0
	screenHeight   = 1
	colorWindow    = 5
	arrowCursor    = 32512
	dotsPerInch    = 90
	brushWhite     = 0
	brushBlack     = 4
	clearType      = 5
	measureWrapped = 0x10 | 0x400 | 0x800 // word break, only measure, no & shortcuts
	quietZone      = 4                    // modules of white that scanners need around the code
)

type paintInfo struct {
	dc       uintptr
	erase    int32
	area     rect
	restore  int32
	update   int32
	reserved [32]byte
}

// Fails to compile if the struct is not the size Windows expects.
var _ = [1]struct{}{}[unsafe.Sizeof(paintInfo{})-72]

// codeWindow shows how to pair: a QR code for the phone's camera beside the same in words.
type codeWindow struct {
	hwnd uintptr
	code *qr.Code
	// left, top and module place the QR code inside the window, in pixels.
	left, top, module int32
	registered        bool
	font              uintptr
}

// showCode returns when the user has closed the window.
func (u *ui) showCode(note string) {
	u.boxOpen = true
	defer func() { u.boxOpen = false }()
	u.openCodeWindow(addresses(), note)
	u.runCodeWindow()
}

func (u *ui) runCodeWindow() {
	var m message
	for u.codes.hwnd != 0 {
		r, _, _ := procGetMessage.Call(uintptr(unsafe.Pointer(&m)), 0, 0, 0)
		if int32(r) <= 0 {
			procPostQuitMessage.Call(0) // the main loop has to see it too
			return
		}
		// Makes Enter and Escape close the window.
		if r, _, _ := procIsDialogMessage.Call(u.codes.hwnd, uintptr(unsafe.Pointer(&m))); r != 0 {
			continue
		}
		procTranslateMessage.Call(uintptr(unsafe.Pointer(&m)))
		procDispatchMessage.Call(uintptr(unsafe.Pointer(&m)))
	}
}

func (u *ui) openCodeWindow(found []string, note string) {
	w := &u.codes
	text := u.app.instructions(found)
	if note != "" {
		text += "\n\n" + note
	}
	w.code = nil
	if qrText := u.app.qrText(found); qrText != "" {
		w.code, _ = qr.Encode(qrText, qr.M) // without it, the words are enough
	}

	instance, _, _ := procGetModuleHandle.Call(0)
	if !w.registered {
		cursor, _, _ := procLoadCursor.Call(0, arrowCursor)
		name, _ := syscall.UTF16PtrFromString("btkb-code")
		class := windowClass{wndProc: syscall.NewCallback(u.codeProc), instance: instance, icon: u.icon.icon, cursor: cursor, background: colorWindow + 1, className: name}
		class.size = uint32(unsafe.Sizeof(class))
		procRegisterClass.Call(uintptr(unsafe.Pointer(&class)))
		w.registered = true
	}

	screen, _, _ := procGetDC.Call(0)
	dpi, _, _ := procGetDeviceCaps.Call(screen, dotsPerInch)
	px := func(size int32) int32 { return size * int32(dpi) / 96 }
	if w.font == 0 {
		w.font, _, _ = procCreateFont.Call(negative(px(15)), 0, 0, 0, 400, 0, 0, 0, 1, 0, 0, clearType, 0, utf16Ptr("Segoe UI"))
	}

	margin, words := px(20), rect{right: px(320)}
	old, _, _ := procSelectObject.Call(screen, w.font)
	procDrawText.Call(screen, utf16Ptr(text), negative(1), uintptr(unsafe.Pointer(&words)), measureWrapped)
	procSelectObject.Call(screen, old)
	procReleaseDC.Call(0, screen)

	textLeft, height := margin, words.bottom
	if w.code != nil {
		modules := int32(w.code.Size + 2*quietZone)
		w.module = max(px(300)/modules, 1)
		side := w.module * modules
		w.left, w.top = margin+quietZone*w.module, margin+quietZone*w.module
		textLeft = margin + side + margin
		height = max(height, side)
	}
	buttonWidth, buttonHeight := px(96), px(32)
	width := px(320)
	client := rect{right: textLeft + width + margin, bottom: margin + height + margin + buttonHeight + margin}
	outer := client
	procAdjustWindowRect.Call(uintptr(unsafe.Pointer(&outer)), styleDialog, 0, frameDialog)
	outerWidth, outerHeight := outer.right-outer.left, outer.bottom-outer.top
	fullWidth, _, _ := procGetSystemMetrics.Call(screenWidth)
	fullHeight, _, _ := procGetSystemMetrics.Call(screenHeight)
	x, y := max(int32(fullWidth)-outerWidth, 0)/2, max(int32(fullHeight)-outerHeight, 0)/2

	w.hwnd, _, _ = procCreateWindow.Call(frameDialog, utf16Ptr("btkb-code"), utf16Ptr("BTKB"), styleDialog,
		uintptr(x), uintptr(y), uintptr(outerWidth), uintptr(outerHeight), 0, 0, instance, 0)
	child := func(class, text string, style uintptr, x, y, width, height int32, id uintptr) uintptr {
		hwnd, _, _ := procCreateWindow.Call(0, utf16Ptr(class), utf16Ptr(text), style,
			uintptr(x), uintptr(y), uintptr(width), uintptr(height), w.hwnd, id, instance, 0)
		procSendMessage.Call(hwnd, wmSetFont, w.font, 1)
		return hwnd
	}
	child("STATIC", text, styleStatic, textLeft, margin, width, words.bottom, 0)
	ok := child("BUTTON", "OK", styleOKButton, client.right-margin-buttonWidth, client.bottom-margin-buttonHeight, buttonWidth, buttonHeight, 1)
	procShowWindow.Call(w.hwnd, showWindow)
	procSetForegroundWindow.Call(w.hwnd)
	procSetFocus.Call(ok)
}

func (u *ui) codeProc(hwnd uintptr, msg uint32, wparam, lparam uintptr) uintptr {
	switch msg {
	case wmPaint:
		var p paintInfo
		dc, _, _ := procBeginPaint.Call(hwnd, uintptr(unsafe.Pointer(&p)))
		u.codes.paint(dc)
		procEndPaint.Call(hwnd, uintptr(unsafe.Pointer(&p)))
	case wmStaticColor:
		color, _, _ := procGetSysColor.Call(colorWindow)
		procSetBkColor.Call(wparam, color)
		brush, _, _ := procGetSysColorBrush.Call(colorWindow)
		return brush
	case wmCommand, wmClose: // the button, Enter or Escape
		procDestroyWindow.Call(hwnd)
	case wmDestroy:
		u.codes.hwnd = 0
	default:
		r, _, _ := procDefWindowProc.Call(hwnd, uintptr(msg), wparam, lparam)
		return r
	}
	return 0
}

// paint draws black on white whatever the theme: a scanner needs it that way.
func (w *codeWindow) paint(dc uintptr) {
	if w.code == nil {
		return
	}
	fill := func(x, y, width, height int, brush uintptr) {
		r := rect{w.left + int32(x)*w.module, w.top + int32(y)*w.module, w.left + int32(x+width)*w.module, w.top + int32(y+height)*w.module}
		object, _, _ := procGetStockObject.Call(brush)
		procFillRect.Call(dc, uintptr(unsafe.Pointer(&r)), object)
	}
	fill(-quietZone, -quietZone, w.code.Size+2*quietZone, w.code.Size+2*quietZone, brushWhite)
	for y := range w.code.Size {
		for x := range w.code.Size {
			if w.code.Black(x, y) {
				fill(x, y, 1, 1, brushBlack)
			}
		}
	}
}

func negative(n int32) uintptr { return uintptr(-n) }
