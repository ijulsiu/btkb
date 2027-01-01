package main

import (
	"slices"
	"sync"
	"time"
)

type injector interface {
	Key(scan uint16, extended, down bool)
	// LEDs returns the HID keyboard LED byte: bit 1 is Caps Lock.
	LEDs() byte
}

// typist turns HID keyboard reports into key events.
type typist struct {
	out             injector
	delay, interval time.Duration

	mu     sync.Mutex
	mods   byte
	keys   []byte
	repeat byte // key being repeated, 0 for none
	timer  *time.Timer
}

func newTypist(out injector) *typist {
	return &typist{out: out, delay: 400 * time.Millisecond, interval: 33 * time.Millisecond}
}

func (t *typist) Apply(report []byte) {
	if len(report) != 8 {
		return
	}
	t.mu.Lock()
	defer t.mu.Unlock()
	t.set(report[0], report[2:])
}

func (t *typist) Release() {
	t.mu.Lock()
	defer t.mu.Unlock()
	t.set(0, nil)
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
