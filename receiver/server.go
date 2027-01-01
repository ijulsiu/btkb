package main

import (
	"log"
	"net"
	"sync"
	"time"
)

const (
	ledPoll      = 250 * time.Millisecond
	ledHeartbeat = 2 * time.Second
)

// server lets one phone type at a time. A newly authenticated phone replaces the old one.
type server struct {
	listener net.Listener
	timeout  time.Duration // silence after which the phone is gone
	stall    time.Duration // silence after which held keys are released
	key      [32]byte
	typist   *typist
	leds     injector

	mu     sync.Mutex
	active net.Conn
}

func newServer(l net.Listener, code string, t *typist, leds injector) *server {
	return &server{listener: l, timeout: 6 * time.Second, stall: time.Second, key: codeKey(code), typist: t, leds: leds}
}

func (s *server) serve() error {
	for {
		c, err := s.listener.Accept()
		if err != nil {
			return err
		}
		go s.handle(c)
	}
}

func (s *server) handle(c net.Conn) {
	defer c.Close()
	c.SetDeadline(time.Now().Add(s.timeout))
	tx, rx, err := serverHandshake(c, s.key)
	if err != nil {
		return
	}
	// Lets the phone check our key before the user types anything.
	if tx.write(c, []byte{s.leds.LEDs()}) != nil {
		return
	}
	report, err := rx.read(c)
	if err != nil {
		log.Printf("%s: refused, wrong code", c.RemoteAddr())
		return
	}
	s.activate(c)
	log.Printf("%s: connected", c.RemoteAddr())
	done := make(chan struct{})
	defer close(done)
	go s.sendLEDs(c, tx, done)
	// Phones report every 300 ms. If Wi-Fi stalls, a held Backspace must not keep repeating.
	idle := time.AfterFunc(s.stall, func() { s.apply(c, make([]byte, 8)) })
	defer idle.Stop()
	for err == nil {
		idle.Reset(s.stall)
		s.apply(c, report)
		c.SetReadDeadline(time.Now().Add(s.timeout))
		report, err = rx.read(c)
	}
	s.deactivate(c)
	log.Printf("%s: disconnected", c.RemoteAddr())
}

func (s *server) activate(c net.Conn) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.active != nil {
		s.active.Close()
		s.typist.Release()
	}
	s.active = c
}

func (s *server) apply(c net.Conn, report []byte) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.active == c {
		s.typist.Apply(report)
	}
}

func (s *server) deactivate(c net.Conn) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.active == c {
		s.typist.Release()
		s.active = nil
	}
}

func (s *server) sendLEDs(c net.Conn, tx *frameCipher, done <-chan struct{}) {
	tick := time.NewTicker(ledPoll)
	defer tick.Stop()
	var last byte
	var sentAt time.Time
	for {
		if now := s.leds.LEDs(); now != last || time.Since(sentAt) >= ledHeartbeat {
			c.SetWriteDeadline(time.Now().Add(s.timeout))
			if tx.write(c, []byte{now}) != nil {
				c.Close()
				return
			}
			last, sentAt = now, time.Now()
		}
		select {
		case <-done:
			return
		case <-tick.C:
		}
	}
}
