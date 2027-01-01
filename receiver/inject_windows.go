package main

import (
	"log"
	"syscall"
	"unsafe"
)

var (
	user32      = syscall.NewLazyDLL("user32.dll")
	sendInput   = user32.NewProc("SendInput")
	getKeyState = user32.NewProc("GetKeyState")
)

const (
	inputKeyboard = 1
	flagExtended  = 0x0001
	flagKeyUp     = 0x0002
	flagScanCode  = 0x0008
	vkCapital     = 0x14
	vkNumLock     = 0x90
)

// keyboardInput is the 64-bit Win32 INPUT struct holding a KEYBDINPUT.
type keyboardInput struct {
	kind  uint32
	_     uint32 // the union is aligned to 8 bytes
	vk    uint16
	scan  uint16
	flags uint32
	time  uint32
	extra uintptr
	_     [8]byte // INPUT is a union sized for MOUSEINPUT
}

// Fails to compile if the struct is not the 40 bytes SendInput expects.
var _ = [1]struct{}{}[unsafe.Sizeof(keyboardInput{})-40]

type windowsInjector struct{}

func newInjector() injector { return windowsInjector{} }

func (windowsInjector) Key(scan uint16, extended, down bool) {
	in := keyboardInput{kind: inputKeyboard, scan: scan, flags: flagScanCode}
	if extended {
		in.flags |= flagExtended
	}
	if !down {
		in.flags |= flagKeyUp
	}
	if n, _, err := sendInput.Call(1, uintptr(unsafe.Pointer(&in)), unsafe.Sizeof(in)); n != 1 {
		log.Print("Windows blocked a key press: ", err)
	}
}

func (windowsInjector) LEDs() byte {
	var leds byte
	if toggled(vkNumLock) {
		leds |= 1
	}
	if toggled(vkCapital) {
		leds |= 2
	}
	return leds
}

func toggled(vk uintptr) bool {
	state, _, _ := getKeyState.Call(vk)
	return state&1 != 0
}
