//go:build !windows

package main

import "log"

// logInjector stands in for Windows during development.
type logInjector struct{}

func newInjector() injector { return logInjector{} }

func (logInjector) Key(scan uint16, extended, down bool) {
	log.Printf("key %02X extended=%t down=%t", scan, extended, down)
}

func (logInjector) LEDs() byte { return 0 }
