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
	key := s.currentKey()
	tx, rx, err := serverHandshake(c, key)
	if err != nil {
		return
	}
	// Lets the phone check our key before the user types anything.
	if tx.write(c, []byte{s.leds.LEDs()}) != nil {
		return
	}
	msg, err := rx.read(c)
	if err != nil {
		log.Printf("%s: refused, wrong code", c.RemoteAddr())
		return
	}
	answers := make(chan []byte, 8)
	if !s.activate(c, key, answers) {
		return
	}
	log.Printf("%s: connected", c.RemoteAddr())
	done := make(chan struct{})
	defer close(done)
	go s.send(c, tx, answers, done)
	// Phones msg every 300 ms. If Wi-Fi stalls, a held Backspace must not keep repeating.
	idle := time.AfterFunc(s.stall, func() { s.release(c) })
	defer idle.Stop()
	for err == nil {
		idle.Reset(s.stall)
		s.apply(c, msg)
		c.SetReadDeadline(time.Now().Add(s.timeout))
		msg, err = rx.read(c)
	}
	s.deactivate(c)
	log.Printf("%s: disconnected", c.RemoteAddr())
}

// activate refuses a phone whose code was replaced while it was connecting.
func (s *server) activate(c net.Conn, key [32]byte, answers chan<- []byte) bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.key != key {
		return false
	}
	if s.active != nil {
		s.active.Close()
		s.typist.Release()
	}
	s.active = c
	s.typist.answerTo(func(msg []byte) {
		select {
		case answers <- msg:
		default: // the others are still waiting, so the phone is gone
		}
	})
	return true
}

func (s *server) apply(c net.Conn, msg []byte) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.active == c {
		s.typist.Handle(msg)
	}
}

func (s *server) release(c net.Conn) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.active == c {
		s.typist.LetGo()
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

// send is the only writer once a phone is connected.
func (s *server) send(c net.Conn, tx *frameCipher, answers <-chan []byte, done <-chan struct{}) {
	write := func(msg []byte) bool {
		c.SetWriteDeadline(time.Now().Add(s.timeout))
		if tx.write(c, msg) != nil {
			c.Close()
			return false
		}
		return true
	}
	tick := time.NewTicker(ledPoll)
	defer tick.Stop()
	var last byte
	var sentAt time.Time
	for {
		if now := s.leds.LEDs(); now != last || time.Since(sentAt) >= ledHeartbeat {
			if !write([]byte{now}) {
				return
			}
			last, sentAt = now, time.Now()
		}
		select {
		case <-done:
			return
		case msg := <-answers:
			if !write(msg) {
				return
			}
		case <-tick.C:
		}
	}
}

func (s *server) connected() bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.active != nil
}

// setCode disconnects the phone. Only phones that know the new code can come back.
func (s *server) setCode(code string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.key = codeKey(code)
	s.typist.StopMacro()
	if s.active != nil {
		s.active.Close()
		s.active = nil
		s.typist.Release()
	}
}

func (s *server) currentKey() [32]byte {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.key
}
