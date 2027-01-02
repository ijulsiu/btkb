package main

import (
	"runtime"
	"syscall"
	"time"
	"unsafe"
)

var (
	ole32                = syscall.NewLazyDLL("ole32.dll")
	procCoInitializeEx   = ole32.NewProc("CoInitializeEx")
	procCoCreateInstance = ole32.NewProc("CoCreateInstance")
	procGetDesktopWindow = user32.NewProc("GetDesktopWindow")
)

// IFrameworkInputPane tells where Windows shows its touch keyboard.
var (
	clsidInputPane = syscall.GUID{Data1: 0xD5120AA3, Data2: 0x46BA, Data3: 0x44C5, Data4: [8]byte{0x82, 0x2D, 0xCA, 0x80, 0x92, 0xC1, 0xFC, 0x72}}
	iidInputPane   = syscall.GUID{Data1: 0x5752238B, Data2: 0x24F0, Data3: 0x495A, Data4: [8]byte{0x82, 0xF1, 0x2F, 0xD5, 0x93, 0x05, 0x67, 0x96}}
)

// ITipInvocation opens the touch keyboard, or closes it while it is open.
var (
	clsidTip = syscall.GUID{Data1: 0x4CE576FA, Data2: 0x83DC, Data3: 0x4F88, Data4: [8]byte{0x95, 0x1C, 0x9D, 0x07, 0x82, 0xB4, 0xE3, 0x76}}
	iidTip   = syscall.GUID{Data1: 0x37C994E7, Data2: 0x432B, Data3: 0x4834, Data4: [8]byte{0xA2, 0xF7, 0xDC, 0xE1, 0xF1, 0x3B, 0x83, 0x4B}}
)

const (
	apartmentThreaded = 2
	inProcessServer   = 1
	localServer       = 4

	// Places in the objects' method tables.
	methodRelease  = 2
	methodToggle   = 3
	methodLocation = 6

	keyboardPoll  = 50 * time.Millisecond
	keyboardLeave = 1500 * time.Millisecond // more than its animation takes
)

// comObject points to a COM object, which starts with a pointer to its methods.
type comObject struct {
	methods *[methodLocation + 1]uintptr
}

func createObject(class, kind *syscall.GUID, servers uintptr) *comObject {
	var o *comObject
	r, _, _ := procCoCreateInstance.Call(uintptr(unsafe.Pointer(class)), 0, servers, uintptr(unsafe.Pointer(kind)), uintptr(unsafe.Pointer(&o)))
	if r != 0 {
		return nil
	}
	return o
}

func (o *comObject) call(method int, argument uintptr) uintptr {
	r, _, _ := syscall.SyscallN(o.methods[method], uintptr(unsafe.Pointer(o)), argument)
	return r
}

func keyboardShown(pane *comObject) bool {
	var r rect
	return pane.call(methodLocation, uintptr(unsafe.Pointer(&r))) == 0 && r != rect{}
}

func toggleKeyboard() {
	if tip := createObject(&clsidTip, &iidTip, inProcessServer|localServer); tip != nil {
		desktop, _, _ := procGetDesktopWindow.Call()
		tip.call(methodToggle, desktop)
		tip.call(methodRelease, 0)
	}
}

// keepKeyboardAway closes the touch keyboard whenever it opens while wanted. Windows opens it
// for touches in text fields. Changing its setting for that does nothing until a Windows text
// service restarts, and would outlast this program.
func keepKeyboardAway(wanted func() bool) {
	runtime.LockOSThread() // COM objects belong to their thread
	procCoInitializeEx.Call(0, apartmentThreaded)
	pane := createObject(&clsidInputPane, &iidInputPane, inProcessServer)
	if pane == nil {
		return
	}
	for {
		time.Sleep(keyboardPoll)
		if !wanted() || !keyboardShown(pane) {
			continue
		}
		toggleKeyboard()
		// Asking again while it leaves would bring it back.
		for left := time.Now().Add(keyboardLeave); time.Now().Before(left) && keyboardShown(pane); {
			time.Sleep(keyboardPoll)
		}
	}
}
