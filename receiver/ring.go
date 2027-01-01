package main

// ring moves or hides the circle that shows where the phone's move pad will touch.
// The caller holds the lock.
func (t *typist) ring(body []byte) {
	if body[0] == 0 {
		t.hideRing()
		return
	}
	t.ringShown = true
	t.out.ShowRing(touchPoint{x: part(body[1:]), y: part(body[3:])}, part(body[5:]))
}

func (t *typist) hideRing() {
	if t.ringShown {
		t.ringShown = false
		t.out.HideRing()
	}
}
