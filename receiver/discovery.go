package main

import "net"

const (
	discoveryAsk    = "BTKB?"
	discoveryAnswer = "BTKB!"
)

// answerDiscovery tells phones on the same network this PC's name. It reveals no secret.
func answerDiscovery(pc net.PacketConn, name string) {
	buf := make([]byte, 64)
	for {
		n, from, err := pc.ReadFrom(buf)
		if err != nil {
			return
		}
		if string(buf[:n]) == discoveryAsk {
			pc.WriteTo([]byte(discoveryAnswer+name), from)
		}
	}
}
