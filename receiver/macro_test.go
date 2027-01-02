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

// moveStep holds a direction, 0 for up and then clockwise, for a time in 10 ms.
func moveStep(direction byte, hold, wait uint16) [4]uint16 {
	return [4]uint16{uint16(macroMove + direction), hold, 0, wait}
}

func TestMacroMovesWithKeys(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	states := macroStates(ty)
	began := time.Now()
	ty.Handle(macroMessage(1, moveStep(0, 30, 1), moveStep(3, 5, 1)))
	wantState(t, states, 1)
	wantState(t, states, 0)
	// Up is W, and down with right is S and D.
	expect(t, r, "+11", "-11", "+1F", "+20", "-1F", "-20")
	if took := time.Since(began); took < 370*time.Millisecond || took > 800*time.Millisecond {
		t.Errorf("took %v", took)
	}
}

func TestMacroMovesTheJoystick(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	states := macroStates(ty)
	ty.Handle([]byte{msgMacroPlace, 0x40, 0, 0xC0, 0, 0x33, 0x33}) // size 0.2
	ty.Handle(macroMessage(1, moveStep(2, 10, 1), moveStep(7, 10, 1)))
	wantState(t, states, 1)
	wantState(t, states, 0)
	want := []string{
		"button 15 down 0.25 0.75 0.000 0.000", "button 15 move 0.25 0.75 0.200 0.000", "button 15 up 0.25 0.75 0.200 0.000",
		"button 15 down 0.25 0.75 0.000 0.000", "button 15 move 0.25 0.75 -0.141 -0.141", "button 15 up 0.25 0.75 -0.141 -0.141",
	}
	// Straight to the right may come out as -0.000 down.
	if got := strings.ReplaceAll(strings.Join(distinct(r.take()), ", "), "-0.000", "0.000"); got != strings.Join(want, ", ") {
		t.Errorf("got  %s\nwant %s", got, strings.Join(want, ", "))
	}
	// A size of 0 goes back to the keys.
	ty.Handle([]byte{msgMacroPlace, 0, 0, 0, 0, 0, 0})
	ty.Handle(macroMessage(1, moveStep(6, 5, 1)))
	wantState(t, states, 1)
	wantState(t, states, 0)
	expect(t, r, "+1E", "-1E")
}

func TestStoppedMoveLetsGoOfEveryKey(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(macroMessage(0, moveStep(1, 1000, 1)))
	time.Sleep(50 * time.Millisecond)
	ty.StopMacro()
	expect(t, r, "+11", "+20", "-11", "-20")
}

func TestPhoneLearnsWhatMacrosCanDo(t *testing.T) {
	ty := newTypist(&recorder{})
	states := macroStates(ty)
	ty.Handle([]byte{msgMacroPlace, 0})
	if got := <-states; got != string([]byte{msgMacroPlace, 2}) {
		t.Errorf("% x", got)
	}
}

// group repeats the steps after it, up to the next group.
func group(times uint16) [4]uint16 { return [4]uint16{0xF8, times, 0, 0} }

func TestMacroRepeatsEachGroupByItself(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	states := macroStates(ty)
	// The last group is empty. The first step comes before any group, so it plays once a round.
	ty.Handle(macroMessage(2, moveStep(1, 5, 1), group(3), tabStep, group(1), moveStep(2, 5, 1), group(5)))
	wantState(t, states, 1)
	wantState(t, states, 0)
	once := "+11 +20 -11 -20 +0F -0F +0F -0F +0F -0F +20 -20"
	if got := strings.Join(r.take(), " "); got != once+" "+once {
		t.Errorf("got  %s\nwant %s twice", got, once)
	}
}

func TestStopEndsAGroupInTheMiddle(t *testing.T) {
	r := &recorder{}
	ty := newTypist(r)
	ty.Handle(macroMessage(1, group(9999), tabStep))
	time.Sleep(250 * time.Millisecond)
	ty.StopMacro()
	r.take()
	time.Sleep(250 * time.Millisecond)
	if got := r.take(); len(got) != 0 {
		t.Errorf("went on: %q", got)
	}
}

func TestMacroOfEmptyOrBrokenGroupsPlaysNothing(t *testing.T) {
	ty := newTypist(&recorder{})
	ty.Handle(macroMessage(0, group(2), group(3)))
	if ty.macroRunning() {
		t.Error("nothing to play")
	}
	ty.Handle(macroMessage(0, group(0), tabStep))
	if ty.macroRunning() {
		t.Error("a group cannot go on without end")
	}
}
