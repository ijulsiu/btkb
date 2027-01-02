package main

import (
	"encoding/binary"
	"slices"
	"sync"
	"time"
	"unicode/utf8"
)

type injector interface {
	Key(scan uint16, extended, down bool)
	// Button presses or releases a mouse button: 0 left, 1 right, 2 middle.
	Button(index int, down bool)
	Move(dx, dy int)
	// Wheel scrolls in units of 1/120 notch: up and right are positive.
	Wheel(amount int, horizontal bool)
	// Media taps a key from the HID consumer page, such as volume up.
	Media(usage uint16)
	Text(text string)
	// Touch plays one frame of the fingers on the main screen. It returns false when Windows refuses.
	Touch(frame []fingerFrame) bool
	// ShowRing draws a circle on the main screen. Its size is the radius in screen heights.
	ShowRing(at touchPoint, size float64)
	HideRing()
	// StartPick asks for a place on the main screen. picked gets it once, unless StopPick comes first.
	StartPick(picked func(x, y float64))
	StopPick()
	// LEDs returns the HID keyboard LED byte: bit 1 is Caps Lock.
	LEDs() byte
}

// typist turns messages from the phone into input events.
type typist struct {
	out             injector
	hand            hand
	delay, interval time.Duration

	mu     sync.Mutex
	mods   byte
	keys   []byte
	button byte // mouse buttons held
	repeat byte // key being repeated, 0 for none
	timer  *time.Timer

	ringShown bool

	picking bool
	answer  func(msg []byte) // sends to the connected phone

	macro *macro // the one that runs
	stick stick  // what macros move
}

func newTypist(out injector) *typist {
	return &typist{out: out, hand: hand{out: out}, delay: 400 * time.Millisecond, interval: 33 * time.Millisecond}
}

// Handle plays one message. Malformed and unknown messages are ignored.
func (t *typist) Handle(msg []byte) {
	if len(msg) < 2 {
		return
	}
	kind, body := msg[0], msg[1:]
	t.mu.Lock()
	defer t.mu.Unlock()
	switch {
	case kind == msgKeys && len(body) == 8:
		t.set(body[0], body[2:])
	case kind == msgMouse && len(body) == 9:
		t.setButtons(body[0])
		t.move(body[1:])
	case kind == msgMedia && len(body) == 2:
		t.out.Media(binary.BigEndian.Uint16(body))
	case kind == msgText && utf8.Valid(body):
		t.out.Text(string(body))
	case kind == msgTouch && len(body) == 11:
		t.drag(moveFinger, body)
	case kind == msgCamera && len(body) == 11:
		t.drag(cameraFinger, body)
	case kind == msgTap && len(body) == 6 && body[0] >= 1 && body[0] <= lastButton:
		if body[1] != 0 {
			t.hand.press(buttonFinger(body[0]), touchPoint{x: part(body[2:]), y: part(body[4:])})
		} else {
			t.hand.lift(buttonFinger(body[0]))
		}
	case kind == msgRing && len(body) == 7:
		t.ring(body)
	case kind == msgPick && len(body) == 1:
		t.pick(body[0] != 0)
	case kind == msgPing && len(body) == 1 && t.answer != nil:
		t.answer([]byte{msgPing, body[0]})
	case kind == msgMacro && len(body) == 1:
		t.tellMacro()
	case kind == msgMacro:
		t.startMacro(body)
	case kind == msgMacroPlace && len(body) == 1 && t.answer != nil:
		t.answer([]byte{msgMacroPlace, 2})
	case kind == msgMacroPlace && len(body) == 6:
		t.stick = stick{x: part(body), y: part(body[2:]), size: part(body[4:])}
	}
}

func (t *typist) drag(finger int, body []byte) {
	if body[0] != 0 {
		t.hand.press(finger, parseTouch(body[1:]))
	} else {
		t.hand.lift(finger)
	}
}

func (t *typist) setButtons(buttons byte) {
	for i := range 3 {
		if changed := buttons ^ t.button; changed&(1<<i) != 0 {
			t.out.Button(i, buttons&(1<<i) != 0)
		}
	}
	t.button = buttons
}

func (t *typist) move(body []byte) {
	value := func(i int) int { return int(int16(binary.BigEndian.Uint16(body[2*i:]))) }
	if dx, dy := value(0), value(1); dx != 0 || dy != 0 {
		t.out.Move(dx, dy)
	}
	if v := value(2); v != 0 {
		t.out.Wheel(v, false)
	}
	if v := value(3); v != 0 {
		t.out.Wheel(v, true)
	}
}

// Release ends everything the phone started, except the macro.
func (t *typist) Release() {
	t.LetGo()
	t.mu.Lock()
	defer t.mu.Unlock()
	t.hideRing()
	t.pick(false)
}

// LetGo lifts every key, button and finger.
func (t *typist) LetGo() {
	t.mu.Lock()
	defer t.mu.Unlock()
	t.set(0, nil)
	t.setButtons(0)
	t.hand.release()
}

func (t *typist) set(mods byte, slots []byte) {
	var keys []byte
	for _, k := range slots {
		if k != 0 {
			keys = append(keys, k)
		}
	}
	for _, k := range t.keys {
		if !slices.Contains(keys, k) {
			t.send(k, false)
			if k == t.repeat {
				t.stopRepeat()
			}
		}
	}
	for bit := range 8 {
		if changed := mods ^ t.mods; changed&(1<<bit) != 0 {
			t.send(0xE0+byte(bit), mods&(1<<bit) != 0)
		}
	}
	for _, k := range keys {
		if !slices.Contains(t.keys, k) {
			t.send(k, true)
			t.startRepeat(k)
		}
	}
	t.mods, t.keys = mods, keys
}

func (t *typist) send(usage byte, down bool) {
	if sc, ok := scanCodes[usage]; ok {
		t.out.Key(sc.code, sc.extended, down)
	}
}

// Windows repeats held keys for real keyboards only, so injected ones repeat here.
func (t *typist) startRepeat(usage byte) {
	t.stopRepeat()
	t.repeat = usage
	var timer *time.Timer
	timer = time.AfterFunc(t.delay, func() {
		t.mu.Lock()
		defer t.mu.Unlock()
		if t.timer != timer {
			return
		}
		t.send(usage, true)
		timer.Reset(t.interval)
	})
	t.timer = timer
}

func (t *typist) stopRepeat() {
	if t.timer != nil {
		t.timer.Stop()
		t.timer = nil
	}
	t.repeat = 0
}
