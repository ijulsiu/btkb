package main

import (
	"sync"
	"sync/atomic"
	"unicode/utf16"
	"unsafe"
)

const (
	inputMouse    = 0
	inputKeyboard = 1

	keyExtended = 0x0001
	keyUp       = 0x0002
	keyUnicode  = 0x0004
	keyScanCode = 0x0008

	mouseMove   = 0x0001
	mouseWheel  = 0x0800
	mouseHWheel = 0x1000

	scanEnter = 0x1C
	scanTab   = 0x0F
)

// keyboardInput and mouseInput are the 64-bit Win32 INPUT struct with its union
// holding a KEYBDINPUT or a MOUSEINPUT.
type keyboardInput struct {
	kind  uint32
	_     uint32 // the union is aligned to 8 bytes
	vk    uint16
	scan  uint16
	flags uint32
	time  uint32
	extra uintptr
	_     [8]byte
}

type mouseInput struct {
	kind   uint32
	_      uint32
	dx, dy int32
	data   uint32
	flags  uint32
	time   uint32
	extra  uintptr
}

const inputSize = 40

// These fail to compile if a struct is not the size SendInput expects.
var (
	_ = [1]struct{}{}[unsafe.Sizeof(keyboardInput{})-inputSize]
	_ = [1]struct{}{}[unsafe.Sizeof(mouseInput{})-inputSize]
)

// mouseButtons holds the down and up flags for left, right and middle.
var mouseButtons = [3][2]uint32{{0x0002, 0x0004}, {0x0008, 0x0010}, {0x0020, 0x0040}}

// mediaKeys maps HID consumer usages to virtual keys.
var mediaKeys = map[uint16]uint16{
	0x00B5: 0xB0, // next track
	0x00B6: 0xB1, // previous track
	0x00CD: 0xB3, // play or pause
	0x00E2: 0xAD, // mute
	0x00E9: 0xAF, // volume up
	0x00EA: 0xAE, // volume down
}

type windowsInjector struct {
	// leds is refreshed by the window thread, see ui.refresh.
	leds atomic.Uint32
}

func sendKeys(inputs ...keyboardInput) {
	procSendInput.Call(uintptr(len(inputs)), uintptr(unsafe.Pointer(&inputs[0])), inputSize)
}

func sendMouse(in mouseInput) {
	in.kind = inputMouse
	procSendInput.Call(1, uintptr(unsafe.Pointer(&in)), inputSize)
}

func scanInput(scan uint16, extended, down bool) keyboardInput {
	in := keyboardInput{kind: inputKeyboard, scan: scan, flags: keyScanCode}
	if extended {
		in.flags |= keyExtended
	}
	if !down {
		in.flags |= keyUp
	}
	return in
}

func (*windowsInjector) Key(scan uint16, extended, down bool) {
	sendKeys(scanInput(scan, extended, down))
}

func (*windowsInjector) Button(index int, down bool) {
	flags := mouseButtons[index]
	if down {
		sendMouse(mouseInput{flags: flags[0]})
	} else {
		sendMouse(mouseInput{flags: flags[1]})
	}
}

func (*windowsInjector) Move(dx, dy int) {
	sendMouse(mouseInput{dx: int32(dx), dy: int32(dy), flags: mouseMove})
}

func (*windowsInjector) Wheel(amount int, horizontal bool) {
	in := mouseInput{data: uint32(int32(amount)), flags: mouseWheel}
	if horizontal {
		in.flags = mouseHWheel
	}
	sendMouse(in)
}

func (*windowsInjector) Media(usage uint16) {
	if vk, ok := mediaKeys[usage]; ok {
		sendKeys(
			keyboardInput{kind: inputKeyboard, vk: vk, flags: keyExtended},
			keyboardInput{kind: inputKeyboard, vk: vk, flags: keyExtended | keyUp},
		)
	}
}

func (*windowsInjector) Text(text string) {
	var inputs []keyboardInput
	for _, r := range text {
		switch r {
		case '\r':
		case '\n':
			inputs = append(inputs, scanInput(scanEnter, false, true), scanInput(scanEnter, false, false))
		case '\t':
			inputs = append(inputs, scanInput(scanTab, false, true), scanInput(scanTab, false, false))
		default:
			for _, unit := range utf16.Encode([]rune{r}) {
				inputs = append(inputs,
					keyboardInput{kind: inputKeyboard, scan: unit, flags: keyUnicode},
					keyboardInput{kind: inputKeyboard, scan: unit, flags: keyUnicode | keyUp},
				)
			}
		}
	}
	if len(inputs) > 0 {
		sendKeys(inputs...)
	}
}

// touchInfo is the 64-bit Win32 POINTER_TOUCH_INFO.
type touchInfo struct {
	kind         uint32
	id           uint32
	frame        uint32
	flags        uint32
	device       uintptr
	window       uintptr
	pixel        point
	himetric     point
	rawPixel     point
	rawHimetric  point
	time         uint32
	history      uint32
	data         int32
	keyStates    uint32
	performance  uint64
	buttonChange int32
	_            uint32
	touchFlags   uint32
	touchMask    uint32
	contact      rect
	rawContact   rect
	orientation  uint32
	pressure     uint32
}

type rect struct{ left, top, right, bottom int32 }

var _ = [1]struct{}{}[unsafe.Sizeof(touchInfo{})-144]

const (
	pointerTouch         = 2
	touchFeedbackDefault = 1
	contactArea          = 1
	contactRadius        = 4 // pixels

	pointerInRange   = 0x00002
	pointerInContact = 0x00004
	pointerDown      = 0x10000
	pointerUpdate    = 0x20000
	pointerUp        = 0x40000
)

var touchFlags = [...]uint32{
	touchDown: pointerDown | pointerInRange | pointerInContact,
	touchMove: pointerUpdate | pointerInRange | pointerInContact,
	touchUp:   pointerUp,
}

// touchReady allows injected fingers, which do not disturb real ones.
var touchReady = sync.OnceValue(func() bool {
	if procInitTouch.Find() != nil || procInjectTouch.Find() != nil {
		return false
	}
	ok, _, _ := procInitTouch.Call(fingers, touchFeedbackDefault)
	return ok != 0
})

func (*windowsInjector) Touch(frame []fingerFrame) bool {
	if !touchReady() {
		return false
	}
	width, _, _ := procGetSystemMetrics.Call(0)
	height, _, _ := procGetSystemMetrics.Call(1)
	infos := make([]touchInfo, len(frame))
	for i, f := range frame {
		x, y := f.at.pixel(int32(width), int32(height))
		infos[i] = touchInfo{kind: pointerTouch, id: uint32(f.id), flags: touchFlags[f.phase], pixel: point{x, y}, touchMask: contactArea}
		infos[i].contact = rect{x - contactRadius, y - contactRadius, x + contactRadius, y + contactRadius}
	}
	ok, _, _ := procInjectTouch.Call(uintptr(len(infos)), uintptr(unsafe.Pointer(&infos[0])))
	return ok != 0
}

func (w *windowsInjector) LEDs() byte { return byte(w.leds.Load()) }
