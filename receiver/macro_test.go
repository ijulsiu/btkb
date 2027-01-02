package main

import (
	"encoding/binary"
	"strings"
	"testing"
	"time"
)

// macroMessage repeats steps, each one a key (0 for a touch at x, y) and a wait in 10 ms.
func macroMessage(repeats uint16, steps ...[4]uint16) []byte {
	msg := binary.BigEndian.AppendUint16([]byte{msgMacro}, repeats)
	for _, s := range steps {
		msg = append(msg, byte(s[0]))
		for _, v := range s[1:] {
			msg = binary.BigEndian.AppendUint16(msg, v)
		}
	}
	return msg
}

var (
	tapStep = [4]uint16{0, 65535, 0, 2}
	tabStep = [4]uint16{0x2B, 0, 0, 2}
)

func macroStates(ty *typist) chan string {
	states := make(chan string, 10)
	ty.answerTo(func(msg []byte) { states <- string(msg) })
	return states
}

func wantState(t *testing.T, states chan string, running byte) {
	t.Helper()
	select {
	case got := <-states:
		if got != string([]byte{msgMacro, running}) {
			t.Errorf("state % x, want running %d", got, running)
		}
	case <-time.After(2 * time.Second):
		t.Fatal("no state")
	}
}

func countDowns(events []string) (touches, keys int) {
	for _, e := range events {
		if strings.HasPrefix(e, "button 15 down") {
			touches++
		}
		if e == "+0F" {
			keys++
		}
	}
	return touches, keys
}

func TestMacroPlaysItsStepsInOrderAndEnds(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	states := macroStates(ty)
	ty.Handle(macroMessage(2, tapStep, tabStep))
	wantState(t, states, 1)
	wantState(t, states, 0)
	once := []string{"button 15 down 1.00 0.00 0.000 0.000", "button 15 up 1.00 0.00 0.000 0.000", "+0F", "-0F"}
	want := strings.Join(append(once, once...), ", ")
	if got := strings.Join(landings(r.take()), ", "); got != want {
		t.Errorf("got  %s\nwant %s", got, want)
	}
}

func TestMacroWaitsBetweenSteps(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	states := macroStates(ty)
	began := time.Now()
	ty.Handle(macroMessage(1, [4]uint16{0x2B, 0, 0, 30}, tabStep))
	wantState(t, states, 1)
	wantState(t, states, 0)
	if took := time.Since(began); took < 300*time.Millisecond+2*macroPress {
		t.Errorf("took %v", took)
	}
}

func TestMacroGoesOnWithoutThePhone(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(macroMessage(0, tapStep, tabStep))
	time.Sleep(20 * time.Millisecond)
	ty.Release()
	r.take()
	time.Sleep(500 * time.Millisecond)
	if touches, keys := countDowns(r.take()); touches < 2 || keys < 2 {
		t.Errorf("%d touches, %d keys after the phone left", touches, keys)
	}
	if !ty.macroRunning() {
		t.Error("not running")
	}
	ty.StopMacro()
}

func TestStoppedMacroLetsGoAtOnce(t *testing.T) {
	for name, step := range map[string][4]uint16{"touch": tapStep, "key": tabStep} {
		t.Run(name, func(t *testing.T) {
			r := &recorder{}
			ty := newTypist(r)
			states := macroStates(ty)
			ty.Handle(macroMessage(0, step))
			wantState(t, states, 1)
			time.Sleep(10 * time.Millisecond)
			ty.Handle(macroMessage(0)) // no steps
			wantState(t, states, 0)
			time.Sleep(100 * time.Millisecond)
			if got := landings(r.take()); len(got) != 2 || !strings.Contains(got[1], "up") && got[1] != "-0F" {
				t.Errorf("%q", got)
			}
			time.Sleep(200 * time.Millisecond)
			if got := r.take(); len(got) != 0 {
				t.Errorf("went on: %q", got)
			}
		})
	}
}

func TestNewMacroReplacesTheOldOne(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(macroMessage(0, tapStep))
	ty.Handle(macroMessage(0, tabStep))
	time.Sleep(100 * time.Millisecond)
	r.take()
	time.Sleep(300 * time.Millisecond)
	if touches, keys := countDowns(r.take()); touches != 0 || keys == 0 {
		t.Errorf("%d touches, %d keys", touches, keys)
	}
	ty.StopMacro()
}

// The macro must not tap the place that the user is about to choose.
func TestChoosingAPlaceStopsTheMacro(t *testing.T) {
	ty := newTypist(&recorder{})
	ty.Handle(macroMessage(0, tapStep))
	ty.Handle([]byte{msgPick, 1})
	if ty.macroRunning() {
		t.Error("still running")
	}
}

func TestPhoneCanAskForTheMacro(t *testing.T) {
	ty := newTypist(&recorder{})
	states := macroStates(ty)
	ty.Handle([]byte{msgMacro, 0})
	wantState(t, states, 0)
	ty.Handle(macroMessage(0, tapStep))
	wantState(t, states, 1)
	ty.Handle([]byte{msgMacro, 0})
	wantState(t, states, 1)
	ty.StopMacro()
	wantState(t, states, 0)
}

func TestBrokenMacroIsIgnored(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	msg := macroMessage(0, tapStep)
	ty.Handle(msg[:len(msg)-1])
	ty.Handle(macroMessage(0, [4]uint16{0xFF, 0, 0, 2})) // no such key
	if ty.macroRunning() || len(r.take()) != 0 {
		t.Error("played")
	}
}

func TestNewCodeStopsTheMacro(t *testing.T) {
	r := &recorder{}
	s := startServer(t, r)
	c, tx, _ := dial(t, s, testCode)
	tx.write(c, macroMessage(0, tapStep))
	for range 100 {
		if s.typist.macroRunning() {
			break
		}
		time.Sleep(10 * time.Millisecond)
	}
	c.Close()
	for s.connected() {
		time.Sleep(10 * time.Millisecond)
	}
	if !s.typist.macroRunning() {
		t.Fatal("ended with the connection")
	}
	s.setCode(newCode())
	if s.typist.macroRunning() {
		t.Error("still running")
	}
}
