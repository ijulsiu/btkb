package main

import (
	"syscall"
	"unsafe"
)

var (
	user32   = syscall.NewLazyDLL("user32.dll")
	shell32  = syscall.NewLazyDLL("shell32.dll")
	advapi32 = syscall.NewLazyDLL("advapi32.dll")
	gdi32    = syscall.NewLazyDLL("gdi32.dll")
	kernel32 = syscall.NewLazyDLL("kernel32.dll")

	procSendInput             = user32.NewProc("SendInput")
	procInitTouch             = user32.NewProc("InitializeTouchInjection")
	procInjectTouch           = user32.NewProc("InjectTouchInput")
	procGetSystemMetrics      = user32.NewProc("GetSystemMetrics")
	procGetKeyState           = user32.NewProc("GetKeyState")
	procRegisterClass         = user32.NewProc("RegisterClassExW")
	procCreateWindow          = user32.NewProc("CreateWindowExW")
	procDefWindowProc         = user32.NewProc("DefWindowProcW")
	procGetMessage            = user32.NewProc("GetMessageW")
	procTranslateMessage      = user32.NewProc("TranslateMessage")
	procDispatchMessage       = user32.NewProc("DispatchMessageW")
	procPostQuitMessage       = user32.NewProc("PostQuitMessage")
	procPostMessage           = user32.NewProc("PostMessageW")
	procRegisterWindowMessage = user32.NewProc("RegisterWindowMessageW")
	procSetTimer              = user32.NewProc("SetTimer")
	procMessageBox            = user32.NewProc("MessageBoxW")
	procCreatePopupMenu       = user32.NewProc("CreatePopupMenu")
	procAppendMenu            = user32.NewProc("AppendMenuW")
	procTrackPopupMenu        = user32.NewProc("TrackPopupMenu")
	procDestroyMenu           = user32.NewProc("DestroyMenu")
	procGetCursorPos          = user32.NewProc("GetCursorPos")
	procSetForegroundWindow   = user32.NewProc("SetForegroundWindow")
	procCreateIcon            = user32.NewProc("CreateIconFromResourceEx")
	procIsDialogMessage       = user32.NewProc("IsDialogMessageW")
	procLoadCursor            = user32.NewProc("LoadCursorW")
	procGetDC                 = user32.NewProc("GetDC")
	procReleaseDC             = user32.NewProc("ReleaseDC")
	procDrawText              = user32.NewProc("DrawTextW")
	procAdjustWindowRect      = user32.NewProc("AdjustWindowRectEx")
	procSendMessage           = user32.NewProc("SendMessageW")
	procShowWindow            = user32.NewProc("ShowWindow")
	procSetFocus              = user32.NewProc("SetFocus")
	procDestroyWindow         = user32.NewProc("DestroyWindow")
	procBeginPaint            = user32.NewProc("BeginPaint")
	procGetClientRect         = user32.NewProc("GetClientRect")
	procEndPaint              = user32.NewProc("EndPaint")
	procFillRect              = user32.NewProc("FillRect")
	procGetSysColor           = user32.NewProc("GetSysColor")
	procGetSysColorBrush      = user32.NewProc("GetSysColorBrush")
	procGetDeviceCaps         = gdi32.NewProc("GetDeviceCaps")
	procCreateFont            = gdi32.NewProc("CreateFontW")
	procSelectObject          = gdi32.NewProc("SelectObject")
	procSetTextColor          = gdi32.NewProc("SetTextColor")
	procSetBkColor            = gdi32.NewProc("SetBkColor")
	procGetStockObject        = gdi32.NewProc("GetStockObject")
	procSetWindowPos          = user32.NewProc("SetWindowPos")
	procSetWindowRgn          = user32.NewProc("SetWindowRgn")
	procSetLayered            = user32.NewProc("SetLayeredWindowAttributes")
	procInvalidateRect        = user32.NewProc("InvalidateRect")
	procEllipticRgn           = gdi32.NewProc("CreateEllipticRgn")
	procCombineRgn            = gdi32.NewProc("CombineRgn")
	procFillRgn               = gdi32.NewProc("FillRgn")
	procDeleteObject          = gdi32.NewProc("DeleteObject")
	procNotifyIcon            = shell32.NewProc("Shell_NotifyIconW")
	procShellExecute          = shell32.NewProc("ShellExecuteW")
	procRegSetKeyValue        = advapi32.NewProc("RegSetKeyValueW")
	procRegGetValue           = advapi32.NewProc("RegGetValueW")
	procRegDeleteKeyValue     = advapi32.NewProc("RegDeleteKeyValueW")
	procGetModuleHandle       = kernel32.NewProc("GetModuleHandleW")
)

type point struct{ x, y int32 }

type message struct {
	hwnd    uintptr
	message uint32
	wparam  uintptr
	lparam  uintptr
	time    uint32
	pt      point
	_       uint32
}

type windowClass struct {
	size       uint32
	style      uint32
	wndProc    uintptr
	clsExtra   int32
	wndExtra   int32
	instance   uintptr
	icon       uintptr
	cursor     uintptr
	background uintptr
	menuName   *uint16
	className  *uint16
	iconSmall  uintptr
}

type notifyIconData struct {
	size            uint32
	hwnd            uintptr
	id              uint32
	flags           uint32
	callbackMessage uint32
	icon            uintptr
	tip             [128]uint16
	state           uint32
	stateMask       uint32
	info            [256]uint16
	version         uint32
	infoTitle       [64]uint16
	infoFlags       uint32
	guid            [16]byte
	balloonIcon     uintptr
}

// Fails to compile if the struct is not the size Windows expects.
var _ = [1]struct{}{}[unsafe.Sizeof(notifyIconData{})-976]

// strings16 keeps every string given to Windows alive, since the garbage collector
// does not see a uintptr. Only a handful of distinct strings are ever used.
var strings16 = map[string]*uint16{}

// utf16Ptr is for the window thread only.
func utf16Ptr(s string) uintptr {
	p := strings16[s]
	if p == nil {
		var err error
		if p, err = syscall.UTF16PtrFromString(s); err != nil {
			panic(err) // only for strings holding a NUL
		}
		strings16[s] = p
	}
	return uintptr(unsafe.Pointer(p))
}
