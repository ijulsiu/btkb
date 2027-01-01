//go:build !windows

package main

import "log"

// logInjector stands in for Windows during development.
type logInjector struct{}

func (logInjector) Key(scan uint16, extended, down bool) {
	log.Printf("key %02X extended=%t down=%t", scan, extended, down)
}

func (logInjector) Button(index int, down bool) { log.Printf("button %d down=%t", index, down) }
func (logInjector) Move(dx, dy int)             { log.Printf("move %d %d", dx, dy) }
func (logInjector) Wheel(amount int, horizontal bool) {
	log.Printf("wheel %d horizontal=%t", amount, horizontal)
}
func (logInjector) Media(usage uint16) { log.Printf("media %X", usage) }
func (logInjector) Text(text string)   { log.Printf("text %q", text) }

func (logInjector) Touch(frame []fingerFrame) bool {
	for _, f := range frame {
		x, y := f.at.pixel(1920, 1080)
		log.Printf("finger %d %s %d %d", f.id, [...]string{"down", "move", "up"}[f.phase], x, y)
	}
	return true
}

func (logInjector) ShowRing(at touchPoint, size float64) {
	x, y := at.pixel(1920, 1080)
	log.Printf("ring %d %d radius %.0f", x, y, size*1080)
}
func (logInjector) HideRing() { log.Print("no ring") }

func (logInjector) LEDs() byte { return 0 }
